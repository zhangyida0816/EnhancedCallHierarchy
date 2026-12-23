package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.call.*;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.search.scope.packageSet.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static local.callhierarchy.Mode.*;
import static local.callhierarchy.engine.CallerSearch.Kind.*;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.SCOPE_ALL;

public class StabilityTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor(){return JAVA_8;}
    private void src(String s){myFixture.addFileToProject("Case.java",s);}
    private PsiMethod method(String name){return myFixture.findClass(name).findMethodsByName("f",false)[0];}
    private void log(String msg){System.out.println("CHECK "+getName()+" "+msg);}
    private Map<String,String> query(PsiMethod m, Mode mode){
        var r=new CallerSearch(m,GlobalSearchScope.allScope(getProject()),new Settings.Values().limits(),()->{}).search(mode);
        var map=new TreeMap<String,String>();
        for(var g:r.groups()){
            String name=g.caller().getName();
            map.put(name==null?"<anonymous>":name,g.sites().getFirst().kind().name()+"/"+g.sites().size());
        }
        if(getName().contains("MethodRef")) for(var group:r.groups())for(var site:group.sites()) {
            if(site.reference().getElement() instanceof PsiMethodReferenceExpression ref) {
                var q=ref.getQualifierExpression();
                log("source="+ref.getText()+" qualifier="+q+" type="+(q==null?"-":q.getType())+
                    " qualifierType="+ref.getQualifierType()+" functional="+ref.getFunctionalInterfaceType());
            }
        }
        log(mode+" "+map+" warnings="+r.warnings());
        assertTrue(r.warnings().isEmpty());
        return map;
    }
    private Map<String,String> both(String owner) {
        var m=method(owner);
        var r=query(m,ENHANCED);
        assertTrue(query(m,FULL).keySet().containsAll(r.keySet()));
        return r;
    }
    public void testAnonymousConstructor() {
        src("""
            class Item { Item(int x){} }
            class Use { Item normal(){return new Item(1);} Item anon(){return new Item(2){};} }
            """);
        var ctor=myFixture.findClass("Item").getConstructors()[0];
        com.intellij.psi.search.searches.MethodReferencesSearch.search(ctor,GlobalSearchScope.allScope(getProject()),true).forEach(r->{
            var e=r.getElement();
            log("ref="+e+" parent="+e.getParent()+" resolve="+r.resolve());
            return true;
        });
        var nativeTree=new CallerMethodsTreeStructure(getProject(),ctor,SCOPE_ALL);
        for(var child:nativeTree.getChildElements(nativeTree.getRootElement()))
            log("native="+((CallHierarchyNodeDescriptor)child).getEnclosingElement());
        var r=query(ctor,ENHANCED);
        query(ctor,FULL);
        assertEquals(Set.of("normal","anon"),r.keySet());
    }
    public void testPackagePrivate() {
        myFixture.addFileToProject("a/Base.java","package a; public class Base {void f(){} void base(){f();}}");
        myFixture.addFileToProject("b/Sub.java","package b; public class Sub extends a.Base {public void f(){} void sub(){f();}}");
        var m=method("a.Base");
        log("superCount="+method("b.Sub").findSuperMethods().length);
        assertEquals(Set.of("base"),query(m,ENHANCED).keySet());
        assertEquals(Set.of("base"),query(m,FULL).keySet());
    }
    public void testAbstractPackagePrivate() {
        myFixture.addFileToProject("a/Base.java","package a; public abstract class Base {abstract void f(); void base(){f();}}");
        myFixture.addFileToProject("b/Sub.java","package b; public abstract class Sub extends a.Base {public void f(){} void sub(){f();}}");
        log("superCount="+method("b.Sub").findSuperMethods().length);
        assertEquals(Set.of("base"),both("a.Base").keySet());
    }
    public void testBoundedImplementation() {
        src("""
            interface Api<T> {void f();}
            class Item {} final class Other {}
            final class Impl<K extends Item> implements Api<K> {public void f(){}}
            class Use {void good(Api<Item> a){a.f();} void bad(Api<Other> b){b.f();}}
            """);
        assertEquals(Set.of("good"),both("Impl").keySet());
    }
    public void testBoundedClient() {
        src("""
            interface Api<T> {void f();}
            class Item {} final class Other {}
            final class Impl implements Api<Item> {public void f(){}}
            class Use {void good(Api<Item> a){a.f();} <T extends Other> void bad(Api<T> b){b.f();}}
            """);
        assertEquals(Set.of("good"),both("Impl").keySet());
    }
    public void testInheritedInterfaceDefault() {
        src("""
            interface A {default void f(){}}
            interface B extends A {default void f(){}}
            final class Impl implements B {}
            class Use {void bad(){new Impl().f();} void good(A a){a.f();}}
            """);
        assertEquals(Set.of("good"),both("A").keySet());
    }
    public void testOverrideViaAdapter() {
        src("""
            interface Api {void f();}
            class Base {public void f(){}}
            class Middle extends Base implements Api {}
            class Next extends Middle {}
            final class Last extends Next {public void f(){}}
            class Use {void base(Base x){x.f();} void middle(Middle y){y.f();} void api(Api z){z.f();}}
            """);
        assertEquals(Set.of("base","middle","api"),both("Last").keySet());
    }
    public void testSelfCapture() {
        src("""
            interface Api {void f();}
            class Parent implements Api {public void f(){}}
            final class Child extends Parent {public void f(){} void self(){((Api)this).f();}}
            """);
        assertTrue(both("Parent").isEmpty());
        assertEquals("DIRECT/1",both("Child").get("self"));
    }
    public void testChainedGenericAdapter() {
        src("""
            interface Api<T>{void f(T t);}
            class Base<T> {public void f(T t){}}
            class Mid<T> extends Base<T> implements Api<T>{}
            final class Leaf extends Mid<String> {public void f(String s){}}
            class Use {void ok(Api<String> s){s.f("");} void bad(Api<Integer> i){i.f(1);}}
            """);
        assertEquals(Set.of("ok"),both("Leaf").keySet());
    }
    public void testReabstractedImplementation() {
        src("""
            class Base {public void f(){}}
            abstract class Mid extends Base {public abstract void f();}
            final class End extends Mid {public void f(){}}
            class Use {void bad(Mid x){((Base)x).f();} void open(Base b){b.f();}}
            """);
        assertEquals(Set.of("open"),both("Base").keySet());
    }
    public void testAbstractSiblingContracts() {
        src("""
            interface A {void f();}
            interface B {void f();}
            class Parent {public void f(){}}
            final class Joint extends Parent implements A,B {}
            final class BOnly implements B {public void f(){}}
            class Use {void a(A a){a.f();} void b(B b){b.f();} void c(Joint c){c.f();} void d(BOnly d){d.f();}}
            """);
        assertEquals(Set.of("a","b","c"),both("A").keySet());
    }
    public void testNonFinalSiblingUpcast() {
        src("""
            class Base {public void f(){}}
            class Right extends Base {}
            class Left extends Base {public void f(){}}
            class Use {void bad(Right r){((Base)r).f();} void open(Base b){b.f();}}
            """);
        assertEquals(Set.of("open"),both("Left").keySet());
    }
    public void testMethodReferenceType() {
        src("""
            interface Action<T> { void call(T t); }
            class Base { public void f(){} }
            class Left extends Base {public void f(){}}
            class Right extends Base {}
            class Use { Action<Right> bad(){return Right::f;} Action<Base> ok(){return Base::f;} }
            """);
        assertEquals(Set.of("ok"),both("Left").keySet());
    }
    public void testDirectMethodRefTypedByTarget() {
        src("""
            interface Action<T> { void call(T t); }
            class Base { public void f(){} }
            class Left extends Base {public void f(){}}
            final class Right extends Base {}
            class Use { Action<Right> bad(){return Base::f;} Action<Base> ok(){return Base::f;} }
            """);
        assertEquals(Set.of("ok"),both("Left").keySet());
    }
    public void testArrayGenericSlot() {
        src("""
            interface Api<T> {void f();}
            final class ArrayImpl<T> implements Api<T[]> {public void f(){}}
            class Use {void yes(Api<String[]> x){x.f();} void primitive(Api<int[]> y){y.f();} void scalar(Api<String> z){z.f();}}
            """);
        assertEquals(Set.of("yes"),both("ArrayImpl").keySet());
    }
    public void testAnonymousConstructorDelegation() {
        src("""
            class Item { Item(int x){} Item(){this(1);} }
            class Child extends Item {Child(){super(2);}}
            """);
        var ctor=myFixture.findClass("Item").getConstructors()[0];
        assertEquals(Set.of("Item","Child"),query(ctor,ENHANCED).keySet());
    }
    public void testSiblingSharedInterfaceUpcast() {
        src("""
            interface A { void f(); } interface B extends A {}
            final class Left implements A {public void f(){}}
            final class Right implements B {public void f(){}}
            class Use {void bad(B b){((A)b).f();} void ok(A a){a.f();}}
            """);
        assertEquals(Set.of("ok"),both("Left").keySet());
    }
    public void testDirectRefInterface() {
        src("""
            interface Api { void f(); }
            interface Run { void run(); }
            final class A implements Api {public void f(){}}
            final class B implements Api {public void f(){}}
            class Use { Run bad(){return ((Api)new B())::f;} Run yes(){return ((Api)new A())::f;} }
            """);
        assertEquals(Set.of("yes"),both("A").keySet());
    }
    public void testOccurrenceAnchor(){
        src("""
            class Item {Item(int x){}}
            class Use {static int f(){return 1;} void caller(){
                new Item(
                    f()
                ){};
            }}
            """);
        var method=method("Use");
        var browser=new EnhancedBrowser(method,ENHANCED);
        try {
            var t=(CallerTree)browser.createHierarchyTreeStructure(CallHierarchyBrowser.getCallerType(),method);
            var d=(CallHierarchyNodeDescriptor)t.getChildElements(t.getRootElement())[0];
            // The final native descriptor supplies the enclosing member. The
            // occurrence navigator asks its owning browser for the editor target.
            assertEquals("caller", d.getEnclosingElement().getName());
            var anchor=browser.getOpenFileElementFromDescriptor(d);
            assertNotNull(anchor);
            var file=anchor.getContainingFile();
            var doc=PsiDocumentManager.getInstance(getProject()).getDocument(file);
            int actual=doc.getLineNumber(anchor.getTextOffset()),expected=doc.getLineNumber(file.getText().lastIndexOf("f()"));
            log("occurrence line="+(actual+1)+" real call line="+(expected+1)+" caller="+d.getEnclosingElement());
            assertEquals(expected,actual);
            assertEquals(file.getText().lastIndexOf("f()"),anchor.getTextOffset());
        } finally {com.intellij.openapi.util.Disposer.dispose(browser);}
    }
    public void testScopeBeforeFirstQuery() throws Exception {
        src("class Main { void f(){} void caller(){f();} }");
        var scopes=NamedScopeManager.getInstance(getProject());
        var previous=scopes.getEditableScopes();
        try{
            scopes.addScope(new NamedScope("ProbeOnly",PackageSetFactory.getInstance().compile("file:Case.java")));
            var t=new CallerTree(method("Main"),"ProbeOnly",FULL,new Settings.Values().limits());
            scopes.setScopes(previous);
            Object[] rows=t.getChildElements(t.getRootElement());
            log("stale="+t.stale()+" rows="+Arrays.toString(rows));
            assertTrue(t.stale());
            assertFalse(rows[0] instanceof CallHierarchyNodeDescriptor);
        } finally {scopes.setScopes(previous);}
    }
    public void testBudgetInterleave() throws Exception {
        src("""
            interface Api {void run();}
            final class Main implements Api {static void f(){} public void run(){f();} void other(){f();}}
            final class Other implements Api {public void run(){}}
            class Use {void mix(Main m, Other b){m.run();b.run();} void single(Main m){m.other();}}
            """);
        var limits=new Settings.Values().limits();
        var retained=CallerTree.class.getDeclaredField("retainedSites");retained.setAccessible(true);
        var meta=CallerTree.class.getDeclaredField("metadata");meta.setAccessible(true);
        for(Mode mode:List.of(ENHANCED,FULL)){
            var t=new CallerTree(method("Main"),SCOPE_ALL,mode,limits);
            var roots=new HashMap<String,CallHierarchyNodeDescriptor>();
            for(var x:t.getChildElements(t.getRootElement())) {
                var d=(CallHierarchyNodeDescriptor)x;
                roots.put(d.getEnclosingElement().getName(),d);
            }
            assertEquals(Set.of("run","other"),roots.keySet());
            int limit=Math.max(50000,3*limits.references());
            retained.setInt(t,limit-2);
            class Interleave extends java.util.concurrent.ConcurrentHashMap<Object,Object> {
                boolean fired;
                @Override public Object put(Object k,Object v) {
                    if(!fired) {
                        fired=true;
                        var rival=t.getChildElements(roots.get("other"));
                        assertEquals(1,rival.length);
                    }
                    return super.put(k,v);
                }
            }
            var map=new Interleave();map.putAll((Map<?,?>)meta.get(t));meta.set(t,map);
            var children=t.getChildElements(roots.get("run"));
            var names=new ArrayList<String>();
            for(var x:children) names.add(x instanceof CallHierarchyNodeDescriptor d?d.getEnclosingElement().getName():x.toString());
            log(mode+" remaining="+(limit-retained.getInt(t))+" rows="+names);
            assertTrue(map.fired);
            assertTrue(names.contains("mix"));
        }
    }
    public void testUnrelatedPackagesOverloadChain(){
        myFixture.addFileToProject("a/Base.java","package a; public class Base {void f(){} void base(){f();}}");
        myFixture.addFileToProject("b/Sub.java","package b; public class Sub extends a.Base implements I {public void f(){} void sub(){f();}}");
        myFixture.addFileToProject("b/I.java","package b; public interface I { void f(); }");
        myFixture.addFileToProject("b/Other.java","package b; class Other implements I {public void f(){} void extra(){f();} void via(I x){x.f();}}");
        assertEquals(Set.of("base"),query(method("a.Base"),FULL).keySet());
    }
    public void testTransparentCase() {
        src("""
            class Parent { void f(){} }
            class Child extends Parent {void f(){} void outer(){super.f();} void inner(){this.f();}}
            class Leaf extends Child {void inherited(){this.f();}}
            """);
        assertEquals(Map.of("outer","DIRECT/1"),both("Parent"));
        assertEquals(Set.of("inner","inherited"),both("Child").keySet());
    }
    public void testUnrelatedStaticAndConstructors() {
        src("""
            class Parent {static void f(){} void x(){f();}}
            class Child extends Parent {static void f(){} void y(){f();}}
            """);
        assertEquals(Set.of("x"),query(method("Parent"),FULL).keySet());
        assertEquals(Set.of("y"),query(method("Child"),FULL).keySet());
    }
    public void testNoPartialCacheWhenCancelled() throws Exception {
        src("class Main {void f(){} void p(){f();} void q(){f();}}");
        var t=new CallerTree(method("Main"),SCOPE_ALL,FULL,new Settings.Values().limits());
        var meta=CallerTree.class.getDeclaredField("metadata");meta.setAccessible(true);
        var counter=CallerTree.class.getDeclaredField("retainedSites");counter.setAccessible(true);
        var cache=CallerTree.class.getDeclaredField("cache");cache.setAccessible(true);
        class Close extends java.util.concurrent.ConcurrentHashMap<Object,Object> {
            @Override public Object put(Object k,Object v){Object previous=super.put(k,v);t.cancel();return previous;}
        }
        var map=new Close();map.putAll((Map<?,?>)meta.get(t));meta.set(t,map);
        try{ t.getChildElements(t.getRootElement());fail("cancellation ignored"); }
        catch(com.intellij.openapi.progress.ProcessCanceledException expected){
            log("after cancel retained="+counter.getInt(t)+" marks="+((Map<?,?>)meta.get(t)).size());
            assertEquals(0,counter.getInt(t));
            assertTrue(((Map<?,?>)cache.get(t)).isEmpty());
            assertTrue(((Map<?,?>)meta.get(t)).isEmpty());
            assertNull(t.getBaseDescriptor().getCachedChildren());
        }
    }
}
