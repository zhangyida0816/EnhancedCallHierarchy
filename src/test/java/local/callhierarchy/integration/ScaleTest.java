package local.callhierarchy.integration;

import com.intellij.openapi.module.*;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.vfs.*;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.*;
import local.callhierarchy.*;
import java.nio.file.*;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.*;

/** Generate a real two-module project entirely in the platform's test temp dir. */
public class ScaleTest extends JavaModuleTestCase {
    public void testCrossModuleCallers() throws Exception {
        Path dir = createTempDir("calls").toPath();
        Path api = Files.createDirectories(dir.resolve("core/src/api"));
        Path app = Files.createDirectories(dir.resolve("client/src/app"));
        Files.writeString(api.resolve("Service.java"), "package api; public interface Service { void work(); }");
        Files.writeString(api.resolve("Impl.java"), "package api; public class Impl implements Service { public void work(){} }");
        Files.writeString(api.resolve("Alt.java"), "package api; public class Alt implements Service { public void work(){} }");
        for (int file=0; file<50; file++) {
            StringBuilder body = new StringBuilder("package app;\n");
            for (int j=0; j<20; j++) {
                int i = file*20+j;
                String type = i%10==0 ? "Alt" : "Service";
                body.append("class Client"+i+" { void go(api."+type+" s){s.work();} void entry(){go(null);} }\n");
            }
            Files.writeString(app.resolve("Clients"+file+".java"),body);
        }
        var core = createModule(dir.resolve("api.iml"),JavaModuleType.getModuleType());
        var ui = createModule(dir.resolve("app.iml"),JavaModuleType.getModuleType());
        for (var module : new com.intellij.openapi.module.Module[]{core,ui}) {
            VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile((module==core?api:app).getParent());
            assertNotNull(root);
            VfsUtil.markDirtyAndRefresh(false,true,true,root);
            PsiTestUtil.addContentRoot(module,root);
            PsiTestUtil.addSourceRoot(module,root);
            IdeaTestUtil.setModuleLanguageLevel(module,LanguageLevel.JDK_1_8);
        }
        ModuleRootModificationUtil.addDependency(ui,core);
        IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        PsiClass impl = JavaPsiFacade.getInstance(getProject()).findClass("api.Impl",GlobalSearchScope.projectScope(getProject()));
        assertNotNull(impl);
        PsiMethod m = impl.getMethods()[0];
        assertEquals(1,m.findSuperMethods().length);
        PsiClass client = JavaPsiFacade.getInstance(getProject()).findClass("app.Client1",GlobalSearchScope.projectScope(getProject()));
        assertNotNull(client);
        assertEquals("api.Service",com.intellij.psi.util.PsiUtil.resolveClassInType(client.getMethods()[0].getParameterList().getParameters()[0].getType()).getQualifiedName());
        var limits = new Settings.Values().limits();
        long start = System.nanoTime();
        var t = new CallerTree(m,SCOPE_ALL,Mode.ENHANCED,limits);
        Object[] first = t.getChildElements(t.getRootElement());
        long expanded = System.nanoTime();
        assertEquals(900,first.length);
        assertEquals(1,t.getChildElements(first[0]).length);
        long next = System.nanoTime();
        var full = new CallerTree(m,SCOPE_ALL,Mode.FULL,limits);
        assertEquals(1000,full.getChildElements(full.getRootElement()).length);
        long end = System.nanoTime();
        var local = new CallerTree(m,SCOPE_MODULE,Mode.FULL,limits);
        assertEquals(0,local.getChildElements(local.getRootElement()).length);
        System.out.printf("2 modules / 1000 clients: enhanced %.1f ms, next %.1f ms, full %.1f ms%n",
                (expanded-start)/1e6,(next-expanded)/1e6,(end-next)/1e6);
    }
}
