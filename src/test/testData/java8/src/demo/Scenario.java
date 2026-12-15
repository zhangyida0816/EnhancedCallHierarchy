package demo;

interface RootService { void work(); }
interface MidService extends RootService { @Override void work(); }
class ServiceA implements MidService {
    public void work() {}
}
class ServiceB implements MidService { public void work() {} }

interface Action { void execute(); }
class LoginAction implements Action {
    private final MidService service;
    LoginAction(MidService service) { this.service = service; }
    public void execute() { service.work(); }
}
class OtherAction implements Action {
    private final ServiceB service = new ServiceB();
    public void execute() { service.work(); }
}
class Dispatcher { void dispatch(Action a) { a.execute(); } }
class Entry {
    void login(Dispatcher d, LoginAction a) { d.dispatch(a); }
    void other(Dispatcher d, OtherAction a) { d.dispatch(a); }
}
class DirectCaller {
    void direct(ServiceA a) { a.work(); a.work(); }
    void sibling(ServiceB b) { b.work(); }
}
