package com.jubayed.baithak.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.jubayed.baithak.App
import com.jubayed.baithak.core.CallInfo
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.core.Saved
import com.jubayed.baithak.core.Task
import com.jubayed.baithak.core.Text
import com.jubayed.baithak.core.Utterance
import com.jubayed.baithak.core.Who
import com.jubayed.baithak.core.gist
import com.jubayed.baithak.core.short
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How far a call has come. */
enum class Stage { LIVE, WORDS, NOTES, READY, EMPTY }

/** Where its sound came from. */
enum class Source { CALL, MIC, FILE }

data class Call(
    val id: Long, val ear: String?, val app: String?, val name: String?, val group: Boolean, val began: Long, val ms: Long,
    val source: Source, val flat: Boolean, val stage: Stage, val title: String?, val seen: Boolean, val short: String?, val trouble: String?,
    /** How many others were told apart by their voices, and 0 as long as nobody has listened for that. */
    val voices: Int = 0,
    /** What they are called, by voice, and which of these names were only picked up from the talk. */
    val people: Map<Int, String> = emptyMap(), val guessed: Set<Int> = emptySet(),
    /** What it came to, in one sentence. */
    val gist: String? = null,
    /** The calling app kept its sound to itself, so only the microphone was heard. */
    val refused: Boolean = false,
) {
    val info get() = CallInfo(Instant.ofEpochMilli(began).atZone(ZoneId.systemDefault()).toLocalDateTime(), name, group, flat, people, maxOf(1, voices))
    val day: LocalDate get() = info.began.toLocalDate()
    /** Its notes are there and are only being written anew: they stand until the newer ones take their place. */
    val renewed get() = title != null && trouble == null && (stage == Stage.WORDS || stage == Stage.NOTES)
}

/** A stretch of speech: its place in the sound, whose voice it is (0 the owner), and its words once they are written. */
data class Row(val id: Long, val who: Who, val from: Long, val to: Long, val text: String?, val voice: Int = if (who == Who.ME) 0 else 1, val starts: String? = null)

/** A task with where it came from, for the lists that go across calls. One that the owner wrote down without a call has no [call]. */
data class Job(val id: Long, val call: Long?, val task: Task, val name: String?, val began: Long?, val doneAt: Long? = null)

/** A call as a list shows it: with the shape of its talk and what is still to be done from it, read in one go. */
class CallLine(val call: Call, val lanes: ByteArray?, val open: Int, val done: Int, /** How many of the open ones are the owner's. */ val mine: Int = 0) {
    override fun equals(other: Any?) = other is CallLine && other.call == call && other.open == open && other.done == done && other.mine == mine && (other.lanes === lanes || other.lanes != null && lanes != null && other.lanes.contentEquals(lanes))
    override fun hashCode() = call.hashCode() * 31 + open
}

/** Everything the app knows, in one SQLite file that only this app can open. */
class Store(private val context: Context) : SQLiteOpenHelper(context, "baithak.db", null, 4) {
    init { setWriteAheadLoggingEnabled(true) }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE call(id INTEGER PRIMARY KEY AUTOINCREMENT, ear TEXT, app TEXT, name TEXT, grp INTEGER NOT NULL DEFAULT 0, began INTEGER NOT NULL, ms INTEGER NOT NULL DEFAULT 0, source TEXT NOT NULL, flat INTEGER NOT NULL DEFAULT 0, stage TEXT NOT NULL, title TEXT, short TEXT, notes TEXT, jots TEXT, seen INTEGER NOT NULL DEFAULT 0, trouble TEXT, lanes BLOB, voices INTEGER NOT NULL DEFAULT 0, hidden INTEGER NOT NULL DEFAULT 0, base INTEGER NOT NULL DEFAULT 0, gist TEXT, refused INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE row(id INTEGER PRIMARY KEY, call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, who INTEGER NOT NULL, a INTEGER NOT NULL, b INTEGER NOT NULL, text TEXT, n INTEGER, voice INTEGER, at TEXT)")
        db.execSQL("CREATE INDEX row_call ON row(call, a)")
        db.execSQL("CREATE TABLE mark(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, at INTEGER NOT NULL)")
        db.execSQL(TASK); db.execSQL("CREATE INDEX task_open ON task(done, call)")
        db.execSQL("CREATE TABLE fix(heard TEXT PRIMARY KEY, put TEXT NOT NULL)")
        db.execSQL("CREATE TABLE name(name TEXT PRIMARY KEY)")
        db.execSQL(VOICE); db.execSQL(THERE)
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) { db.execSQL("ALTER TABLE call ADD COLUMN voices INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE row ADD COLUMN voice INTEGER"); db.execSQL("ALTER TABLE row ADD COLUMN at TEXT"); db.execSQL(VOICE) }
        if (old < 3) {
            db.execSQL("ALTER TABLE call ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE call ADD COLUMN base INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE task RENAME TO task_old"); db.execSQL("DROP INDEX IF EXISTS task_open"); db.execSQL(TASK)
            db.execSQL("INSERT INTO task(id, call, owner, owner_name, text, due, agreed, done, frm) SELECT id, call, owner, owner_name, text, due, agreed, done, frm FROM task_old"); db.execSQL("DROP TABLE task_old"); db.execSQL("CREATE INDEX task_open ON task(done, call)")
        }
        if (old < 4) {
            db.execSQL("ALTER TABLE call ADD COLUMN gist TEXT"); db.execSQL(THERE); db.execSQL("ALTER TABLE call ADD COLUMN refused INTEGER NOT NULL DEFAULT 0")
            // What each older call came to, from the notes that are there.
            val put = db.compileStatement("UPDATE call SET gist=? WHERE id=?")
            db.rawQuery("SELECT id, notes FROM call WHERE notes IS NOT NULL", null).use { c -> while (c.moveToNext()) runCatching { put.bindString(1, Saved.read(c.getString(1), emptyList()).gist()); put.bindLong(2, c.getLong(0)); put.executeUpdateDelete() } }
        }
    }

    private fun <T> list(sql: String, vararg args: Any?, make: (Cursor) -> T): List<T> = readableDatabase.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c -> ArrayList<T>(c.count).apply { while (c.moveToNext()) add(make(c)) } }
    private fun set(table: String, id: Long, vararg v: Pair<String, Any?>) { writableDatabase.update(table, values(*v), "id=?", arrayOf("$id")); App.changed() }
    private fun values(vararg v: Pair<String, Any?>) = ContentValues().apply { for ((k, x) in v) when (x) { null -> putNull(k); is Boolean -> put(k, if (x) 1 else 0); is Int -> put(k, x); is Long -> put(k, x); is ByteArray -> put(k, x); else -> put(k, x.toString()) } }

    // Calls

    /** Where far too many voices were told apart, what they were taken to be called is worth nothing either. */
    private fun names(c: Cursor) = named(c.getString(15)).filter { it.third || c.getInt(14) <= com.jubayed.baithak.ui.Tell.CROWD }
    private fun call(c: Cursor) = Call(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4) == 1, c.getLong(5), c.getLong(6), Source.valueOf(c.getString(7)), c.getInt(8) == 1, Stage.valueOf(c.getString(9)), c.getString(10), c.getInt(11) == 1, c.getString(12), c.getString(13), c.getInt(14), names(c).associate { it.first to it.second }, names(c).filter { !it.third }.map { it.first }.toSet(), c.getString(16), c.getInt(17) == 1)
    /** "2+Priya" is a name the owner gave, "3?Tanvir" one that was picked up. */
    private fun named(s: String?): List<Triple<Int, String, Boolean>> = s?.lines().orEmpty().mapNotNull { l -> val i = l.indexOfFirst { it == '+' || it == '?' }; if (i < 1) null else Triple(l.substring(0, i).toInt(), l.substring(i + 1), l[i] == '+') }
    fun calls(where: String = "1", vararg args: Any?): List<Call> = list("SELECT $CALL FROM call WHERE hidden=0 AND $where ORDER BY began DESC", *args, make = ::call)
    /** Every call for a list, or every call with [name]. */
    fun lines(name: String? = null): List<CallLine> = list("SELECT $CALL, lanes, (SELECT COUNT(*) FROM task t WHERE t.call=call.id AND t.gone=0 AND t.done=0), (SELECT COUNT(*) FROM task t WHERE t.call=call.id AND t.gone=0 AND t.done=1), (SELECT COUNT(*) FROM task t WHERE t.call=call.id AND t.gone=0 AND t.done=0 AND t.owner IN ('ME', 'BOTH')) FROM call WHERE hidden=0 ${if (name != null) "AND name=? " else ""}ORDER BY began DESC", *listOfNotNull(name).toTypedArray()) { CallLine(call(it), it.getBlob(18), it.getInt(19), it.getInt(20), it.getInt(21)) }
    fun count(name: String): Int = list("SELECT COUNT(*) FROM call WHERE hidden=0 AND name=?", name) { it.getInt(0) }.first()
    fun call(id: Long): Call? = calls("id=?", id).firstOrNull()
    fun byEar(ear: String): Call? = calls("ear=?", ear).firstOrNull()

    fun begin(began: Long, source: Source, ear: String? = null, app: String? = null, name: String? = null, group: Boolean = false, flat: Boolean = false): Call {
        val id = writableDatabase.insertOrThrow("call", null, values("ear" to ear, "app" to app, "name" to name, "grp" to group, "began" to began, "source" to source.name, "flat" to flat, "stage" to Stage.LIVE.name)); App.changed()
        return call(id)!!
    }
    fun name(id: Long, name: String?, group: Boolean = false) = set("call", id, "name" to name?.trim()?.ifEmpty { null }, "grp" to group)
    fun refused(id: Long) = set("call", id, "refused" to true)
    fun title(id: Long, title: String) = set("call", id, "title" to title)
    fun stage(id: Long, stage: Stage, trouble: String? = null) = set("call", id, "stage" to stage.name, "trouble" to trouble)
    /** Noting starts again in the same call: what comes from the helper as [ear] is put behind the [base] frames that are there. */
    fun goOn(id: Long, ear: String?, base: Long) = set("call", id, "ear" to ear, "base" to base, "stage" to Stage.LIVE.name, "trouble" to null, "voices" to 0, "seen" to false)
    /** How many frames of its sound came before the part that the helper is giving now. */
    fun base(id: Long): Long = list("SELECT base FROM call WHERE id=?", id) { it.getLong(0) }.firstOrNull() ?: 0
    fun length(id: Long, ms: Long) = set("call", id, "ms" to ms)
    fun flat(id: Long, flat: Boolean) = set("call", id, "flat" to flat)
    fun seen(id: Long) { if (call(id)?.seen == false) set("call", id, "seen" to true) }
    /** Out of sight at once, and gone for good a moment later, so that a slip can be taken back. */
    fun hide(id: Long, hidden: Boolean) = set("call", id, "hidden" to hidden)
    /** What was hidden when the app was stopped goes now. */
    fun sweep() { list("SELECT id FROM call WHERE hidden=1") { it.getLong(0) }.forEach(::forget); writableDatabase.delete("task", "gone=1 AND call IS NULL", null) }
    fun forget(id: Long) { sound(id).delete(); File(sounds, "$id.pcm").delete(); writableDatabase.delete("call", "id=?", arrayOf("$id")); App.changed() }
    fun forgetEverything() { list("SELECT id FROM call") { it.getLong(0) }.forEach(::forget); writableDatabase.run { delete("task", null, null); delete("fix", null, null); delete("name", null, null) }; App.changed() }

    /** Who talked when, squeezed into one byte per slice of the call, so that a list of calls can draw them without opening any. */
    fun lanes(id: Long): ByteArray? = list("SELECT lanes FROM call WHERE id=?", id) { it.getBlob(0) }.firstOrNull()
    fun lanes(id: Long, b: ByteArray) = set("call", id, "lanes" to b)

    /** The sound of a call: raw while it is worked on, then packed small. */
    private val sounds = File(context.filesDir, "calls").apply { mkdirs() }
    fun raw(id: Long) = File(sounds, "$id.pcm")
    fun sound(id: Long) = File(sounds, "$id.ogg")

    // What was said

    fun rows(call: Long): List<Row> = list("SELECT id, who, a, b, text, IFNULL(voice, who), at FROM row WHERE call=? ORDER BY a, who", call) { Row(it.getLong(0), if (it.getInt(1) == 0) Who.ME else Who.THEM, it.getLong(2), it.getLong(3), it.getString(4), it.getInt(5), it.getString(6)) }
    fun add(call: Long, who: Who, from: Long, to: Long) { writableDatabase.insert("row", null, values("call" to call, "who" to who.ordinal, "a" to from, "b" to to)) }
    /** New stretches of speech in place of the old ones, still without words. Names given to voices are kept for the voices that come out the same. */
    fun heardAgain(call: Long, spans: List<com.jubayed.baithak.core.audio.Span>) {
        val db = writableDatabase; db.beginTransactionNonExclusive()
        try {
            db.delete("row", "call=?", arrayOf("$call")); for (x in spans) db.insert("row", null, values("call" to call, "who" to x.who.ordinal, "a" to x.from / 16, "b" to x.to / 16))
            db.execSQL("UPDATE task SET frm='' WHERE call=? AND (own=1 OR gone=1)", arrayOf(call))
            db.update("call", values("stage" to Stage.WORDS.name, "voices" to 0, "trouble" to null), "id=?", arrayOf("$call")); db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        App.changed()
    }
    fun nextWordless(call: Long): Row? = list("SELECT id, who, a, b FROM row WHERE call=? AND text IS NULL ORDER BY a LIMIT 1", call) { Row(it.getLong(0), if (it.getInt(1) == 0) Who.ME else Who.THEM, it.getLong(2), it.getLong(3), null) }.firstOrNull()
    /** Every stretch that is still to be written down, in the order it was said. */
    fun wordless(call: Long): List<Row> = list("SELECT id, who, a, b FROM row WHERE call=? AND text IS NULL ORDER BY a", call) { Row(it.getLong(0), if (it.getInt(1) == 0) Who.ME else Who.THEM, it.getLong(2), it.getLong(3), null) }
    fun words(row: Long, text: String, starts: String? = null) = set("row", row, "text" to text, "at" to starts)
    fun forgetWords(call: Long) { writableDatabase.execSQL("UPDATE row SET text=NULL, at=NULL WHERE call=?", arrayOf(call)); App.changed() }

    // Whose voice

    /** Puts [pieces] of a stretch in its place, each with its voice. */
    fun cut(call: Long, row: Row, pieces: List<com.jubayed.baithak.core.voice.ByVoice.Piece>, first: Int) {
        if (pieces.isEmpty()) return; val db = writableDatabase; val t = com.jubayed.baithak.core.speech.WordTimes
        db.beginTransactionNonExclusive()
        try {
            pieces.forEachIndexed { i, p -> val v = values("a" to p.from, "b" to p.to, "text" to p.text, "voice" to p.voice + first, "at" to t.write(p.starts)); if (i == 0) db.update("row", v, "id=?", arrayOf("${row.id}")) else { v.put("call", call); v.put("who", row.who.ordinal); db.insert("row", null, v) } }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun voices(call: Long, n: Int) = set("call", call, "voices" to n)
    /** What a voice is called. [sure]: the owner said so. A name given to two voices makes them one person. */
    fun call(call: Long, voice: Int, name: String?, sure: Boolean = true) {
        val n = name?.trim().orEmpty(); val db = writableDatabase
        val same = if (n.isEmpty() || !sure) null else call(call)?.people?.entries?.firstOrNull { it.key != voice && it.value.equals(n, true) }?.key
        if (same != null) { db.update("row", values("voice" to same), "call=? AND voice=?", arrayOf("$call", "$voice")); db.delete("voice", "call=? AND n=?", arrayOf("$call", "$voice")); db.update("voice", values("name" to n, "sure" to true), "call=? AND n=?", arrayOf("$call", "$same")) }
        else if (n.isEmpty()) db.delete("voice", "call=? AND n=?", arrayOf("$call", "$voice"))
        else db.insertWithOnConflict("voice", null, values("call" to call, "n" to voice, "name" to n, "sure" to sure), if (sure) SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE)
        App.changed()
    }
    /** Names picked up from the talk go when it is listened to again; what the owner said stays. */
    fun forgetGuesses(call: Long) { writableDatabase.delete("voice", "call=? AND sure=0", arrayOf("$call")) }
    /** This stretch was someone else. */
    fun give(row: Long, voice: Int) = set("row", row, "voice" to voice, "who" to if (voice == 0) Who.ME.ordinal else Who.THEM.ordinal)
    /** That voice is the owner's own. */
    fun mine(call: Long, voice: Int) { writableDatabase.execSQL("UPDATE row SET voice=0, who=0 WHERE call=? AND IFNULL(voice, who)=?", arrayOf<Any>(call, voice)); writableDatabase.delete("voice", "call=? AND n=?", arrayOf("$call", "$voice")); App.changed() }
    /** Who the owner says was in the call. */
    fun inIt(call: Long): List<String> = list("SELECT name FROM there WHERE call=? ORDER BY rowid", call) { it.getString(0) }
    fun inIt(call: Long, names: List<String>) { val db = writableDatabase; db.beginTransactionNonExclusive(); try { db.delete("there", "call=?", arrayOf("$call")); names.map(String::trim).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.forEach { db.insert("there", null, values("call" to call, "name" to it)) }; db.setTransactionSuccessful() } finally { db.endTransaction() }; App.changed() }
    /** People met before, those from calls with the same name first: who a voice may belong to. */
    fun met(call: Call): List<String> = (inIt(call.id) + (call.name?.takeIf { call.group }?.let { list("SELECT t.name FROM there t JOIN call c ON c.id=t.call WHERE c.name=? GROUP BY t.name ORDER BY COUNT(*) DESC LIMIT 16", it) { c -> c.getString(0) } } ?: emptyList()) + list("SELECT v.name FROM voice v JOIN call c ON c.id=v.call WHERE c.name=? AND v.call<>? AND v.sure=1 GROUP BY v.name ORDER BY COUNT(*) DESC LIMIT 12", call.name ?: "", call.id) { it.getString(0) } + list("SELECT name FROM voice WHERE sure=1 GROUP BY name ORDER BY COUNT(*) DESC LIMIT 12") { it.getString(0) } + list("SELECT name FROM call WHERE name IS NOT NULL AND grp=0 GROUP BY name ORDER BY MAX(began) DESC LIMIT 12") { it.getString(0) }).distinctBy { it.lowercase() }.take(12)

    /** The words the owner wants spelt right: names, products, places. */
    var listen: List<String>
        get() = list("SELECT name FROM name ORDER BY name COLLATE NOCASE") { it.getString(0) }
        set(v) { writableDatabase.run { beginTransactionNonExclusive(); try { delete("name", null, null); v.map(String::trim).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(300).forEach { insert("name", null, values("name" to it)) }; setTransactionSuccessful() } finally { endTransaction() } }; App.changed() }
    /** The transcript, in the order it was said. An utterance's id is its place, and rows without words have none. */
    fun transcript(call: Long): List<Utterance> = rows(call).filter { !it.text.isNullOrBlank() }.mapIndexed { i, r -> Utterance(i, r.who, r.from, r.to, r.text!!, r.voice) }

    fun mark(call: Long, at: Long) { writableDatabase.insert("mark", null, values("call" to call, "at" to at)); App.changed() }
    fun marks(call: Long): List<Long> = list("SELECT at FROM mark WHERE call=? ORDER BY at", call) { it.getLong(0) }
    fun jots(call: Long): String = list("SELECT jots FROM call WHERE id=?", call) { it.getString(0) ?: "" }.firstOrNull() ?: ""
    fun jots(call: Long, text: String) = set("call", call, "jots" to text)

    /** How many calls have work waiting that can be done. */
    fun waiting(): Int = list("SELECT COUNT(*) FROM call WHERE hidden=0 AND stage IN ('WORDS','NOTES') AND IFNULL(trouble, '') NOT IN ('model','words')") { it.getInt(0) }.first()

    // The notes

    /** What there is of the notes while the rest is still being written. The call stays unfinished. */
    fun sofar(call: Long, n: CallNotes) = set("call", call, "notes" to Saved.write(n))

    /** Newer notes stand where the owner has read older ones. */
    fun fresh(call: Long) = set("call", call, "seen" to false)
    /** Puts new notes in place. What the owner ticked, wrote, changed or took away stays as they left it, and does not come back in other words. */
    fun notes(call: Long, n: CallNotes) {
        val kept = list("SELECT text, frm FROM task WHERE call=? AND (own=1 OR gone=1 OR done=1)", call) { (it.getString(0) ?: "") to (it.getString(1) ?: "").split(',').mapNotNull(String::toIntOrNull).toSet() }
        // The same thing in other words is still the same thing: it was said in the same place, and nothing else was, or it is about the same.
        val fresh = n.tasks.filter { t -> kept.none { (text, from) ->
            val a = Text.content(text); val b = Text.content(t.text); val alike = Text.overlap(a, b); val place = t.from.any { it in from }
            text == t.text || alike >= .6 && minOf(a.size, b.size) > 1 || place && (alike >= .3 || n.tasks.count { o -> o.from.any { it in from } } == 1)
        } }
        writableDatabase.run {
            beginTransactionNonExclusive()
            try {
                update("call", values("title" to n.title, "gist" to n.gist(), "short" to (n.overview.firstOrNull()?.text ?: ""), "notes" to Saved.write(n), "stage" to Stage.READY.name, "trouble" to null), "id=?", arrayOf("$call"))
                delete("task", "call=? AND own=0 AND gone=0 AND done=0", arrayOf("$call"))
                fresh.forEach { insert("task", null, task(call, it)) }
                setTransactionSuccessful()
            } finally { endTransaction() }
        }
        App.changed()
    }
    private fun task(call: Long?, t: Task) = values("call" to call, "owner" to t.owner.name, "owner_name" to t.ownerName, "text" to t.text, "due" to t.due?.let(Saved::day), "agreed" to t.agreed, "done" to t.done, "frm" to t.from.joinToString(","))
    fun notes(call: Long): CallNotes? = list("SELECT notes FROM call WHERE id=?", call) { it.getString(0) }.firstOrNull()?.let { runCatching { Saved.read(it, tasks(call).map(Job::task)) }.getOrNull() }

    private fun job(c: Cursor) = Job(c.getLong(0), if (c.isNull(1)) null else c.getLong(1), Task(Owner.valueOf(c.getString(2)), c.getString(4), c.getString(8).split(',').mapNotNull(String::toIntOrNull), Saved.day(c.getString(5)), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(3)), c.getString(9), if (c.isNull(10)) null else c.getLong(10), if (c.isNull(11)) null else c.getLong(11))
    private fun jobs(where: String, vararg args: Any?) = list("SELECT t.id, t.call, t.owner, t.owner_name, t.text, t.due, t.agreed, t.done, t.frm, c.name, c.began, t.done_at FROM task t LEFT JOIN call c ON c.id=t.call WHERE t.gone=0 AND IFNULL(c.hidden, 0)=0 AND $where", *args, make = ::job)
    fun tasks(call: Long): List<Job> = jobs("t.call=? ORDER BY t.id", call)
    fun task(id: Long): Job? = jobs("t.id=?", id).firstOrNull()
    /** Everything still to do, the earliest day first and what has no day last. */
    fun open(): List<Job> = jobs("t.done=0 ORDER BY t.due IS NULL, t.due, c.began DESC, t.id")
    fun finished(): List<Job> = jobs("t.done=1 ORDER BY t.done_at DESC, t.id DESC LIMIT 200")
    /** What was left open with the same person before [call]. */
    fun before(call: Call): List<Job> = if (call.name == null) emptyList() else jobs("t.done=0 AND c.name=? AND c.began<? ORDER BY c.began DESC, t.id", call.name, call.began)
    fun openWith(name: String): List<Job> = jobs("t.done=0 AND c.name=? ORDER BY c.began DESC, t.id", name)
    fun done(task: Long, done: Boolean) = set("task", task, "done" to done, "done_at" to if (done) System.currentTimeMillis() else null)
    fun change(task: Long, text: String) = set("task", task, "text" to text, "own" to true)
    fun due(task: Long, due: com.jubayed.baithak.core.When?) = set("task", task, "due" to due?.let(Saved::day), "own" to true)
    fun add(call: Long?, t: Task): Long { val v = task(call, t); v.put("own", 1); return writableDatabase.insert("task", null, v).also { App.changed() } }
    /** Takes a task away, or brings it back. It is remembered, so that notes that are made again do not bring it back by themselves. */
    fun drop(task: Long, gone: Boolean = true) = set("task", task, "gone" to gone)

    /** Everyone a call was named after: how many calls, and when the last was. Whoever was talked to last comes first. */
    /** The apps that calls came from, the one with the most calls first. */
    fun apps(): List<Pair<String, Int>> = list("SELECT app, COUNT(*) FROM call WHERE hidden=0 AND app IS NOT NULL GROUP BY app ORDER BY COUNT(*) DESC, MAX(began) DESC") { it.getString(0) to it.getInt(1) }

    fun people(): List<Triple<String, Int, Long>> = list("SELECT name, COUNT(*), MAX(began) FROM call WHERE hidden=0 AND name IS NOT NULL GROUP BY name ORDER BY MAX(began) DESC") { Triple(it.getString(0), it.getInt(1), it.getLong(2)) }

    // Finding

    /** A place where [find]'s words were said or written. */
    data class Found(val call: Call, val row: Long?, val text: String, val voice: Int = -1, val job: Job? = null)
    fun find(text: String): List<Found> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }; if (words.isEmpty()) return emptyList()
        fun like(col: String) = words.joinToString(" AND ") { "$col LIKE ? ESCAPE '\\'" }
        val args = words.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }.toTypedArray()
        val said = list("SELECT r.call, r.id, r.text, IFNULL(r.voice, r.who) FROM row r JOIN call c ON c.id=r.call WHERE c.hidden=0 AND ${like("r.text")} ORDER BY c.began DESC, r.a LIMIT 200", *args) { Found0(it.getLong(0), it.getLong(1), it.getString(2), it.getInt(3)) }
        val by = calls("${like("IFNULL(name,'')||' '||IFNULL(title,'')||' '||IFNULL(jots,'')")}", *args)
        val all = HashMap<Long, Call?>()
        val jobs = jobs("${like("t.text")} ORDER BY t.done, c.began DESC LIMIT 40", *args).mapNotNull { j -> j.call?.let { c -> all.getOrPut(c) { call(c) } }?.let { Found(it, null, j.task.text, job = j) } }
        return by.map { Found(it, null, it.title ?: it.short ?: "") } + jobs + said.mapNotNull { (c, r, t, v) -> all.getOrPut(c) { call(c) }?.let { Found(it, r, t, v) } }
    }
    private data class Found0(val call: Long, val row: Long, val text: String, val voice: Int)

    // What the owner taught

    fun fixes(): List<Pair<String, String>> = list("SELECT heard, put FROM fix") { it.getString(0) to it.getString(1) }
    fun learn(pairs: List<Pair<String, String>>) = pairs.forEach { (h, p) -> writableDatabase.insertWithOnConflict("fix", null, values("heard" to h, "put" to p), SQLiteDatabase.CONFLICT_REPLACE) }
    fun unlearn(heard: String) { writableDatabase.delete("fix", "heard=?", arrayOf(heard)); App.changed() }
    /** Names and terms to listen for: those taught, and the people called most. */
    fun terms(): List<String> = (listen + fixes().map { it.second } + list("SELECT name FROM voice WHERE sure=1 GROUP BY name ORDER BY COUNT(*) DESC LIMIT 40") { it.getString(0) } + list("SELECT name FROM call WHERE name IS NOT NULL GROUP BY name ORDER BY COUNT(*) DESC LIMIT 12") { it.getString(0) }).filter { t -> t.any(Char::isLetter) }.distinct().take(400)

    companion object { private const val CALL = "id, ear, app, name, grp, began, ms, source, flat, stage, title, seen, short, trouble, voices, (SELECT group_concat(v.n||CASE v.sure WHEN 1 THEN '+' ELSE '?' END||v.name, char(10)) FROM voice v WHERE v.call=call.id), gist, refused"
        private const val TASK = "CREATE TABLE task(id INTEGER PRIMARY KEY, call INTEGER REFERENCES call(id) ON DELETE CASCADE, owner TEXT NOT NULL, owner_name TEXT, text TEXT NOT NULL, due TEXT, agreed INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, done_at INTEGER, own INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0, frm TEXT NOT NULL)"
        private const val THERE = "CREATE TABLE there(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, name TEXT NOT NULL, PRIMARY KEY(call, name))"
        private const val VOICE = "CREATE TABLE voice(call INTEGER NOT NULL REFERENCES call(id) ON DELETE CASCADE, n INTEGER NOT NULL, name TEXT NOT NULL, sure INTEGER NOT NULL, PRIMARY KEY(call, n))"
    }
}
