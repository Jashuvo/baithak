package com.jubayed.baithak

import com.jubayed.baithak.ear.CallCopy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertNotNull

/** The helper reaches into Android by name. These names are looked up here in Android's real classes, so that a wrong one is found before a phone finds it. */
@RunWith(RobolectricTestRunner::class)
class EarTest {
    @Test fun theNamesAreThere() {
        val t = Class.forName("android.app.ActivityThread"); t.getDeclaredConstructor(); t.getDeclaredMethod("getSystemContext"); listOf("sCurrentActivityThread", "mSystemThread", "mConfigurationController", "mBoundApplication", "mInitialApplication").forEach { assertNotNull(t.getDeclaredField(it)) }
        Class.forName("android.app.ActivityThread\$AppBindData").getDeclaredField("appInfo"); Class.forName("android.app.ConfigurationController").getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"))
        android.os.Looper::class.java.getDeclaredField("sMainLooper"); android.media.AudioPlaybackConfiguration::class.java.getMethod("getClientUid"); android.media.AudioRecordingConfiguration::class.java.getMethod("getClientUid")
    }

    /** Builds the rule, the mix and the policy with Android's own code, up to handing it to the phone's sound service, which is not here. */
    @Test fun theCopyIsBuiltAsAndroidWantsIt() {
        val e = runCatching { CallCopy.arm(RuntimeEnvironment.getApplication()) }.exceptionOrNull(); println("arm: ${e ?: "accepted"} ${e?.cause ?: ""}")
        var x: Throwable? = e; while (x != null) { check(x !is NoSuchMethodException && x !is NoSuchFieldException && x !is ClassNotFoundException && x !is IllegalArgumentException) { "$x" }; x = x.cause }
    }
}
