/** Independent Java 8 dispatch oracles for the call chains in ChainTest and PrecisionTest. */
public class RuntimeCheck {
    interface Root { void work(); }
    interface Channel extends Root { }
    static class Base implements Root {
        @Override public void work() { stack("work", "call", "dispatch", "entry"); }
    }
    static class Adapter extends Base implements Channel { }
    interface Login { void call(Channel service); }
    interface Special extends Login { }
    static class LoginImpl implements Login {
        @Override public void call(Channel service) { service.work(); }
    }
    static class SpecialLogin extends LoginImpl implements Special { }
    static void dispatch(Special login) { login.call(new Adapter()); }
    static void entry() { dispatch(new SpecialLogin()); }

    static class Item {
        Item(int n) {
            if (n != 2) throw new AssertionError(n);
            stack("<init>", "<init>", "create", "start");
        }
        Item(String s) { throw new AssertionError(s); }
    }
    static void create() { new Item(2) {}; }
    static void start() { create(); }

    interface Call<T> { String call(T receiver); }
    interface Bound { String call(); }
    static class Service {
        String status() { return "base"; }
        String replace() { return this.status(); }
    }
    static final class Left extends Service {
        @Override String status() { return "left"; }
        String fromBase() { return super.status(); }
    }
    static final class Right extends Service {
        String insert() { return this.status(); }
    }

    static void stack(String... names) {
        StackTraceElement[] frames = new Throwable().getStackTrace();
        for (int i = 0; i < names.length; i++) equal(names[i], frames[i+1].getMethodName());
        System.out.println("Java 8 stack " + String.join(" <- ", names));
    }

    static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        entry();
        start();
        Left l = new Left();
        Right r = new Right();
        Call<Right> unbound = Service::status;
        Call<Right> narrow = Right::status;
        Call<Left> other = Service::status;
        Bound bound = l::status;
        equal("base", unbound.call(r));
        equal("base", narrow.call(r));
        equal("left", other.call(l));
        equal("left", bound.call());
        equal("left", l.replace());
        equal("base", r.insert());
        equal("base", l.fromBase());
        System.out.println("OK method references and this/super");
    }
}
