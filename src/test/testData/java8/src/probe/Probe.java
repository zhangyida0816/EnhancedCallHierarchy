package probe;
public final class Probe implements Job {
    public void run() { }
    void local() { run(); }
    public int flag;
    int read(){ return flag; }
    void one(){ two(); one(); }
    void two(){ one(); }
}
interface Job { void run(); }
class Twin implements Job { public void run() {} }
class Uses {
    static void mixed(Probe a, Job j, Twin b) {
        a.run(); a.run(); j.run(); b.run();
    }
    void outer(){ mixed(null, null, null); }
    Runnable delayed(Probe p) { return p::run; }
}
