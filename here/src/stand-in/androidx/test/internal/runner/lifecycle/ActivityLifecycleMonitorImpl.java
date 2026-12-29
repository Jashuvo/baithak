package androidx.test.internal.runner.lifecycle;
import android.app.*;import android.content.*;import java.util.*;import androidx.test.runner.lifecycle.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
  private final Map<Activity, Stage> at = new WeakHashMap<>(); private final List<ActivityLifecycleCallback> told = new ArrayList<>();
  public ActivityLifecycleMonitorImpl() { }
  public void addLifecycleCallback(ActivityLifecycleCallback c) { told.add(c); }
  public void removeLifecycleCallback(ActivityLifecycleCallback c) { told.remove(c); }
  public Stage getLifecycleStageOf(Activity a) { return at.get(a); }
  public Collection<Activity> getActivitiesInStage(Stage s) { List<Activity> l = new ArrayList<>(); for (Map.Entry<Activity, Stage> e : at.entrySet()) if (e.getValue() == s) l.add(e.getKey()); return l; }
  public void signalLifecycleChange(Stage s, Activity a) { at.put(a, s); for (ActivityLifecycleCallback c : new ArrayList<>(told)) c.onActivityLifecycleChanged(a, s); }
}
