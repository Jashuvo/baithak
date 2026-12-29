package androidx.test.internal.runner.lifecycle;
import android.app.*;import android.content.*;import java.util.*;import androidx.test.runner.lifecycle.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class ApplicationLifecycleMonitorImpl implements ApplicationLifecycleMonitor { public ApplicationLifecycleMonitorImpl() { } public void signalLifecycleChange(Application a, ApplicationStage s) { } }
