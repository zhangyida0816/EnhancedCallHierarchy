package local.callhierarchy.engine;

import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.*;
import com.intellij.psi.util.*;
import java.util.*;

/** One expansion. Never restrict contract discovery to the user's call-site scope. */
final class MethodFamily {
    final PsiMethod root;
    private final Runnable check;
    private final GlobalSearchScope scope;
    private final int limit;
    private final Set<PsiClass> witnesses = new HashSet<>();
    private final Set<PsiMethod> scanned = new HashSet<>();
    private final Set<PsiMethod> family = new LinkedHashSet<>();
    private Set<PsiMethod> compatible;
    private final Map<PsiMethod,Boolean> compatibleMemo = new HashMap<>();
    private final Map<PsiType,Boolean> receiverMemo = new HashMap<>();
    private int work;
    boolean truncated;

    MethodFamily(PsiMethod method, int limit, Runnable check) {
        root = method;
        this.limit = limit;
        this.check = check;
        scope = GlobalSearchScope.allScope(method.getProject());
    }

    static boolean fixed(PsiMethod method) {
        return method.isConstructor() || method.hasModifierProperty(PsiModifier.PRIVATE)
                || method.hasModifierProperty(PsiModifier.STATIC);
    }

    private boolean spend() {
        check.run();
        if (++work > limit) truncated = true;
        return !truncated;
    }

    private void addWithParents(PsiMethod method) {
        Deque<PsiMethod> stack = new ArrayDeque<>();
        stack.push(method);
        while (!stack.isEmpty()) {
            PsiMethod next = stack.pop();
            if (family.contains(next)) continue;
            if (!spend()) return;
            family.add(next);
            if (!fixed(next)) Collections.addAll(stack, next.findSuperMethods());
        }
    }

    Set<PsiMethod> enhanced() {
        addWithParents(root);
        if (!fixed(root)) inspectChildren(root, true);
        compatible = new LinkedHashSet<>(family);
        return compatible;
    }

    /** Full is a second pass. Closing over parents can introduce another interface. */
    Set<PsiMethod> extras() {
        if (!fixed(root)) {
            Set<PsiMethod> done = new HashSet<>();
            while (!truncated && done.size() < family.size()) {
                for (PsiMethod m : List.copyOf(family)) {
                    if (!done.add(m)) continue;
                    if (truncated) break;
                    check.run();
                    if (!m.hasModifierProperty(PsiModifier.FINAL)) {
                        OverridingMethodsSearch.search(m, scope, true).forEach(child -> {
                            check.run();
                            addWithParents(child);
                            return !truncated;
                        });
                    }
                    inspectChildren(m, false);
                }
            }
        }
        Set<PsiMethod> result = new LinkedHashSet<>(family);
        result.removeAll(compatible);
        return result;
    }

    private void inspectChildren(PsiMethod m, boolean firstPass) {
        PsiClass owner = m.getContainingClass();
        if (owner == null || owner.hasModifierProperty(PsiModifier.FINAL) || truncated || !scanned.add(m)) return;
        boolean contract = owner.isInterface() || m.hasModifierProperty(PsiModifier.ABSTRACT);
        if (!contract && !m.hasModifierProperty(PsiModifier.PUBLIC)) return;
        ClassInheritorsSearch.search(owner, scope, true).forEach(child -> {
            if (!spend()) return false;
            if (child.getLanguage() != com.intellij.lang.java.JavaLanguage.INSTANCE) return true;
            PsiMethod actual = effectiveMethod(child, m, owner);
            if (actual == null || actual.getContainingClass() == null || fixed(actual)) return true;
            if (!contract && !same(m, actual)) return true;
            if (firstPass) witnesses.add(child);
            addWithParents(actual);
            // A public inherited implementation may satisfy an interface introduced only
            // by a subclass. Compare signatures after substitution into the subclass.
            if (actual.hasModifierProperty(PsiModifier.PUBLIC)) {
                PsiSubstitutor sub = TypeConversionUtil.getSuperClassSubstitutor(
                        actual.getContainingClass(), child, PsiSubstitutor.EMPTY);
                MethodSignature impl = actual.getSignature(sub);
                Set<PsiClass> visited = new HashSet<>();
                Deque<PsiClass> todo = new ArrayDeque<>(Arrays.asList(child.getInterfaces()));
                while (!todo.isEmpty()) {
                    PsiClass it = todo.pop();
                    if (!visited.add(it)) continue;
                    if (!spend()) return false;
                    PsiSubstitutor inChild = TypeConversionUtil.getSuperClassSubstitutor(it, child, PsiSubstitutor.EMPTY);
                    for (PsiMethod candidate : it.findMethodsByName(m.getName(), false)) {
                        check.run();
                        if (!fixed(candidate) && MethodSignatureUtil.isSubsignature(candidate.getSignature(inChild), impl)) {
                            addWithParents(candidate);
                        }
                    }
                    Collections.addAll(todo, it.getInterfaces());
                }
            }
            return !truncated;
        });
    }

    private PsiMethod effectiveMethod(PsiClass child, PsiMethod method, PsiClass owner) {
        PsiMethod found = MethodSignatureUtil.findMethodBySuperMethod(child,method,true);
        if (!owner.isInterface() || child.isInterface()) return found;
        // IDEA can return the abstract interface declaration even when a
        // superclass that does not implement the interface supplies the body.
        if (found != null && found.getContainingClass() != null && !found.getContainingClass().isInterface())
            return found;
        MethodSignature contract = method.getSignature(
                TypeConversionUtil.getSuperClassSubstitutor(owner,child,PsiSubstitutor.EMPTY));
        Set<PsiClass> visited = new HashSet<>();
        for (PsiClass c = child; c != null && visited.add(c); c = c.getSuperClass()) {
            check.run();
            for (PsiMethod candidate : c.findMethodsByName(method.getName(),false)) {
                check.run();
                if (fixed(candidate) || !candidate.hasModifierProperty(PsiModifier.PUBLIC)) continue;
                var inChild = TypeConversionUtil.getSuperClassSubstitutor(c,child,PsiSubstitutor.EMPTY);
                if (MethodSignatureUtil.isSubsignature(contract,candidate.getSignature(inChild)))
                    return candidate;
            }
        }
        return found;
    }

    static boolean same(PsiElement a, PsiElement b) {
        return a == b || (a != null && b != null && a.getManager().areElementsEquivalent(a, b));
    }

    boolean contains(PsiMethod m, boolean full) {
        if (!full) return compatibleMemo.computeIfAbsent(m,key -> equivalentIn(key,compatible));
        return equivalentIn(m,family);
    }

    private boolean equivalentIn(PsiMethod m, Set<PsiMethod> set) {
        if (set.contains(m)) return true;
        // Light and compiled declarations can have different PSI wrappers.
        return set.stream().anyMatch(x -> x.getContainingClass() != null &&
                Objects.equals(x.getContainingClass().getQualifiedName(), m.getContainingClass() == null
                        ? null : m.getContainingClass().getQualifiedName()) && same(x, m));
    }

    boolean canReceive(PsiType type, PsiClass receiver, boolean exact) {
        if (receiver == null || type == null) return true;
        if (exact && !InheritanceUtil.isInheritorOrSelf(receiver,root.getContainingClass(),true)) return false;
        return receiverMemo.computeIfAbsent(type, key -> compatibleReceiver(key,receiver));
    }

    private boolean compatibleReceiver(PsiType type, PsiClass receiver) {
        PsiClass owner = root.getContainingClass();
        if (owner == null) return false;
        if (receiver instanceof PsiTypeParameter p) {
            for (PsiClassType bound : p.getExtendsListTypes()) {
                PsiClass upper = bound.resolve();
                if (upper != null && !(upper instanceof PsiTypeParameter) && !compatibleReceiver(bound,upper)) return false;
            }
            return true;
        }
        if (InheritanceUtil.isInheritorOrSelf(receiver, owner, true)) return true;
        if (InheritanceUtil.isInheritorOrSelf(owner, receiver, true)) return compatibleArguments(type,receiver,owner);
        if (!owner.isInterface() && !receiver.isInterface()) return false;
        for (PsiClass witness : witnesses) {
            check.run();
            if (InheritanceUtil.isInheritorOrSelf(witness, receiver, true)
                    && compatibleArguments(type,receiver,witness)) return true;
        }
        return false;
    }

    private static boolean compatibleArguments(PsiType type, PsiClass receiver, PsiClass implementation) {
        if (!(type instanceof PsiClassType declared) || !declared.hasParameters() || declared.isRaw()) return true;
        var sub = TypeConversionUtil.getSuperClassSubstitutor(receiver,implementation,PsiSubstitutor.EMPTY);
        var projected = JavaPsiFacade.getElementFactory(receiver.getProject()).createType(receiver,sub);
        // Unknown instantiations must stay candidates. Use the platform's
        // assignability rules for concrete types, including wildcard bounds.
        if (projected.isRaw() || PsiTypesUtil.mentionsTypeParameters(projected,p -> true)
                || PsiTypesUtil.mentionsTypeParameters(declared,p -> true)) return true;
        // Expression types may contain compiler captures of the original
        // wildcard. Compare the declared bound, not the synthetic variable.
        var original = declared.resolveGenerics().getSubstitutor();
        var restored = original;
        for (PsiTypeParameter parameter : receiver.getTypeParameters()) {
            if (original.substitute(parameter) instanceof PsiCapturedWildcardType captured)
                restored = restored.put(parameter,captured.getWildcard());
        }
        if (restored != original)
            declared = JavaPsiFacade.getElementFactory(receiver.getProject()).createType(receiver,restored);
        return TypeConversionUtil.isAssignable(declared,projected);
    }
}
