package local.callhierarchy.integration;
import com.intellij.ide.hierarchy.HierarchyNodeDescriptor;
import com.intellij.ide.hierarchy.call.CallHierarchyBrowser;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.*;
import com.intellij.testFramework.*;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;

public class BrowserTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor(){return JAVA_8;}

    /** Use the platform's async model and navigator, including the selected tree path. */
    public void testNativeOccurrenceRoundTrip() throws Exception {
        var file = myFixture.addFileToProject("Occurrence.java", """
                class Holder { Holder(int x){} }
                class Occurrence {
                    static int target(){ return 1; }
                    void caller(){ new Holder(
                        target()
                    ){}; }
                    void entry(){ caller(); }
                }
                """);
        myFixture.openFileInEditor(file.getVirtualFile());
        var method = myFixture.findClass("Occurrence").findMethodsByName("target", false)[0];
        var browser = new EnhancedBrowser(method, Mode.ENHANCED);
        try {
            browser.changeView(CallHierarchyBrowser.getCallerType(), false);
            var getter = com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.class.getDeclaredMethod("getCurrentTree");
            getter.setAccessible(true);
            var tree = (javax.swing.JTree)getter.invoke(browser);
            assertNotNull(tree);
            for (int n = 0; n < 200 && tree.getRowCount() < 3; n++) {
                for (int row = 0; row < Math.min(tree.getRowCount(), 2); row++) tree.expandRow(row);
                PlatformTestUtil.waitForAlarm(25);
                PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            }
            assertEquals("target -> caller -> entry", 3, tree.getRowCount());
            tree.setSelectionRow(0);
            int expected = file.getText().lastIndexOf("target()");
            assertTrue(browser.hasNextOccurence());
            navigateTo(browser.goNextOccurence(), expected);
            assertEquals(1, tree.getLeadSelectionRow());
            navigateTo(browser.goNextOccurence(), file.getText().lastIndexOf("caller()"));
            assertEquals(2, tree.getLeadSelectionRow());
            assertTrue(browser.hasPreviousOccurence());
            navigateTo(browser.goPreviousOccurence(), expected);
            assertEquals(1, tree.getLeadSelectionRow());
            System.out.println("IDE navigator caller -> entry -> caller, offset " + expected);
        } finally {
            Disposer.dispose(browser);
        }
    }

    private void navigateTo(com.intellij.ide.OccurenceNavigator.OccurenceInfo info, int offset) {
        assertNotNull(info);
        assertNotNull(info.getNavigateable());
        assertTrue(info.getNavigateable().canNavigate());
        info.getNavigateable().navigate(true);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(offset, myFixture.getEditor().getCaretModel().getOffset());
    }

    public void testEditorOffsets() throws Exception {
        var file=myFixture.addFileToProject("Worker.java","""
            class Item {Item(int n){}}
            class Worker {static int f(){return 1;}
                void call(){new Item(
                    f()
                ){};}
            }
            """);
        myFixture.openFileInEditor(file.getVirtualFile());
        var editor=myFixture.getEditor();
        var m=myFixture.findClass("Worker").findMethodsByName("f",false)[0];
        var browser=new EnhancedBrowser(m,Mode.ENHANCED);
        try {
            var t=(CallerTree)browser.createHierarchyTreeStructure(CallHierarchyBrowser.getCallerType(),m);
            var node=(CallHierarchyNodeDescriptor)t.getChildElements(t.getRootElement())[0];
            assertEquals("call",node.getEnclosingElement().getName());
            int expected=editor.getDocument().getLineNumber(file.getText().lastIndexOf("f()"))+1;
            node.navigate(true);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            int direct=editor.getCaretModel().getLogicalPosition().line+1;
            editor.getCaretModel().moveToOffset(0);
            var api=CallHierarchyBrowser.class.getDeclaredMethod("getOpenFileElementFromDescriptor",HierarchyNodeDescriptor.class);
            api.setAccessible(true);
            var target=(PsiElement)api.invoke(browser,node);
            new PsiElementNavigatable(target).navigate(true);
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            int occurrence=editor.getCaretModel().getLogicalPosition().line+1;
            System.out.println("CHECK editor expected="+expected+" direct="+direct+" occurrence="+occurrence);
            assertEquals(expected,direct);
            assertEquals(expected,occurrence);
        } finally { Disposer.dispose(browser); }
    }
    public void testSwitchBurst() {
        var m=myFixture.addClass("class Tab { void f(){} void invoke(){f();} }").getMethods()[0];
        var state=Settings.get(getProject());
        Mode old=state.mode;
        var a=new EnhancedBrowser(m,Mode.STANDARD);
        var b=new EnhancedBrowser(m,Mode.ENHANCED);
        try {
            var provider=new EnhancedProvider();
            provider.browserActivated(a);
            provider.browserActivated(b);
            for(int i=0;i<100;i++){
                a.select(Mode.ENHANCED);a.select(Mode.FULL);a.select(Mode.STANDARD);
            }
            a.select(Mode.FULL);
            for(int n=0;n<120 && (a.active()==null||b.active()==null);n++){
                PlatformTestUtil.waitForAlarm(50);
                PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            }
            assertNotNull(a.active());
            assertNotNull(b.active());
            System.out.println("CHECK switch end="+a.active().mode+" other="+b.active().mode+" preference="+state.mode);
            assertEquals(Mode.FULL,a.active().mode);
            assertEquals(Mode.ENHANCED,b.active().mode);
            assertEquals(Mode.FULL,state.mode);
        } finally {Disposer.dispose(a); Disposer.dispose(b); state.mode=old;}
    }
}
