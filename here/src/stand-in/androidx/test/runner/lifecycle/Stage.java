package androidx.test.runner.lifecycle;

/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public enum Stage { PRE_ON_CREATE, CREATED, STARTED, RESUMED, PAUSED, STOPPED, RESTARTED, DESTROYED }
