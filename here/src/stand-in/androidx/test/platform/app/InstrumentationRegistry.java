package androidx.test.platform.app;
import android.app.*;import android.content.*;import java.util.*;
/** The little that Robolectric asks of androidx.test, which is not on Maven Central. */
public final class InstrumentationRegistry { private static Instrumentation i; private static android.os.Bundle b; public static Instrumentation getInstrumentation() { return i; } public static android.os.Bundle getArguments() { return b; } public static void registerInstance(Instrumentation x, android.os.Bundle y) { i = x; b = y; } }
