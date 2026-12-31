package com.jubayed.baithak.data

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jubayed.baithak.App
import com.jubayed.baithak.core.brain.Fuller
import com.jubayed.baithak.core.io.Bunzip
import com.jubayed.baithak.core.io.Tune
import com.jubayed.baithak.core.io.Untar
import com.jubayed.baithak.core.audio.SpeechMeter
import com.jubayed.baithak.core.speech.Archive
import com.jubayed.baithak.core.speech.Cohere
import com.jubayed.baithak.core.speech.Looks
import com.jubayed.baithak.core.speech.Pack
import com.jubayed.baithak.core.speech.Silero
import com.jubayed.baithak.core.speech.SpeechModel
import com.jubayed.baithak.core.voice.VoiceModels
import com.jubayed.baithak.data.Prefs.Companion.hex
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The speech models on this phone. Fetching one is the only thing this app uses the internet for: it goes on where
 * it stopped, and a file that is not exactly the one expected is thrown away.
 */
class Models(private val context: Context) {
    val root = File(context.filesDir, "models").apply { mkdirs() }
    private val part = File(context.cacheDir, "part")
    fun has(m: SpeechModel) = m.isIn(root)
    val hasVoices: Boolean get() = VoiceModels.pack.isIn(root)
    /** Packs a speech model that came with an earlier version of the app smaller, which takes some seconds. What [on] throws ends it, and the next time begins again. */
    fun slim(on: () -> Unit): Boolean = SpeechModel.BEST.canSlim(root) && runCatching { SpeechModel.BEST.slim(root) { on() } }.getOrDefault(false).also { if (it) App.changed() }
    fun remove(p: Pack) { File(root, p.id).deleteRecursively(); App.changed() }

    private fun carried(asset: String): File = File(root, asset).also { f -> if (f.length() == 0L) { val t = File(root, "$asset.part"); context.assets.open(asset).use { i -> t.outputStream().use(i::copyTo) }; t.renameTo(f) } }
    /** What finds speech in one side's sound; it comes inside the app. [most] is how many decibels a faint voice may be turned up. */
    fun meter(most: Float = 45f): SpeechMeter = Silero(carried("silero_vad.onnx"), carried("gtcrn.onnx"), most)

    /** A language model the owner has put in, for notes in fuller sentences. */
    val own: File? get() = File(root, "brain").listFiles { f -> f.name.endsWith(".gguf") || f.name.endsWith(Fuller.CHIP) }?.maxByOrNull { it.lastModified() }
    private fun failed(p: Pack) = (context.applicationContext as App).prefs.broken == p.files.single()
    /** The model that suits this phone: the better one where there is memory for it, unless it has shown that there isn't. */
    val offered: Pack get() = if (memoryMb >= Fuller.BETTER_MB && !failed(Fuller.better)) Fuller.better else Fuller.pack
    val hasFuller: Boolean get() = offered.isIn(root)
    private fun file(p: Pack): File? = if (p.isIn(root)) File(root, p.id + "/" + p.files.single()) else null
    private val both get() = listOf(Fuller.better, Fuller.pack)
    /** What writes the notes: the owner's own file, or the best of the models that the app fetched and that this phone can run. */
    val brain: File? get() { val app = context.applicationContext as App; own?.let { return it }; val l = both.mapNotNull(::file); return l.firstOrNull { it.name != app.prefs.broken && !(l.size == 1 && app.prefs.chip.endsWith(NONE)) } ?: was ?: l.lastOrNull() }
    private val before: Fuller.Was? get() = Fuller.was.firstOrNull { File(root, it.id + "/" + it.file).length() > 0 }
    private val was: File? get() = before?.let { File(root, it.id + "/" + it.file) }
    /** The model in [by] has written its first notes on this phone: what it takes the place of only fills it. The smaller one stays until the better one itself has shown that it works here. */
    fun settled(by: File?) { for (id in Fuller.was.map { it.id } + if (by != null && by == file(Fuller.better)) listOf(Fuller.pack.id) else if (failed(Fuller.better) && brain == file(Fuller.pack)) listOf(Fuller.better.id) else emptyList()) File(root, id).takeIf { it.exists() }?.let { it.deleteRecursively(); App.changed() } }
    /** Another model is still the one in use, from an earlier version of the app, and there is a better one for this phone. */
    val older: Boolean get() = own == null && !hasFuller && brain != null
    /** Why another one is offered in its place, in a line and a text. */
    val why: Pair<Int, Int> get() = if (failed(Fuller.better)) com.jubayed.baithak.R.string.fuller_smaller to com.jubayed.baithak.R.string.fuller_smaller_text else com.jubayed.baithak.R.string.fuller_better to com.jubayed.baithak.R.string.fuller_better_text
    /** What the model in use is called. */
    val brainName: String get() = own?.nameWithoutExtension ?: when (brain) { null -> if (offered === Fuller.better) Fuller.BETTER else Fuller.TITLE; file(Fuller.better) -> Fuller.BETTER; file(Fuller.pack) -> Fuller.TITLE; else -> before!!.title }
    /** What the model is called that wrote notes signed [by], or null when it was none that the app offers. */
    fun called(by: String): String? = when (by) { Fuller.better.files.single().substringBeforeLast('.') -> Fuller.BETTER; Fuller.pack.files.single().substringBeforeLast('.') -> Fuller.TITLE; else -> Fuller.was.firstOrNull { it.file.substringBeforeLast('.') == by }?.title }
    /** Whether there is anything to offer: no model yet, or an older one, on a phone that can carry it. */
    val offers: Boolean get() = (brain == null || older) && canFuller
    /** Whether this phone can carry the model that the app offers. */
    val canFuller: Boolean get() = memoryMb >= Fuller.RAM_MB

    sealed interface Fetch { data class Going(val share: Float, val unpacking: Boolean, /** The summary model, and not one for the words. */ val fuller: Boolean = false, /** What it waits for, or 0. */ val waits: Int = 0) : Fetch; data class Stopped(val why: String, val fuller: Boolean = false) : Fetch }
    @Volatile var fetch: Fetch? = null; private set
    @Volatile private var wanted: String? = null
    fun fetching(p: Pack) = wanted == p.id
    val busy get() = wanted != null
    fun cancel() { wanted = null }

    private val online: Boolean get() = context.getSystemService(ConnectivityManager::class.java).run { activeNetwork != null }
    val onMobileData: Boolean get() = context.getSystemService(ConnectivityManager::class.java).run { getNetworkCapabilities(activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false }
    val memoryMb: Long get() = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem shr 20

    /** What has to be fetched for [m] to be used in full: itself, and the part that tells voices apart. */
    fun parts(m: SpeechModel, voices: Boolean): List<Pack> = listOfNotNull(m.pack, VoiceModels.pack.takeIf { voices }).filter { !it.isIn(root) }

    /** Fetches and unpacks [packs], shown as the first one's, on the caller's thread. True when all are ready to use. */
    fun fetch(packs: List<Pack>): Boolean {
        val first = packs.firstOrNull() ?: return true
        synchronized(this) { if (wanted != null) return false; wanted = first.id }
        fun notes(p: Pack): Boolean = (p === Fuller.pack) || (p === Fuller.better)
        var only = notes(first); say(Fetch.Going(0f, false, only)); val app = context.applicationContext as App
        try {
            val need = packs.sumOf { it.bytes + (it.diskMb.toLong() shl 20) } + (200L shl 20)
            // Where there is no room for both, the old one goes before the new one comes.
            if (only && was != null && root.usableSpace < need) { app.bench.rest(); for (w in Fuller.was) File(root, w.id).deleteRecursively(); App.changed() }
            if (root.usableSpace < need - packs.sumOf { p -> p.archives.indices.sumOf { File(part, "${p.id}-$it").length() } }) throw IOException("Free ${(need - root.usableSpace) / 1_000_000 + 1} MB on the phone first")
            part.mkdirs(); val all = packs.sumOf { it.bytes }.toFloat(); var before = 0L
            for (p in packs) {
                only = notes(p)
                val into = File(root, p.id + ".new").apply { mkdirs() }; var done = 0L
                for ((i, a) in p.archives.withIndex()) {
                    if (a.keep.all { File(into, it).length() > 0 }) { before += a.bytes; done += a.bytes; continue }
                    val f = File(part, "${p.id}-$i"); var tries = 0
                    while (f.length() < a.bytes) {
                        if (wanted != first.id) { say(null); return false }
                        // A call needs the line, and the others would hear it break up: the download steps aside until it is over.
                        if (app.talking) { say(Fetch.Going((before + f.length()) / all, false, only, waits = com.jubayed.baithak.R.string.fetch_call)); while (app.talking && wanted == first.id) Thread.sleep(LULL); continue }
                        val had = f.length()
                        try { more(a, f, first.id) { say(Fetch.Going((before + it) / all, false, only)) }; tries = 0 } catch (e: IOException) {
                            // Whatever came in counts: only a server that gives nothing five times running ends it. Without a network it waits for one.
                            if (f.length() - had > 1 shl 20) tries = 0; if (++tries > 4) throw IOException("The download keeps stopping. Check the internet and try again"); if (!online) { say(Fetch.Going((before + f.length()) / all, false, only, waits = com.jubayed.baithak.R.string.fetch_waits)); var s = 0; while (!online && wanted == first.id && s++ < 720) Thread.sleep(LULL); tries = 0 } else Thread.sleep(LULL / 3 * tries)
                        }
                    }
                    if (sum(f) != a.sha256) { f.delete(); throw IOException("The file came damaged. Try again") }
                    unpack(p, a, f, into) { say(Fetch.Going(((done + it * a.bytes) / p.bytes).coerceAtMost(.99f), true, only)) }; f.delete(); before += a.bytes; done += a.bytes
                }
                // Where the model looks as it writes gives every word its time. A step in the smaller one that phones reckon much faster when they are told they may.
                if (p === SpeechModel.BEST.pack) { runCatching { Looks.show(File(into, Cohere.DECODER)) }; runCatching { Cohere.slim(into) { say(Fetch.Going(((done - p.archives.last().bytes * .06f * (1 - it)) / p.bytes).coerceAtMost(.99f), true, only)) } } }
                if (p === SpeechModel.SMALL.pack) { val m = File(into, "encoder.int4.onnx"); val t = File(into, "tuned"); runCatching { if (Tune.quick(m, t) > 0) { m.delete(); t.renameTo(m) } else t.delete() }.onFailure { t.delete() } }
                if (!p.files.all { File(into, it).length() > 0 }) { into.deleteRecursively(); throw IOException("The file came incomplete. Try again") }
                val to = File(root, p.id); to.deleteRecursively(); if (!into.renameTo(to)) throw IOException("The phone would not save it")
                // What waited for this one begins while the next still comes.
                app.bench.wake()
                // The model it takes the place of only fills the phone.
                if (p === SpeechModel.BEST.pack) File(root, SpeechModel.SMALL.id).deleteRecursively()
                if (only) { app.prefs.chip = ""; if (failed(p)) app.prefs.broken = ""; app.bench.rest(); for (w in Fuller.was) File(part, w.id + "-0").delete() }
            }
            say(null); return true
        } catch (e: IOException) { say(Fetch.Stopped(e.message ?: "It stopped", only)); return false } finally { wanted = null; App.changed() }
    }

    private fun say(f: Fetch?) { fetch = f; App.changed() }

    private fun more(a: Archive, f: File, id: String, step: (Long) -> Unit) {
        val have = f.length(); val c = URL(a.url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 20_000; if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        try {
            // The owner's things stay on the phone: all that is said here is which file is wanted.
            c.setRequestProperty("User-Agent", "Baithak"); val code = c.responseCode; if (code != 200 && code != 206) throw IOException("The server said $code")
            RandomAccessFile(f, "rw").use { out ->
                if (code == 200) out.setLength(0) else out.seek(have)
                var at = out.filePointer; val b = ByteArray(1 shl 16); var told = 0L
                c.inputStream.use { i -> while (wanted == id) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n); at += n; if (at - told > 1 shl 19) { told = at; step(at); if ((context.applicationContext as App).talking) break } } }
            }
        } finally { c.disconnect() }
    }

    private fun sum(f: File): String { val d = MessageDigest.getInstance("SHA-256"); FileInputStream(f).use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().hex() }

    private fun unpack(p: Pack, a: Archive, f: File, into: File, step: (Float) -> Unit) {
        // Not an archive: the file is what was wanted.
        if (a.folder == null) { val t = File(into, a.keep.single()); t.delete(); if (!f.renameTo(t)) f.copyTo(t, true); return }
        val whole = p.diskMb * 1_000_000f; var told = 0L
        Untar.files(Bunzip(f.inputStream().buffered(1 shl 16)), { x -> a.wanted(x)?.let { File(into, it) } }) { at -> if (at - told > 4_000_000) { told = at; step((at / whole).coerceAtMost(1f)) } }
        if (!a.keep.all { File(into, it).length() > 0 }) throw IOException("The file came incomplete. Try again")
    }

    /** Takes in a language model file the owner picked. */
    fun addBrain(name: String, from: InputStream, bytes: Long, step: (Float) -> Unit) {
        val dir = File(root, "brain").apply { mkdirs() }; val t = File(dir, "new.part"); val clean = name.replace(Regex("[^A-Za-z0-9._-]"), "_").removeSuffix(".gguf").removeSuffix(Fuller.CHIP); var kind = ".gguf"
        try {
            t.outputStream().use { o -> val b = ByteArray(1 shl 18); var at = 0L; while (true) { val n = from.read(b); if (n < 0) break; if (at == 0L) kind = if (n >= 8 && String(b, 0, 8) == "LITERTLM") Fuller.CHIP else if (n >= 4 && String(b, 0, 4) == "GGUF") ".gguf" else throw IOException("That is not a .gguf or .litertlm model"); o.write(b, 0, n); at += n; step(if (bytes > 0) at.toFloat() / bytes else 0f) } }
            dir.listFiles()?.filter { it != t }?.forEach { it.delete() }; t.renameTo(File(dir, clean + kind))
        } finally { t.delete(); App.changed() }
    }
    fun removeBrain() { File(root, "brain").deleteRecursively(); for (id in Fuller.was.map { it.id } + both.map { it.id }) { File(root, id).deleteRecursively(); File(part, "$id-0").delete() }; App.changed() }
    /** The packs that go by these names, as [com.jubayed.baithak.data.Prefs.getting] keeps them. */
    fun packs(ids: String): List<Pack> = ids.split(',').mapNotNull { id -> (SpeechModel.entries.map { it.pack } + VoiceModels.pack + both).firstOrNull { it.id == if (Fuller.was.any { w -> w.id == id }) offered.id else id } }.filter { !it.isIn(root) }
    companion object { private const val LULL = 5_000L; /** Neither chip of this phone runs the new model, as [com.jubayed.baithak.data.Prefs.chip] keeps it. */ const val NONE = " none" }
}
