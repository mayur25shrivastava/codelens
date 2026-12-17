package sample;

public class App {
    public static void main(String[] args) {
        System.out.println(greet("world"));
    }

    static String greet(String name) {
        return "hello " + name;
    }
}
