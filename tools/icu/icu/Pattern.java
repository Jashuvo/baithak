package icu;
import java.util.*;
/** java.util.regex.Pattern as Android has it: on ICU. */
public final class Pattern implements java.io.Serializable {
  public static final int UNIX_LINES = 1, CASE_INSENSITIVE = 2, COMMENTS = 4, MULTILINE = 8, LITERAL = 16, DOTALL = 32, UNICODE_CASE = 64, CANON_EQ = 128, UNICODE_CHARACTER_CLASS = 256;
  private final String p; private final int f; final transient long at;
  private Pattern(String p, int f) { this.p = p; this.f = f; try { at = Rx.open((f & LITERAL) != 0 ? quote(p) : p, f & (UNIX_LINES | CASE_INSENSITIVE | COMMENTS | MULTILINE | DOTALL) | 512); } catch (IllegalArgumentException e) { throw new java.util.regex.PatternSyntaxException(e.getMessage(), p, -1); } }
  public static Pattern compile(String p) { return new Pattern(p, 0); } public static Pattern compile(String p, int f) { return new Pattern(p, f); }
  public String pattern() { return p; } public String toString() { return p; } public int flags() { return f; }
  public Matcher matcher(CharSequence s) { return new Matcher(this, s); }
  public static boolean matches(String p, CharSequence s) { return compile(p).matcher(s).matches(); }
  public static String quote(String s) { if (!s.contains("\\E")) return "\\Q" + s + "\\E"; return "\\Q" + s.replace("\\E", "\\E\\\\E\\Q") + "\\E"; }
  public String[] split(CharSequence s) { return split(s, 0); }
  public String[] split(CharSequence s, int limit) { ArrayList<String> out = new ArrayList<>(); Matcher m = matcher(s); int at = 0; while (m.find()) { if (limit > 0 && out.size() == limit - 1) break; if (at == 0 && m.start() == 0 && m.end() == 0) continue; out.add(s.subSequence(at, m.start()).toString()); at = m.end(); } if (at == 0 && out.isEmpty()) return new String[]{s.toString()}; out.add(s.subSequence(at, s.length()).toString()); int n = out.size(); if (limit == 0) while (n > 0 && out.get(n - 1).isEmpty()) n--; return out.subList(0, n).toArray(new String[0]); }
}
