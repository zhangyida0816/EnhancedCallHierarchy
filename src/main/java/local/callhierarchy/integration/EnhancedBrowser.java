package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.HierarchyTreeStructure;
import com.intellij.ide.hierarchy.call.CallHierarchyBrowser;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.ex.ComboBoxAction;
import com.intellij.psi.*;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;
import javax.swing.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.tree.TreeUtil;
import java.awt.Component;

public final class EnhancedBrowser extends CallHierarchyBrowser {
    private Mode mode;
    private volatile CallerTree current;
    private boolean refreshScheduled;
    private Timer pendingRefresh;
    private boolean pendingCurrentOnly = true;

    EnhancedBrowser(PsiMethod method, Mode initial) {
        super(method.getProject(), method);
        mode = initial;
    }

    Mode mode() { return mode == null ? Mode.STANDARD : mode; }
    CallerTree active() { return current; }

    @Override protected void configureTree(@NotNull Tree tree) {
        super.configureTree(tree);
        var renderer = tree.getCellRenderer();
        tree.setCellRenderer((view, value, selected, expanded, leaf, row, focus) -> {
            Component c = renderer.getTreeCellRendererComponent(view,value,selected,expanded,leaf,row,focus);
            CallerTree session = current;
            var mark = session == null ? null : session.mark(TreeUtil.getUserObject(value));
            if (c instanceof ColoredTreeCellRenderer label) {
                if (mark != null && !mark.label().isEmpty()) label.append(mark.label(), SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
                label.setToolTipText(mark == null ? null : mark.tooltip());
            }
            return c;
        });
        ToolTipManager.sharedInstance().registerComponent(tree);
    }

    @Override protected void prependActions(@NotNull DefaultActionGroup group) {
        super.prependActions(group);
        group.add(new ModeAction());
    }

    @Override protected HierarchyTreeStructure createHierarchyTreeStructure(@NotNull String type, @NotNull PsiElement element) {
        if (getCallerType().equals(type)) {
            invalidateSession();
            var state = Settings.get(myProject);
            // A refreshed tab must describe the tree it actually owns. Keep
            // the project's last preference intact for newly opened tabs.
            if (!state.enabled) mode = Mode.STANDARD;
            if (mode() != Mode.STANDARD && element instanceof PsiMethod method) {
                current = new CallerTree(method,getCurrentScopeType(),mode(),state.limits());
                return current;
            }
        }
        return super.createHierarchyTreeStructure(type, element);
    }

    private void invalidateSession() {
        var old = current;
        current = null;
        if (old != null) old.cancel();
    }

    @Override protected void doRefresh(boolean currentOnly) {
        if (myProject.isDisposed() || isDisposed() || getHierarchyBase() == null) return;
        pendingCurrentOnly &= currentOnly;
        // In 242 an AsyncTreeModel exists before getRoot() has completed.
        // HierarchyBrowserBaseEx.storePaths requires a non-null native tree node.
        var tree = getCurrentTree();
        if (tree == null || tree.getModel() == null || tree.getModel().getRoot() == null) {
            if (pendingRefresh == null) {
                String view = getCurrentViewType();
                pendingRefresh = new Timer(50, event -> {
                    pendingRefresh = null;
                    doRefresh(java.util.Objects.equals(view,getCurrentViewType()));
                });
                pendingRefresh.setRepeats(false);
                pendingRefresh.start();
            }
            return;
        }
        if (pendingRefresh != null) pendingRefresh.stop();
        pendingRefresh = null;
        boolean one = pendingCurrentOnly;
        pendingCurrentOnly = true;
        if (!one || getCallerType().equals(getCurrentViewType())) invalidateSession();
        super.doRefresh(one);
    }

    @Override public void dispose() {
        if (pendingRefresh != null) pendingRefresh.stop();
        invalidateSession();
        super.dispose();
    }

    void select(Mode selected) {
        if (selected == mode || !getCallerType().equals(getCurrentViewType())) return;
        mode = selected;
        Settings.get(myProject).mode = selected;
        invalidateSession();
        if (refreshScheduled) return;
        refreshScheduled = true;
        ApplicationManager.getApplication().invokeLater(() -> {
            refreshScheduled = false;
            if (!isDisposed() && !myProject.isDisposed()) doRefresh(getCallerType().equals(getCurrentViewType()));
        });
    }

    final class ModeAction extends ComboBoxAction {
        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        @Override public void update(@NotNull AnActionEvent e) {
            boolean up = getCallerType().equals(getCurrentViewType());
            Presentation p = e.getPresentation();
            if (myProject.isDisposed() || isDisposed()) { p.setEnabled(false); return; }
            boolean valid = getHierarchyBase() != null;
            p.setEnabled(valid && up && Settings.get(myProject).enabled);
            p.setText(!valid ? Messages.text("missing") : mode().title() +
                    (up && current != null && current.stale() ? Messages.text("stale") : ""));
            p.setDescription(up ? mode().help() : Messages.text("up"));
        }
        @Override protected @NotNull DefaultActionGroup createPopupActionGroup(@NotNull JComponent button, @NotNull DataContext context) {
            DefaultActionGroup choices = new DefaultActionGroup();
            for (Mode value : Mode.values()) {
                choices.add(new AnAction(value.title(), value.help(), null) {
                    @Override public void actionPerformed(@NotNull AnActionEvent e) { select(value); }
                });
            }
            return choices;
        }
    }
}
