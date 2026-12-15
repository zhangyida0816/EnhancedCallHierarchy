package local.callhierarchy.engine;

import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.search.searches.MethodReferencesSearch;
import com.intellij.psi.util.*;
import local.callhierarchy.*;
import java.util.*;

/** Single-level streaming search. A fresh instance is used for every cache miss. */
public final class CallerSearch {
    public enum Kind { DIRECT, POLYMORPHIC, FAMILY }
    public record Site(PsiReference reference, PsiMethod resolved, PsiMethod via, Kind kind, boolean deferred) {}
    public record Group(PsiMember caller, List<Site> sites) {}
    public record Result(List<Group> groups, Set<String> warnings, int checked) {}
    private record Location(PsiFile file, TextRange range) {}

    private final Settings.Limits limits;
    private final Runnable validate;
    private final SearchScope scope;
    private final MethodFamily family;
    private final Map<PsiMember, List<Site>> callers = new LinkedHashMap<>();
    private final Set<Location> seen = new HashSet<>();
    // A rejected exact/super receiver can resolve to a declaration already visited
    // during Enhanced. Defer these references so they never displace Enhanced hits.
    private final Map<Location, PsiReference> deferredFamily = new LinkedHashMap<>();
    private final Map<Location, PsiMethod> deferredVia = new HashMap<>();
    private boolean includeFamily;
    private final Set<String> warnings = new LinkedHashSet<>();
    private int checked;
    private boolean stopped;

    public CallerSearch(PsiMethod method, SearchScope scope, Settings.Limits limits, Runnable validate) {
        this.limits = limits;
        this.validate = validate;
        this.scope = scope;
        family = new MethodFamily(method, limits.family(), this::check);
    }

    private void check() {
        ProgressManager.checkCanceled();
        validate.run();
    }

    public Result search(Mode mode) {
        check();
        includeFamily = mode == Mode.FULL;
        Set<PsiMethod> related = family.enhanced();
        if (family.truncated) warnings.add("familyLimit");
        collect(related, false);
        if (includeFamily && !stopped) {
            Set<PsiMethod> extras = family.truncated ? Set.of() : family.extras();
            if (family.truncated) warnings.add("fullLimit");
            for (var entry : deferredFamily.entrySet()) {
                if (stopped) break;
                check();
                accept(deferredVia.get(entry.getKey()),entry.getValue(),true);
            }
            collect(extras, true);
        }
        check();
        List<Group> groups = new ArrayList<>();
        callers.forEach((member, sites) -> groups.add(new Group(member, List.copyOf(sites))));
        return new Result(List.copyOf(groups), Set.copyOf(warnings), checked);
    }

    private void collect(Set<PsiMethod> methods, boolean full) {
        for (PsiMethod m : methods) {
            if (stopped) break;
            check();
            MethodReferencesSearch.search(m, scope, true).forEach(ref -> {
                check();
                if (++checked > limits.references()) {
                    warnings.add(full ? "fullRefs" : "refs");
                    stopped = true;
                    return false;
                }
                accept(m, ref, full);
                return !stopped;
            });
        }
    }

    private void accept(PsiMethod via, PsiReference ref, boolean full) {
        PsiElement element = ref.getElement();
        if (!element.isValid()) { warnings.add("invalid"); return; }
        if (!PsiSearchScopeUtil.isInScope(scope, element) || PsiUtil.isInsideJavadocComment(element)) return;
        PsiElement parent = element.getParent();
        boolean methodRef = element instanceof PsiMethodReferenceExpression;
        PsiMethod resolved;
        if (methodRef) {
            resolved = ((PsiMethodReferenceExpression)element).resolve() instanceof PsiMethod m ? m : null;
        } else if (parent instanceof PsiMethodCallExpression call && call.getMethodExpression() == element) {
            resolved = call.resolveMethod();
        } else if (parent instanceof PsiNewExpression creation && creation.getClassReference() == element) {
            resolved = creation.resolveConstructor();
        } else if (element instanceof PsiNewExpression creation) {
            resolved = creation.resolveConstructor();
        } else if (element instanceof PsiEnumConstant constant) {
            resolved = constant.resolveConstructor();
        } else return;

        if (resolved == null) { warnings.add("unresolved"); return; }
        Location key = new Location(element.getContainingFile(), ref.getRangeInElement().shiftRight(element.getTextRange().getStartOffset()));
        if (seen.contains(key)) return;
        Kind kind = classify(resolved, element);
        if (kind == Kind.FAMILY) {
            if (!full) {
                if (includeFamily) {
                    deferredFamily.putIfAbsent(key,ref);
                    deferredVia.putIfAbsent(key,via);
                }
                return;
            }
            if (!family.contains(resolved, true)) return;
        }
        PsiMember caller = CallHierarchyNodeDescriptor.getEnclosingElement(element);
        if (caller == null) { warnings.add("unresolved"); return; }
        if (!callers.containsKey(caller) && callers.size() >= limits.callers()) {
            warnings.add(full ? "fullCallers" : "callers");
            stopped = true;
            return;
        }
        boolean deferred = methodRef || PsiTreeUtil.getParentOfType(element, PsiLambdaExpression.class,
                true, PsiMethod.class, PsiClass.class, PsiField.class) != null;
        seen.add(key);
        callers.computeIfAbsent(caller, k -> new ArrayList<>()).add(new Site(ref, resolved, via, kind, deferred));
    }

    private Kind classify(PsiMethod resolved, PsiElement element) {
        if (!family.contains(resolved, false)) return Kind.FAMILY;
        boolean target = MethodFamily.same(family.root, resolved);
        PsiExpression q = element instanceof PsiReferenceExpression expr ? expr.getQualifierExpression() : null;
        q = PsiUtil.skipParenthesizedExprDown(q);
        if (MethodFamily.fixed(resolved) || q instanceof PsiSuperExpression) return target ? Kind.DIRECT : Kind.FAMILY;
        PsiType type = q == null ? null : q.getType();
        if (element instanceof PsiMethodReferenceExpression mr) {
            if (type == null && mr.getQualifierType() != null) type = mr.getQualifierType().getType();
        } else if (q == null && element instanceof PsiReferenceExpression) {
            type = implicitReceiver(element, resolved.getContainingClass());
        }
        PsiClass receiver = PsiUtil.resolveClassInType(type);
        boolean exact = q instanceof PsiNewExpression || (receiver != null && receiver.hasModifierProperty(PsiModifier.FINAL));
        if (!family.canReceive(type, receiver, exact)) return Kind.FAMILY;
        if (target && (exact || resolved.hasModifierProperty(PsiModifier.FINAL)
                || resolved.getContainingClass().hasModifierProperty(PsiModifier.FINAL))) return Kind.DIRECT;
        return Kind.POLYMORPHIC;
    }

    // Lambdas share their enclosing this. An inner class may call an outer
    // instance's method without an explicit Outer.this qualifier.
    private PsiType implicitReceiver(PsiElement site, PsiClass declaringClass) {
        if (declaringClass == null) return null;
        for (PsiClass c = PsiTreeUtil.getParentOfType(site,PsiClass.class); c != null;
             c = PsiTreeUtil.getParentOfType(c,PsiClass.class)) {
            check();
            if (InheritanceUtil.isInheritorOrSelf(c,declaringClass,true))
                return JavaPsiFacade.getElementFactory(site.getProject()).createType(c,PsiSubstitutor.EMPTY);
            if (c.hasModifierProperty(PsiModifier.STATIC)) break;
        }
        return null;
    }
}
