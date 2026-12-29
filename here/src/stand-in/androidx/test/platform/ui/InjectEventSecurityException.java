package androidx.test.platform.ui;

/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class InjectEventSecurityException extends Exception { public InjectEventSecurityException(String s) { super(s); } public InjectEventSecurityException(Throwable t) { super(t); } public InjectEventSecurityException(String s, Throwable t) { super(s, t); } }
