// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * S8-A210: the app's own copy of a note another app lent once. [original] is the address it was lent
 * under, which the app can no longer read when the copy is needed; [savedAt] is when it was read.
 *
 * An open copy goes by [address] and never by [original], so whatever goes by a document's address (Save,
 * drafts, the check for changes by other apps) cannot take it for the original. The name is part of the
 * address, so kept unsaved text of a copy that is gone can still be named.
 */
data class SavedCopy(val original: Uri, val name: String, val savedAt: Long) {
    val address: Uri
        get() = Uri.Builder().scheme(SCHEME).appendPath(SavedCopyFiles.keyOf(original)).appendPath(name).build()

    companion object {
        private const val SCHEME = "pilcrow-copy"

        /** Whether [uri] is the address of a saved copy, there or not. */
        fun isAddress(uri: Uri): Boolean = uri.scheme == SCHEME
    }
}

/**
 * The saved copies on disk, one file each: `<baseDir>/saved_copies/<sha256(original)>.copy`, a small header
 * (magic, address, name, time, length) and then the note's bytes exactly as they were read.
 *
 * [baseDir] must be `Context.noBackupFilesDir`: the notes are other people's texts, and Android leaves that
 * folder out of every backup and device transfer. A file is written temp + fsync + atomic rename, so a kill
 * or a full disk leaves the copy before it or none, never a part of one. Blocking; [SavedCopies] orders it.
 */
class SavedCopyFiles(
    baseDir: File,
    // A seam: no descriptor's fsync can be made to fail on a developer machine.
    private val fsync: (FileDescriptor) -> Unit = FileDescriptor::sync,
) {
    private val dir = File(baseDir, "saved_copies")

    /** The [keyOf] of every note that has a copy. */
    fun keys(): Set<String> = names().filter { it.endsWith(SUFFIX) }.mapTo(HashSet()) { it.removeSuffix(SUFFIX) }

    /** The copy of [original] without its text, or null when there is none that can be read. */
    fun find(original: Uri): SavedCopy? = open(keyOf(original)) { copy, _, _ -> copy }

    /** The copy that goes by [address], with its bytes, or null when it is not there (any more). */
    fun read(address: Uri): Pair<SavedCopy, ByteArray>? {
        val key = keyIn(address) ?: return null
        return open(key) { copy, size, input ->
            if (copy.address == address) copy to input.readNote(size) else null
        }
    }

    /** The other notes whose copy has the same name and the same bytes. */
    fun twinsOf(copy: SavedCopy, bytes: ByteArray): List<Uri> = (keys() - keyOf(copy.original)).mapNotNull { key ->
        open(key) { other, size, input ->
            val same = other.name == copy.name && size == bytes.size && input.readNote(size).contentEquals(bytes)
            if (same) other.original else null
        }
    }

    /** Put [copy] in place of the one its note had. On any failure that one stays as it was. */
    @Throws(IOException::class)
    fun write(copy: SavedCopy, bytes: ByteArray) {
        dir.mkdirs()
        val target = File(dir, keyOf(copy.original) + SUFFIX)
        val temp = File(dir, target.name + TEMP)
        try {
            FileOutputStream(temp).use { file ->
                val out = DataOutputStream(BufferedOutputStream(file))
                out.writeInt(MAGIC)
                out.writeUTF(copy.original.toString())
                out.writeUTF(copy.name)
                out.writeLong(copy.savedAt)
                out.writeInt(bytes.size)
                out.write(bytes)
                out.flush()
                fsync(file.fd)
            }
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temp.delete() // there only when the write failed
        }
    }

    fun delete(key: String) {
        File(dir, key + SUFFIX).delete()
    }

    /** Remove what a write left that a kill cut short. Not while a write runs. */
    fun sweep() = names().filter { it.endsWith(TEMP) }.forEach { File(dir, it).delete() }

    private fun names(): List<String> = dir.list()?.asList().orEmpty()

    /** [block] gets the header, the number of bytes of the note and the stream they come from. */
    private fun <T> open(key: String, block: (SavedCopy, Int, DataInputStream) -> T?): T? = try {
        DataInputStream(BufferedInputStream(FileInputStream(File(dir, key + SUFFIX)))).use { input ->
            if (input.readInt() != MAGIC) return null
            val copy = SavedCopy(Uri.parse(input.readUTF()), input.readUTF(), input.readLong())
            block(copy, input.readInt(), input)
        }
    } catch (_: IOException) {
        null
    }

    /** The note's bytes: exactly [size] of them, or the file is not a whole copy. */
    private fun DataInputStream.readNote(size: Int): ByteArray =
        readBytes().also { if (it.size != size) throw IOException("not a whole copy") }

    companion object {
        private const val MAGIC = 0x50434F50 // "PCOP"
        private const val SUFFIX = ".copy"
        private const val TEMP = ".tmp"
        private val KEY = Regex("[0-9a-f]{64}")

        /** What the copy of the note at [original] is stored under. */
        fun keyOf(original: Uri): String = DraftFile.keyOf(original)

        /** The [keyOf] in the [address] of a copy, or null when it holds none. */
        fun keyIn(address: Uri): String? = address.pathSegments.firstOrNull()?.takeIf(KEY::matches)
    }
}
