package local.callhierarchy;

import com.intellij.DynamicBundle;

public final class Messages extends DynamicBundle {
    private static final Messages INSTANCE = new Messages();
    private Messages() { super(Messages.class, "messages.Hierarchy"); }
    public static String text(String key) { return INSTANCE.getMessage(key); }
}
