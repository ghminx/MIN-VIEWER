package org.minviewer.app

import android.content.Context
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class LibraryBackup(private val files: File) {
    constructor(context: Context) : this(context.filesDir)

    private val stage = File(files, ".library-restore")
    private val trash = File(files, ".library-restore-trash")
    private val notes = PdfInkStore(File(files, NOTES))
    private val documents = ImportedDocumentStore(File(files, DOCUMENTS))

    fun backup(output: OutputStream, canceled: () -> Boolean) = synchronized(lock) {
        recover()
        val saved = documents.all()
        val noteEntries = notes.all()
        val noteIndexes = noteEntries.mapIndexed { index, note -> note.id to index }.toMap()
        require(saved.all { it.noteId == null || it.noteId in noteIndexes }) { "연결된 필기 문서가 없습니다." }
        require(noteEntries.all { it.error == null }) { "손상된 필기 문서를 확인해 주세요." }
        require(saved.size + noteEntries.size <= MAX_ITEMS) { "문서 수가 너무 많습니다." }

        ZipOutputStream(output).use { zip ->
            zip.writeText("library-version", VERSION)
            val nested = object : FilterOutputStream(zip) {
                override fun write(bytes: ByteArray, offset: Int, length: Int) = zip.write(bytes, offset, length)
                override fun close() = flush()
            }
            noteEntries.forEachIndexed { index, note ->
                checkCancellation(canceled)
                zip.putNextEntry(ZipEntry("notes/$index.zip"))
                notes.backup(note.id, nested, canceled)
                zip.closeEntry()
            }
            saved.forEachIndexed { index, document ->
                checkCancellation(canceled)
                val link = document.noteId?.let { "-${noteIndexes.getValue(it)}" }.orEmpty()
                zip.putNextEntry(ZipEntry("documents/${noteEntries.size + index}$link.zip"))
                documents.backupForLibrary(document.id, nested) { canceled() }
                zip.closeEntry()
            }
            checkCancellation(canceled)
            zip.writeText("library-end", (saved.size + noteEntries.size).toString())
        }
    }

    fun restore(input: InputStream, canceled: () -> Boolean): Int = synchronized(lock) {
        recover()
        if (!stage.mkdir()) throw IOException("전체 복원 준비 폴더를 만들 수 없습니다.")
        try {
            val count = unpack(input, canceled)
            publish(canceled)
            count
        } catch (error: Exception) {
            try {
                recover()
            } catch (cleanup: IOException) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    fun recover() = synchronized(lock) {
        removeTree(trash)
        if (!stage.exists()) return@synchronized
        val journal = File(stage, "publishing")
        if (journal.isFile) {
            for (path in journal.readLines()) {
                val folder = path.substringBefore('/')
                val id = path.substringAfter('/')
                if (folder !in stores || runCatching { UUID.fromString(id).toString() }.getOrNull() != id) {
                    throw IOException("전체 복원 정리 정보가 손상됐습니다.")
                }
                val staged = File(stage, path)
                val target = File(files, path)
                if (!staged.exists() && target.exists()) Files.move(target.toPath(), staged.toPath())
            }
        }
        retireStage()
        removeTree(trash)
    }

    private fun unpack(input: InputStream, canceled: () -> Boolean): Int {
        val stagedNotes = PdfInkStore(File(stage, NOTES))
        val stagedDocuments = ImportedDocumentStore(File(stage, DOCUMENTS))
        val restoredNotes = mutableMapOf<Int, String>()
        val linked = mutableListOf<Pair<String, Int>>()
        val indexes = mutableSetOf<Int>()
        val item = File(stage, "item.zip")
        val buffer = ByteArray(65536)

        val archive = ArchiveInput(input)
        ZipInputStream(archive).use { zip ->
            require(zip.nextEntry?.name == "library-version" && zip.readText(64) == VERSION) {
                "지원하지 않는 전체 백업입니다."
            }
            while (true) {
                checkCancellation(canceled)
                val entry = zip.nextEntry ?: throw IOException("전체 백업이 끝나기 전에 중단되었습니다.")
                if (entry.name == "library-end") {
                    require(zip.readText(16) == indexes.size.toString() && zip.nextEntry == null) {
                        "전체 백업이 누락되었거나 손상되었습니다."
                    }
                    archive.checkEnd(indexes.size + 2, buffer, canceled)
                    break
                }
                val parts = itemName.matchEntire(entry.name) ?: throw IOException("전체 백업 항목이 잘못되었습니다.")
                val (kind, index, link) = parts.destructured
                val number = index.toInt()
                require(number < MAX_ITEMS && indexes.add(number) && (kind == "documents" || link.isEmpty())) {
                    "전체 백업 항목이 잘못되었습니다."
                }
                item.outputStream().use { output ->
                    var bytes = 0L
                    while (true) {
                        checkCancellation(canceled)
                        val count = zip.read(buffer)
                        if (count < 0) break
                        bytes += count
                        require(bytes <= MAX_ENTRY) { "백업 항목이 너무 큽니다." }
                        output.write(buffer, 0, count)
                    }
                }
                item.inputStream().buffered().use { nested ->
                    if (kind == "notes") {
                        restoredNotes[number] = stagedNotes.restore(nested, canceled).id
                    } else {
                        val document = stagedDocuments.restore(nested) { canceled() }
                        if (link.isNotEmpty()) linked.add(document.id to link.toInt())
                    }
                }
                Files.delete(item.toPath())
            }
        }

        linked.forEach { (id, index) ->
            checkCancellation(canceled)
            val noteId = restoredNotes[index] ?: throw IOException("연결된 필기 문서가 백업에 없습니다.")
            stagedDocuments.attachNote(id, noteId)
        }
        return indexes.size - linked.map { it.second }.toSet().size
    }

    private fun publish(canceled: () -> Boolean) {
        val paths = stores.flatMap { folder ->
            val source = File(stage, folder)
            if (!source.exists()) return@flatMap emptyList()
            val root = File(files, folder)
            if (!root.isDirectory && !root.mkdir()) throw IOException("보관함을 만들 수 없습니다.")
            val entries = source.listFiles() ?: throw IOException("복원 준비 폴더를 읽을 수 없습니다.")
            entries.filter { it.isDirectory }.map { "$folder/${it.name}" }
        }
        // 공개 이동 전 대상 목록을 확정하여 강제 종료 후 이동한 항목만 되돌릴 수 있도록 함
        val pending = File(stage, "publishing.tmp")
        pending.outputStream().use { output ->
            paths.forEach { output.write("$it\n".toByteArray(Charsets.UTF_8)) }
            output.fd.sync()
        }
        Files.move(pending.toPath(), File(stage, "publishing").toPath())
        for (path in paths) {
            checkCancellation(canceled)
            val target = File(files, path)
            if (target.exists()) throw FileAlreadyExistsException(path)
            Files.move(File(stage, path).toPath(), target.toPath())
        }
        checkCancellation(canceled)
        retireStage()
        trash.deleteRecursively()
    }

    private fun retireStage() {
        if (!stage.renameTo(trash)) throw IOException("전체 복원 작업을 마무리하지 못했습니다.")
    }

    private fun removeTree(directory: File) {
        if (!directory.deleteRecursively()) throw IOException("전체 복원 임시 폴더를 정리하지 못했습니다.")
    }

    private fun ZipOutputStream.writeText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun ZipInputStream.readText(limit: Int): String {
        val bytes = ByteArray(limit)
        var length = 0
        while (length < limit) {
            val read = read(bytes, length, limit - length)
            if (read < 0) return String(bytes, 0, length, Charsets.UTF_8)
            length += read
        }
        throw IOException("전체 백업 정보가 너무 깁니다.")
    }

    private fun checkCancellation(canceled: () -> Boolean) {
        if (canceled()) throw InterruptedIOException("작업을 취소했습니다.")
    }

    private class ArchiveInput(input: InputStream) : FilterInputStream(input) {
        private val tail = ByteArray(22)

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(bytes, offset, length)
            if (count <= 0) return count
            val retained = minOf(count, tail.size)
            tail.copyInto(tail, 0, retained)
            bytes.copyInto(tail, tail.size - retained, offset + count - retained, offset + count)
            return count
        }

        override fun read(): Int {
            val byte = ByteArray(1)
            return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 255
        }

        fun checkEnd(entries: Int, buffer: ByteArray, canceled: () -> Boolean) {
            // ZipInputStream이 읽지 않는 ZIP 디렉터리와 종료 레코드까지 확인
            while (read(buffer) != -1) {
                if (canceled()) throw InterruptedIOException("작업을 취소했습니다.")
            }
            val end = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
            require(end.int == 0x06054b50 && end.int == 0 &&
                end.short.toInt() == entries && end.short.toInt() == entries && end.getShort(20).toInt() == 0) {
                "전체 백업 ZIP의 끝부분이 없거나 손상되었습니다."
            }
        }
    }

    private companion object {
        const val VERSION = "MIN_VIEWER_LIBRARY_1"
        const val NOTES = "pdf-notes"
        const val DOCUMENTS = "imported-documents"
        const val MAX_ITEMS = 10_000
        const val MAX_ENTRY = 1034L * 1024 * 1024
        val stores = listOf(NOTES, DOCUMENTS)
        val itemName = Regex("(notes|documents)/([0-9]{1,4})(?:-([0-9]{1,4}))?\\.zip")
        val lock = Any()
    }
}
