package local.callhierarchy.integration;

import com.intellij.ide.hierarchy.*;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.project.*;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.psi.search.scope.packageSet.*;
import com.intellij.psi.util.PsiModificationTracker;
import local.callhierarchy.*;
import local.callhierarchy.engine.CallerSearch;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static com.intellij.ide.hierarchy.HierarchyBrowserBaseEx.*;
import static local.callhierarchy.Messages.text;
import static local.callhierarchy.engine.CallerSearch.*;

/** Lifetime and cancellation token are the identity of this tree, one per native sheet generation. */
final class CallerTree extends HierarchyTreeStructure {
    record Mark(int depth, boolean cycle, boolean uncertain, String label, String tooltip,
                SmartPsiElementPointer<PsiElement> occurrence) {}
    private volatile Map<HierarchyNodeDescriptor, Mark> metadata = new ConcurrentHashMap<>();
    private final LinkedHashMap<PsiMethod, Result> cache = new LinkedHashMap<>(16, .75f, true);
    private final Settings.Limits limits;
    private final String scope;
    private final ScopeVersion scopeVersion;
    private final long scopeStamp;
    private final NamedScope namedScope;
    private final String definition;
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
        if (!stale && !cancelled && !myProject.isDisposed() &&
                (scopeChanged() || base != null &&
                (base.psi != PsiModificationTracker.getInstance(myProject).getModificationCount()
                || base.roots != ProjectRootManager.getInstance(myProject).getModificationCount()))) {
            stale = true;
            synchronized (cache) { cache.clear(); weight = 0; }
        }
        return stale;
    }

    private boolean scopeChanged() {
        if (scopeVersion == null) return false;
        if (definition == null || scopeStamp != scopeVersion.current()) return true;
        // Also handle a holder replacing the set before delivering notifications.
        NamedScope current = NamedScopesHolder.getScope(myProject,scope);
        return current == null || current.getValue() == null || !definition.equals(current.getValue().getText());
    }

    private SearchScope searchScope(PsiClass root) {
        // Never pass an unknown custom scope name through the native All fallback.
        if (scopeVersion != null) return GlobalSearchScopesCore.filterScope(myProject,namedScope);
        return SCOPE_ALL.equals(scope) ? GlobalSearchScope.allScope(myProject) : getSearchScope(scope,root);
    }

    CallerTree(PsiMethod root, String scope, Mode mode, Settings.Limits limits) {
        super(root.getProject(), new CallHierarchyNodeDescriptor(root.getProject(),null,root,true,false));
        this.mode = mode;
        this.scope = scope == null ? SCOPE_ALL : scope;
        boolean builtin = Set.of(SCOPE_ALL,SCOPE_TEST,SCOPE_PROJECT,SCOPE_MODULE,SCOPE_CLASS).contains(this.scope);
        scopeVersion = builtin ? null : myProject.getService(ScopeVersion.class);
        scopeStamp = builtin ? 0 : scopeVersion.current();
        namedScope = builtin ? null : NamedScopesHolder.getScope(myProject,this.scope);
        definition = namedScope == null || namedScope.getValue() == null ? null : namedScope.getValue().getText();
        this.limits = limits;
        metadata.put(getBaseDescriptor(), new Mark(0,false,false,"",null,null));
    }

    Mark mark(Object node) { return node == null ? null : metadata.get(node); }

    void cancel() {
        cancelled = true;
        synchronized (cache) {
            cache.clear();
            weight = retainedSites = 0;
            metadata = new ConcurrentHashMap<>();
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
            long smart = DumbService.getInstance(myProject).getModificationTracker().getModificationCount();
            Revision snapshot = revision;
            if (snapshot == null) snapshot = new Revision(
                    PsiModificationTracker.getInstance(myProject).getModificationCount(),
                    ProjectRootManager.getInstance(myProject).getModificationCount());
            synchronized (cache) {
                if (revision == null) revision = snapshot;
                if (index != smart) {
                    cache.clear();
                    weight = 0;
                    index = smart;
                }
                result = cache.get(m);
            }
            boolean cacheMiss = result == null;
            if (result == null) {
                result = new CallerSearch(m, searchScope(root.getContainingClass()), limits, this::check).search(mode);
                check();
            }
            return publish(node, path, m, result, cacheMiss);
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

    private Object[] publish(CallHierarchyNodeDescriptor node, Mark path, PsiMethod m, Result result, boolean cacheMiss) {
        int requested = 0;
        for (Group group : result.groups()) {
            check();
            requested += group.sites().size();
        }
        // Reserve before fitting. Racing branches see the actual remaining
        // capacity, and no PSI work or metadata publication occurs under lock.
        int reserved;
        Map<HierarchyNodeDescriptor, Mark> marks;
        Map<HierarchyNodeDescriptor, Mark> pending = new LinkedHashMap<>();
        synchronized (cache) {
            if (cancelled) throw new ProcessCanceledException();
            int budget = Math.max(50000,limits.references() * 3);
            reserved = Math.min(requested, Math.max(0, budget - retainedSites));
            retainedSites += reserved;
            marks = metadata;
        }
        boolean committed = false;
        try {
            boolean limited = reserved < requested;
            List<Group> groups = limited ? fit(result.groups(), reserved) : result.groups();
            List<Object> nodes = new ArrayList<>();
            for (Group group : groups) {
                check();
                boolean cycle = false;
                for (var ancestor = node; ancestor != null; ancestor = (CallHierarchyNodeDescriptor)ancestor.getParentDescriptor()) {
                    if (PsiManager.getInstance(myProject).areElementsEquivalent(group.caller(),ancestor.getEnclosingElement())) {
                        cycle = true;
                        break;
                    }
                }
                PsiElement first = group.sites().getFirst().reference().getElement();
                PsiElement anchor = callerAnchor(first);
                var child = new CallHierarchyNodeDescriptor(myProject,node,anchor,false,true);
                int i = 0;
                for (Site site : group.sites()) {
                    check();
                    child.addReference(site.reference());
                    if (i++ > 0) child.incrementUsageCount();
                }
                if (cycle) child.setCachedChildren(new Object[0]);
                // IDEA derives the enclosing member from the descriptor anchor.
                // Anonymous creation arguments require a separate source target.
                pending.put(child, describe(path,group,cycle,
                        anchor == first ? null : SmartPointerManager.createPointer(first)));
                nodes.add(child);
            }
            if (limited) nodes.add(info(node,"treeLimit"));
            for (String warning : result.warnings()) nodes.add(info(node,warning));
            Object[] children = nodes.toArray();
            // Children remain unreachable until this method returns. Publish their
            // marks outside the cache lock so cancellation never waits for a batch.
            for (var entry : pending.entrySet()) {
                marks.put(entry.getKey(),entry.getValue());
                check();
            }
            if (stale()) return status(node,"changed");
            check();
            synchronized (cache) {
                if (cancelled) throw new ProcessCanceledException();
                if (!stale) {
                    if (cacheMiss && result.warnings().isEmpty() && !limited) remember(m,result);
                    committed = true;
                    return children;
                }
            }
            return status(node,"changed");
        } finally {
            if (!committed) {
                synchronized (cache) {
                    if (!cancelled) retainedSites -= reserved; // cancel() already reset the tree
                }
                pending.keySet().forEach(marks::remove);
            }
        }
    }

    // Keep Enhanced sites across ALL callers before spending slots on Full-only
    // evidence. Called only if the reservation cannot cover all sites.
    private List<Group> fit(List<Group> groups, int slots) {
        var selected = new LinkedHashMap<PsiMember,List<Site>>();
        for (int pass = 0; pass < 2 && slots > 0; pass++) {
            for (Group group : groups) {
                for (Site site : group.sites()) {
                    check();
                    if ((site.kind() == Kind.FAMILY) != (pass == 1)) continue;
                    selected.computeIfAbsent(group.caller(), ignored -> new ArrayList<>()).add(site);
                    if (--slots == 0) break;
                }
                if (slots == 0) break;
            }
        }
        var result = new ArrayList<Group>();
        selected.forEach((caller,sites) -> result.add(new Group(caller,sites)));
        return result;
    }

    private void remember(PsiMethod m, Result value) {
        Result previous = cache.put(m,value);
        weight += value.checked() - (previous == null ? 0 : previous.checked());
        while (cache.size() > limits.cache() || weight > 30000) weight -= cache.pollFirstEntry().getValue().checked();
    }

    private Mark describe(Mark parent, Group group, boolean cycle, SmartPsiElementPointer<PsiElement> occurrence) {
        int[] totals = new int[Kind.values().length];
        int deferred = 0;
        Set<String> sources = new LinkedHashSet<>();
        for (Site site : group.sites()) {
            check();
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
                label, String.join(", ",sources) + (parent.uncertain ? " — " + text("path.help") : ""), occurrence);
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

