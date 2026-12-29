import org.objectweb.asm.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Makes sure that every class, method and field that the packed app speaks of is really there, in the app or in
 * Android. A missing one would only show on the phone, as a crash.  java -cp asm.jar Links.java app.jar android.jar
 */
public class Links {
    record Known(String up, String[] faces, Set<String> members) { }
    static final Map<String, Known> all = new HashMap<>();
    static final Map<String, byte[]> android = new HashMap<>();

    static Known read(byte[] b) {
        Set<String> m = new HashSet<>(); String[] up = new String[1]; String[][] f = new String[1][];
        new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9) {
            public void visit(int v, int a, String n, String s, String u, String[] i) { up[0] = u; f[0] = i; }
            public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) { m.add(n + d); return null; }
            public FieldVisitor visitField(int a, String n, String d, String s, Object v) { m.add(n + d); return null; }
        }, ClassReader.SKIP_CODE);
        return new Known(up[0], f[0], m);
    }
    static Known known(String n) throws IOException {
        if (all.containsKey(n)) return all.get(n);
        byte[] b = android.get(n); if (b == null) try (InputStream i = ClassLoader.getPlatformClassLoader().getResourceAsStream(n + ".class")) { if (i != null) b = i.readAllBytes(); }
        Known k = b == null ? null : read(b); all.put(n, k); return k;
    }
    static boolean has(String c, String member) throws IOException {
        for (String n = c; n != null; ) { Known k = known(n); if (k == null) return false; if (k.members.contains(member)) return true; for (String f : k.faces) if (has(f, member)) return true; n = k.up; }
        return c.startsWith("java/lang/invoke/");
    }

    public static void main(String[] a) throws Exception {
        Map<String, byte[]> app = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(a[0])) { for (var e : Collections.list(z.entries())) if (e.getName().endsWith(".class")) app.put(e.getName().replace(".class", ""), z.getInputStream(e).readAllBytes()); }
        try (ZipFile z = new ZipFile(a[1])) { for (var e : Collections.list(z.entries())) if (e.getName().endsWith(".class") && !e.getName().startsWith("kotlin")) android.put(e.getName().replace(".class", ""), z.getInputStream(e).readAllBytes()); }
        for (var e : app.entrySet()) all.put(e.getKey(), read(e.getValue()));
        Map<String, String> lost = new TreeMap<>(); int[] n = new int[1];
        for (var e : app.entrySet()) new ClassReader(e.getValue()).accept(new ClassVisitor(Opcodes.ASM9) {
            public void visit(int v, int x, String c, String s, String u, String[] i) { type(u); for (String f : i) type(f); }
            public MethodVisitor visitMethod(int x, String m, String d, String s, String[] t) { return new MethodVisitor(Opcodes.ASM9) {
                public void visitMethodInsn(int o, String c, String q, String r, boolean i) { look(c, q + r); }
                public void visitFieldInsn(int o, String c, String q, String r) { look(c, q + r); }
                public void visitTypeInsn(int o, String c) { type(c); }
            }; }
            void type(String c) { try { while (c != null && c.startsWith("[")) c = c.endsWith(";") ? c.replaceFirst("^\\[+L", "").replace(";", "") : null; if (c != null && known(c) == null) lost.putIfAbsent(c, e.getKey()); } catch (IOException x) { throw new RuntimeException(x); } }
            void look(String c, String m) { n[0]++; if (c.startsWith("[")) return; try { if (!has(c, m)) lost.putIfAbsent(c + "." + m, e.getKey()); } catch (IOException x) { throw new RuntimeException(x); } }
        }, 0);
        // Conscrypt carries bridges to phones older than this app runs on.
        lost.keySet().removeIf(k -> k.startsWith("org/apache/harmony/") || k.startsWith("com/android/org/conscrypt/") && lost.get(k).startsWith("org/conscrypt/"));
        lost.forEach((k, v) -> System.out.println("missing: " + k + "   wanted by " + v));
        System.out.println(n[0] + " references looked up, " + lost.size() + " missing"); if (!lost.isEmpty()) System.exit(1);
    }
}
