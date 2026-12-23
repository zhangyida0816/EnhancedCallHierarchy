package probe;
interface Task { void start(); }
class Base { public void start() {} }
class Child extends Base implements Task {}
class Chain {
    void call(Task t) { t.start(); }
    void upstream(Task t){ call(t); }
}
class Parent { void visit(){} }
class Leaf extends Parent { void visit(){super.visit();} }
class Site {
    void via(Parent p){p.visit();}
    void exact(){new Parent().visit();}
}
