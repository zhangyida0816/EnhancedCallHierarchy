/** Pure Java 8 runtime controls independent of the IDE and plugin. */
public class DispatchOracle {
    static class Base { int f(){return 0;} }
    static class Left extends Base {
        final int argument;
        Left(int argument){this.argument=argument;}
        public int f(){return 1;}
        int castSelf(){return ((Base)this).f();}
        int direct(){return super.f();}
    }
    interface Flag {}
    static class Right extends Base implements Flag {
        int implicit(){return new Left(f()){}.argument;}
        int explicit(){return new Left(this.f()){}.argument;}
    }
    static <S extends Right,T extends S> int viaBounds(T t){return t.f();}
    static int viaIntersection(Base b){return ((Right & Flag)b).f();}
    interface Api { default int f(){return 2;} }
    static final class Actual implements Api {
        public int f(){return 3;}
        int own(){return this.f();}
        int viaSuper(){return Api.super.f();}
    }
    static class Item { Item(String name){} }
    static class Worker {
        static String f(){
            StackTraceElement[] stack=new Throwable().getStackTrace();
            String actual=stack[1].getMethodName()+" <- "+stack[2].getMethodName();
            System.out.println("anonymous argument stack: f <- "+actual);
            if(!actual.equals("call <- up"))throw new AssertionError(actual);
            return actual;
        }
        void call(){new Item(f()){};}
        void up(){call();}
    }
    static void check(String name, int value, int expected){
        System.out.println(name+"="+value);
        if(value!=expected)throw new AssertionError(name);
    }
    public static void main(String[] args){
        Right r=new Right();
        check("explicit argument",r.explicit(),0);
        check("implicit argument",r.implicit(),0);
        check("chained upper bound",viaBounds(r),0);
        check("intersection",viaIntersection(r),0);
        check("overriding class",new Actual().f(),3);
        check("own",new Actual().own(),3);
        check("explicit default",new Actual().viaSuper(),2);
        check("cast this",new Left(0).castSelf(),1);
        check("cast new",((Base)new Left(0)).f(),1);
        check("super",new Left(0).direct(),0);
        new Worker().up();
    }
}
