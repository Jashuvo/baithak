package androidx.test.espresso;

/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public interface IdlingResource { String getName(); boolean isIdleNow(); void registerIdleTransitionCallback(ResourceCallback c); interface ResourceCallback { void onTransitionToIdle(); } }
