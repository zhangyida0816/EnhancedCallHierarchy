package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.HierarchyBrowserBaseEx;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.progress.util.ProgressIndicatorBase;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;

public class ReviewRegressionTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }
    private PsiMethod method(String owner) {
        return myFixture.findClass(owner).findMethodsByName("run",false)[0];
    }
    private Map<String,String> query(String owner, Mode mode) {
        var result = new CallerSearch(method(owner),GlobalSearchScope.allScope(getProject()),
                new Settings.Values().limits(),()->{}).search(mode);
        var rows = new TreeMap<String,String>();
        for (var group : result.groups()) {
            var site = group.sites().getFirst();
            rows.put(group.caller().getName(),site.kind()+"("+site.resolved().getContainingClass().getName()+")");
        }
        System.out.println(owner+"."+mode+" "+rows+" warnings="+result.warnings());
        assertTrue(result.warnings().isEmpty());
        return rows;
    }
    public void testSelf() {
        myFixture.addFileToProject("Example.java","""
          interface Api { void run(); }
          class Base implements Api { public void run(){} void self(){this.run();} }
          class Child extends Base { void inherited(){this.run();} }
          class OverrideChild extends Base { public void run(){} void replaced(){this.run();} void parent(){super.run();} }
          """);
        var r = query("Base",Mode.ENHANCED);
        var full = query("Base",Mode.FULL);
        assertEquals(Set.of("self","inherited","parent"),r.keySet());
        assertEquals("POLYMORPHIC(Base)",r.get("inherited"));
        assertEquals("DIRECT(Base)",r.get("parent"));
        assertEquals("FAMILY(OverrideChild)",full.get("replaced"));
    }
    public void testSibling() {
        myFixture.addFileToProject("Example.java","""
          class Parent { public void run(){} void general(){run();} }
          class Left extends Parent { public void run(){} }
          class Right extends Parent { void implicit(){run();} void explicit(){this.run();} }
          """);
        var r = query("Left",Mode.ENHANCED);
        var full = query("Left",Mode.FULL);
        assertEquals("FAMILY(Parent)",full.get("implicit"));
        assertEquals(full.get("implicit"),full.get("explicit"));
        assertEquals(Set.of("general"),r.keySet());
    }
    public void testGenerics() {
        myFixture.addFileToProject("Example.java","""
          interface Box<T> { void run(T item); }
          final class Strings implements Box<String> { public void run(String item){} }
          class Use { void ok(Box<String> b){b.run("ok");} void wrong(Box<Integer> b){b.run(1);} }
          """);
        var r = query("Strings",Mode.ENHANCED);
        assertEquals("FAMILY(Box)",query("Strings",Mode.FULL).get("wrong"));
        assertEquals(Set.of("ok"),r.keySet());
    }
    public void testClassAndInterface() {
        myFixture.addFileToProject("Example.java","""
          interface Contract { void run(); }
          class Base { public void run(){} }
          class Member extends Base implements Contract {}
          class Outside extends Base {}
          class Use { void base(Base b){b.run();} void possible(Member m){m.run();} void wrong(Outside x){x.run();} }
          """);
        var r=query("Contract",Mode.ENHANCED);
        var full=query("Contract",Mode.FULL);
        assertEquals(Set.of("base","possible"),r.keySet());
        assertEquals("POLYMORPHIC(Base)",full.get("possible"));
        assertEquals("FAMILY(Base)",full.get("wrong"));
    }

    public void testInheritedGenericAndWildcardDispatch() {
        myFixture.addFileToProject("Example.java","""
          class Item {} class Sub extends Item {} class Other {}
          interface Box<T> { void run(T item); }
          class Generic<T> { public void run(T item){} }
          class Mid extends Generic<Sub> {}
          class Member extends Mid implements Box<Sub> {}
          class Use {
              void viaMember(Member m){m.run(new Sub());}
              void bad(Box<Other> b){b.run(new Other());}
              void correct(Box<Sub> b){b.run(new Sub());}
              void wildcard(Box<? extends Item> b){b.run(null);}
              void incompatible(Box<? extends Other> b){b.run(null);}
              void raw(Box b){b.run(null);}
              <T extends Box<Other>> void bounded(T b){b.run(null);}
          }
          """);
        assertTrue(query("Box",Mode.ENHANCED).containsKey("viaMember"));
        var rows = query("Generic",Mode.ENHANCED);
        assertEquals(Set.of("viaMember","correct","wildcard","raw"),rows.keySet());
    }

    public void testImplicitOuterAndLambda() {
        myFixture.addFileToProject("Example.java","""
          interface Work {void doIt();}
          class Parent {public void run() {} }
          class Left extends Parent {public void run(){} }
          class Right extends Parent {
              void lambda(){Work w=()->run();}
              class Inner {void outer(){run();} }
          }
          """);
        assertTrue(query("Left",Mode.ENHANCED).isEmpty());
        assertEquals(Set.of("outer","lambda"),query("Parent",Mode.ENHANCED).keySet());
    }
    public void testCancelDuringBuild() throws Exception {
        myFixture.addFileToProject("Example.java","class Node { void run(){} void a(){run();} void b(){run();} }");
        var tree = new CallerTree(method("Node"),HierarchyBrowserBaseEx.SCOPE_ALL,Mode.ENHANCED,new Settings.Values().limits());
        var field = CallerTree.class.getDeclaredField("metadata");
        field.setAccessible(true);
        var cacheField = CallerTree.class.getDeclaredField("cache");
        cacheField.setAccessible(true);
        var cache = cacheField.get(tree);
        class Trap extends java.util.concurrent.ConcurrentHashMap<Object,Object> {
            ProgressIndicatorBase indicator;
            @Override public Object put(Object k,Object v) {
                assertFalse("Publishing nodes under the UI cache lock", Thread.holdsLock(cache));
                Object old = super.put(k,v);
                if(indicator!=null) indicator.cancel();
                return old;
            }
        }
        var map = new Trap();
        map.putAll((Map<?,?>)field.get(tree));
        field.set(tree,map);
        for(int round=0; round<3; round++){
            var indicator = new ProgressIndicatorBase();
            map.indicator = indicator;
            try {
                ProgressManager.getInstance().runProcess((Runnable)()->tree.getChildElements(tree.getRootElement()),indicator);
                fail("test setup: cancellation missed "+Arrays.toString(tree.getBaseDescriptor().getCachedChildren()));
            } catch(ProcessCanceledException e) {
                assertEquals(1,map.size());
                assertNull(tree.getBaseDescriptor().getCachedChildren());
            }
        }
        map.indicator=null;
        int rows = tree.getChildElements(tree.getRootElement()).length;
        assertEquals(2,rows);
        System.out.println("retry: visible children="+rows+" metadata="+map.size());
        assertEquals(rows+1,map.size());
    }
    public void testEditCachedRoot() {
        myFixture.addFileToProject("Example.java","class Root { void run(){} } class Use { void a(Root root){root.run();} }");
        var tree = new CallerTree(method("Root"),HierarchyBrowserBaseEx.SCOPE_ALL,Mode.ENHANCED,new Settings.Values().limits());
        var root=tree.getRootElement();
        assertEquals(1,tree.getChildElements(root).length);
        WriteCommandAction.runWriteCommandAction(getProject(),()->myFixture.findClass("Use").delete());
        tree.getChildElements(root);
        assertTrue(tree.stale());
        var fresh = new CallerTree(method("Root"),HierarchyBrowserBaseEx.SCOPE_ALL,Mode.ENHANCED,new Settings.Values().limits());
        assertEquals(0,fresh.getChildElements(fresh.getRootElement()).length);
        assertFalse(fresh.stale());
    }
    public void testReenableExistingTab() {
        myFixture.addFileToProject("Example.java","class Root { void run(){} }");
        var m=method("Root");
        var browser=new EnhancedBrowser(m,Mode.FULL);
        var state=Settings.get(getProject());
        boolean original=state.enabled;
        Mode previous=state.mode;
        try {
            state.enabled=true;
            state.mode=Mode.FULL;
            String up=com.intellij.ide.hierarchy.CallHierarchyBrowserBase.getCallerType();
            browser.changeView(up,false);
            state.enabled=false;
            var actual=browser.createHierarchyTreeStructure(up,m);
            state.enabled=true;
            var combo=browser.new ModeAction();
            var event=com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(combo,null,
                    "review",com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT);
            combo.update(event);
            System.out.println("re-enable: actual="+actual.getClass().getSimpleName()+" shown="+event.getPresentation().getText()+" enabled="+event.getPresentation().isEnabled());
            assertTrue(actual instanceof com.intellij.ide.hierarchy.call.CallerMethodsTreeStructure);
            assertEquals(Mode.STANDARD.title(),event.getPresentation().getText());
            assertTrue(event.getPresentation().isEnabled());
            assertEquals(Mode.FULL,state.mode);
            browser.select(Mode.FULL);
            for (int n=0; n<100 && browser.active()==null; n++) {
                com.intellij.testFramework.PlatformTestUtil.waitForAlarm(50);
                com.intellij.testFramework.PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
            }
            assertNotNull(browser.active());
            assertEquals(Mode.FULL,browser.active().mode);
            combo.update(event);
            assertEquals(Mode.FULL.title(),event.getPresentation().getText());
        } finally {
            state.enabled=original;
            state.mode=previous;
            com.intellij.openapi.util.Disposer.dispose(browser);
        }
    }
}
