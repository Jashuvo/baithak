package com.jubayed.baithak.data

import android.content.Context
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.wire.Callers
import com.jubayed.baithak.core.wire.EarDesk
import java.security.SecureRandom

/** The few things the owner chooses, and what setting up left behind. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("baithak", Context.MODE_PRIVATE)
    private fun put(k: String, v: Any?) = p.edit().apply { when (v) { null -> remove(k); is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is Long -> putLong(k, v); else -> putString(k, v.toString()) } }.apply()

    /** Which speech model writes the words. */
    var speech: SpeechModel? get() = SpeechModel.of(p.getString("speech", null)); set(v) = put("speech", v?.id)
    /** on, ask or off: whether a call is noted by itself. */
    var auto: String get() = p.getString("auto", EarDesk.AUTO)!!; set(v) = put("auto", v)
    /** What the owner said about calls from single apps, by package; whatever is not here goes by [auto]. */
    var rules: Map<String, String> get() = Callers.read(p.getString("rules", null)); set(v) = put("rules", Callers.write(v))
    /** How often it asked about an app without an answer. */
    fun unanswered(app: String) = p.getInt("asked:$app", 0)
    fun unanswered(app: String, n: Int) = put("asked:$app", if (n == 0) null else n)
    /** Days that a call's sound is kept. 0 deletes it as soon as the notes are done, -1 keeps it. */
    var keepDays: Int get() = p.getInt("keep", 7); set(v) = put("keep", v)
    /** Whether the words are written while the call goes on, or after it. */
    var live: Boolean get() = p.getBoolean("live", true); set(v) = put("live", v)
    /** Whether the others are told apart by their voices after a call. */
    var apart: Boolean get() = p.getBoolean("tellApart", false); set(v) = put("tellApart", v)
    /** The message that tells the others about the notes. */
    var tell: String get() = p.getString("tell", null) ?: ""; set(v) = put("tell", v.trim().ifEmpty { null })
    /** When in the morning it says what is due, in minutes of the day, or -1 for never. */
    var morning: Int get() = p.getInt("morning", 9 * 60); set(v) = put("morning", v)
    var myName: String get() = p.getString("me", "")!!; set(v) = put("me", v.trim())

    /** The number of the door that the helper listens at, and the secret that opens it. */
    val port: Int get() = p.getInt("port", 0).takeIf { it != 0 } ?: (30_000 + SecureRandom().nextInt(25_000)).also { put("port", it) }
    val secret: ByteArray get() = p.getString("secret", null)?.unhex() ?: ByteArray(32).also { SecureRandom().nextBytes(it); put("secret", it.hex()) }

    /** What runs the notes model on this phone: its build and the app's, then gpu, cpu or none. Empty while that has not been tried. */
    var chip: String get() = p.getString("chip", "")!!; set(v) { p.edit().putString("chip", v).commit() }
    /** The file of a notes model that neither chip of this phone runs, so that a smaller one does the work. */
    var broken: String get() = p.getString("broken", "")!!; set(v) { p.edit().putString("broken", v).commit() }
    /** Whether the language model, once it is here, writes the summaries. */
    var fuller: Boolean get() = p.getBoolean("fuller", true); set(v) = put("fuller", v)
    /** The offer of it was answered with no: it is not made again by itself. */
    var fullerNo: Boolean get() = p.getBoolean("fullerNo", false); set(v) = put("fullerNo", v)
    /** The owner has put the work on the notes on hold. */
    var held: Boolean get() = p.getBoolean("held", false); set(v) = put("held", v)
    /** What is being downloaded, by name, so that it goes on after the phone has stopped the app. */
    var getting: String? get() = p.getString("getting", null); set(v) = put("getting", v)

    var paired: Boolean get() = p.getBoolean("paired", false); set(v) = put("paired", v)
    var welcomed: Boolean get() = p.getBoolean("welcomed", false); set(v) = put("welcomed", v)
    /** The phone maker's own switches: said to be done by the owner, since no app can read them. */
    var makerDone: Boolean get() = p.getBoolean("maker", false); set(v) = put("maker", v)
    /** Wireless debugging was switched on by this app, and is this app's to switch off. */
    var wirelessOurs: Boolean get() = p.getBoolean("wireless", false); set(v) = put("wireless", v)

    /** How often a piece of work was begun and not finished, because something stopped the app. Written at once: the next moment may be the last. */
    fun tries(what: String) = p.getInt("tries:$what", 0)
    fun tries(what: String, n: Int) { p.edit().apply { if (n == 0) remove("tries:$what") else putInt("tries:$what", n) }.commit() }
    /** The version that ran last, to see an update once. */
    var ran: Long get() = p.getLong("ran", 0); set(v) = put("ran", v)

    companion object {
        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        fun String.unhex() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
