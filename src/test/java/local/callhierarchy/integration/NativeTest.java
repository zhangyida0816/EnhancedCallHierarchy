package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.*;
import com.intellij.ide.hierarchy.actions.BrowseHierarchyActionBase;
import com.intellij.ide.hierarchy.call.*;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import javax.swing.*;
import java.util.Arrays;
import local.callhierarchy.*;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;

public class NativeTest extends LightJavaCodeInsightFixtureTestCase {
    public void testLocalPersistence() {
        var storage = new Settings.LocalState();
        var values = new Settings.Values();
        values.mode = Mode.FULL;
        values.enabled = false;
        values.callers = 45;
        storage.projects.put("sample",values);
        var xml = com.intellij.util.xmlb.XmlSerializer.serialize(storage);
        var copy = com.intellij.util.xmlb.XmlSerializer.deserialize(xml, Settings.LocalState.class);
        assertEquals(Mode.FULL,copy.projects.get("sample").mode);
        assertEquals(45,copy.projects.get("sample").callers);
        assertFalse(copy.projects.get("sample").enabled);
        assertTrue(copy.projects.get("sample").limits().references() > 0);
    }
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }

    public void testProviderShortcutToolbarAndStandard() {
        PsiClass c = myFixture.addClass("class Sample { int x; void f(){} void caller(){ f(); f(); } }");
        PsiMethod m = c.getMethods()[0];
        DataContext data = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.PSI_ELEMENT, m).build();
        HierarchyProvider provider = BrowseHierarchyActionBase.findProvider(LanguageCallHierarchy.INSTANCE,m,m.getContainingFile(),data);
        System.out.println("Provider list " + LanguageCallHierarchy.INSTANCE.allForLanguage(m.getLanguage()));
        assertTrue(provider instanceof EnhancedProvider);
        assertSame(m, provider.getTarget(data));
        String action = IdeActions.ACTION_CALL_HIERARCHY;
        var manager = ActionManager.getInstance();
        var menu = (DefaultActionGroup)manager.getAction("HierarchyGroup");
        assertTrue(Arrays.asList(menu.getChildren((AnActionEvent)null)).contains(manager.getAction(action)));
        assertTrue(ActionManager.getInstance().getAction(action) instanceof BrowseHierarchyActionBase);
        String[] ids = KeymapManager.getInstance().getActiveKeymap().getActionIds(KeyStroke.getKeyStroke("ctrl alt H"));
        assertTrue(Arrays.toString(ids), Arrays.asList(ids).contains(action));
        var browser = (EnhancedBrowser)provider.createHierarchyBrowser(m);
        var field = (CallHierarchyBrowser)provider.createHierarchyBrowser(c.getFields()[0]);
        try {
            assertEquals(CallHierarchyBrowser.class, field.getClass());
            var group = new DefaultActionGroup();
            browser.prependActions(group);
            AnAction[] actions = group.getChildren((AnActionEvent)null);
            var combo = (EnhancedBrowser.ModeAction) actions[actions.length-1];
            assertEquals(3,combo.createPopupActionGroup(new JPanel(),data).getChildrenCount());
            provider.browserActivated(browser);
            var tree = browser.createHierarchyTreeStructure(CallHierarchyBrowserBase.getCallerType(),m);
            assertEquals(CallerMethodsTreeStructure.class,tree.getClass());
            assertEquals(CalleeMethodsTreeStructure.class,browser.createHierarchyTreeStructure(CallHierarchyBrowserBase.getCalleeType(),m).getClass());
            var nodes = tree.getChildElements(tree.getRootElement());
            assertEquals(1,nodes.length);
            var node = (CallHierarchyNodeDescriptor)nodes[0];
            assertEquals(c.getMethods()[1],node.getEnclosingElement());
            assertTrue(node.canNavigate());
            var nativeTree = new CallerMethodsTreeStructure(getProject(),m,HierarchyBrowserBaseEx.SCOPE_ALL);
            assertEquals(BaselineTest.snapshot(nativeTree),BaselineTest.snapshot(tree));
        } finally { Disposer.dispose(browser); Disposer.dispose(field); }
    }

    public void testSwitchAndTransfer() {
        var c = myFixture.addClass("class Tab { void first(){} void second(){first();} }");
        PsiMethod m = c.getMethods()[0];
        var provider = new EnhancedProvider();
        var values = Settings.get(getProject());
        values.mode = Mode.STANDARD;
        var a = (EnhancedBrowser)provider.createHierarchyBrowser(m);
        try {
            provider.browserActivated(a);
            a.select(Mode.ENHANCED);
            a.select(Mode.FULL);
            a.select(Mode.STANDARD);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            assertNull(a.active());
            assertEquals(Mode.STANDARD,a.mode());
            a.select(Mode.ENHANCED);
            for (int n=0; n<100 && a.active()==null; n++) {
                PlatformTestUtil.waitForAlarm(50);
                PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            }
            assertNotNull(a.active());
            assertEquals(Mode.ENHANCED,a.active().mode);
            var b = (EnhancedBrowser)provider.createHierarchyBrowser(m);
            try {
                assertEquals(Mode.ENHANCED,b.mode());
                provider.browserActivated(b);
                b.select(Mode.FULL);
                assertEquals(Mode.ENHANCED,a.mode());
                assertEquals(Mode.FULL,values.mode);
                provider.getTarget(SimpleDataContext.builder().add(HierarchyBrowserBaseEx.HIERARCHY_BROWSER,a)
                        .add(CommonDataKeys.PROJECT,getProject()).add(CommonDataKeys.PSI_ELEMENT,m).build());
                var rebound = (EnhancedBrowser)provider.createHierarchyBrowser(m);
                try { assertEquals(Mode.ENHANCED,rebound.mode()); } finally { Disposer.dispose(rebound); }
                values.enabled = false;
                var fallback = (CallHierarchyBrowser)provider.createHierarchyBrowser(m);
                try { assertEquals(CallHierarchyBrowser.class,fallback.getClass()); } finally { Disposer.dispose(fallback); }
            } finally { Disposer.dispose(b); }
        } finally {
            values.enabled = true;
            values.mode = Mode.STANDARD;
            Disposer.dispose(a);
        }
    }
}
