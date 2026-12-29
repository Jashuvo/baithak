package androidx.test.espresso;
import android.app.*;import android.content.*;import java.util.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class IdlingRegistry { private static final IdlingRegistry I = new IdlingRegistry(); public static IdlingRegistry getInstance() { return I; } public Collection<IdlingResource> getResources() { return Collections.emptyList(); } public Collection<android.os.Looper> getLoopers() { return Collections.emptyList(); } }
