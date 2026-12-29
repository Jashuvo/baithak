package androidx.test.runner.lifecycle;
import android.app.*;import android.content.*;import java.util.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public interface ActivityLifecycleMonitor { void addLifecycleCallback(ActivityLifecycleCallback c); void removeLifecycleCallback(ActivityLifecycleCallback c); Stage getLifecycleStageOf(Activity a); Collection<Activity> getActivitiesInStage(Stage s); }
