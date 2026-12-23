package local.callhierarchy.integration;
import com.intellij.openapi.module.*;
import com.intellij.openapi.vfs.*;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.testFramework.*;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import java.nio.file.*;
import java.util.*;

public class ModuleBoundaryTest extends JavaModuleTestCase {
    public void testSameFqnAcrossModules() throws Exception {
        var temp=createTempDir("overlap").toPath();
        var modules=new ArrayList<com.intellij.openapi.module.Module>();
        for(String name:List.of("alpha","beta")){
            Path pkg=Files.createDirectories(temp.resolve(name+"/src/dup"));
            Files.writeString(pkg.resolve("Service.java"),"package dup; public class Service {public void f(){} }");
            Files.writeString(pkg.resolve("User.java"),"package dup; class User {void "+name+"(Service s){s.f();}}");
            var module=createModule(temp.resolve(name+".iml"),JavaModuleType.getModuleType());
            modules.add(module);
            VirtualFile root=LocalFileSystem.getInstance().refreshAndFindFileByNioFile(pkg.getParent());
            VfsUtil.markDirtyAndRefresh(false,true,true,root);
            PsiTestUtil.addContentRoot(module,root);
            PsiTestUtil.addSourceRoot(module,root);
            IdeaTestUtil.setModuleLanguageLevel(module,LanguageLevel.JDK_1_8);
        }
        IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        var facade=JavaPsiFacade.getInstance(getProject());
        var a=facade.findClass("dup.Service",modules.get(0).getModuleScope()).getMethods()[0];
        var b=facade.findClass("dup.Service",modules.get(1).getModuleScope()).getMethods()[0];
        assertNotSame(a.getContainingFile(),b.getContainingFile());
        for(var module:modules) {
            var caller=facade.findClass("dup.User",module.getModuleScope()).getMethods()[0];
            var ref=com.intellij.psi.util.PsiTreeUtil.findChildOfType(caller,PsiMethodCallExpression.class);
            assertSame(module==modules.get(0)?a:b,ref.resolveMethod());
        }
        for(var mode:List.of(Mode.ENHANCED,Mode.FULL)) {
            var r=new CallerSearch(a,GlobalSearchScope.allScope(getProject()),new Settings.Values().limits(),()->{}).search(mode);
            var names=new TreeSet<String>();
            for(var group:r.groups())names.add(group.caller().getName());
            System.out.println("CHECK "+getName()+" "+mode+" managerEquivalent="+a.getManager().areElementsEquivalent(a,b)+" rows="+names);
            assertEquals(Set.of("alpha"),names);
        }
    }
}
