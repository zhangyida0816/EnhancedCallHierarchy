package local.callhierarchy.integration;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.psi.search.scope.packageSet.NamedScopesHolder;
import java.util.concurrent.atomic.AtomicLong;

/** One listener per holder, not per tab. Named scopes may depend on other scopes. */
@Service(Service.Level.PROJECT)
public final class ScopeVersion implements Disposable {
    private final AtomicLong revision = new AtomicLong();

    public ScopeVersion(Project project) {
        for (var holder : NamedScopesHolder.getAllNamedScopeHolders(project))
            holder.addScopeListener(revision::incrementAndGet, this);
    }

    long current() { return revision.get(); }
    @Override public void dispose() {}
}
