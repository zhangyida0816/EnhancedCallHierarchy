package local.callhierarchy;

public enum Mode {
    STANDARD, ENHANCED, FULL;

    public String title() { return Messages.text(name()); }
    public String help() { return Messages.text(name() + ".help"); }
}
