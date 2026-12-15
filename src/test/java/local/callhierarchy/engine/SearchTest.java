package local.callhierarchy.engine;

import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;
import java.nio.file.*;
import java.util.*;
import static local.callhierarchy.engine.CallerSearch.*;

public class SearchTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }
    private void source(String text) { myFixture.addFileToProject("Demo.java",text); }
    private PsiMethod method(String owner, String name) {
        return myFixture.findClass(owner).findMethodsByName(name,false)[0];
    }
    private Map<String,List<Site>> query(PsiMethod m, Mode mode) {
        Result r = new CallerSearch(m, GlobalSearchScope.allScope(getProject()),new Settings.Values().limits(),()->{}).search(mode);
        assertTrue(r.warnings().toString(),r.warnings().isEmpty());
        Map<String,List<Site>> result = new TreeMap<>();
        for (Group g : r.groups()) {
            PsiClass c = g.caller().getContainingClass();
            String key = (c == null ? "" : c.getName()+".")+g.caller().getName();
            assertNull(result.put(key,g.sites()));
        }
        return result;
    }
    private Map<String,List<Site>> enhanced(String owner, String method) {
        return query(method(owner,method),Mode.ENHANCED);
    }
    public void testRecursiveContractsAndFull() throws Exception {
        source(Files.readString(Path.of("src/test/testData/java8/src/demo/Scenario.java")));
        var a = enhanced("demo.ServiceA","work");
        assertEquals(Set.of("LoginAction.execute","DirectCaller.direct"),a.keySet());
        assertEquals(2,a.get("DirectCaller.direct").size());
        assertEquals(Kind.POLYMORPHIC,a.get("LoginAction.execute").getFirst().kind());
        assertEquals(Set.of("Dispatcher.dispatch"),enhanced("demo.LoginAction","execute").keySet());
        assertEquals(Set.of("Entry.login","Entry.other"),enhanced("demo.Dispatcher","dispatch").keySet());
        var full = query(method("demo.ServiceA","work"),Mode.FULL);
        assertEquals(4,full.size());
        for (String key : List.of("DirectCaller.sibling","OtherAction.execute")) assertEquals(Kind.FAMILY,full.get(key).getFirst().kind());
        assertEquals(full.keySet(), enhanced("demo.MidService","work").keySet());
        assertEquals(full.keySet(), enhanced("demo.RootService","work").keySet());
    }
    public void testInheritedAndReplacedImplementation() {
        source("""
            interface Contract { void run(); }
            class Base { public void run(){} }
            class Child extends Base implements Contract {}
            class OtherBase { public void run(){} }
            class Sub extends OtherBase implements Contract { public void run(){} }
            class Caller { void invoke(Contract x){ x.run(); } }
            """);
        assertEquals(Set.of("Caller.invoke"), enhanced("Base","run").keySet());
        assertTrue(enhanced("OtherBase","run").isEmpty());
        assertEquals(Set.of("Caller.invoke"), enhanced("Sub","run").keySet());
    }
    public void testDiamondGenericCovariantAndUnrelated() {
        source("""
            interface Root<T> { Object get(T t); }
            interface Mid extends Root<String> { Object get(String s); }
            interface Left extends Mid {}
            interface Right extends Mid {}
            class Impl implements Left,Right { public String get(String s){return s;} public String get(int n){return null;} }
            class Wrong { public String get(String s){return s;} }
            class Use { <T extends Mid> void via(T t, Left a, Right b, Root<String> r) {
               t.get(""); a.get(""); b.get(""); r.get(""); }
               void wrong(Impl i,Wrong w){ i.get(2); w.get(""); } }
            """);
        var result = query(method("Impl","get"),Mode.FULL);
        assertEquals(Set.of("Use.via"),result.keySet());
        assertEquals(4,result.get("Use.via").size());
    }
    public void testTwoInterfacesAndFinal() {
        source("""
            interface X { void f(); } interface Y { void f(); }
            class Both implements X,Y { public final void f(){} }
            class Calls { void a(X x){x.f();} void b(Y y){y.f();} void c(Both z){z.f();} }
            """);
        var both = enhanced("Both","f");
        assertEquals(3,both.size());
        assertEquals(Kind.DIRECT,both.get("Calls.c").getFirst().kind());
        assertEquals(both.keySet(),enhanced("X","f").keySet());
    }
    public void testSuperAbstractAndExactReceivers() {
        source("""
            abstract class A { abstract void f(); }
            class B extends A { void f(){} }
            class C extends B { void f(){ super.f(); } }
            class Calls { void a(A a){a.f();} void b(B b){b.f();} void c(){new B().f();} }
            """);
        assertEquals(Set.of("Calls.a","Calls.b"),enhanced("C","f").keySet());
        var full = query(method("C","f"),Mode.FULL);
        assertEquals(Kind.FAMILY,full.get("Calls.c").getFirst().kind());
        assertEquals(Kind.FAMILY,full.get("C.f").getFirst().kind());
        assertEquals(Kind.DIRECT,enhanced("B","f").get("C.f").getFirst().kind());
        assertTrue(enhanced("A","f").containsKey("Calls.c"));
    }
    public void testDefaultSuper() {
        source("""
            interface I { default void f(){} }
            class A implements I { public void f(){ I.super.f(); } }
            """);
        assertEquals(Kind.DIRECT,enhanced("I","f").get("A.f").getFirst().kind());
        assertTrue(enhanced("A","f").isEmpty());
    }
    public void testStaticPrivateConstructorsAndOverload() {
        source("""
            class P { P(){} static void f(){} private void g(){} void mine(){ g(); f(); } }
            class C extends P { C(){super();} static void f(){} void g(){} void other(){g(); f();} }
            class U { void p(){ new P(); } void c(){ new C(); } }
            """);
        for(String name : List.of("f","g"))
            assertEquals(Set.of("P.mine"),query(method("P",name),Mode.FULL).keySet());
        assertEquals(Set.of("C.C","U.p"),query(myFixture.findClass("P").getConstructors()[0], Mode.FULL).keySet());
    }
    public void testReferenceAndFamilyLimits() {
        source("""
            interface I { void f(); }
            class A implements I { public void f(){} }
            class Use { void two(A a){ a.f(); a.f(); } void x(I i){ i.f(); } }
            """);
        var m = method("A","f");
        var scope = GlobalSearchScope.allScope(getProject());
        var small = new Settings.Limits(50,10,1,100,10);
        for (Mode mode : List.of(Mode.ENHANCED,Mode.FULL)) {
            var result = new CallerSearch(m,scope,small,()->{}).search(mode);
            assertTrue(result.warnings().contains("refs"));
            assertEquals(1,result.groups().getFirst().sites().size());
        }
        var limit = new Settings.Limits(50,10,100,1,10);
        assertTrue(new CallerSearch(m,scope,limit,()->{}).search(Mode.ENHANCED).warnings().contains("familyLimit"));
        int[] checks = {0};
        try {
            new CallerSearch(m,scope,small,()->{
                if (++checks[0] == 4) throw new com.intellij.openapi.progress.ProcessCanceledException();
            }).search(Mode.FULL);
            fail("Cancellation was ignored");
        } catch (com.intellij.openapi.progress.ProcessCanceledException expected) { assertEquals(4,checks[0]); }
    }

    public void testDeferredInitializersAndNoise() {
        source("""
            interface R { int run(); }
            class A {
                static int f(){return 0;}
                int field = f();
                { f(); }
                /** {@link #f()} */ void use(){R r = A::f; R s = () -> f(); R t = new R(){public int run(){return f();}};}
                void noise(){String x = "f()"; /* f(); */ }
            }
            """);
        var a = enhanced("A","f");
        assertEquals(4,a.size());
        assertEquals(2,a.get("A.use").size());
        assertTrue(a.get("A.use").stream().allMatch(Site::deferred));
        assertTrue(a.containsKey("A.field"));
    }
}
