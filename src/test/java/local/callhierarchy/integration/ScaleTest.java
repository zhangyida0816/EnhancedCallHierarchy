package local.callhierarchy.integration;

import com.intellij.openapi.module.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.vfs.*;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.*;
import local.callhierarchy.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.*;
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
        int rounds = Integer.getInteger("hierarchy.stress.rounds",0);
        if (rounds > 0) repeatInBackground(m,limits,rounds);

        // Adding a real test root invalidates existing sessions. A fresh search
        // should include the new caller only in scopes that admit test sources.
        Path tests = Files.createDirectories(dir.resolve("client/test/app"));
        Files.writeString(tests.resolve("TestUser.java"),
                "package app; class TestUser {void fromTest(api.Service s){s.work();}}");
        VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(tests.getParent());
        assertNotNull(root);
        VfsUtil.markDirtyAndRefresh(false,true,true,root);
        PsiTestUtil.addContentRoot(ui,root);
        PsiTestUtil.addSourceRoot(ui,root,true);
        IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        assertTrue(t.stale());
        var test = new CallerTree(m,SCOPE_TEST,Mode.ENHANCED,limits);
        var only = test.getChildElements(test.getRootElement());
        assertEquals(1, only.length);
        assertEquals("fromTest",((CallHierarchyNodeDescriptor)only[0]).getEnclosingElement().getName());
        var production = new CallerTree(m,SCOPE_PROJECT,Mode.ENHANCED,limits);
        assertEquals(900,production.getChildElements(production.getRootElement()).length);
        var all = new CallerTree(m,SCOPE_ALL,Mode.ENHANCED,limits);
        assertEquals(901,all.getChildElements(all.getRootElement()).length);
    }

    // Opt-in soak for the packaged plugin. One project and one JVM, fresh
    // sessions, alternating modes. The EDT pumps real IDE events while waiting.
    private void repeatInBackground(PsiMethod target, Settings.Limits limits, int rounds) throws Exception {
        long[] samples = new long[rounds];
        var app = ApplicationManager.getApplication();
        var heap = java.lang.management.ManagementFactory.getMemoryMXBean();
        long start = System.nanoTime();
        long peak = 0;
        int cancelled = 0;
        for (int i = 0; i < rounds; i++) {
            Mode mode = i%2 == 0 ? Mode.ENHANCED : Mode.FULL;
            int expected = mode == Mode.FULL ? 1000 : 900;
            var session = new CallerTree(target,SCOPE_ALL,mode,limits);
            var work = app.executeOnPooledThread((Callable<Long>) () -> ReadAction.compute(() -> {
                long begin = System.nanoTime();
                Object[] rows = session.getChildElements(session.getRootElement());
                assertEquals(expected, rows.length);
                assertSame(rows,session.getChildElements(session.getRootElement()));
                assertEquals(1,session.getChildElements(rows[0]).length);
                assertEquals(1,session.getChildElements(rows[expected-1]).length);
                return System.nanoTime()-begin;
            }));
            try {
                samples[i] = PlatformTestUtil.waitForFuture(work,60_000);
            } finally {
                session.cancel();
            }
            assertNull(session.mark(session.getRootElement()));
            if (i%10 == 0) {
                var old = new CallerTree(target,SCOPE_ALL,mode,limits);
                CountDownLatch begun = new CountDownLatch(1);
                var pending = app.executeOnPooledThread((Callable<Boolean>) () -> ReadAction.compute(() -> {
                    begun.countDown();
                    try { old.getChildElements(old.getRootElement()); return false; }
                    catch (ProcessCanceledException expectedCancel) { return true; }
                }));
                assertTrue(begun.await(5,TimeUnit.SECONDS));
                old.cancel();
                if (PlatformTestUtil.waitForFuture(pending,60_000)) {
                    assertNull(old.getBaseDescriptor().getCachedChildren());
                    cancelled++;
                }
                assertNull(old.mark(old.getRootElement()));
            }
            peak = Math.max(peak,heap.getHeapMemoryUsage().getUsed());
            if (i == 0 || (i+1)%100 == 0 || i+1 == rounds) {
                heap.gc();
                System.out.printf("SOAK rounds=%d elapsed=%.1fs heapMiB=%d sampledPeakMiB=%d cancelled=%d%n",
                        i+1,(System.nanoTime()-start)/1e9,heap.getHeapMemoryUsage().getUsed()>>20,peak>>20,cancelled);
            }
        }
        Arrays.sort(samples);
        System.out.printf("SOAK queries=%d median=%.1fms p95=%.1fms max=%.1fms%n",
                rounds,samples[rounds/2]/1e6,samples[(rounds-1)*95/100]/1e6,samples[rounds-1]/1e6);
    }
}
