import java.lang.reflect.*; import java.nio.file.*; import java.util.*;
/** Runs every method that is marked as a test in the classes of a jar, without a framework: those are not on ICU. */
public class Tests {
    public static void main(String[] a) throws Exception {
        int n = 0, bad = 0;
        try (var z = new java.util.zip.ZipFile(a[0])) {
            for (var e : Collections.list(z.entries())) {
                if (!e.getName().endsWith("Test.class")) continue;
                Class<?> c = Class.forName(e.getName().replace('/', '.').replace(".class", ""));
                for (Method m : c.getDeclaredMethods()) {
                    if (Arrays.stream(m.getAnnotations()).noneMatch(x -> x.annotationType().getSimpleName().equals("Test"))) continue;
                    n++; Throwable t = null;
                    try { var k = c.getDeclaredConstructor(); k.setAccessible(true); m.setAccessible(true); m.invoke(k.newInstance()); } catch (InvocationTargetException x) { t = x.getCause(); } catch (Throwable x) { t = x; }
                    if (t == null) continue;
                    bad++; System.out.println("BAD " + c.getSimpleName() + "." + m.getName() + ": " + t);
                    Arrays.stream(t.getStackTrace()).filter(s -> s.getClassName().contains("baithak")).limit(4).forEach(s -> System.out.println("    " + s));
                    for (Throwable q = t.getCause(); q != null; q = q.getCause()) System.out.println("    from " + q.toString().split("\n")[0]);
                }
            }
        }
        System.out.println(n + " tests on ICU, " + bad + " bad"); System.exit(bad == 0 ? 0 : 1);
    }
}
