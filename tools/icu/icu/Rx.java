package icu;
final class Rx { static { System.load(System.getProperty("rx")); }
  static native long open(String p, int flags); static native long matcher(long p); static native void text(long m, String s); static native void free(long m); static native boolean go(long m, int how, int at, int[] to); static native int groups(long m); static native void set(long m, int from, int to, boolean anchor, boolean clear); static native int named(long m, String n);
  static final java.lang.ref.Cleaner CLEANER = java.lang.ref.Cleaner.create(); }
