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
    const val W = 595; const val H = 842; private const val SIDE = 56f

    /** What the pages are drawn on. */
    interface Press { fun page(number: Int): Canvas; fun write(to: java.io.OutputStream) }
    private class Pdf : Press {
        private val doc = PdfDocument(); private var open: PdfDocument.Page? = null
        override fun page(number: Int): Canvas { open?.let(doc::finishPage); return doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create()).also { open = it }.canvas }
        override fun write(to: java.io.OutputStream) { open?.let(doc::finishPage); doc.writeTo(to); doc.close() }
    }

    fun make(c: Context, call: Call, n: CallNotes, jobs: List<Job>, rows: List<Row>, on: Press = Pdf()): File {
        var page = on.page(1); var y = SIDE; var number = 1; val ink = 0xff15181f.toInt(); val soft = 0xff5b6270.toInt(); val day = c.resources.let { c.createConfigurationContext(android.content.res.Configuration(it.configuration).apply { uiMode = android.content.res.Configuration.UI_MODE_NIGHT_NO }).look }
        fun pen(size: Float, weight: Int, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Letters.of(c, weight); this.color = color }
        fun foot() { page.drawText("$number", W - SIDE - 8, H - 30f, pen(9f, 500, soft)) }
        fun room(h: Float) { if (y + h > H - SIDE) { foot(); number++; page = on.page(number); y = SIDE } }
        /** Puts words down, over as many pages as they take, line by line. */
        fun text(s: CharSequence, p: TextPaint, left: Float = 0f, gap: Float = 0f, before: (Canvas, Float) -> Unit = { _, _ -> }) {
            val l = StaticLayout.Builder.obtain(s, 0, s.length, p, (W - 2 * SIDE - left).toInt()).setLineSpacing(0f, 1.22f).setIncludePad(false).build(); y += gap; room((l.getLineBottom(minOf(1, l.lineCount - 1))).toFloat())
            var i = 0; before(page, y); while (i < l.lineCount) { var e = i; while (e < l.lineCount && y + l.getLineBottom(e) - l.getLineTop(i) <= H - SIDE) e++; if (e == i) { room(H.toFloat()); continue }
                val cv = page; cv.save(); cv.translate(SIDE + left, y - l.getLineTop(i)); cv.clipRect(-4f, l.getLineTop(i).toFloat(), W.toFloat(), l.getLineBottom(e - 1).toFloat()); l.draw(cv); cv.restore(); y += l.getLineBottom(e - 1) - l.getLineTop(i); i = e; if (i < l.lineCount) room(H.toFloat()) }
        }
        val body = pen(11f, 430, ink); val head = pen(14f, 680, ink); val small = pen(9.5f, 480, soft); val stitch = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND }
        val hues = Hue.all(call); fun hue(v: Int) = hues.getOrElse(v) { v }
        // A call that shows how something is done becomes a document with numbered parts, to work from.
        val guide = n.steps.isNotEmpty(); var parts = 0
        fun part(id: Int) { room(60f); text((if (guide) "${++parts}.  " else "") + c.getString(id), head, gap = 20f); y += 3f }
        fun line(s: String, voice: Int, more: String? = null) { val t = android.text.SpannableStringBuilder(s); if (more != null) { t.append("  $more"); t.setSpan(android.text.style.ForegroundColorSpan(soft), s.length, t.length, 0) }; text(t, body, 18f, 5f) { cv, at -> stitch.color = if (voice < 0) 0xffb9bec8.toInt() else day.thread(hue(voice)); cv.drawLine(SIDE + 1.5f, at + 7.5f, SIDE + 9.5f, at + 6.8f, stitch) } }
        val voices = rows.map { it.voice }; fun by(l: com.jubayed.baithak.core.Line) = if (call.flat) -1 else l.from.firstNotNullOfOrNull { voices.getOrNull(it) } ?: -1
        fun who(v: Int) = if (v < 0) null else if (v == 0) c.getString(R.string.paper_me) else call.info.name(v)

        /** A row of a table: every cell as high as the highest, with a hairline under them. It moves to the next page as one. */
        fun row(share: List<Float>, vararg cells: Pair<CharSequence, TextPaint>) {
            val all = W - 2 * SIDE; val l = cells.mapIndexed { i, (s, p) -> StaticLayout.Builder.obtain(s, 0, s.length, p, (all * share[i] - 10).toInt()).setLineSpacing(0f, 1.18f).setIncludePad(false).build() }; val h = l.maxOf { it.height }
            room(h + 11f); var left = SIDE; for ((i, x) in l.withIndex()) { page.save(); page.translate(left, y + 5); x.draw(page); page.restore(); left += all * share[i] }; y += h + 11; page.drawLine(SIDE, y, W - SIDE, y, Paint().apply { color = 0xffdfe2e8.toInt(); strokeWidth = .7f })
        }
        val names = pen(10.5f, 640, ink); val cell = pen(10.5f, 430, ink); val top = pen(9.5f, 600, soft)

        text(n.title, pen(24f, 700, ink)); text(listOfNotNull(call.name, Said.day(call.day, null) + " " + call.day.year, Tell.time(c, call.info.began.toLocalTime()), Said.long(call.ms)).joinToString("  ·  "), small, gap = 5f)
        if (guide && call.info.many) text(c.getString(R.string.paper_with, (1..call.info.voices).joinToString { call.info.name(it) }), small, gap = 2f); y += 8f
        n.overview.forEach { line(it.text, by(it), if (call.info.many && !n.told) who(by(it)) else null) }
        if (n.tools.isNotEmpty()) { part(R.string.call_tools); val w = listOf(.28f, .38f, .34f); row(w, c.getString(R.string.tool_name) to top, c.getString(R.string.tool_where) to top, c.getString(R.string.tool_use) to top); for (t in n.tools) row(w, t.name.replace("`", "") to names, coded(c, if ('`' !in t.where && ' ' !in t.where && t.where.isNotEmpty()) "`${t.where}`" else t.where) to cell, coded(c, t.use) to cell) }
        if (n.needs.isNotEmpty()) { part(R.string.call_needs); n.needs.forEach { l -> text(coded(c, l.text), body, 18f, 5f) { cv, at -> stitch.color = 0xffb9bec8.toInt(); cv.drawLine(SIDE + 1.5f, at + 7.5f, SIDE + 9.5f, at + 6.8f, stitch) } } }
        if (guide) { part(R.string.call_steps)
            if (n.steps.size > 4) n.steps.forEachIndexed { i, t -> text("${i + 1}.  ${t.title.replace("`", "")}", body, 0f, 3f) }
            n.steps.forEachIndexed { i, t -> room(70f); text(c.getString(R.string.step_title, i + 1, t.title.replace("`", "")), pen(12.5f, 680, ink), gap = 14f); y += 1f
                t.does.forEachIndexed { k, l -> text(coded(c, l.text), body, 20f, 4.5f) { cv, at -> cv.drawText("${k + 1}.", SIDE + 2, at + 10.5f, pen(10f, 560, soft)) } }
                t.mind.forEach { l -> text(coded(c, l.text), pen(10.5f, 560, 0xff8a5a00.toInt()), 20f, 4.5f) { cv, at -> cv.drawText("!", SIDE + 5, at + 10.5f, pen(11f, 700, 0xff8a5a00.toInt())) } } } }
        if (n.troubles.isNotEmpty()) { part(R.string.call_troubles); val w = listOf(.4f, .6f); row(w, c.getString(R.string.trouble_sees) to top, c.getString(R.string.trouble_does) to top); for (t in n.troubles) row(w, coded(c, t.sees) to names, coded(c, t.does) to cell) }
        if (n.topics.isNotEmpty()) { part(if (guide) R.string.call_also else R.string.call_main); n.topics.forEachIndexed { i, t -> text("${i + 1}.  ${t.title}", pen(11.5f, 660, ink), gap = 8f); if (t.result.isNotEmpty()) text(t.result, pen(11f, 560, ink), 18f, 3f); t.points.forEach { line(it.text, by(it)) } } }
        fun list(id: Int, l: List<com.jubayed.baithak.core.Line>) { if (l.isNotEmpty()) { part(id); l.forEach { line(it.text, by(it), who(by(it))) } } }
        list(R.string.call_decided, n.decisions)
        jobs.filter { !it.task.done }.takeIf { it.isNotEmpty() }?.let { l -> part(R.string.call_tasks); l.forEach { j -> text(Share.owner(j.task, call.info) + j.task.text.trimEnd('.') + (j.task.due?.let { "  (" + Said.day(it.date, null) + ")" } ?: ""), body, 18f, 6f) { cv, at -> stitch.color = ink; stitch.style = Paint.Style.STROKE; stitch.strokeWidth = 1.1f; cv.drawRoundRect(SIDE, at + 1.5f, SIDE + 10, at + 11.5f, 2.5f, 2.5f, stitch); stitch.style = Paint.Style.FILL; stitch.strokeWidth = 2.6f } } }
        list(R.string.call_open, n.questions); list(R.string.call_facts, n.facts)
        if (n.people.size > 1 && n.people.any { it.points.isNotEmpty() }) { part(R.string.call_who); n.people.filter { it.points.isNotEmpty() }.forEach { p -> text(who(p.voice) ?: "", pen(11.5f, 660, if (p.voice == 0) ink else day.name(hue(p.voice))), gap = 7f); p.points.forEach { line(it.text, p.voice) } } }
        foot()
        val f = place(c, n.title, call, "pdf")
        f.outputStream().use(on::write); return f
    }

    fun kind(name: String) = when (name.substringAfterLast('.')) { "pdf" -> "application/pdf"; "ogg" -> "audio/ogg"; else -> "audio/mp4" }

    /** The one place a file waits in to be handed on; whatever was handed on before it goes. */
    private fun place(c: Context, title: String, call: Call, kind: String): File { val dir = File(c.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }; return File(dir, (title + ", " + Said.day(call.day, null)).replace(Regex("[^\\p{L}\\p{M}\\p{N} ,.-]"), "").take(70).trim() + ".$kind") }

    /** The recording of a call, as a file that any app plays: copied, so that the call keeps its own. */
    fun sound(c: Context, call: Call, from: File): File {
        val ogg = from.inputStream().use { val b = ByteArray(4); it.read(b) == 4 && String(b, Charsets.ISO_8859_1) == "OggS" }
        return place(c, call.title ?: call.name ?: "Call", call, if (ogg) "ogg" else "m4a").also { from.copyTo(it, overwrite = true) }
    }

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
