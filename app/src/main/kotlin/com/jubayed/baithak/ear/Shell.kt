package com.jubayed.baithak.ear

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Application
import android.app.Instrumentation
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Looper
import android.os.Process
import java.util.concurrent.TimeUnit

/**
 * What a program started by the phone's shell needs before Android's own classes will work in it, since it is not
 * an app. After scrcpy's Workarounds and FakeContext (Genymobile, Apache License 2.0); see NOTICE.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
internal object Shell {
    private lateinit var thread: Any
    private lateinit var threadClass: Class<*>
    lateinit var context: Context private set

    /** The main thread's looper first: an ActivityThread cannot be made without one. */
    fun ready() {
        @Suppress("DEPRECATION") Looper.prepare()
        Looper::class.java.getDeclaredField("sMainLooper").apply { isAccessible = true }.set(null, Looper.myLooper())
        threadClass = Class.forName("android.app.ActivityThread")
        thread = threadClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        field("sCurrentActivityThread", thread); field("mSystemThread", true)
        // Each of these helps on some phones and is not there on others.
        runCatching {
            val c = Class.forName("android.app.ConfigurationController").getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal")).apply { isAccessible = true }
            field("mConfigurationController", c.newInstance(thread))
        }
        runCatching {
            val bind = Class.forName("android.app.ActivityThread\$AppBindData"); val b = bind.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            bind.getDeclaredField("appInfo").apply { isAccessible = true }.set(b, ApplicationInfo().apply { packageName = PACKAGE })
            field("mBoundApplication", b)
        }
        context = AsShell(threadClass.getDeclaredMethod("getSystemContext").invoke(thread) as Context)
        runCatching { field("mInitialApplication", Instrumentation.newApplication(Application::class.java, context)) }
    }

    private fun field(name: String, value: Any?) = threadClass.getDeclaredField(name).apply { isAccessible = true }.set(thread, value)

    private const val PACKAGE = "com.android.shell"

    private class AsShell(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = PACKAGE
        override fun getOpPackageName() = PACKAGE
        @TargetApi(Build.VERSION_CODES.S) override fun getAttributionSource(): AttributionSource = AttributionSource.Builder(Process.SHELL_UID).setPackageName(PACKAGE).build()
        override fun getApplicationContext(): Context = this
        override fun createPackageContext(name: String?, flags: Int): Context = this
        @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) override fun getDeviceId() = 0
    }

    /** Runs one of the phone's own commands: its exit code (-1 when it took too long) and what it printed. */
    fun run(vararg command: String, seconds: Long = 10): Pair<Int, String> = try {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start(); p.outputStream.close()
        val out = StringBuilder(); val reader = kotlin.concurrent.thread(isDaemon = true) { runCatching { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }
        if (p.waitFor(seconds, TimeUnit.SECONDS)) { reader.join(500); p.exitValue() to out.toString().trim() } else { p.destroyForcibly(); -1 to out.toString().trim() }
    } catch (e: Exception) { -1 to (e.message ?: "$e") }
}
