package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.HierarchyBrowserBaseEx;
import com.intellij.ide.hierarchy.HierarchyNodeDescriptor;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.*;
import com.intellij.psi.search.scope.packageSet.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.*;
import static local.callhierarchy.Messages.text;

public class TreeTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }
    private PsiMethod source(String code) {
        myFixture.addFileToProject("Example.java",code);
        return myFixture.findClass("A").findMethodsByName("f",false)[0];
    }
    private CallerTree tree(PsiMethod m, String scope) { return new CallerTree(m,scope,Mode.ENHANCED,new Settings.Values().limits()); }
    private CallHierarchyNodeDescriptor child(CallerTree tree, Object parent, String name) {
        Object[] children = tree.getChildElements(parent);
        for (var item : children) if (item instanceof CallHierarchyNodeDescriptor d && name.equals(d.getEnclosingElement().getName())) return d;
        fail(name + " not found in " + Arrays.toString(children));
        return null;
    }
    public void testCyclesAndDiamondPaths() {
        var m = source("class A { void f(){ f(); a(); } void a(){ f(); } void b(){ f(); } void both(){ a(); b(); } }");
        var tree = tree(m,SCOPE_ALL);
        var root = tree.getRootElement();
        var a = child(tree,root,"a");
        var b = child(tree,root,"b");
        for (var cycle : List.of(child(tree,root,"f"),child(tree,a,"f"))) {
            assertTrue(tree.mark(cycle).cycle());
            assertEquals(0,tree.getChildElements(cycle).length);
        }
        var one = child(tree,a,"both");
        var two = child(tree,b,"both");
        assertNotSame(one,two);
        assertSame(a,one.getParentDescriptor());
        assertSame(b,two.getParentDescriptor());
    }
    public void testMixedEvidencePathAndNavigation() {
        var m = source("""
            interface I { void f(); }
            final class A implements I { public void f(){} }
            class B implements I { public void f(){} }
            class C { static void mix(I i, A a, B b) { a.f(); a.f(); i.f(); b.f(); }
            void up(){ mix(null,null,null); } }
            """);
        var tree = new CallerTree(m,SCOPE_ALL,Mode.FULL,new Settings.Values().limits());
        var mix = child(tree,tree.getRootElement(),"mix");
        var label = tree.mark(mix).label();
        assertTrue(label,label.contains(text("DIRECT")+" 2"));
        assertTrue(label,label.contains(text("POLYMORPHIC")+" 1"));
        assertTrue(label,label.contains(text("FAMILY")+" 1"));
        assertTrue(tree.mark(child(tree,mix,"up")).label().contains(text("path")));
        assertTrue(mix.canNavigateToSource());
        assertEquals("a.f",mix.getTargetElement().getText());
        mix.navigate(true);
        assertTrue(com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject())
                .isFileOpen(m.getContainingFile().getVirtualFile()));
    }
    public void testLimitsAndCancel() {
        var m = source("class A { void f(){} void x(){f();} void y(){f();} }");
        var t = new CallerTree(m,SCOPE_ALL,Mode.ENHANCED,new Settings.Limits(1,1,100,100,1));
        Object[] children = t.getChildElements(t.getRootElement());
        assertEquals(2,children.length);
        assertEquals(text("callers"),children[1].toString());
        assertEquals(text("depth"),t.getChildElements(children[0])[0].toString());
        var cancelled = tree(m,SCOPE_ALL);
        cancelled.cancel();
        try { cancelled.getChildElements(cancelled.getRootElement()); fail(); }
        catch (ProcessCanceledException expected) { assertNull(cancelled.getBaseDescriptor().getCachedChildren()); }
    }
    public void testNamedScope() throws Exception {
        var m = source("class A { void f(){} void x(){f();} }");
        myFixture.addFileToProject("External.java","class External { void out(A a){a.f();} }");
        var scopes = NamedScopeManager.getInstance(getProject());
        var before = scopes.getEditableScopes();
        try {
            scopes.addScope(new NamedScope("ExternalOnly",PackageSetFactory.getInstance().compile("file:External.java")));
            var t = tree(m,"ExternalOnly");
            assertEquals(1,t.getChildElements(t.getRootElement()).length);
            child(t,t.getRootElement(),"out");
        } finally { scopes.setScopes(before); }
    }

    public void testIndexWaitAndRetry() {
        var m = source("class A { void f(){} void x(){f();} }");
        var t = tree(m,SCOPE_ALL);
        com.intellij.testFramework.DumbModeTestUtils.runInDumbModeSynchronously(getProject(),()->{
            Object[] pending = t.getChildElements(t.getRootElement());
            assertEquals(1,pending.length);
            assertEquals(text("index"),pending[0].toString());
        });
        var fresh = tree(m,SCOPE_ALL);
        child(fresh,fresh.getRootElement(),"x");
    }

    public void testScopesAndEditRefresh() {
        var m = source("class A { void f(){} void x(){f();} } class B {void y(A a){a.f();} }");
        for (String scope : List.of(SCOPE_ALL,SCOPE_MODULE,SCOPE_CLASS,SCOPE_PROJECT,SCOPE_TEST)) {
            var t = tree(m,scope);
            int n = scope.equals(SCOPE_CLASS) ? 1 : scope.equals(SCOPE_TEST) ? 0 : 2;
            assertEquals(scope,n,t.getChildElements(t.getRootElement()).length);
        }
        var old = tree(m,SCOPE_ALL);
        var x = child(old,old.getRootElement(),"x");
        WriteCommandAction.runWriteCommandAction(getProject(),()->myFixture.findClass("B").delete());
        assertEquals(text("changed"),old.getChildElements(x)[0].toString());
        var t = tree(m,SCOPE_ALL);
        assertEquals(1,t.getChildElements(t.getRootElement()).length);
    }
}
