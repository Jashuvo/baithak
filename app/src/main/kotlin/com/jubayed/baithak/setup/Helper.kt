package com.jubayed.baithak.setup

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.adb.AdbKey
import com.jubayed.baithak.core.adb.AdbLink
import com.jubayed.baithak.core.adb.NotPaired
import com.jubayed.baithak.core.adb.Pairing
import com.jubayed.baithak.core.adb.Tls
import com.jubayed.baithak.core.adb.WrongCode
import com.jubayed.baithak.core.wire.Callers
import com.jubayed.baithak.core.wire.EarLine
import com.jubayed.baithak.core.wire.EarWire
import com.jubayed.baithak.data.Prefs.Companion.hex
import com.jubayed.baithak.ear.Ear
import com.jubayed.baithak.ui.MainActivity
import com.jubayed.baithak.work.CallService
import org.conscrypt.Conscrypt
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Starts the helper that hears both sides of a call, with nothing but the phone itself: Android's own "Wireless
 * debugging" lets an app that was paired once run a command as the phone's shell, and one command is all it takes.
 */
class Helper(private val app: App) {
    /** What stands between the owner and a call being noted. */
    enum class Step { OLD_ANDROID, NOTIFICATIONS, DEVELOPER, WIRELESS, PAIR, START, READY }

    @Volatile var ear: EarLine.State? = null; private set
    /** True until the first look is over, so that a screen does not claim the helper is down before anyone has asked. */
    @Volatile var looking = true; private set
    /** What is being done now, or what went wrong last. */
    @Volatile var doing: Int? = null; private set
    @Volatile var wrong: String? = null; private set
    private val hand = Executors.newSingleThreadExecutor { Thread(it, "helper") }
    private val line get() = EarLine(app.prefs.port, app.prefs.secret)
    private val key by lazy { AdbKey.loadOrMake(File(app.filesDir, "adbkey")) }

    private object Own : Tls {
        private val provider by lazy { Conscrypt.newProvider() }
        override fun context(): SSLContext = SSLContext.getInstance("TLSv1.3", provider)
        override fun export(s: SSLSocket, label: String, length: Int): ByteArray = Conscrypt.exportKeyingMaterial(s, label, null, length)
    }

    private fun global(name: String) = Settings.Global.getInt(app.contentResolver, name, 0) == 1
    val developer get() = global(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)
    val wireless get() = global(WIRELESS)
    val secure get() = app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    val mayNotify get() = Build.VERSION.SDK_INT < 33 || app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val readsNames get() = Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners")?.contains(app.packageName + "/") == true

    val step: Step get() = when {
        Build.VERSION.SDK_INT < 34 -> Step.OLD_ANDROID
        ear != null -> Step.READY
        !mayNotify -> Step.NOTIFICATIONS
        !developer -> Step.DEVELOPER
        app.prefs.paired && (wireless || secure) -> Step.START
        !wireless -> Step.WIRELESS
        else -> Step.PAIR
    }

    /** Asks the helper how it is. [start]: and starts it, where that takes nothing from the owner. */
    fun look(start: Boolean = false) = hand.execute { see(); looking = false; App.changed(); if (start && if (ear == null) step == Step.START else old && app.prefs.paired && (wireless || secure)) begin() }
    /** Up, but from before the app was updated. It goes on hearing calls until the new one takes its place. */
    private val old get() = ear.let { it != null && it.version != EarWire.VERSION }
    private fun see(): Boolean { ear = if (Build.VERSION.SDK_INT < 34) null else line.state(); ear?.let { if (it.auto != app.prefs.auto) line.ask("auto ${app.prefs.auto}"); if (it.version >= 3 && it.rules != app.prefs.rules) line.ask("apps ${Callers.write(app.prefs.rules)}"); wrong = null }; return ear != null }
    fun auto(how: String) { app.prefs.auto = how; hand.execute { line.ask("auto $how"); see(); App.changed() } }

    /** What to do with calls from [pkg]; null: whatever is done with the others. */
    fun rule(pkg: String, how: String?) { app.prefs.rules = if (how == null) app.prefs.rules - pkg else app.prefs.rules + (pkg to how); app.prefs.unanswered(pkg, 0); hand.execute { see(); App.changed() } }

    private fun say(words: Int?, bad: String? = null) { doing = words; wrong = bad.takeIf { ear == null }; App.changed() }

    // Finding the phone's debugging service

    private val mine: Set<String> get() = runCatching { NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.map { it.hostAddress!!.substringBefore('%') }.toSet() }.getOrDefault(emptySet())

    /** Listens for the phone announcing [type] on the Wi-Fi, and gives the ports that are this phone's. */
    private inner class Announced(private val type: String, private val found: (Int) -> Unit) : NsdManager.DiscoveryListener, AutoCloseable {
        private val nsd = app.getSystemService(NsdManager::class.java); private var on = false
        init { runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, this) }.onFailure { Log.w(TAG, "nsd: $it") } }
        @Suppress("DEPRECATION")
        override fun onServiceFound(s: NsdServiceInfo) = resolve(s, 3)
        @Suppress("DEPRECATION")
        private fun resolve(s: NsdServiceInfo, tries: Int) { runCatching { nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onServiceResolved(r: NsdServiceInfo) { if (r.host?.hostAddress?.substringBefore('%') in mine) found(r.port) }
            override fun onResolveFailed(r: NsdServiceInfo, code: Int) { if (tries > 0) App.main.postDelayed({ resolve(s, tries - 1) }, 400) }
        }) } }
        override fun onDiscoveryStarted(t: String?) { on = true }
        override fun onServiceLost(s: NsdServiceInfo?) = Unit
        override fun onDiscoveryStopped(t: String?) = Unit
        override fun onStartDiscoveryFailed(t: String?, code: Int) { Log.w(TAG, "nsd: $code") }
        override fun onStopDiscoveryFailed(t: String?, code: Int) = Unit
        override fun close() { runCatching { nsd.stopServiceDiscovery(this) } }
    }

    /** Where nothing is announced (some routers and phones keep it quiet), the phone's own open doors are tried one by one. It takes about two seconds and never leaves the phone. */
    private fun doors(): List<Int> {
        val next = AtomicInteger(30_000); val open = ConcurrentHashMap.newKeySet<Int>(); val here = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        List(8) { thread(name = "doors") { while (true) { val p = next.getAndIncrement(); if (p > 61_000) break; if (p in app.prefs.port until app.prefs.port + EarWire.TRIES) continue; try { Socket().use { it.connect(InetSocketAddress(here, p), 200) }; open += p } catch (_: IOException) { } } } }.forEach { it.join() }
        return open.sorted()
    }

    // Pairing

    private var pairing: Announced? = null
    @Volatile private var pairPort = 0
    @Volatile private var missed = false

    /** Waits for the phone to show its pairing code. A service does the waiting, since Settings is in front meanwhile and Android stops what it cannot see. */
    fun waitForCode() { wrong = null; runCatching { app.startForegroundService(Intent(app, PairService::class.java)) }.onFailure { Log.w(TAG, "pair: $it") } }
    internal fun listen() { if (pairing == null) { pairPort = 0; missed = false; pairing = Announced("_adb-tls-pairing._tcp") { pairPort = it; missed = false; show() } } }
    internal fun stopListening() { pairing?.close(); pairing = null }
    private fun show() = app.getSystemService(NotificationManager::class.java).notify(PairService.ID, codeNote())

    /** Asks for the code in the notification itself: leaving Settings to type it would close it. */
    internal fun codeNote(): Notification {
        val reply = Notification.Action.Builder(null, app.getString(R.string.pair_enter), PendingIntent.getForegroundService(app, 7, Intent(app, PairService::class.java).setAction("code"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).addRemoteInput(RemoteInput.Builder("code").setLabel(app.getString(R.string.pair_hint)).build()).build()
        val text = doing?.let { app.getString(it) } ?: wrong ?: app.getString(if (missed) R.string.pair_wrong else if (pairPort == 0) R.string.pair_open else R.string.pair_type)
        return Notification.Builder(app, App.SETUP).setSmallIcon(R.drawable.ic_note).setColor(app.getColor(R.color.thread_0)).setContentTitle(app.getString(R.string.pair_title)).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setOngoing(true).setOnlyAlertOnce(pairPort == 0)
            .apply { if (pairPort != 0 && doing == null) addAction(reply); addAction(Notification.Action.Builder(null, app.getString(R.string.cancel), PendingIntent.getForegroundService(app, 8, Intent(app, PairService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()) }.build()
    }

    /** Pairs with the typed [typed] code and starts the helper. [then] hears whether that was all. */
    internal fun code(typed: String, then: (Boolean) -> Unit) = hand.execute {
        val code = typed.filter(Char::isDigit); val port = pairPort
        if (code.length != 6 || port == 0) { missed = true; show(); then(false); return@execute }
        say(R.string.doing_pair); show()
        var up = false
        try {
            Pairing(Own, key, NAME).pair("127.0.0.1", port, code); app.prefs.paired = true; up = begin()
        } catch (e: WrongCode) { missed = true; say(null) } catch (e: Exception) { Log.w(TAG, "pairing", e); say(null, app.getString(R.string.wrong_pair, e.message ?: "$e")) }
        show(); then(app.prefs.paired)
        if (up) App.main.post { android.widget.Toast.makeText(app, R.string.state_ready, android.widget.Toast.LENGTH_LONG).show() }
    }

    // Starting

    fun start() = hand.execute { begin() }

    /** Starts the helper if it is not up. True when it is up at the end. */
    private fun begin(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        // An older helper is replaced, but not in the middle of a call.
        if (see() && (!old || ear!!.now != null)) { say(null); return true }
        say(R.string.doing_find)
        if (!wireless && secure) { app.prefs.wirelessOurs = Settings.Global.putInt(app.contentResolver, WIRELESS, 1); Thread.sleep(1_500) }
        val link = try { reach() } catch (e: NotPaired) { app.prefs.paired = false; say(null, app.getString(R.string.wrong_forgot)); return false }
        if (link == null) { say(null, app.getString(if (wireless) R.string.wrong_find else R.string.wrong_wifi)); return false }
        return link.use { l ->
            try { launch(l) } catch (e: Exception) { Log.w(TAG, "launch", e); say(null, app.getString(R.string.wrong_start, e.message ?: "$e")); false }
        }
    }

    /** A line to the phone's shell: by what the phone announces, else by trying its doors. */
    private fun reach(): AdbLink? {
        val tried = HashSet<Int>(); var refused: NotPaired? = null
        fun knock(p: Int): AdbLink? { if (!tried.add(p)) return null; return try { AdbLink.open("127.0.0.1", p, Own, key, NAME, 4_000).let { if (it.isShell()) it else { it.close(); null } } } catch (e: NotPaired) { refused = e; null } catch (e: Exception) { null } }
        val heard = java.util.concurrent.LinkedBlockingQueue<Int>()
        Announced("_adb-tls-connect._tcp") { heard += it }.use { val until = SystemClock.elapsedRealtime() + 6_000; while (true) { val left = until - SystemClock.elapsedRealtime(); if (left <= 0) break; val p = heard.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS) ?: break; knock(p)?.let { return it } } }
        for (p in listOf(5555) + doors()) knock(p)?.let { return it }
        refused?.let { throw it }
        return null
    }

    private fun launch(l: AdbLink): Boolean {
        say(R.string.doing_start); val pkg = app.packageName
        fun sh(c: String) = l.run("$c 2>&1").trim().also { if (it.isNotEmpty()) Log.i(TAG, "$c -> ${it.lines().first()}") }
        // Each of these may be refused by a phone maker's own rules, and none of them is needed for the first call.
        sh("pm grant $pkg ${Manifest.permission.WRITE_SECURE_SETTINGS}")
        if (Build.VERSION.SDK_INT >= 33) sh("pm grant $pkg ${Manifest.permission.POST_NOTIFICATIONS}")
        sh("cmd notification allow_listener $pkg/$pkg.work.Names"); sh("cmd deviceidle whitelist +$pkg"); sh("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow")
        // With USB debugging on, losing Wi-Fi no longer ends what the shell has started.
        sh("settings put global adb_enabled 1")
        sh("mkdir -p ${Ear.HOME} && chmod 700 ${Ear.HOME}")
        l.push(app.prefs.secret.hex().byteInputStream(), "${Ear.HOME}/secret"); sh("chmod 600 ${Ear.HOME}/secret")
        l.run(start(pkg, app.prefs.port))
        repeat(24) { Thread.sleep(250); if (see() && !old) { settle(l); say(null); app.prefs.welcomed = true; plan(app); CallService.start(app, CallService.WORK); return true } }
        throw IOException(sh("tail -n 4 ${Ear.HOME}/log").ifEmpty { "no answer" })
    }

    /** Wireless debugging goes off again when this app switched it on: the helper no longer needs it. */
    private fun settle(l: AdbLink) { if (app.prefs.wirelessOurs && l.run("settings get global adb_enabled").trim() == "1") { app.prefs.wirelessOurs = false; runCatching { l.run("settings put global $WIRELESS 0", 2_000) } } }

    /** A call is up and nobody is there to note it: said once per call, not in silence. */
    fun missed() = hand.execute {
        if (Build.VERSION.SDK_INT < 34 || !app.prefs.welcomed || app.prefs.auto == "off" || see()) return@execute
        val open = PendingIntent.getActivity(app, 9, Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("setup", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        app.getSystemService(NotificationManager::class.java).notify(MISSED_ID, Notification.Builder(app, App.CALL).setSmallIcon(R.drawable.ic_note).setColor(app.getColor(R.color.thread_0)).setContentTitle(app.getString(R.string.missed_title)).setContentText(app.getString(R.string.missed_text)).setAutoCancel(true).setContentIntent(open).setTimeoutAfter(3_600_000).build())
    }

    /** For the job that brings the helper back after a restart of the phone. */
    internal fun revive(then: (Boolean) -> Unit) = hand.execute { then(see() && !old || app.prefs.paired && secure && begin()) }

    companion object {
        private const val TAG = "Baithak"; private const val NAME = "Baithak"; private const val WIRELESS = "adb_wifi_enabled"
        private const val MISSED_ID = 4

        /** The one command. The class is this app's own, so there is nothing to copy onto the phone. */
        fun start(pkg: String, port: Int) = "CLASSPATH=\$(pm path $pkg | head -n 1 | cut -d: -f2) setsid nohup app_process / $pkg.ear.Ear $port < /dev/null > ${Ear.HOME}/log 2>&1 &"

        fun plan(c: Context) {
            val s = c.getSystemService(JobScheduler::class.java); val who = ComponentName(c, ReviveJob::class.java)
            if (s.getPendingJob(1) == null) s.schedule(JobInfo.Builder(1, who).setPeriodic(4 * 3_600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build())
        }
        fun soon(c: Context) { c.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(2, ComponentName(c, ReviveJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build()) }
    }
}

/** Keeps the app awake while Android's Settings are in front and a pairing code is on its way. */
class PairService : android.app.Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val h = app.helper; if (Build.VERSION.SDK_INT >= 34) startForeground(ID, h.codeNote(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, h.codeNote())
        when (i?.action) {
            "code" -> h.code(i.let { RemoteInput.getResultsFromIntent(it)?.getCharSequence("code")?.toString() } ?: "") { paired -> if (paired) App.main.post { stopSelf() } }
            "stop" -> stopSelf()
            else -> h.listen()
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { app.helper.stopListening(); stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }
    companion object { const val ID = 3 }
}

/** After a restart the helper is gone. As soon as there is Wi-Fi, it is started again, and nobody has to think of it. */
class ReviveJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { app.helper.revive { up -> if (up || app.helper.ear != null) CallService.start(this, CallService.OVER); jobFinished(p, !up && p.jobId == 2) }; return true }
    override fun onStopJob(p: JobParameters) = true
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (i.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED) ) { com.jubayed.baithak.work.Morning.plan(c); com.jubayed.baithak.work.WorkJob.resume(c); if (c.app.prefs.welcomed) { Helper.plan(c); Helper.soon(c) } } }
}

/** What some makers add on top of Android: their own list of apps that may start by themselves. */
object Maker {
    private val screens = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity", "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.StartupAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity", "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
    )
    fun screen(c: Context): Intent? = screens.map { (p, a) -> Intent().setComponent(ComponentName(p, a)) }.firstOrNull { c.packageManager.resolveActivity(it, 0) != null }
    val isXiaomi get() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")
}
