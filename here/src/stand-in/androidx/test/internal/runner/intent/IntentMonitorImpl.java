package androidx.test.internal.runner.intent;
import android.app.*;import android.content.*;import java.util.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class IntentMonitorImpl implements androidx.test.runner.intent.IntentMonitor { public IntentMonitorImpl() { } public void signalIntent(Intent i) { } }
