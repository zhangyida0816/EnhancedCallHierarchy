package local.callhierarchy;

import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import com.intellij.openapi.application.ApplicationManager;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service(Service.Level.APP)
@State(name = "EnhancedCallHierarchy", storages = @Storage(value = "enhancedCallHierarchy.xml", roamingType = RoamingType.DISABLED))
public final class Settings implements PersistentStateComponent<Settings.LocalState> {
    public static final class LocalState {
        public Map<String,Values> projects = new ConcurrentHashMap<>();
    }
    public static final class Values {
        public Mode mode = Mode.STANDARD;
        public boolean enabled = true;
        public int depth = 50, callers = 1000, references = 20000, family = 2000, cache = 256;
        public Limits limits() {
            return new Limits(bound(depth, 200), bound(callers, 10000), bound(references, 100000),
                    bound(family, 10000), bound(cache, 1024));
        }
        private static int bound(int value, int max) { return Math.max(1, Math.min(max, value)); }
    }
    public record Limits(int depth, int callers, int references, int family, int cache) {}
    private volatile LocalState state = new LocalState();
    public static Values get(Project p) {
        // Store neither the path nor the project name. No project configuration files are required.
        String key = UUID.nameUUIDFromBytes(p.getLocationHash().getBytes(StandardCharsets.UTF_8)).toString();
        return ApplicationManager.getApplication().getService(Settings.class).state.projects
                .computeIfAbsent(key, unused -> new Values());
    }
    @Override public @NotNull LocalState getState() { return state; }
    @Override public void loadState(@NotNull LocalState state) { this.state = state; }
}
