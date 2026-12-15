package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.HierarchyBrowser;
import com.intellij.ide.hierarchy.call.JavaCallHierarchyProvider;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import com.intellij.ide.hierarchy.HierarchyBrowserBaseEx;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import local.callhierarchy.*;

public final class EnhancedProvider extends JavaCallHierarchyProvider {
    // The native BaseOnThisMethodAction disposes the old tab, then calls getTarget
    // and createHierarchyBrowser synchronously on EDT. Keep only its enum for this event.
    private Mode inherited;

    @Override public PsiElement getTarget(@NotNull DataContext context) {
        PsiElement target = super.getTarget(context);
        if (ApplicationManager.getApplication().isDispatchThread()) {
            inherited = HierarchyBrowserBaseEx.HIERARCHY_BROWSER.getData(context) instanceof EnhancedBrowser b ? b.mode() : null;
            if (inherited != null) ApplicationManager.getApplication().invokeLater(() -> inherited = null);
        }
        return target;
    }

    @Override public @NotNull HierarchyBrowser createHierarchyBrowser(@NotNull PsiElement target) {
        if (target instanceof PsiMethod m && m.isValid() && m.getLanguage() == JavaLanguage.INSTANCE) {
            var state = Settings.get(m.getProject());
            Mode snapshot = inherited;
            inherited = null;
            if (state.enabled) return new EnhancedBrowser(m, snapshot == null ? state.mode : snapshot);
        }
        return super.createHierarchyBrowser(target);
    }
}
