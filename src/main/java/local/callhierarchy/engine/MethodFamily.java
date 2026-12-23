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
    // Each top-level signature covers its whole override subtree. A newly
    // discovered independent contract adds another frontier, never its descendants.
    private final Deque<PsiMethod> roots = new ArrayDeque<>();
    private final Map<PsiClass, Optional<PsiMethod>> dispatch = new HashMap<>();
    private final Set<PsiMethod> family = new LinkedHashSet<>();
    private Set<PsiMethod> compatible;
    private final Map<PsiMethod,Boolean> compatibleMemo = new HashMap<>();
    private final Map<PsiType,Boolean> receiverMemo = new HashMap<>();
    private final Map<PsiMethod,Map<PsiMethod,Boolean>> packageOverrides = new HashMap<>();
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
            if (!spend()) return;
            if (!family.add(next) || fixed(next)) continue;
            PsiMethod[] parents = next.findSuperMethods();
            if (parents.length == 0) roots.addLast(next);
            else Collections.addAll(stack, parents);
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
        while (!roots.isEmpty() && !truncated) {
            PsiMethod m = roots.removeFirst();
            check.run();
            if (!m.hasModifierProperty(PsiModifier.FINAL)) {
                OverridingMethodsSearch.search(m, scope, true).forEach(child -> {
                    if (linked(m, child)) addWithParents(child);
                    return !truncated;
                });
            }
            // Abstract roots already included all implementations on the first
            // pass. Concrete roots previously excluded overriding descendants.
            if (!same(m,root) || hasBody()) inspectChildren(m, false);
        }
        Set<PsiMethod> result = new LinkedHashSet<>(family);
        result.removeAll(compatible);
        return result;
    }

    private void inspectChildren(PsiMethod m, boolean firstPass) {
        PsiClass owner = m.getContainingClass();
        if (owner == null || owner.hasModifierProperty(PsiModifier.FINAL) || truncated) return;
        boolean contract = m.hasModifierProperty(PsiModifier.ABSTRACT);
        if (firstPass && !contract && !m.hasModifierProperty(PsiModifier.PUBLIC)) return;
        ClassInheritorsSearch.search(owner, scope, true).forEach(child -> {
            if (!spend()) return false;
            if (child.getLanguage() != com.intellij.lang.java.JavaLanguage.INSTANCE) return true;
            PsiMethod actual = effectiveMethod(child, m, owner);
            if (actual == null || actual.getContainingClass() == null || fixed(actual) || !linked(m, actual))
                return !truncated;
            if (firstPass && !contract && !same(m, actual)) return true;
            if (firstPass) witnesses.add(child);
            if (!family.contains(actual)) addWithParents(actual);
            if (truncated) return false;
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
                    if (!spend()) return false;
                    if (!visited.add(it)) continue;
                    PsiSubstitutor inChild = TypeConversionUtil.getSuperClassSubstitutor(it, child, PsiSubstitutor.EMPTY);
                    for (PsiMethod candidate : it.findMethodsByName(m.getName(), false)) {
                        if (!spend()) return false;
                        if (!fixed(candidate) && MethodSignatureUtil.isSubsignature(candidate.getSignature(inChild), impl)) {
                            if (!family.contains(candidate)) addWithParents(candidate);
                            if (truncated) return false;
                        }
                    }
                    Collections.addAll(todo, it.getInterfaces());
                }
            }
            return !truncated;
        });
    }

    // A matching signature in a different package can declare an unrelated
    // method. Follow real overrides, including a public intermediate override
    // that makes the method inheritable across the package boundary.
    private boolean linked(PsiMethod base, PsiMethod actual) {
        if (same(base, actual) || !base.hasModifierProperty(PsiModifier.PACKAGE_LOCAL)) return true;
        Map<PsiMethod,Boolean> known = packageOverrides.computeIfAbsent(base, ignored -> new HashMap<>());
        Boolean cached = known.get(actual);
        if (cached != null) return cached;
        Deque<PsiMethod> queue = new ArrayDeque<>();
        Set<PsiMethod> visited = new HashSet<>();
        queue.add(actual);
        while (!queue.isEmpty()) {
            PsiMethod current = queue.removeFirst();
            if (!visited.add(current)) continue;
            if (!spend()) return false;
            if (same(base, current) || Boolean.TRUE.equals(known.get(current))) {
                known.put(actual, true);
                return true;
            }
            if (!known.containsKey(current)) Collections.addAll(queue, current.findSuperMethods());
        }
        for (PsiMethod method : visited) known.put(method, false);
        return false;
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

    // An interface default has an executable body just like a class method.
    // Explicit super calls have already been classified before this point.
    boolean hasBody() { return !root.hasModifierProperty(PsiModifier.ABSTRACT); }

    private PsiMethod dispatchOn(PsiClass receiver) {
        PsiClass owner = root.getContainingClass();
        if (receiver == null || owner == null || receiver instanceof PsiTypeParameter
                || !InheritanceUtil.isInheritorOrSelf(receiver, owner, true)) return null;
        if (same(receiver, owner)) return root;
        return dispatch.computeIfAbsent(receiver, c -> Optional.ofNullable(effectiveMethod(c, root, owner))).orElse(null);
    }

    boolean inheritsBody(PsiClass receiver) { return same(root, dispatchOn(receiver)); }

    private boolean overridesBody(PsiClass receiver) {
        PsiMethod actual = dispatchOn(receiver);
        return actual != null && !same(root,actual) && linked(root,actual);
    }

    boolean canReceive(PsiType type, PsiClass receiver, boolean exact) {
        if (type == null) return true;
        if (exact && receiver != null && !InheritanceUtil.isInheritorOrSelf(receiver,root.getContainingClass(),true))
            return false;
        return receiverMemo.computeIfAbsent(type, this::compatibleBounds);
    }

    private boolean compatibleBounds(PsiType type) {
        Deque<PsiType> queue = new ArrayDeque<>();
        Set<PsiType> seen = new HashSet<>();
        queue.add(type);
        int remaining = limit;
        while (!queue.isEmpty()) {
            check.run();
            if (--remaining < 0) {
                truncated = true;
                return true;
            }
            PsiType next = queue.removeFirst();
            if (!seen.add(next)) continue;
            if (next instanceof PsiIntersectionType intersection) {
                Collections.addAll(queue, intersection.getConjuncts());
            } else if (next instanceof PsiCapturedWildcardType capture) {
                queue.add(capture.getUpperBound());
            } else if (next instanceof PsiWildcardType wildcard) {
                queue.add(wildcard.getExtendsBound());
            } else if (next instanceof PsiClassType cls) {
                PsiClass receiver = cls.resolve();
                if (receiver instanceof PsiTypeParameter p) {
                    Collections.addAll(queue, p.getExtendsListTypes());
                } else if (receiver != null) {
                    if (hasBody() && overridesBody(receiver)) return false;
                    // Additional marker interfaces need not declare the method.
                    if (next != type && receiver.isInterface() && root.getContainingClass() != null
                            && !root.getContainingClass().hasModifierProperty(PsiModifier.FINAL)
                            && receiver.findMethodsByName(root.getName(),true).length == 0) continue;
                    if (!compatibleReceiver(next,receiver)) return false;
                }
            }
        }
        return true;
    }

    private boolean compatibleReceiver(PsiType type, PsiClass receiver) {
        PsiClass owner = root.getContainingClass();
        if (owner == null) return false;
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

    private boolean compatibleArguments(PsiType type, PsiClass receiver, PsiClass implementation) {
        if (!(type instanceof PsiClassType declared) || !declared.hasParameters() || declared.isRaw()) return true;
        var sub = TypeConversionUtil.getSuperClassSubstitutor(receiver,implementation,PsiSubstitutor.EMPTY);
        var projected = JavaPsiFacade.getElementFactory(receiver.getProject()).createType(receiver,sub);
        if (projected.isRaw()) return true;
        return new GenericArguments(check, () -> truncated = true).mayMatch(declared, projected);
    }
}
