package androidx.test.runner.intent;

/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class IntentStubberRegistry { public static boolean isLoaded() { return false; } public static IntentStubber getInstance() { return null; } }
