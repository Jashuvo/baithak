package com.jubayed.baithak.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.StaticLayout
import android.text.TextPaint
import com.jubayed.baithak.R
import com.jubayed.baithak.core.CallNotes
import com.jubayed.baithak.core.Said
import com.jubayed.baithak.core.Share
import com.jubayed.baithak.data.Call
import com.jubayed.baithak.data.Job
import com.jubayed.baithak.data.Row
import java.io.File
import java.io.FileNotFoundException

/** The notes on paper: an A4 PDF, made on the phone. */
object Paper {
    const val W = 595; const val H = 842; private const val SIDE = 58f; private const val FOOT = 62f

    /** What the pages are drawn on. */
    interface Press : AutoCloseable { fun page(number: Int): Canvas; fun write(to: java.io.OutputStream); override fun close() = Unit }
    private class Pdf : Press {
        private val doc = PdfDocument(); private var open: PdfDocument.Page? = null
        override fun page(number: Int): Canvas { open?.let(doc::finishPage); return doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create()).also { open = it }.canvas }
        override fun write(to: java.io.OutputStream) { open?.let(doc::finishPage); open = null; doc.writeTo(to) }
        override fun close() { open?.let { runCatching { doc.finishPage(it) } }; open = null; doc.close() }
    }

    /** Counts the pages without drawing them, so that each can say how many there are. */
    private class Count : Press { var pages = 0; override fun page(number: Int): Canvas { pages = number; return Canvas() }; override fun write(to: java.io.OutputStream) = Unit }

    /** [whole] false: the notes are still being written, and the paper says so. */
    fun make(c: Context, call: Call, n: CallNotes, jobs: List<Job>, on: Press = Pdf(), whole: Boolean = true): File {
        val title = n.title.ifBlank { call.title ?: call.name ?: c.getString(R.string.paper_call, Said.day(call.day, null)) }
        val dry = Count(); draw(c, call, n, title, jobs, whole, dry, 0); on.use { draw(c, call, n, title, jobs, whole, on, dry.pages); val f = place(c, title, call, "pdf"); f.outputStream().use(on::write); return f }
    }

    /** The document: a title, what it is about, and numbered parts with tables and lists. A heading never stands alone at the foot of a page, and a table names its columns again on the next. */
    private fun draw(c: Context, call: Call, n: CallNotes, title: String, jobs: List<Job>, whole: Boolean, on: Press, pages: Int) {
        val ink = 0xff17191e.toInt(); val soft = 0xff646b78.toInt(); val hair = 0xffd9dde4.toInt(); val pale = 0xfff3f4f7.toInt(); val amber = 0xfffff5dc.toInt(); val warn = 0xff8a5a00.toInt()
        val paper = c.createConfigurationContext(android.content.res.Configuration(c.resources.configuration).apply { uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO })
        fun pen(size: Float, weight: Int, color: Int = ink) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Letters.of(c, weight); this.color = color; isSubpixelText = true }
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val line = Paint().apply { color = hair; strokeWidth = .8f; style = Paint.Style.STROKE }; val wide = W - 2 * SIDE
        val body = pen(10.8f, 420); val strong = pen(10.8f, 640); val cell = pen(9.8f, 420); val name = pen(9.8f, 650); val top = pen(9.2f, 600, soft); val tiny = pen(8.6f, 480, soft); val mark = pen(10.8f, 500, soft)
        var number = 1; var page = on.page(1); var y = SIDE
        fun foot() { val t = if (pages > 0) "$number / $pages" else "$number"; page.drawText(t, W - SIDE - tiny.measureText(t), H - 32f, tiny); page.drawText(android.text.TextUtils.ellipsize(title, tiny, wide * .7f, android.text.TextUtils.TruncateAt.END).toString(), SIDE, H - 32f, tiny) }
        fun turn() { foot(); number++; page = on.page(number); y = SIDE }
        /** Whether [h] more fits on this page; else the next one begins. */
        fun room(h: Float): Boolean = if (y + h > H - FOOT && y > SIDE) { turn(); false } else true
        fun set(s: CharSequence, p: TextPaint, w: Float, lead: Float = 1.26f): StaticLayout = StaticLayout.Builder.obtain(s, 0, s.length, p, w.toInt()).setLineSpacing(0f, lead).setIncludePad(false).setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_HIGH_QUALITY).setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE).build()
        fun put(l: StaticLayout, x: Float, at: Float) { page.save(); page.translate(x, at); l.draw(page); page.restore() }
        /** Words, line by line over as many pages as they take, with [before] drawn beside the first line. No single line is left behind or sent ahead. */
        fun text(s: CharSequence, p: TextPaint, left: Float = 0f, gap: Float = 0f, lead: Float = 1.26f, before: (Canvas, Float) -> Unit = { _, _ -> }) {
            if (s.isEmpty()) return; val l = set(s, p, wide - left, lead); if (y > SIDE) y += gap; room(l.getLineBottom(minOf(1, l.lineCount - 1)).toFloat()); before(page, y + l.getLineBaseline(0)); var i = 0
            while (i < l.lineCount) {
                var e = i; while (e < l.lineCount && y + l.getLineBottom(e) - l.getLineTop(i) <= H - FOOT) e++; if (e == i) { turn(); continue }; if (e == l.lineCount - 1 && e - i > 2) e--
                page.save(); page.translate(SIDE + left, y - l.getLineTop(i)); page.clipRect(-4f, l.getLineTop(i).toFloat(), wide, l.getLineBottom(e - 1).toFloat()); l.draw(page); page.restore(); y += l.getLineBottom(e - 1) - l.getLineTop(i); i = e; if (i < l.lineCount) turn()
            }
        }
        fun rich(s: String) = coded(paper, s.replace("\t", ""))
        fun dot(s: CharSequence, gap: Float = 4.5f, left: Float = 0f) = text(s, body, left + 15f, gap) { cv, at -> if (left == 0f) cv.drawCircle(SIDE + 5.5f, at - 3.6f, 1.7f, fill(ink)) else cv.drawCircle(SIDE + left + 5.5f, at - 3.6f, 1.6f, Paint(line).apply { color = soft; isAntiAlias = true }) }
        fun counted(i: Int, s: CharSequence, gap: Float = 4.5f) = text(s, body, 20f, gap) { cv, at -> val t = "$i."; cv.drawText(t, SIDE + 14f - mark.measureText(t), at, mark) }
        /** A remark on a pale ground: what to watch out for. */
        fun remark(s: CharSequence) { val l = set(s, pen(10.2f, 460, warn), wide - 20f - 30f); val h = l.height + 11f; y += 6f; room(h); page.drawRoundRect(SIDE + 20f, y, W - SIDE, y + h, 5f, 5f, fill(amber)); page.drawText("!", SIDE + 29f, y + 5.5f + l.getLineBaseline(0), pen(10.8f, 760, warn)); put(l, SIDE + 41f, y + 5.5f); y += h + 1f }

        // A call that shows how something is done becomes a document to work from, with its parts numbered.
        val guide = n.steps.isNotEmpty(); var parts = 0; val head = pen(16f, 660)
        fun part(id: Int, next: Float = 40f) { val h = 24f + 26f + next; if (y > SIDE) { if (y + h > H - FOOT) turn() else y += 24f }; text((if (guide) "${++parts}. " else "") + c.getString(id), head); y += 5f }
        /** A table with its columns named, every cell as high as the highest of its row. */
        fun table(share: List<Float>, names: List<Int>, all: List<List<Pair<CharSequence, TextPaint>>>) {
            fun row(cells: List<Pair<CharSequence, TextPaint>>, ground: Int?, first: Boolean) {
                val l = cells.mapIndexed { i, (s, p) -> set(s, p, wide * share[i] - 16f, 1.22f) }; val h = l.maxOf { it.height } + 12f; if (ground != null) page.drawRect(SIDE, y, W - SIDE, y + h, fill(ground)); if (first) page.drawLine(SIDE, y, W - SIDE, y, line)
                var x = SIDE; for ((i, t) in l.withIndex()) { page.drawLine(x, y, x, y + h, line); put(t, x + 8f, y + 6f); x += wide * share[i] }; page.drawLine(W - SIDE, y, W - SIDE, y + h, line); y += h; page.drawLine(SIDE, y, W - SIDE, y, line)
            }
            fun high(cells: List<Pair<CharSequence, TextPaint>>) = cells.mapIndexed { i, (s, p) -> set(s, p, wide * share[i] - 16f, 1.22f).height }.max() + 12f
            val heads = names.map { c.getString(it) as CharSequence to top }; y += 4f; if (all.isNotEmpty()) room(high(heads) + high(all[0])); row(heads, pale, true)
            for (r in all) { if (!room(high(r))) row(heads, pale, true); row(r, null, false) }
        }

        text(title, pen(24f, 680), lead = 1.14f)
        text(listOfNotNull(call.name, Said.day(call.day, null) + " " + call.day.year, Tell.time(c, call.info.began.toLocalTime()), Said.long(call.ms), call.app?.let { com.jubayed.baithak.data.Apps.label(c, it) }).joinToString("  ·  "), pen(9.6f, 500, soft), gap = 8f)
        if (!whole) { y += 4f; remark(c.getString(R.string.paper_part)) }
        // What a model wrote is a text; what the rules picked are single sentences.
        if (n.told) text(rich(n.overview.joinToString(" ") { it.text }), pen(11.4f, 420), gap = 12f, lead = 1.36f) else { y += 6f; n.overview.forEach { dot(it.text) } }

        if (n.tools.isNotEmpty()) { part(R.string.call_tools, 90f); val use = n.tools.any { it.use.isNotEmpty() }
            table(if (use) listOf(.25f, .36f, .39f) else listOf(.35f, .65f), listOfNotNull(R.string.tool_name, R.string.tool_where, R.string.tool_use.takeIf { use }), n.tools.map { t -> listOfNotNull(t.name.replace("`", "") to name, coded(paper, if ('`' !in t.where && ' ' !in t.where && t.where.any { it == '.' || it == '/' }) "`${t.where}`" else t.where) to cell, if (use) coded(paper, t.use) to cell else null) }) }
        if (n.needs.isNotEmpty()) { part(R.string.call_needs); n.needs.forEach { dot(rich(it.text)) } }
        if (guide) { part(R.string.call_steps)
            if (n.steps.size > 2) n.steps.forEachIndexed { i, t -> counted(i + 1, rich(t.title), 3f) }
            n.steps.forEachIndexed { i, t -> val h = pen(12.6f, 650); if (y > SIDE && y + 70f > H - FOOT) turn(); text(rich(c.getString(R.string.step_title, i + 1, t.title)), h, gap = 17f); y += 1f; var k = 0
                t.does.forEach { l -> if (l.text.startsWith("\t! ")) { remark(rich(l.text.substring(3))); y += 3f } else if (l.text.startsWith("\t")) dot(rich(l.text), 3f, 20f) else counted(++k, rich(l.text)) }; t.mind.forEach { remark(rich(it.text)) } } }
        if (n.troubles.isNotEmpty()) { part(R.string.call_troubles, 90f); table(listOf(.38f, .62f), listOf(R.string.trouble_sees, R.string.trouble_does), n.troubles.map { t -> listOf(coded(paper, t.sees) to name, coded(paper, t.does) to cell) }) }
        fun list(id: Int, l: List<com.jubayed.baithak.core.Line>) { if (l.isNotEmpty()) { part(id); l.forEach { dot(rich(it.text)) } } }
        if (!guide) list(R.string.call_decided, n.decisions)
        val topics = n.topics.ifEmpty { if (n.told) emptyList() else n.chapters.filter { it.points.isNotEmpty() }.map { com.jubayed.baithak.core.Topic(it.title, "", it.points) } }
        if (topics.isNotEmpty()) { part(if (guide) R.string.call_also else R.string.call_main); topics.forEachIndexed { i, t -> if (y > SIDE && y + 50f > H - FOOT) turn(); text(rich(t.title), pen(12f, 650), gap = if (i == 0) 3f else 12f); if (t.result.isNotEmpty()) text(rich(t.result), strong, gap = 3f); t.points.forEach { dot(rich(it.text)) } } }
        if (guide) { list(R.string.call_good, n.facts); list(R.string.call_decided, n.decisions) }
        jobs.filter { !it.task.done }.takeIf { it.isNotEmpty() }?.let { l -> part(R.string.call_tasks); l.forEach { j -> val who = Share.owner(j.task, call.info); val s = android.text.SpannableStringBuilder(who + j.task.text.trimEnd('.')); if (who.isNotEmpty()) s.setSpan(Bold(c, 640), 0, who.length, 0); j.task.due?.let { d -> val a = s.length; s.append("  " + Said.day(d.date, null)); s.setSpan(android.text.style.ForegroundColorSpan(soft), a, s.length, 0) }
            text(s, body, 18f, 6f) { cv, at -> cv.drawRoundRect(SIDE + 1f, at - 8.6f, SIDE + 10.6f, at + 1f, 2.4f, 2.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.1f; color = ink }) } } }
        if (n.questions.isNotEmpty()) { part(R.string.call_open); n.questions.forEachIndexed { i, q -> counted(i + 1, rich(q.text)) } }
        if (!guide) list(R.string.call_facts, n.facts)
        foot()
    }

    fun kind(name: String) = when (name.substringAfterLast('.')) { "pdf" -> "application/pdf"; "ogg" -> "audio/ogg"; else -> "audio/mp4" }

    /** The one place a file waits in to be handed on; whatever was handed on before it goes. */
    private fun place(c: Context, title: String, call: Call, kind: String): File { val dir = File(c.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }; return File(dir, (title + ", " + Said.day(call.day, null)).replace(Regex("[^\\p{L}\\p{M}\\p{N} ,.-]"), "").take(70).trim() + ".$kind") }

    /** The recording of a call, as a file that any app plays: copied, so that the call keeps its own. */
    fun sound(c: Context, call: Call, from: File): File {
        val ogg = from.inputStream().use { val b = ByteArray(4); it.read(b) == 4 && String(b, Charsets.ISO_8859_1) == "OggS" }
        return place(c, call.title ?: call.name ?: "Call", call, if (ogg) "ogg" else "m4a").also { from.copyTo(it, overwrite = true) }
    }

    /** Puts [f] into the phone's Downloads, where the owner and every other app find it. Android asks nobody for that. */
    fun keep(c: Context, f: File): Uri {
        val r = c.contentResolver; val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, f.name); put(MediaStore.MediaColumns.MIME_TYPE, kind(f.name)); put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Baithak"); put(MediaStore.MediaColumns.IS_PENDING, 1) }
        val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw java.io.IOException("Downloads took nothing")
        try { r.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }; r.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) } catch (e: Exception) { runCatching { r.delete(u, null, null) }; throw e }
        return u
    }
    /** Opens what was kept in whatever app the owner reads such files with; false when there is none. */
    fun open(act: MainActivity, u: Uri, kind: String): Boolean = try { act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, kind).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true } catch (e: android.content.ActivityNotFoundException) { false }

    fun send(act: MainActivity, f: File) { val u = Uri.Builder().scheme("content").authority(act.packageName + ".paper").appendPath(f.name).build(); act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(kind(f.name)).putExtra(Intent.EXTRA_STREAM, u).apply { clipData = android.content.ClipData.newRawUri(f.name, u) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
}

/** Hands the one paper that was just made to the app it was sent to, and nothing else. */
class PaperProvider : ContentProvider() {
    override fun onCreate() = true
    private fun file(u: Uri): File { val dir = File(context!!.cacheDir, "share"); val f = File(dir, u.lastPathSegment ?: ""); if (f.canonicalFile.parentFile != dir.canonicalFile || !f.exists()) throw FileNotFoundException(); return f }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun getType(u: Uri) = Paper.kind(u.lastPathSegment ?: "")
    override fun query(u: Uri, want: Array<out String>?, a: String?, b: Array<out String>?, c: String?) = android.database.MatrixCursor(want ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { val f = file(u); addRow(columnNames.map { when (it) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } }) }
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, a: String?, b: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, a: String?, b: Array<out String>?) = 0
}
