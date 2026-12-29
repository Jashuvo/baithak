package androidx.test.runner.lifecycle;

/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class ActivityLifecycleMonitorRegistry { private static ActivityLifecycleMonitor m; public static ActivityLifecycleMonitor getInstance() { return m; } public static void registerInstance(ActivityLifecycleMonitor x) { m = x; } }
