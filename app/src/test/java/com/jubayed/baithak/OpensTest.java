package com.jubayed.baithak;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

/**
 * Opens the app knowing nothing of its insides, only what Android knows: the manifest. So it can be run on the packed
 * and shrunk classes as well (tools/opens.sh), where a class that is missing or renamed shows itself.
 * Written in Java, since the packed app has only the parts of Kotlin that it needs.
 */
@RunWith(RobolectricTestRunner.class)
public class OpensTest {
    private final Context app = RuntimeEnvironment.getApplication();

    /** Android makes the providers before anything else of the app runs. What the manifest names and cannot be made ends the app right there. */
    @Test public void whatTheManifestNamesIsThere() throws Exception {
        PackageInfo p = app.getPackageManager().getPackageInfo(app.getPackageName(), PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.MATCH_DISABLED_COMPONENTS);
        assertTrue(app.getClass().getName(), app.getClass().getName().equals("com.jubayed.baithak.App"));
        List<ComponentInfo> all = new ArrayList<>(); for (ComponentInfo[] some : new ComponentInfo[][] {p.providers, p.activities, p.services, p.receivers}) { assertNotNull(some); all.addAll(List.of(some)); }
        assertTrue(all.size() + " parts", all.size() >= 9);
        for (ComponentInfo c : all) {
            Object made = Class.forName(c.name, false, app.getClassLoader()).getDeclaredConstructor().newInstance();
            if (c instanceof ProviderInfo) ((ContentProvider) made).attachInfo(app, (ProviderInfo) c);
            System.out.println("made " + c.name);
        }
    }

    private ActivityController<? extends Activity> open;
    private void calm(int ms) throws Exception { for (int i = 0; i < 6; i++) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms / 6)); Thread.sleep(15); } }
    private View root() { return open.get().getWindow().getDecorView(); }
    private void draw() { View v = root(); v.draw(new Canvas(Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888))); }
    private void start(Bundled with) throws Exception {
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo(); m.totalMem = 12L << 30; m.availMem = 6L << 30; shadowOf(app.getSystemService(android.app.ActivityManager.class)).setMemoryInfo(m); // as much as the phone it is made for
        Intent i = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName()); assertNotNull(i);
        @SuppressWarnings("unchecked") Class<? extends Activity> c = (Class<? extends Activity>) Class.forName(i.getComponent().getClassName(), true, app.getClassLoader());
        open = Robolectric.buildActivity(c, i); if (with == null) open.setup(); else open.create(with.b).start().restoreInstanceState(with.b).postCreate(with.b).resume().visible().topActivityResumed(true);
        calm(900); draw(); assertTrue("a page is there", count(root()) > 6);
    }
    private static class Bundled { final android.os.Bundle b = new android.os.Bundle(); }
    private int count(View v) { int n = 1; if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) n += count(((ViewGroup) v).getChildAt(i)); return n; }
    private void words(View v, StringBuilder out) { if (!v.isShown()) return; if (v instanceof android.widget.TextView) out.append(((android.widget.TextView) v).getText()).append(" | "); if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) words(((ViewGroup) v).getChildAt(i), out); }
    private void pressable(View v, List<View> out) { if (!v.isShown() || v.getAlpha() == 0f) return; Rect r = new Rect(); if ((v.isClickable() || v.isLongClickable()) && v.isEnabled() && v.getGlobalVisibleRect(r) && r.width() > 8 && r.height() > 8) out.add(v); if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) pressable(((ViewGroup) v).getChildAt(i), out); }

    /** A phone where it was never opened. */
    @Test public void aNewPhone() throws Exception { start(null); System.out.println(said()); wander(1, 60); }

    /** A phone with calls on it, kept by a run of the app's own tests: -Dbaithak.kept=baithak.db */
    @Test public void withCalls() throws Exception {
        String kept = System.getProperty("baithak.kept"); org.junit.Assume.assumeTrue(kept != null); File db = app.getDatabasePath("baithak.db"); db.getParentFile().mkdirs(); Files.copy(new File(kept).toPath(), db.toPath());
        start(null); System.out.println(said()); for (int s = 2; s < 5; s++) wander(s, 160);
    }

    /** What the app keeps for its page of figures says what went wrong, and in which line. */
    private String wrong() throws Exception { StringBuilder b = new StringBuilder(); File[] l = new File(app.getDataDir(), "shared_prefs").listFiles(); if (l != null) for (File f : l) for (String x : Files.readAllLines(f.toPath())) if (x.contains("Exception") || x.contains("Error")) b.append(x.trim()).append('\n'); return b.toString(); }

    private void bring(String from) throws Exception { bring(from, List.of()); }
    private void bring(String from, List<String> not) throws Exception {
        java.nio.file.Path a = new File(from).toPath(), b = app.getDataDir().toPath();
        try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(a)) { for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) all::iterator) { boolean left = false; for (String x : not) left |= a.relativize(p).startsWith(x); if (left) continue; java.nio.file.Path to = b.resolve(a.relativize(p).toString()); if (Files.isSymbolicLink(p)) { Files.deleteIfExists(to); Files.createSymbolicLink(to, p.toRealPath()); } else if (Files.isDirectory(p)) Files.createDirectories(to); else Files.copy(p, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING); } }
    }

    /** The phone as the version before left it: its calls, its choices and its speech model. -Dbaithak.before=folder with databases, shared_prefs and files */
    @Test public void afterTheUpdate() throws Exception {
        String before = System.getProperty("baithak.before"); org.junit.Assume.assumeTrue(before != null); bring(before);
        start(null); System.out.println(said()); wander(7, 120);
    }

    /** A call that is over and still to be written: the service that Android is asked to start does it all, with the packed classes. -Dbaithak.over=folder, and the speech model in it */
    @Test public void aCallIsWritten() throws Exception {
        String over = System.getProperty("baithak.over"); org.junit.Assume.assumeTrue(over != null); bring(over); start(null); System.out.println(said());
        Intent i; int n = 0; while ((i = shadowOf((android.app.Application) app).getNextStartedService()) != null) { @SuppressWarnings("unchecked") Class<? extends android.app.Service> c = (Class<? extends android.app.Service>) Class.forName(i.getComponent().getClassName(), true, app.getClassLoader()); System.out.println("asked for " + c.getName() + " " + i.getAction()); Robolectric.buildService(c, i).create().startCommand(0, ++n); }
        assertTrue("nothing was started", n > 0); long end = System.nanoTime() + 100_000_000_000L; String s;
        do { calm(300); s = said(); if (System.nanoTime() > end) fail("still: " + s + "\n" + wrong()); } while (s.contains("Waiting ") || s.contains("Writing") || s.contains("Making the notes") || s.contains("Telling the voices"));
        draw(); System.out.println(s); View row = named(root(), "Team"); while (row != null && !row.hasOnClickListeners()) row = row.getParent() instanceof View ? (View) row.getParent() : null; assertNotNull("the call is not in the list: " + s, row);
        row.performClick(); calm(900); draw(); s = said(); System.out.println("the page of the call: " + s); assertTrue("not a page with notes and what was said: " + s + "\n" + wrong(), s.contains("Transcript") && s.contains("Notes") && !s.contains("went wrong") && wrong().isEmpty()); wander(9, 60);
    }

    /** Calls that wait for their notes, as a version that was stopped left them: opening the app is enough, and every one of them is finished. -Dbaithak.left=folder with databases, and in them only calls that wait */
    @Test public void whatWaitedIsFinished() throws Exception {
        String left = System.getProperty("baithak.left"); org.junit.Assume.assumeTrue(left != null); bring(left); start(null); System.out.println(said()); long end = System.nanoTime() + 90_000_000_000L; String s; int n = 0;
        do {
            Intent i; while ((i = shadowOf((android.app.Application) app).getNextStartedService()) != null) { @SuppressWarnings("unchecked") Class<? extends android.app.Service> c = (Class<? extends android.app.Service>) Class.forName(i.getComponent().getClassName(), true, app.getClassLoader()); System.out.println("asked for " + c.getName() + " " + i.getAction()); Robolectric.buildService(c, i).create().startCommand(0, ++n); }
            calm(300); s = said(); if (System.nanoTime() > end) fail("still: " + s + "\n" + wrong());
        } while (s.contains("the notes") || s.contains("Waiting for its notes") || s.contains("Waiting to be written"));
        draw(); System.out.println("in the end: " + s); assertTrue("a call has no notes: " + s + "\n" + wrong(), !s.contains("went wrong") && wrong().isEmpty());
        List<View> calls = new ArrayList<>(); for (String t : new String[] {"Planning group", "Release group"}) { for (int k = 0; k < 6 && named(root(), t) == null; k++) { drag(-.25f); calm(400); } View row = up(named(root(), t)); assertNotNull(t + " is not in the list: " + said(), row); row.performClick(); calm(900); draw(); String p = said(); System.out.println("the page of the call: " + p); assertTrue("not a page with notes: " + p, p.contains("Notes") && p.contains("Transcript") && !p.contains("went wrong") && p.length() > 200); open.get().onBackPressed(); calm(900); }
    }

    private View named(View v, String t) { if (!v.isShown()) return null; if (v instanceof android.widget.TextView && ((android.widget.TextView) v).getText().toString().equals(t) || t.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v; if (v instanceof ViewGroup) for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--) { View x = named(((ViewGroup) v).getChildAt(i), t); if (x != null) return x; } return null; }
    private View up(View v) { while (v != null && !v.hasOnClickListeners()) v = v.getParent() instanceof View ? (View) v.getParent() : null; return v; }
    private View button(View v, String t) { if (!v.isShown()) return null; if (v instanceof ViewGroup) for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--) { View x = button(((ViewGroup) v).getChildAt(i), t); if (x != null) return x; } if (v.getContentDescription() != null && (v.getContentDescription() + ",").startsWith(t + ",") || v instanceof android.widget.TextView && ((android.widget.TextView) v).getText().toString().equals(t)) return up(v); return null; }
    private void press(String t) throws Exception { View v = button(root(), t); assertNotNull("no " + t + " in " + said(), v); v.performClick(); calm(700); draw(); }

    /** A call on loudspeaker: from the plus to the page of the running call, the words as they come, a mark, a pause and the end. -Dbaithak.mic=what the microphone hears, 16 kHz; with -Dbaithak.over the speech model of that folder writes it down */
    @Test public void listening() throws Exception {
        String mic = System.getProperty("baithak.mic"), over = System.getProperty("baithak.over"); org.junit.Assume.assumeTrue(mic != null);
        if (over != null) bring(over, List.of("databases", "files/calls"));
        org.robolectric.shadows.ShadowLog.reset();
        java.nio.ShortBuffer heard = java.nio.ByteBuffer.wrap(Files.readAllBytes(new File(mic).toPath())).order(java.nio.ByteOrder.LITTLE_ENDIAN).position(44).slice().order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        org.robolectric.shadows.ShadowAudioRecord.setSource(new org.robolectric.shadows.ShadowAudioRecord.AudioRecordSource() {
            private int give(int n) { try { Thread.sleep(n / 16 / 2); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } if (heard.remaining() < n) heard.rewind(); return n; }
            @Override public int readInShortArray(short[] a, int at, int n, boolean wait) { give(n); heard.get(a, at, n); return n; }
        });
        shadowOf((android.app.Application) app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS);
        start(null); press("New"); press("Listen with the microphone"); Intent i = null; for (int n = 0; n < 20 && (i = shadowOf((android.app.Application) app).getNextStartedService()) == null; n++) { for (String t : new String[] {"Start", "Begin", "Listen", "Go on"}) if (button(root(), t) != null && n == 3) press(t); calm(200); }
        assertNotNull("nothing was started: " + said(), i); @SuppressWarnings("unchecked") Class<? extends android.app.Service> c = (Class<? extends android.app.Service>) Class.forName(i.getComponent().getClassName(), true, app.getClassLoader()); org.robolectric.android.controller.ServiceController<? extends android.app.Service> s = Robolectric.buildService(c, i).create().startCommand(0, 1); int k = 2; Intent m; System.out.println("asked for " + i.getAction()); while ((m = shadowOf((android.app.Application) app).getNextStartedService()) != null) { System.out.println("asked for " + m.getAction()); s.withIntent(m).startCommand(0, k++); }
        for (int n = 0; n < 20 && named(root(), "Stop") == null; n++) { calm(300); View l = named(root(), "Taking notes"); if (l != null) { while (!l.hasOnClickListeners()) l = (View) l.getParent(); l.performClick(); } }
        long end = System.nanoTime() + (over == null ? 2 : 30) * 1_000_000_000L; while (System.nanoTime() < end) { calm(300); draw(); } System.out.println("while it goes on: " + said()); for (org.robolectric.shadows.ShadowLog.LogItem l : org.robolectric.shadows.ShadowLog.getLogsForTag("Baithak")) System.out.println(l.msg + " " + l.throwable); press("Mark"); press("Pause"); while ((m = shadowOf((android.app.Application) app).getNextStartedService()) != null) { System.out.println("asked for " + m.getAction()); s.withIntent(m).startCommand(0, k++); calm(300); }
        calm(500); draw(); assertNotNull(said(), named(root(), "Go on")); press("Stop"); System.out.println("asked before the end: " + said()); press("Stop"); while ((m = shadowOf((android.app.Application) app).getNextStartedService()) != null) { System.out.println("asked for " + m.getAction()); s.withIntent(m).startCommand(0, k++); } for (int n = 0; n < 30; n++) calm(300); draw(); System.out.println("after it: " + said()); assertTrue(said(), named(root(), "Pause") == null && named(root(), "Go on") == null); wander(11, 40);
    }

    private String said() { StringBuilder b = new StringBuilder(); words(root(), b); return b.toString(); }

    /** Presses, swipes and goes back, here and there, the same way every time. Whatever goes wrong inside the app comes out of the calm() after it. */
    private void wander(int seed, int steps) throws Exception {
        Random r = new Random(seed); TreeSet<String> seen = new TreeSet<>(); String last = "";
        for (int n = 0; n < steps; n++) {
            Activity a = open.get(); if (a.isFinishing()) { open.pause().stop().destroy(); start(null); }
            List<View> all = new ArrayList<>(); pressable(root(), all); int x = r.nextInt(12);
            try {
                if (x == 0) { last = "back"; open.get().onBackPressed(); }
                else if (x == 1) { last = "swipe"; swipe(r); }
                else if (x == 2 && n % 3 == 0) { last = "put away and taken out"; Bundled b = new Bundled(); open.pause().stop().saveInstanceState(b.b).destroy(); start(b); }
                else if (!all.isEmpty()) { View v = all.get(r.nextInt(all.size())); StringBuilder w = new StringBuilder(); words(v, w); last = v.getClass().getSimpleName() + " " + v.getContentDescription() + " " + w; if (x == 3 && v.isLongClickable()) v.performLongClick(); else v.performClick(); }
                calm(n % 5 == 0 ? 40 : 600); draw(); seen.add(last);
            } catch (Throwable t) { throw new AssertionError("seed " + seed + ", step " + n + ", after: " + last, t); }
        }
        System.out.println(seen.size() + " different things done: " + String.join(" / ", seen).substring(0, Math.min(1500, String.join(" / ", seen).length())));
    }
    /** Draws the page up or down by a part of its height, in its middle. */
    private void drag(float by) {
        View v = root(); float x = v.getWidth() * .5f, y = v.getHeight() * .6f; long t = android.os.SystemClock.uptimeMillis();
        for (int i = 0; i <= 8; i++) { MotionEvent e = MotionEvent.obtain(t, t + i * 12, i == 0 ? MotionEvent.ACTION_DOWN : i == 8 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, x, y + v.getHeight() * by * i / 8, 0); v.dispatchTouchEvent(e); e.recycle(); }
    }
    private void swipe(Random r) {
        View v = root(); float x = v.getWidth() * (.2f + .6f * r.nextFloat()), y = v.getHeight() * (.3f + .5f * r.nextFloat()), dx = r.nextBoolean() ? 0 : (r.nextFloat() - .5f) * v.getWidth(), dy = dx != 0 ? 0 : (r.nextFloat() - .5f) * v.getHeight(); long t = android.os.SystemClock.uptimeMillis();
        for (int i = 0; i <= 8; i++) { MotionEvent e = MotionEvent.obtain(t, t + i * 12, i == 0 ? MotionEvent.ACTION_DOWN : i == 8 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE, x + dx * i / 8, y + dy * i / 8, 0); v.dispatchTouchEvent(e); e.recycle(); }
    }
}
