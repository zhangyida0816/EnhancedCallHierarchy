package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.*;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.project.*;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.psi.*;
import com.intellij.psi.util.PsiModificationTracker;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static local.callhierarchy.Messages.text;
import static local.callhierarchy.engine.CallerSearch.*;

/** Lifetime and cancellation token are the identity of this tree, one per native sheet generation. */
final class CallerTree extends HierarchyTreeStructure {
    record Mark(int depth, boolean cycle, boolean uncertain, String label, String tooltip) {}
    private final Map<HierarchyNodeDescriptor, Mark> metadata = new ConcurrentHashMap<>();
    private final LinkedHashMap<PsiMethod, Result> cache = new LinkedHashMap<>(16, .75f, true);
    private final Settings.Limits limits;
    private final String scope;
    final Mode mode;
    private volatile boolean cancelled;
    private int weight;
    private record Revision(long psi, long roots) {}
    private volatile Revision revision;
    private long index;
    private volatile int retainedSites;
    private volatile boolean stale;

    // HierarchyTreeStructure can satisfy an expansion from descriptor children
    // without calling buildChildren. Check the stamps on toolbar updates too.
    boolean stale() {
        Revision base = revision;
        if (!stale && base != null && !cancelled && !myProject.isDisposed()
                && (base.psi != PsiModificationTracker.getInstance(myProject).getModificationCount()
                || base.roots != ProjectRootManager.getInstance(myProject).getModificationCount())) {
            stale = true;
            synchronized (cache) { cache.clear(); weight = 0; }
        }
        return stale;
    }

    CallerTree(PsiMethod root, String scope, Mode mode, Settings.Limits limits) {
        super(root.getProject(), new CallHierarchyNodeDescriptor(root.getProject(),null,root,true,false));
        this.mode = mode;
        this.scope = scope;
        this.limits = limits;
        metadata.put(getBaseDescriptor(), new Mark(0,false,false,"",null));
    }

    Mark mark(Object node) { return node == null ? null : metadata.get(node); }

    void cancel() {
        cancelled = true;
        synchronized (cache) {
            cache.clear();
            weight = retainedSites = 0;
            metadata.clear();
        }
    }

    private void check() {
        ProgressManager.checkCanceled();
        if (cancelled || myProject.isDisposed()) throw new ProcessCanceledException();
    }

    @Override protected Object @NotNull [] buildChildren(@NotNull HierarchyNodeDescriptor parent) {
        if (!(parent instanceof CallHierarchyNodeDescriptor node)) return new Object[0];
        try {
            check();
            Mark path = mark(parent);
            if (path == null || path.cycle()) return new Object[0];
            if (stale()) return status(parent,"changed");
            if (path.depth >= limits.depth()) return status(parent,"depth");
            if (DumbService.isDumb(myProject)) return status(parent,"index");
            if (retainedSites >= Math.max(50000,limits.references() * 3)) return status(parent,"treeLimit");
            if (ApplicationManager.getApplication().isDispatchThread() && !ApplicationManager.getApplication().isUnitTestMode())
                return status(parent,"retry");
            PsiMember caller = node.getEnclosingElement();
            if (caller == null || !caller.isValid()) return status(parent,"invalid");
            if (!(caller instanceof PsiMethod m)) return status(parent,"boundary");
            if (!(myBaseDescriptor.getPsiElement() instanceof PsiMethod root) || root.getContainingClass() == null)
                return status(parent,"invalid");

            Result result;
            synchronized (cache) {
                if (revision == null) revision = new Revision(
                        PsiModificationTracker.getInstance(myProject).getModificationCount(),
                        ProjectRootManager.getInstance(myProject).getModificationCount());
                long smart = DumbService.getInstance(myProject).getModificationTracker().getModificationCount();
                if (index != smart) {
                    cache.clear();
                    weight = 0;
                    index = smart;
                }
                result = cache.get(m);
            }
            boolean cacheMiss = result == null;
            if (result == null) {
                result = new CallerSearch(m, getSearchScope(scope,root.getContainingClass()), limits, this::check).search(mode);
                check();
            }
            List<Object> nodes = new ArrayList<>();
            Map<HierarchyNodeDescriptor, Mark> pending = new LinkedHashMap<>();
            int count = 0;
            int budget = Math.max(50000,limits.references() * 3);
            for (Group group : result.groups()) {
                check();
                if (retainedSites + count + group.sites().size() > budget) {
                    nodes.add(info(parent,"treeLimit"));
                    break;
                }
                count += group.sites().size();
                boolean cycle = false;
                for (var ancestor = node; ancestor != null; ancestor = (CallHierarchyNodeDescriptor)ancestor.getParentDescriptor()) {
                    if (PsiManager.getInstance(myProject).areElementsEquivalent(group.caller(),ancestor.getEnclosingElement())) {
                        cycle = true;
                        break;
                    }
                }
                var child = new CallHierarchyNodeDescriptor(myProject,parent,group.sites().getFirst().reference().getElement(),false,true);
                int i = 0;
                for (Site site : group.sites()) {
                    check();
                    child.addReference(site.reference());
                    if (i++ > 0) child.incrementUsageCount();
                }
                if (cycle) child.setCachedChildren(new Object[0]);
                pending.put(child, describe(path,group,cycle));
                nodes.add(child);
            }
            for (String warning : result.warnings()) nodes.add(info(parent,warning));
            Object[] children = nodes.toArray();
            synchronized (cache) {
                check();
                if (stale()) return status(parent,"changed");
                if (retainedSites + count > budget) return status(parent,"treeLimit");
                // Publish only complete batches. Even the last metadata write
                // may race a platform cancellation or a tab being disposed.
                boolean committed = false;
                try {
                    for (var entry : pending.entrySet()) {
                        metadata.put(entry.getKey(),entry.getValue());
                        check();
                    }
                    if (cacheMiss && result.warnings().isEmpty() && pending.size() == result.groups().size())
                        remember(m,result);
                    retainedSites += count;
                    committed = true;
                    return children;
                } finally {
                    if (!committed) pending.keySet().forEach(metadata::remove);
                }
            }
        } catch (ProcessCanceledException e) {
            throw e;
        } catch (IndexNotReadyException e) {
            return status(parent,"index");
        } catch (RuntimeException e) {
            if (e instanceof ControlFlowException || e instanceof java.util.concurrent.CancellationException) throw e;
            // Do not put source snippets, PSI text, or paths in the log.
            return status(parent, "failed");
        }
    }

    private void remember(PsiMethod m, Result value) {
        Result previous = cache.put(m,value);
        weight += value.checked() - (previous == null ? 0 : previous.checked());
        while (cache.size() > limits.cache() || weight > 30000) weight -= cache.pollFirstEntry().getValue().checked();
    }

    private static Mark describe(Mark parent, Group group, boolean cycle) {
        int[] totals = new int[Kind.values().length];
        int deferred = 0;
        Set<String> sources = new LinkedHashSet<>();
        for (Site site : group.sites()) {
            totals[site.kind().ordinal()]++;
            if (site.deferred()) deferred++;
            if (sources.size() < 6) {
                PsiMethod m = site.resolved();
                String owner = m.getContainingClass() == null ? "" : m.getContainingClass().getName() + ".";
                sources.add(owner + m.getName() + " (" + text(site.kind().name()+".help") + ")");
            }
        }
        int kinds = 0;
        for (int n : totals) if (n > 0) kinds++;
        List<String> labels = new ArrayList<>();
        boolean uncertain = false;
        for (Kind k : Kind.values()) {
            int n = totals[k.ordinal()];
            if (n == 0 || (k == Kind.DIRECT && kinds == 1)) continue;
            if (k != Kind.DIRECT) uncertain = true;
            labels.add(text(k.name()) + (kinds > 1 ? " " + n : ""));
        }
        if (deferred > 0) labels.add(text("deferred") + " " + deferred);
        if (parent.uncertain) labels.add(text("path"));
        if (cycle) labels.add(text("cycle"));
        String label = labels.isEmpty() ? "" : "  [" + String.join(" · ",labels) + "]";
        return new Mark(parent.depth+1,cycle,parent.uncertain || uncertain || deferred > 0,
                label, String.join(", ",sources) + (parent.uncertain ? " — " + text("path.help") : ""));
    }

    private Object[] status(HierarchyNodeDescriptor parent, String key) { return new Object[]{info(parent,key)}; }
    private Object info(HierarchyNodeDescriptor parent, String key) {
        PsiElement anchor = parent.getPsiElement();
        if (anchor == null) return text(key);
        // Native path restoration casts every tree row to HierarchyNodeDescriptor.
        // Browser navigation explicitly handles only CallHierarchyNodeDescriptor.
        return new HierarchyNodeDescriptor(myProject,parent,anchor,false) {
            { myName = text(key); myHighlightedText.getEnding().addText(myName); setCachedChildren(new Object[0]); }
            @Override public boolean update() { return false; }
        };
    }
}

