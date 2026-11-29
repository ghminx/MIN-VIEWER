package org.minviewer.app

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import java.io.File
import java.io.IOException
import kotlin.random.Random

class LibraryBackupProbe : Instrumentation() {
    private lateinit var arguments: Bundle
    private lateinit var files: File
    private lateinit var imports: ImportedDocumentStore
    private lateinit var notes: PdfInkStore
    private lateinit var library: LibraryBackup
    private val formats = listOf("pdf", "hwp", "hwpx", "docx", "pptx")
    private val strokes = listOf(
        InkStroke(0, 0.0125f, Color.RED, listOf(InkPoint(0.25f, 0.26f, 0.7f, 0), InkPoint(0.5f, 0.42f, 0.8f, 10))),
        InkStroke(1, 0.0075f, Color.BLUE, listOf(InkPoint(0.325f, 0.3f, 1f, 0), InkPoint(0.575f, 0.54f, 1f, 10)))
    )

    override fun onCreate(arguments: Bundle) {
        this.arguments = arguments
        start()
    }

    override fun onStart() {
        files = targetContext.filesDir
        imports = ImportedDocumentStore(File(files, "imported-documents"))
        notes = PdfInkStore(File(files, "pdf-notes"))
        library = LibraryBackup(files)
        val result = Bundle()
        try {
            check(targetContext.packageName in listOf("org.minviewer.app.backupqa.source", "org.minviewer.app.backupqa.target"))
            when (arguments.getString("action")) {
                "seed" -> seed()
                "seed-target" -> addImport("existing.csv", "existing,data\n1,2\n".toByteArray())
                "verify-source" -> verify(false)
                "verify-target" -> verify(true)
                "verify-empty" -> verifyExistingOnly()
                "reject" -> reject()
                "hold" -> holdPublication()
                else -> error("시험 작업 누락")
            }
            result.putString("result", "LIBRARY_BACKUP_PASS")
            finish(Activity.RESULT_OK, result)
        } catch (error: Exception) {
            result.putString("error", error.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun seed() {
        val pdf = File(files, "sample.pdf")
        val document = PdfDocument()
        try {
            for (pageNumber in 1..2) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(400, 500, pageNumber).create())
                page.canvas.drawText("MIN backup QA page $pageNumber", 50f, 80f, Paint().apply { textSize = 18f })
                document.finishPage(page)
            }
            pdf.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
        val pdfNote = pdf.inputStream().use { notes.create(it, "qa.pdf", 2) }
        notes.save(pdfNote.copy(strokes = strokes))
        for (format in formats.drop(1)) {
            val original = fixture(format)
            val note = notes.createDocument(original, pdf, "qa.$format", 2, "backup-qa") { false }
            notes.save(note.copy(strokes = strokes))
            val imported = addImport("library-$format.$format", original.readBytes())
            imports.attachNote(imported.id, note.id)
        }
        addImport("qa.xlsx", fixture("xlsx").readBytes())
        // 4 KiB 이후 실패를 반환하는 시스템 저장 공급자 시험용 CSV
        val random = Random(2701)
        val csv = buildString { repeat(6000) { append("${random.nextInt()},${random.nextInt()}\n") } }
        addImport("qa.csv", csv.toByteArray())
    }

    private fun fixture(format: String) = File(files, "fixture.$format")

    private fun addImport(name: String, bytes: ByteArray): ImportedDocumentStore.Entry =
        imports.commit(imports.prepare(bytes.inputStream(), name) { false })

    private fun verify(target: Boolean) {
        val restoredNotes = notes.all().associateBy { it.name.removePrefix("[필기] ") }
        check(restoredNotes.keys == formats.map { "qa.$it" }.toSet())
        val documents = imports.all().associateBy { it.name }
        check(documents.size == if (target) 7 else 6)
        if (target) check(imports.file(documents.getValue("existing.csv").id).readText() == "existing,data\n1,2\n")
        for (format in formats) {
            val note = notes.load(restoredNotes.getValue("qa.$format").id)
            check(note.strokes == strokes && note.pages == 2)
            val pdf = notes.original(note.id)
            check(pdf.readBytes().contentEquals(File(files, "sample.pdf").readBytes()))
            if (format == "pdf") continue
            val original = File(pdf.parentFile, "source.$format")
            check(original.readBytes().contentEquals(fixture(format).readBytes()))
            val linked = documents.getValue("library-$format.$format")
            check(linked.noteId == note.id && imports.file(linked.id).readBytes().contentEquals(original.readBytes()))
        }
        check(imports.file(documents.getValue("qa.xlsx").id).readBytes().contentEquals(fixture("xlsx").readBytes()))
        val random = Random(2701)
        val csv = buildString { repeat(6000) { append("${random.nextInt()},${random.nextInt()}\n") } }
        check(imports.file(documents.getValue("qa.csv").id).readText() == csv)
    }

    private fun verifyExistingOnly() {
        check(notes.all().isEmpty())
        val existing = imports.all().single()
        check(existing.name == "existing.csv" && imports.file(existing.id).readText() == "existing,data\n1,2\n")
        check(!File(files, ".library-restore").exists() && !File(files, ".library-restore-trash").exists())
    }

    private fun reject() {
        val archive = File(files, requireNotNull(arguments.getString("archive")))
        val outcome = runCatching { archive.inputStream().use { library.restore(it) { false } } }
        check(outcome.exceptionOrNull().let { it is IOException || it is IllegalArgumentException })
        verifyExistingOnly()
    }

    private fun holdPublication() {
        val archive = File(files, "complete.zip")
        archive.inputStream().use { input ->
            library.restore(input) {
                if (File(files, ".library-restore/publishing").isFile && notes.all().size == 1) {
                    File(files, "publication-held").writeText("first note published")
                    Thread.sleep(120_000)
                }
                false
            }
        }
        error("첫 반영 이후 강제 종료가 실행되지 않음")
    }
}
