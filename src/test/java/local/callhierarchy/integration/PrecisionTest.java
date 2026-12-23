package local.callhierarchy.integration;

import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.Mode;
import local.callhierarchy.Settings;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static local.callhierarchy.Mode.*;
import static local.callhierarchy.engine.CallerSearch.Kind.*;

/** Java 8 controls for the 1.0.3 fixes, checking both omissions and false positives. */
public class PrecisionTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor() { return JAVA_8; }

    private Map<String, List<CallerSearch.Site>> query(PsiMethod method, Mode mode) {
        var result = new CallerSearch(method, GlobalSearchScope.allScope(getProject()),
                new Settings.Values().limits(), () -> {}).search(mode);
        assertTrue(result.warnings().toString(), result.warnings().isEmpty());
        Map<String, List<CallerSearch.Site>> found = new TreeMap<>();
        for (var group : result.groups()) {
            assertNull(found.put(group.caller().getName(), group.sites()));
        }
        return found;
    }

    private PsiMethod method(String name) {
        return myFixture.findClass(name).findMethodsByName("f",false)[0];
    }

    private void check(String owner, Set<String> included, Set<String> alternatives) {
        var m = method(owner);
        var enhanced = query(m,ENHANCED);
        assertEquals(included, enhanced.keySet());
        var full = query(m,FULL);
        var expected = new TreeSet<>(included);
        expected.addAll(alternatives);
        assertEquals(expected,full.keySet());
        for (var name : included) {
            assertEquals(enhanced.get(name).stream().map(CallerSearch.Site::kind).toList(),
                    full.get(name).stream().map(CallerSearch.Site::kind).toList());
        }
        for (var name : alternatives) {
            assertTrue(name,full.get(name).stream().allMatch(s -> s.kind()==FAMILY));
        }
    }

    public void testVisibleIntermediateOverride() {
        myFixture.addFileToProject("a/Base.java",
                "package a; public class Base {void f(){} void here(){f();}}");
        myFixture.addFileToProject("a/Bridge.java",
                "package a; public class Bridge extends Base {public void f(){} void middle(){f();}}");
        myFixture.addFileToProject("b/Leaf.java",
                "package b; public class Leaf extends a.Bridge {public void f(){} void end(){f();}}");
        check("a.Base",Set.of("here"),Set.of("middle","end"));
    }

    public void testPackagePrivateShadowWithRealBaseCall() {
        myFixture.addFileToProject("a/Base.java","""
            package a;
            public class Base {void f(){} void base(){f();}
                void legal(b.Sub x){((Base)x).f();}
            }
            """);
        myFixture.addFileToProject("b/Sub.java",
                "package b; public final class Sub extends a.Base {public void f(){} void sub(){f();}}");
        check("a.Base",Set.of("base","legal"),Set.of());
        check("b.Sub",Set.of("sub"),Set.of());
    }

    public void testOverloadedAnonymousConstructors() {
        myFixture.addFileToProject("Sample.java","""
            class Item {Item(int n){} Item(String s){}}
            class Box {Box(Item i){}}
            class User {
                void two(){new Item(1){}; new Box(new Item(2){}){};}
                void stringOnly(){new Item("other"){};}
            }
            """);
        var constructors = myFixture.findClass("Item").getConstructors();
        for (Mode mode : List.of(ENHANCED,FULL)) {
            var r = query(constructors[0],mode);
            assertEquals(Set.of("two"),r.keySet());
            assertEquals(2,r.get("two").size());
            for (var site : r.get("two")) {
                assertSame(constructors[0],site.resolved());
                assertEquals(DIRECT,site.kind());
            }
            assertEquals(Set.of("stringOnly"),query(constructors[1],mode).keySet());
        }
    }

    public void testBoundInstanceAndInheritedSam() {
        myFixture.addFileToProject("Sample.java","""
            interface Action<T> { void run(T t); }
            interface Narrow extends Action<Right> {}
            interface Call<T> { void invoke(T receiver, Right arg); }
            class Base { public void f(Right r){} }
            final class Left extends Base {public void f(Right r){}}
            final class Right extends Base {}
            class User {
                Narrow bound(Left obj){return obj::f;}
                Call<Right> unbound(){return Base::f;}
                Call<Left> yes(){return Base::f;}
            }
            """);
        check("Left",Set.of("bound","yes"),Set.of("unbound"));
        for (var sites : query(method("Left"),ENHANCED).values()) {
            assertTrue(sites.getFirst().deferred());
        }
    }

    public void testBoundedNestedArraySlots() {
        myFixture.addFileToProject("Sample.java","""
            interface Api<T> {void f();}
            class Box<T>{}
            class Root {} class Good extends Root {} final class Other {}
            final class Impl<R extends Root,T extends R> implements Api<Box<T[]>> {public void f(){}}
            class Use {
                void ok(Api<Box<Good[]>> a){a.f();}
                void raw(Api a){a.f();}
                void bad(Api<Box<Other[]>> a){a.f();}
                void scalar(Api<Box<Good>> a){a.f();}
                void primitive(Api<Box<int[]>> a){a.f();}
            }
            """);
        check("Impl", Set.of("ok","raw"),Set.of("bad","scalar","primitive"));
    }

    public void testMultiDimensionalArrays() {
        myFixture.addFileToProject("Sample.java","""
            interface Api<T> {void f();}
            class Impl<T> implements Api<T[]> {public void f(){}}
            class Use {
                void ok(Api<int[][]> a){a.f();}
                void ref(Api<String[][]> a){a.f();}
                void primitive(Api<int[]> a){a.f();}
            }
            """);
        check("Impl",Set.of("ok","ref"),Set.of("primitive"));
    }

    public void testWildcardsAndBounds() {
        myFixture.addFileToProject("Sample.java","""
            interface Api<T> {void f();}
            interface Marker {}
            class Root {} class Good extends Root implements Marker {} final class Other {}
            final class Impl<T extends Root & Marker> implements Api<T> {public void f(){}}
            class Use {
                void ok(Api<Good> a){a.f();}
                void upper(Api<? extends Good> a){a.f();}
                void lower(Api<? super Good> a){a.f();}
                void bad(Api<Root> a){a.f();}
                void disjoint(Api<? extends Other> a){a.f();}
                void lowerBad(Api<? super Other> a){a.f();}
            }
            """);
        check("Impl",Set.of("ok","upper","lower"),Set.of("bad","disjoint","lowerBad"));
    }
}
