package local.callhierarchy.integration;
import com.intellij.ide.hierarchy.call.*;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import local.callhierarchy.*;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.SCOPE_ALL;
public class ChainTest extends LightJavaCodeInsightFixtureTestCase {
    @Override protected @NotNull LightProjectDescriptor getProjectDescriptor(){return JAVA_8;}
    private void check(String source,String... names) {
        myFixture.addFileToProject("Chain.java",source);
        var m=myFixture.findClass("Base").findMethodsByName("f",false)[0];
        var paths=new LinkedHashMap<Mode,List<String>>();
        for(Mode mode:List.of(Mode.ENHANCED,Mode.FULL)){
            var tree=new CallerTree(m,SCOPE_ALL,mode,new Settings.Values().limits());
            Object node=tree.getRootElement();
            var path=new ArrayList<String>();
            for (String name:names) {
                var children=tree.getChildElements(node);
                var found=Arrays.stream(children).filter(c->c instanceof CallHierarchyNodeDescriptor d && name.equals(d.getEnclosingElement().getName())).findFirst();
                if(found.isEmpty()){System.out.println("STOP "+name+" children="+Arrays.toString(children));break;}
                path.add(name);
                node=found.get();
            }
            paths.put(mode,path);
        }
        System.out.println("CHECK "+getName()+" expected="+List.of(names)+" actual="+paths);
        for(var path:paths.values())assertEquals(List.of(names),path);
    }
    public void testTwoAdapters() {
        check("""
            interface Root {void f();}
            interface Channel extends Root {}
            class Base implements Root { public void f(){} }
            class Adapter extends Base implements Channel {}
            interface Login {void call(Channel service);}
            interface Special extends Login {}
            class LoginImpl implements Login {public void call(Channel service){ service.f(); }}
            class SpecialLogin extends LoginImpl implements Special {}
            class App {void dispatch(Special s){s.call(new Adapter());} void entry(){dispatch(new SpecialLogin());}}
            ""","call","dispatch","entry");
    }
    public void testAnonymousEntry() {
        check("""
            class Base {static void f(){}}
            class Item {Item(int x){Base.f();}}
            class App {void create(){new Item(2){};} void entry(){create();}}
            ""","Item","create","entry");
    }
}
