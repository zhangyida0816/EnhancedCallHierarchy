package local.callhierarchy.engine;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiTypesUtil;
import com.intellij.psi.util.TypeConversionUtil;
import java.util.*;

/** Per receiver comparison. Reject impossible argument combinations only. */
final class GenericArguments {
    private final Runnable check;
    private final Runnable truncated;
    // Only bind to concrete types. The two sides can both contain free variables.
    private final Map<PsiTypeParameter, PsiType> bindings = new HashMap<>();

    GenericArguments(Runnable check, Runnable truncated) {
        this.check = check;
        this.truncated = truncated;
    }

    boolean mayMatch(PsiClassType declared, PsiClassType projected) {
        if (!slots(declared, projected, 0)) return false;
        if (bindings.isEmpty()) return true;
        PsiSubstitutor sub = PsiSubstitutor.EMPTY.putAll(bindings);
        for (var binding : bindings.entrySet()) {
            check.run();
            if (!withinBounds(binding.getKey(), binding.getValue(), sub)) return false;
        }
        // Revisit wildcard constraints after invariant slots have fixed variables.
        PsiType a = sub.substitute(declared), b = sub.substitute(projected);
        return !(a instanceof PsiClassType x && b instanceof PsiClassType y) || slots(x,y,0);
    }

    private boolean slots(PsiClassType left, PsiClassType right, int depth) {
        PsiType[] a = left.getParameters(), b = right.getParameters();
        if (a.length != b.length) return true; // raw or incomplete declaration
        for (int i = 0; i < a.length; i++) {
            if (!slot(uncapture(a[i]), uncapture(b[i]), depth)) return false;
        }
        return true;
    }

    private static PsiType uncapture(PsiType t) {
        return t instanceof PsiCapturedWildcardType c ? c.getWildcard() : t;
    }

    private static boolean open(PsiType t) {
        return PsiTypesUtil.mentionsTypeParameters(t, p -> true);
    }

    private boolean slot(PsiType a, PsiType b, int depth) {
        check.run();
        if (depth >= 32) {
            truncated.run();
            return true;
        }
        if (a.equals(b)) return true;
        if (a instanceof PsiWildcardType w) return wildcard(w,b);
        if (b instanceof PsiWildcardType w) return wildcard(w,a);
        if (b instanceof PsiClassType v && v.resolve() instanceof PsiTypeParameter p) return bind(p,a);
        if (a instanceof PsiClassType v && v.resolve() instanceof PsiTypeParameter p) return bind(p,b);
        // Array types in invariant slots must have matching structure. T may be
        // int[] but cannot be int, so T[] accepts int[][] and rejects int[].
        if (a instanceof PsiArrayType || b instanceof PsiArrayType) {
            return a instanceof PsiArrayType x && b instanceof PsiArrayType y
                    && slot(x.getComponentType(),y.getComponentType(),depth+1);
        }
        if (a instanceof PsiClassType x && b instanceof PsiClassType y) {
            PsiClass ca = x.resolve(), cb = y.resolve();
            // An incomplete classpath can hide a symbol without erasing its
            // distinct declared name (e.g. Box<String> versus Box<Integer>).
            if (ca == null || cb == null) {
                return x.getClassName() == null || y.getClassName() == null
                        || x.getClassName().equals(y.getClassName());
            }
            return MethodFamily.same(ca,cb) && slots(x,y,depth+1);
        }
        return false;
    }

    private boolean bind(PsiTypeParameter parameter, PsiType value) {
        if (value instanceof PsiPrimitiveType) return false;
        if (open(value)) {
            if (value instanceof PsiClassType cls && cls.resolve() instanceof PsiTypeParameter other) {
                for (PsiClassType a : parameter.getExtendsListTypes()) {
                    for (PsiClassType b : other.getExtendsListTypes()) {
                        check.run();
                        if (disjoint(a,b)) return false;
                    }
                }
            }
            return true;
        }
        PsiType previous = bindings.putIfAbsent(parameter,value);
        return previous == null || previous.equals(value);
    }

    private boolean wildcard(PsiWildcardType w, PsiType value) {
        if (!w.isBounded() || open(w)) return true;
        if (value instanceof PsiClassType cls && cls.resolve() instanceof PsiTypeParameter parameter) {
            if (w.isSuper()) return withinBounds(parameter, w.getSuperBound(), PsiSubstitutor.EMPTY);
            for (PsiClassType upper : parameter.getExtendsListTypes()) {
                check.run();
                if (disjoint(w.getExtendsBound(),upper)) return false;
            }
            return true;
        }
        if (open(value) || value instanceof PsiWildcardType) return true;
        return w.isSuper() ? TypeConversionUtil.isAssignable(value,w.getSuperBound())
                : TypeConversionUtil.isAssignable(w.getExtendsBound(),value);
    }

    // Two unrelated classes cannot share a subtype. Interfaces may overlap.
    private static boolean disjoint(PsiType a, PsiType b) {
        if (!(a instanceof PsiClassType x && b instanceof PsiClassType y) || open(a) || open(b)) return false;
        PsiClass ca = x.resolve(), cb = y.resolve();
        if (ca == null || cb == null) return false;
        if ((ca.isInterface() || cb.isInterface()) && !ca.hasModifierProperty(PsiModifier.FINAL)
                && !cb.hasModifierProperty(PsiModifier.FINAL)) return false;
        return !TypeConversionUtil.isAssignable(a,b) && !TypeConversionUtil.isAssignable(b,a);
    }

    private boolean withinBounds(PsiTypeParameter parameter, PsiType value, PsiSubstitutor sub) {
        var queue = new ArrayDeque<PsiTypeParameter>();
        var seen = new HashSet<PsiTypeParameter>();
        queue.add(parameter);
        while (!queue.isEmpty()) {
            check.run();
            PsiTypeParameter p = queue.removeFirst();
            if (!seen.add(p)) continue;
            for (PsiClassType bound : p.getExtendsListTypes()) {
                PsiType upper = sub.substitute(bound);
                if (upper instanceof PsiClassType cls && cls.resolve() instanceof PsiTypeParameter next) {
                    queue.add(next);
                } else if (upper != null && !open(upper) && !TypeConversionUtil.isAssignable(upper,value)) {
                    return false;
                }
            }
        }
        return true;
    }
}
