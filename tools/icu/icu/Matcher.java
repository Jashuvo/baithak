package icu;
import java.util.regex.MatchResult;
/** java.util.regex.Matcher as Android has it: on ICU. */
public final class Matcher implements MatchResult {
  private Pattern p; private long m; private String s; private int[] g; private boolean ok, anchor = true, clear; private int from, to, put;
  Matcher(Pattern p, CharSequence s) { this.s = s.toString(); take(p); }
  private void take(Pattern p) { this.p = p; m = Rx.matcher(p.at); long x = m; Rx.CLEANER.register(this, () -> Rx.free(x)); g = new int[(Rx.groups(m) + 1) * 2]; reset(); }
  public Matcher reset() { return region(0, s.length(), true); } public Matcher reset(CharSequence x) { s = x.toString(); return reset(); }
  private Matcher region(int a, int b, boolean all) { from = a; to = b; ok = false; if (all) put = 0; Rx.text(m, s); Rx.set(m, a, b, anchor, clear); return this; }
  public Matcher region(int a, int b) { return region(a, b, true); }
  public Matcher usePattern(Pattern p) { int a = from, b = to; take(p); return region(a, b); } public Pattern pattern() { return p; }
  public Matcher useAnchoringBounds(boolean x) { anchor = x; Rx.set(m, from, to, anchor, clear); return this; } public Matcher useTransparentBounds(boolean x) { clear = x; Rx.set(m, from, to, anchor, clear); return this; }
  public boolean find() { return ok = Rx.go(m, 1, 0, g); }
  public boolean find(int at) { if (at < 0 || at > s.length()) throw new IndexOutOfBoundsException("start=" + at); region(0, s.length(), true); return ok = Rx.go(m, 0, at, g); }
  public boolean matches() { return ok = Rx.go(m, 2, 0, g); } public boolean lookingAt() { return ok = Rx.go(m, 3, 0, g); }
  private void need() { if (!ok) throw new IllegalStateException("No successful match so far"); }
  public int start() { return start(0); } public int end() { return end(0); } public String group() { return group(0); } public int groupCount() { return g.length / 2 - 1; }
  public int start(int i) { need(); return g[i * 2]; } public int end(int i) { need(); return g[i * 2 + 1]; } public String group(int i) { need(); if (i < 0 || i > groupCount()) throw new IndexOutOfBoundsException("No group " + i); return g[i * 2] < 0 ? null : s.substring(g[i * 2], g[i * 2 + 1]); }
  public String group(String n) { int i = Rx.named(m, n); if (i < 0) throw new IllegalArgumentException("No group with name <" + n + ">"); return group(i); }
  public int start(String n) { return start(Rx.named(m, n)); } public int end(String n) { return end(Rx.named(m, n)); }
  public MatchResult toMatchResult() { Matcher x = new Matcher(p, s); x.g = g.clone(); x.ok = ok; return x; }
  private void fill(StringBuilder b, String r) { for (int i = 0; i < r.length(); i++) { char c = r.charAt(i); if (c == '\\') { if (++i == r.length()) throw new IllegalArgumentException("character to be escaped is missing"); b.append(r.charAt(i)); } else if (c == '$') { if (++i == r.length()) throw new IllegalArgumentException("Illegal group reference: group index is missing"); char d = r.charAt(i); if (d == '{') { int e = r.indexOf('}', i); String x = group(r.substring(i + 1, e)); if (x != null) b.append(x); i = e; } else { if (d < '0' || d > '9') throw new IllegalArgumentException("Illegal group reference"); int n = d - '0'; while (i + 1 < r.length() && Character.isDigit(r.charAt(i + 1)) && n * 10 + r.charAt(i + 1) - '0' <= groupCount()) n = n * 10 + r.charAt(++i) - '0'; String x = group(n); if (x != null) b.append(x); } } else b.append(c); } }
  public Matcher appendReplacement(StringBuffer b, String r) { StringBuilder x = new StringBuilder(); appendReplacement(x, r); b.append(x); return this; } public StringBuffer appendTail(StringBuffer b) { return b.append(s, put, s.length()); }
  public Matcher appendReplacement(StringBuilder b, String r) { need(); b.append(s, put, start()); fill(b, r); put = end(); return this; } public StringBuilder appendTail(StringBuilder b) { return b.append(s, put, s.length()); }
  public String replaceAll(String r) { reset(); StringBuilder b = new StringBuilder(); while (find()) appendReplacement(b, r); return appendTail(b).toString(); }
  public String replaceFirst(String r) { reset(); StringBuilder b = new StringBuilder(); if (find()) appendReplacement(b, r); return appendTail(b).toString(); }
  public static String quoteReplacement(String s) { return java.util.regex.Matcher.quoteReplacement(s); }
}
