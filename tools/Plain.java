import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Writes out, as ordinary classes, the lambdas and string joins that Java leaves to its virtual machine and that
 * Android has none of. Google's d8 does this in a usual build; this does it where there is no d8.
 *   java -cp asm.jar:asm-tree.jar Plain.java in.jar out.jar
 */
public class Plain implements Opcodes {
    static final Map<String, byte[]> made = new LinkedHashMap<>();
    static int lambdas, joins;

    public static void main(String[] a) throws Exception {
        try (ZipFile in = new ZipFile(a[0]); ZipOutputStream out = new ZipOutputStream(new FileOutputStream(a[1]))) {
            for (var e : Collections.list(in.entries())) {
                if (e.isDirectory()) continue;
                byte[] b = in.getInputStream(e).readAllBytes();
                if (e.getName().endsWith(".class")) b = one(b);
                out.putNextEntry(new ZipEntry(e.getName())); out.write(b); out.closeEntry();
            }
            for (var m : made.entrySet()) { out.putNextEntry(new ZipEntry(m.getKey() + ".class")); out.write(m.getValue()); out.closeEntry(); }
        }
        for (String m : opened) if (known.get(m).size() > 1) System.out.println("opened, and there under the same name elsewhere: " + m + " " + known.get(m));
        System.out.println(lambdas + " lambdas and " + joins + " string joins written out");
    }

    static byte[] one(byte[] b) {
        ClassNode c = new ClassNode(); new ClassReader(b).accept(c, 0); boolean changed = false; int n = 0; Set<String> open = new HashSet<>(); List<MethodNode> more = new ArrayList<>();
        for (MethodNode m : c.methods) for (AbstractInsnNode i : m.instructions.toArray()) {
            if (!(i instanceof InvokeDynamicInsnNode d)) continue;
            switch (d.bsm.getOwner()) {
                case "java/lang/invoke/LambdaMetafactory" -> { m.instructions.set(d, lambda(c, d, n++, open)); lambdas++; }
                case "java/lang/invoke/StringConcatFactory" -> { MethodNode j = join(d, more.size()); more.add(j); m.instructions.set(d, new MethodInsnNode(INVOKESTATIC, c.name, j.name, j.desc, (c.access & ACC_INTERFACE) != 0)); joins++; }
                default -> throw new IllegalStateException("not known here: " + d.bsm + " in " + c.name);
            }
            changed = true;
        }
        c.methods.addAll(more);
        // A lambda's body is private to its class; the new class has to reach it.
        for (MethodNode m : c.methods) if (open.contains(m.name + m.desc)) m.access = m.access & ~(ACC_PRIVATE | ACC_PROTECTED) | ACC_PUBLIC;
        if (c.version > V1_8) { older(c); changed = true; }
        if (!changed) return b;
        ClassWriter w = new ClassWriter(0); c.accept(w); return w.toByteArray();
    }

    /** Newer Java lets a class and the ones inside it use each other's private parts, and calls private methods like any other. Android's older format has neither, so they are opened to the package. */
    static void older(ClassNode c) {
        c.version = V1_8; c.nestHostClass = null; c.nestMembers = null; c.permittedSubclasses = null;
        for (FieldNode f : c.fields) f.access &= ~ACC_PRIVATE;
        for (MethodNode m : c.methods) if ((m.access & ACC_PRIVATE) != 0) {
            if ((c.access & ACC_INTERFACE) != 0) throw new IllegalStateException("a private method in an interface: " + c.name + "." + m.name);
            m.access &= ~ACC_PRIVATE; if ((m.access & ACC_STATIC) == 0 && !m.name.equals("<init>")) { m.access |= ACC_FINAL; opened.add(m.name + m.desc); }
        }
        for (MethodNode m : c.methods) known.computeIfAbsent(m.name + m.desc, k -> new ArrayList<>()).add(c.name);
    }
    static final Set<String> opened = new HashSet<>(); static final Map<String, List<String>> known = new HashMap<>();

    static MethodInsnNode lambda(ClassNode host, InvokeDynamicInsnNode d, int n, Set<String> open) {
        Type face = Type.getReturnType(d.desc); Type[] held = Type.getArgumentTypes(d.desc); String name = host.name + "$plain" + n;
        Type raw = (Type) d.bsmArgs[0]; Handle to = (Handle) d.bsmArgs[1]; Type real = (Type) d.bsmArgs[2]; List<String> faces = new ArrayList<>(List.of(face.getInternalName())); List<Type> bridges = new ArrayList<>();
        if (d.bsm.getName().equals("altMetafactory")) {
            int flags = (Integer) d.bsmArgs[3], at = 4;
            if ((flags & 1) != 0) faces.add("java/io/Serializable");
            if ((flags & 2) != 0) { int k = (Integer) d.bsmArgs[at++]; while (k-- > 0) faces.add(((Type) d.bsmArgs[at++]).getInternalName()); }
            if ((flags & 4) != 0) { int k = (Integer) d.bsmArgs[at++]; while (k-- > 0) bridges.add((Type) d.bsmArgs[at++]); }
        }
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS); w.visit(V1_8, ACC_PUBLIC | ACC_FINAL | ACC_SYNTHETIC | ACC_SUPER, name, null, "java/lang/Object", faces.stream().distinct().toArray(String[]::new));
        for (int i = 0; i < held.length; i++) w.visitField(ACC_PRIVATE | ACC_FINAL, "h" + i, held[i].getDescriptor(), null, null);
        MethodVisitor v = w.visitMethod(ACC_PUBLIC, "<init>", Type.getMethodDescriptor(Type.VOID_TYPE, held), null, null); v.visitCode(); v.visitVarInsn(ALOAD, 0); v.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        for (int i = 0, s = 1; i < held.length; s += held[i++].getSize()) { v.visitVarInsn(ALOAD, 0); v.visitVarInsn(held[i].getOpcode(ILOAD), s); v.visitFieldInsn(PUTFIELD, name, "h" + i, held[i].getDescriptor()); }
        v.visitInsn(RETURN); v.visitMaxs(0, 0); v.visitEnd();
        // The maker takes the place of the instruction, with the same arguments and the same result.
        v = w.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", d.desc, null, null); v.visitCode(); v.visitTypeInsn(NEW, name); v.visitInsn(DUP); for (int i = 0, s = 0; i < held.length; s += held[i++].getSize()) v.visitVarInsn(held[i].getOpcode(ILOAD), s); v.visitMethodInsn(INVOKESPECIAL, name, "<init>", Type.getMethodDescriptor(Type.VOID_TYPE, held), false); v.visitInsn(ARETURN); v.visitMaxs(0, 0); v.visitEnd();
        Set<String> done = new HashSet<>(); bridges.add(0, raw);
        for (Type t : bridges) if (done.add(t.getDescriptor())) body(w, name, d.name, t, real, held, to);
        w.visitEnd(); made.put(name, w.toByteArray());
        if (to.getOwner().equals(host.name)) open.add(to.getName() + to.getDesc());
        return new MethodInsnNode(INVOKESTATIC, name, "make", d.desc, false);
    }

    static void body(ClassWriter w, String self, String name, Type raw, Type real, Type[] held, Handle to) {
        MethodVisitor v = w.visitMethod(ACC_PUBLIC, name, raw.getDescriptor(), null, null); v.visitCode(); int tag = to.getTag(); boolean fresh = tag == H_NEWINVOKESPECIAL;
        if (fresh) { v.visitTypeInsn(NEW, to.getOwner()); v.visitInsn(DUP); }
        List<Type> want = new ArrayList<>(); if (tag != H_INVOKESTATIC && !fresh) want.add(Type.getObjectType(to.getOwner())); want.addAll(List.of(Type.getArgumentTypes(to.getDesc())));
        int k = 0; for (int i = 0; i < held.length; i++) { v.visitVarInsn(ALOAD, 0); v.visitFieldInsn(GETFIELD, self, "h" + i, held[i].getDescriptor()); k++; }
        Type[] given = raw.getArgumentTypes(), as = real.getArgumentTypes(); for (int i = 0, s = 1; i < given.length; s += given[i++].getSize()) { v.visitVarInsn(given[i].getOpcode(ILOAD), s); turn(v, given[i], as[i]); turn(v, as[i], want.get(k++)); }
        int op = switch (tag) { case H_INVOKESTATIC -> INVOKESTATIC; case H_NEWINVOKESPECIAL -> INVOKESPECIAL; case H_INVOKEINTERFACE -> INVOKEINTERFACE; default -> INVOKEVIRTUAL; };
        v.visitMethodInsn(op, to.getOwner(), to.getName(), to.getDesc(), to.isInterface());
        Type got = fresh ? Type.getObjectType(to.getOwner()) : Type.getReturnType(to.getDesc()), out = raw.getReturnType();
        if (out == Type.VOID_TYPE) { if (got != Type.VOID_TYPE) v.visitInsn(got.getSize() == 2 ? POP2 : POP); } else turn(v, got, out);
        v.visitInsn(out.getOpcode(IRETURN)); v.visitMaxs(0, 0); v.visitEnd();
    }

    static final Map<Integer, String> BOX = Map.of(Type.BOOLEAN, "Boolean", Type.CHAR, "Character", Type.BYTE, "Byte", Type.SHORT, "Short", Type.INT, "Integer", Type.LONG, "Long", Type.FLOAT, "Float", Type.DOUBLE, "Double");
    static boolean plain(Type t) { return t.getSort() < Type.ARRAY; }
    static void turn(MethodVisitor v, Type a, Type b) {
        if (a.equals(b)) return;
        if (plain(a) && !plain(b)) { String x = "java/lang/" + BOX.get(a.getSort()); v.visitMethodInsn(INVOKESTATIC, x, "valueOf", "(" + a.getDescriptor() + ")L" + x + ";", false); }
        else if (!plain(a) && plain(b)) { String x = "java/lang/" + BOX.get(b.getSort()); if (!a.getInternalName().equals(x)) v.visitTypeInsn(CHECKCAST, x); v.visitMethodInsn(INVOKEVIRTUAL, x, b.getClassName() + "Value", "()" + b.getDescriptor(), false); }
        else if (plain(a)) { if (a.getSort() <= Type.INT && b.getSort() == Type.LONG) v.visitInsn(I2L); else if (a.getSort() > Type.INT || b.getSort() > Type.INT) throw new IllegalStateException(a + " to " + b); }
        else if (!b.getInternalName().equals("java/lang/Object")) v.visitTypeInsn(CHECKCAST, b.getInternalName());
    }

    static MethodNode join(InvokeDynamicInsnNode d, int n) {
        MethodNode m = new MethodNode(ACC_PUBLIC | ACC_STATIC | ACC_SYNTHETIC, "join$plain" + n, d.desc, null, null); Type[] a = Type.getArgumentTypes(d.desc); String sb = "java/lang/StringBuilder"; int size = 0; for (Type t : a) size += t.getSize();
        String recipe = d.bsm.getName().equals("makeConcat") ? "\1".repeat(a.length) : (String) d.bsmArgs[0]; m.visitTypeInsn(NEW, sb); m.visitInsn(DUP); m.visitMethodInsn(INVOKESPECIAL, sb, "<init>", "()V", false); int i = 0, s = 0, k = 1; StringBuilder text = new StringBuilder();
        for (char ch : (recipe + "\0").toCharArray()) {
            if (ch != '\1' && ch != '\2' && ch != '\0') { text.append(ch); continue; }
            if (text.length() > 0) { m.visitLdcInsn(text.toString()); m.visitMethodInsn(INVOKEVIRTUAL, sb, "append", "(Ljava/lang/String;)L" + sb + ";", false); text.setLength(0); }
            if (ch == '\1') { Type t = a[i++]; m.visitVarInsn(t.getOpcode(ILOAD), s); s += t.getSize(); String as = t.getSort() == Type.BYTE || t.getSort() == Type.SHORT ? "I" : plain(t) ? t.getDescriptor() : t.getDescriptor().equals("Ljava/lang/String;") ? t.getDescriptor() : "Ljava/lang/Object;"; m.visitMethodInsn(INVOKEVIRTUAL, sb, "append", "(" + as + ")L" + sb + ";", false); }
            else if (ch == '\2') { m.visitLdcInsn(d.bsmArgs[k++].toString()); m.visitMethodInsn(INVOKEVIRTUAL, sb, "append", "(Ljava/lang/String;)L" + sb + ";", false); }
        }
        m.visitMethodInsn(INVOKEVIRTUAL, sb, "toString", "()Ljava/lang/String;", false); m.visitInsn(ARETURN); m.maxStack = 4; m.maxLocals = size; return m;
    }
}
