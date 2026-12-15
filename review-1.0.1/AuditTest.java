package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.scope.packageSet.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.SCOPE_ALL;
import static local.callhierarchy.Mode.*;
import static local.callhierarchy.engine.CallerSearch.Kind.*;

/** Isolated 1.0.1 audit probes. All source snippets use Java 8 syntax. */
public class AuditTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() {return JAVA_8;}
    private void src(String code){myFixture.addFileToProject("Probe.java",code);}
    private PsiMethod method(String owner){return myFixture.findClass(owner).findMethodsByName("f",false)[0];}
    private Map<String,CallerSearch.Kind> query(String owner, Mode mode){
        var r=new CallerSearch(method(owner),GlobalSearchScope.allScope(getProject()),
            new Settings.Values().limits(),()->{}).search(mode);
        var out=new TreeMap<String,CallerSearch.Kind>();
        for(var group:r.groups()) {
            var site=group.sites().getFirst();
            String key=group.caller().getName();
            if(key==null) key="<anonymous@"+site.reference().getElement().getTextOffset()+">";
            out.put(key,site.kind());
        }
        log(owner+" "+mode+" "+out+" warnings="+r.warnings());
        assertTrue(r.warnings().isEmpty());
        return out;
    }
    private void log(String s){System.out.println("AUDIT "+getName()+" "+s);}
    private List<String> callers(CallerTree t,Object parent){
        var rows=new ArrayList<String>();
        for(var x:t.getChildElements(parent))rows.add(x instanceof CallHierarchyNodeDescriptor d ?
                d.getEnclosingElement().getName():x.toString());
        return rows;
    }
    public void testDefaultBody(){
        src("""
            interface Api { default void f(){} }
            final class Actual implements Api { public void f(){} void own(){this.f();} void viaSuper(){Api.super.f();} }
            class Use { void exact(){new Actual().f();} void open(Api a){a.f();} }
            """);
        var r=query("Api",ENHANCED);
        query("Api",FULL);
        assertEquals(DIRECT,r.get("viaSuper"));
        assertTrue(r.containsKey("open"));
        assertFalse(r.containsKey("exact") || r.containsKey("own"));
    }
    public void testInheritedThenOverridden(){
        src("""
            interface Api { void f(); }
            class Base { public void f(){} }
            class Adapter extends Base implements Api {}
            class Leaf extends Adapter { public void f(){} }
            class Use { void viaApi(Api a){a.f();} void inherited(Adapter a){a.f();} void concrete(Leaf l){l.f();} }
            """);
        var r=query("Leaf",ENHANCED);
        query("Leaf",FULL);
        assertEquals(Set.of("viaApi","inherited","concrete"),r.keySet());
    }
    public void testFixedGenericSlot(){
        src("""
            class One{} class Other{}
            interface Api<K,V> { void f(V v); }
            final class Impl<K> implements Api<K,One> { public void f(One value){} }
            class Use { void bad(Api<One,Other> a){a.f(new Other());} void ok(Api<Other,One> b){b.f(new One());} }
            """);
        var r=query("Impl",ENHANCED);
        query("Impl",FULL);
        assertEquals(Set.of("ok"),r.keySet());
    }
    public void testChainedUpperBound(){
        src("""
            class Base { public void f(){} }
            class Left extends Base { public void f(){} }
            class Right extends Base {}
            class Use { <S extends Right,T extends S> void bad(T t){t.f();}
                <T extends Right> void alsoBad(T t){t.f();} void ok(Base b){b.f();} }
            """);
        var r=query("Left",ENHANCED);
        query("Left",FULL);
        assertEquals(Set.of("ok"),r.keySet());
    }
    public void testIntersection(){
        src("""
            interface Flag {}
            class Base { public void f(){} }
            class Left extends Base { public void f(){} }
            class Right extends Base implements Flag {}
            class Use { void bad(Base b){((Right & Flag)b).f();} void ok(Base b){b.f();} }
            """);
        var r=query("Left",ENHANCED);
        query("Left",FULL);
        assertEquals(Set.of("ok"),r.keySet());
    }
    public void testAnonymousArgument(){
        src("""
            class Base { public int f(){return 0;} }
            class Left extends Base { public int f(){return 1;} Left(int x){} }
            class Right extends Base { void call(){new Left(f()){};} void control(){new Left(this.f()){};} }
            """);
        var r=query("Left",ENHANCED);
        query("Left",FULL);
        assertTrue(r.isEmpty());
    }
    public void testLostScope() throws Exception {
        src("class Root { void f(){} void inside(){f();} }");
        myFixture.addFileToProject("Elsewhere.java","class Outside { void outside(Root a){a.inside();} }");
        var scopes=NamedScopeManager.getInstance(getProject());
        var before=scopes.getEditableScopes();
        try{
            scopes.addScope(new NamedScope("OnlyProbe",PackageSetFactory.getInstance().compile("file:Probe.java")));
            var t=new CallerTree(method("Root"),"OnlyProbe",ENHANCED,new Settings.Values().limits());
            var next=t.getChildElements(t.getRootElement())[0];
            assertTrue(next instanceof CallHierarchyNodeDescriptor);
            scopes.setScopes(before);
            var rows=callers(t,next);
            log("after deleting named scope children="+rows+" stale="+t.stale());
            assertFalse(rows.contains("outside"));
        } finally {scopes.setScopes(before);}
    }
    public void testFullLastSlot() throws Exception {
        src("""
            interface Api {void f();}
            final class Main implements Api { public void f(){} }
            final class Other implements Api { public void f(){} }
            class Use { void mix(Main m, Other o){m.f();o.f();} }
            """);
        var f=CallerTree.class.getDeclaredField("retainedSites");
        f.setAccessible(true);
        var limits=new Settings.Values().limits();
        for (var mode:List.of(ENHANCED,FULL)){
            var t=new CallerTree(method("Main"),SCOPE_ALL,mode,limits);
            f.setInt(t,Math.max(50000,limits.references()*3)-1);
            var rows=callers(t,t.getRootElement());
            log(mode+" budget remaining=1 rows="+rows);
            assertTrue(rows.contains("mix"));
        }
    }
    public void testMethodRef(){
        src("""
            interface Action { void go(); }
            class Base {public void f(){}}
            class Left extends Base {public void f(){} Action bound(){return super::f;} }
            class Right extends Base {Action sibling(){return this::f;}}
            """);
        var base=query("Base",ENHANCED);
        var left=query("Left",ENHANCED);
        assertEquals(DIRECT,base.get("bound"));
        assertTrue(left.isEmpty());
    }
    public void testStaticImport(){
        myFixture.addFileToProject("p/Util.java","package p; public class Util {public static void f(){}}");
        src("import static p.Util.f; class Use {void use(){f();}}");
        assertEquals(Map.of("use",DIRECT),query("p.Util",ENHANCED));
    }
    public void testArgumentBoundary(){
        src("""
            class Item { Item(int n){} }
            class Worker { static int f(){return 1;} void call(){new Item(f()){};} void up(){call();} }
            """);
        var tree=new CallerTree(method("Worker"),SCOPE_ALL,ENHANCED,new Settings.Values().limits());
        var child=(CallHierarchyNodeDescriptor)tree.getChildElements(tree.getRootElement())[0];
        var upper=callers(tree,child);
        log("caller="+child.getEnclosingElement()+" next="+upper);
        assertEquals(List.of("up"),upper);
    }
    public void testChangedScopeSameName() throws Exception {
        src("class Root { void f(){} void inside(){f();} }");
        myFixture.addFileToProject("Elsewhere.java","class Outside { void outside(Root a){a.inside();} }");
        var scopes=NamedScopeManager.getInstance(getProject());
        var before=scopes.getEditableScopes();
        try {
            scopes.addScope(new NamedScope("OnlyProbe",PackageSetFactory.getInstance().compile("file:Probe.java")));
            var tree=new CallerTree(method("Root"),"OnlyProbe",ENHANCED,new Settings.Values().limits());
            var child=tree.getChildElements(tree.getRootElement())[0];
            scopes.setScopes(before);
            scopes.addScope(new NamedScope("OnlyProbe",PackageSetFactory.getInstance().compile("file:Elsewhere.java")));
            var upper=callers(tree,child);
            log("changed scope children="+upper+" stale="+tree.stale());
            assertTrue(tree.stale() || !upper.contains("outside"));
        } finally {scopes.setScopes(before);}
    }
    public void testDefaultFallback(){
        src("""
            interface Api { default void f(){} }
            class Inherits implements Api {}
            class Use {void ok(){new Inherits().f();}}
            """);
        assertEquals(Map.of("ok",DIRECT),query("Api",ENHANCED));
    }
    public void testScopeAndRecursiveCycle(){
        src("class X {void f(){g();} void g(){f();}}");
        myFixture.addFileToProject("Elsewhere.java","class Use { void ext(X x){x.g();} }");
        for(var mode:List.of(ENHANCED,FULL)){
            var tree=new CallerTree(method("X"),com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.SCOPE_CLASS,mode,new Settings.Values().limits());
            var g=tree.getChildElements(tree.getRootElement())[0];
            var back=tree.getChildElements(g);
            log(mode+" cycle children="+back.length+" closed="+tree.mark(back[0]).cycle());
            assertEquals(1,back.length);
            assertTrue(tree.mark(back[0]).cycle());
            assertEquals(0,tree.getChildElements(back[0]).length);
        }
    }
    public void testConstructorReference(){
        src("""
            interface Maker { Thing make(); }
            class Thing { Thing(){} }
            class Use { Maker make(){return Thing::new;} void regular(){new Thing();} }
            """);
        var r=new CallerSearch(myFixture.findClass("Thing").getConstructors()[0],GlobalSearchScope.allScope(getProject()),
                new Settings.Values().limits(),()->{}).search(ENHANCED);
        var actual=new TreeMap<String,Boolean>();
        for(var g:r.groups()) actual.put(g.caller().getName(),g.sites().getFirst().deferred());
        log("callers="+actual+" warnings="+r.warnings());
        assertEquals(Map.of("make",true,"regular",false),actual);
    }
    public void testInvalidatedRoot(){
        src("class Root { void f(){} void caller(){f();} }");
        var m=method("Root");
        var b=new EnhancedBrowser(m,ENHANCED);
        try{
            b.changeView(com.intellij.ide.hierarchy.CallHierarchyBrowserBase.getCallerType(),false);
            var combo=b.new ModeAction();
            var e=com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(combo,null,
                    "audit",com.intellij.openapi.actionSystem.DataContext.EMPTY_CONTEXT);
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(),m::delete);
            combo.update(e);
            log("enabled="+e.getPresentation().isEnabled()+" title="+e.getPresentation().getText());
            assertFalse(e.getPresentation().isEnabled());
            assertEquals(Messages.text("missing"),e.getPresentation().getText());
        }finally{com.intellij.openapi.util.Disposer.dispose(b);}
    }
    public void testUpcastDoesNotInvokeSuper(){
        src("""
            class Base {public void f(){}}
            final class Child extends Base {
                public void f(){}
                void self(){((Base)this).f();}
                void direct(){super.f();}
            }
            class Use {void created(){((Base)new Child()).f();} void open(Base b){b.f();}}
            """);
        var r=query("Base",ENHANCED);
        query("Base",FULL);
        assertEquals(Map.of("direct",DIRECT,"open",POLYMORPHIC),r);
    }
    public void testEnumConstant(){
        src("enum E { A(1), B(2); E(int i){} }");
        var ctor=myFixture.findClass("E").getConstructors()[0];
        var result=new CallerSearch(ctor,GlobalSearchScope.allScope(getProject()),
                new Settings.Values().limits(),()->{}).search(ENHANCED);
        var actual=new TreeSet<String>();
        for(var group:result.groups())actual.add(group.caller().getName());
        log("callers="+actual+" warnings="+result.warnings());
        assertEquals(Set.of("A","B"),actual);
    }
    public void testReferenceBudget(){
        src("""
            interface I { void f(); } final class A implements I {public void f(){}}
            final class B implements I {public void f(){}}
            class Use {void first(A a){a.f();} void second(B b){b.f();}}
            """);
        var r=new CallerSearch(method("A"),GlobalSearchScope.allScope(getProject()),
                new Settings.Limits(20,100,1,100,20),()->{}).search(FULL);
        var actual=new TreeSet<String>();
        for(var group:r.groups())actual.add(group.caller().getName());
        log("callers="+actual+" warnings="+r.warnings());
        assertEquals(Set.of("first"),actual);
        assertFalse(r.warnings().isEmpty());
    }
}
