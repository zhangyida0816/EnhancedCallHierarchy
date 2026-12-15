package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.call.CallHierarchyBrowser;
import com.intellij.ide.hierarchy.CallHierarchyBrowserBase;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.util.ui.UIUtil;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;

/** In-process Swing tests. These do not simulate desktop input. */
public class UiComponentTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }

    public void testSettingsPanelApplyResetAndFallback() {
        var m = myFixture.addClass("class SettingsDemo { void target() {} }").getMethods()[0];
        var values = Settings.get(getProject());
        var options = new Options(getProject());
        var panel = options.createComponent();
        try {
            var enabled = UIUtil.findComponentOfType(panel, JCheckBox.class);
            var inputs = UIUtil.findComponentsOfType(panel, JSpinner.class);
            assertNotNull(enabled);
            assertEquals(5,inputs.size());
            assertFalse(options.isModified());
            enabled.doClick();
            for (var input : inputs) input.setValue(1);
            assertTrue(options.isModified());
            options.reset();
            assertFalse(options.isModified());
            assertTrue(enabled.isSelected());
            enabled.doClick();
            for (var input : inputs) input.setValue(1);
            options.apply();
            assertFalse(values.enabled);
            assertEquals(new Settings.Limits(1,1,1,1,1),values.limits());
            var browser = (CallHierarchyBrowser)new EnhancedProvider().createHierarchyBrowser(m);
            try { assertEquals(CallHierarchyBrowser.class,browser.getClass()); }
            finally { Disposer.dispose(browser); }
        } finally {
            options.disposeUIResources();
            values.enabled = true;
            values.depth = 50;
            values.callers = 1000;
            values.references = 20000;
            values.family = 2000;
            values.cache = 256;
        }
    }

    public void testMenuRendererTooltipAndDirection() {
        myFixture.addClass("interface J { void run(); }");
        var m = myFixture.addClass("final class P implements J { public void run(){} }").getMethods()[0];
        myFixture.addClass("final class B implements J { public void run(){} }");
        myFixture.addClass("class Use { void mixed(P a,J j,B b){a.run(); a.run(); j.run(); b.run();} }");
        var browser = new EnhancedBrowser(m, Mode.FULL);
        try {
            String up = CallHierarchyBrowserBase.getCallerType();
            browser.changeView(up,false);
            var combo = browser.new ModeAction();
            var event = AnActionEvent.createFromAnAction(combo,null,ActionPlaces.UNKNOWN,DataContext.EMPTY_CONTEXT);
            combo.update(event);
            assertTrue(event.getPresentation().isEnabled());
            assertEquals(Mode.FULL.title(),event.getPresentation().getText());
            var model = (CallerTree) browser.createHierarchyTreeStructure(up,m);
            var children = model.getChildElements(model.getRootElement());
            assertEquals(1,children.length);
            var tree = new com.intellij.ui.treeStructure.Tree();
            browser.configureTree(tree);
            var renderer = tree.getCellRenderer();
            var cell = (ColoredTreeCellRenderer)renderer.getTreeCellRendererComponent(tree,
                    new DefaultMutableTreeNode(children[0]),true,false,true,1,false);
            var hint = cell.getToolTipText();
            System.out.println("Renderer " + cell.getCharSequence(false) + " / " + hint);
            assertNotNull(hint);
            for (String name : new String[]{"P.run","J.run","B.run"}) assertTrue(hint.contains(name));
            assertTrue(cell.getCharSequence(false).toString().contains(model.mark(children[0]).label()));
            renderer.getTreeCellRendererComponent(tree,new DefaultMutableTreeNode(model.getRootElement()),
                    false,true,false,0,false);
            assertNull(cell.getToolTipText());
            browser.changeView(CallHierarchyBrowserBase.getCalleeType(),false);
            combo.update(event);
            assertFalse(event.getPresentation().isEnabled());
            browser.select(Mode.STANDARD);
            assertEquals(Mode.FULL,browser.mode());
            browser.changeView(up,false);
            combo.update(event);
            assertTrue(event.getPresentation().isEnabled());
        } finally { Disposer.dispose(browser); }
    }
}
