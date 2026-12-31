// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.repository

import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * The largest file [FileRepository.readFile] will read: 20 MiB.
 *
 * Peak heap during a read is about 6 to 7 times the byte length: the read buffer, its copy, the
 * strict-decode CharBuffer (2 bytes per char) and the String. 20 MiB therefore costs about 140 MB,
 * safely under the 256 MB heap limits of typical devices, and it sits above the 10M-char reader
 * ceiling (`PrepareReaderModelUseCase`), which already degrades large documents that do fit.
 */
const val MAX_FILE_BYTES: Int = 20 * 1024 * 1024

/** A file is larger than [MAX_FILE_BYTES], or reading it ran out of memory. Carried in a failed `Result`. */
class FileTooLargeException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * A WAL save that could not be committed and remains stranded after launch recovery — the target URI
 * became permanently inaccessible (deleted / SAF permission lost) so [recoverPendingSaves] can never
 * land it. Surfaced so the user can rescue the bytes elsewhere or discard them (never auto-discarded).
 *
 * @param key   the journal slot key (stable per target).
 * @param uri   the original (now-inaccessible) target URI.
 * @param displayName best-effort name for the original target (for the user to recognise it).
 */
data class StrandedSlot(val key: String, val uri: Uri, val displayName: String)

/**
 * A file's text, and whether its bytes were valid UTF-8 (NEW-12).
 *
 * Every save writes UTF-8, so [isUtf8] answers "would saving this text back reproduce the file's
 * encoding?". When it is false, [content] was decoded leniently for display only — each invalid
 * sequence became U+FFFD — and writing it over the original would replace the user's bytes
 * (Safeguards 1 and 2). The repository only reports this; refusing the save is the ViewModel's job.
 *
 * [rawBytes] are the bytes of a file that is not UTF-8, which [content] cannot give back (S8-A210); null for
 * one over [MAX_SAVED_COPY_BYTES]. [savedCopy] is set when this is the app's own copy of a note, not a file.
 */
data class FileText(
    val content: String,
    val isUtf8: Boolean,
    val rawBytes: ByteArray? = null,
    val savedCopy: SavedCopy? = null,
)

/** The largest note the app keeps a copy of (S8-A210): 1 MiB. */
const val MAX_SAVED_COPY_BYTES: Int = 1024 * 1024

/** The file's bytes exactly as they were read, or null when there are more than [MAX_SAVED_COPY_BYTES]. */
internal fun FileText.bytesForCopy(): ByteArray? = when {
    !isUtf8 -> rawBytes
    content.length > MAX_SAVED_COPY_BYTES -> null // a character is one byte or more: not worth encoding
    else -> content.toByteArray(Charsets.UTF_8).takeIf { it.size <= MAX_SAVED_COPY_BYTES }
}

/**
 * Decode [bytes] as UTF-8 STRICTLY, so an invalid sequence is detected instead of silently
 * becoming U+FFFD (NEW-12). Valid UTF-8 — a UTF-8 BOM included, which decodes to U+FEFF — encodes
 * back to exactly the same bytes, so it is safe to save. Anything else is still shown, decoded
 * leniently as before, but reported as not UTF-8 so the ViewModel refuses to save over it.
 */
internal fun decodeUtf8(bytes: ByteArray): FileText = try {
    val strict = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    FileText(strict.decode(ByteBuffer.wrap(bytes)).toString(), isUtf8 = true)
} catch (_: CharacterCodingException) {
    FileText(
        bytes.toString(Charsets.UTF_8),
        isUtf8 = false,
        rawBytes = bytes.takeIf { it.size <= MAX_SAVED_COPY_BYTES },
    )
}

/**
 * S8-A142 T5: what asking the provider about a file found. [Missing] is the provider saying the
 * document is not there (gone, moved, renamed); [Unknown] is anything else that stopped the answer
 * (no grant, a provider error), which is NOT a reason to call the file missing.
 */
sealed interface FileCheck {
    /** [name] is what the file is called now (S8-A197); null when the provider does not say. */
    data class Present(val lastModified: Long?, val name: String? = null) : FileCheck
    data object Missing : FileCheck
    data object Unknown : FileCheck
}

/**
 * Abstraction for file access. v1 implements single-file via ContentResolver.
 * vNext hook: tree-URI (Obsidian-style vault) can be added later without ViewModel changes.
 */
// Over the threshold since S8-A55 (releasePersistableUriPermission, the counterpart of the take):
// the grant calls belong with the file they grant, and splitting the interface would touch every fake.
// S8-A142 T5 adds checkFile, a default method, for the same reason.
@Suppress("TooManyFunctions")
interface FileRepository {
    /**
     * Read the content of a file by URI, decoded as UTF-8, with whether the bytes were valid UTF-8
     * ([FileText.isUtf8]). v1: single document. vNext: could extend to folder tree or cloud index.
     */
    suspend fun readFile(uri: Uri): Result<FileText>

    /**
     * Save content back to a file at the given URI. Crash-safe (Safeguard 1, no data loss):
     * the full new content is staged durably on disk and fsynced BEFORE the target is truncated,
     * so process death in the write window never loses the user's content — it is recovered by
     * [recoverPendingSaves] on the next launch.
     */
    suspend fun saveFile(uri: Uri, content: String): Result<Unit>

    /**
     * Re-apply any save that was interrupted before it could complete (Safeguard 1).
     * Called once per process at launch. Idempotent and never throws to the caller;
     * returns the number of pending saves successfully recovered.
     */
    suspend fun recoverPendingSaves(): Result<Int>

    /**
     * Take persistent read/write permission for a URI.
     * v1: SAF ContentResolver.takePersistableUriPermission().
     * vNext: could handle multi-file permission bookkeeping.
     */
    suspend fun takePersistableUriPermission(uri: Uri): Result<Unit>

    /** Best-effort display name for a URI (OpenableColumns.DISPLAY_NAME, falls back to last path segment). */
    suspend fun displayName(uri: Uri): String

    /** Whether a persisted read permission is still held for [uri] (for greying lost recents). */
    fun hasPersistedPermission(uri: Uri): Boolean

    /**
     * Whether a persisted *write* permission is still held for [uri] — the honest "can this be saved
     * in place?" signal. A file opened read-only via "Open with" holds at most a read grant, so an
     * in-place save would fail; the UI uses this to offer Save-As instead. Read-only query; touches
     * no save path.
     */
    fun hasPersistedWritePermission(uri: Uri): Boolean

    /**
     * S8-A55: give back a persisted grant this app took for [uri] and no longer wants (a file picked
     * for "Allow editing" that was not the open one). Best-effort; the default does nothing.
     */
    suspend fun releasePersistableUriPermission(uri: Uri) {}

    /**
     * S8-A142 T5: whether [uri] still names a file, and when it was last changed, asked of the
     * provider off the main thread. Opens nothing and touches no content. The default knows nothing.
     */
    suspend fun checkFile(uri: Uri): FileCheck = FileCheck.Unknown

    /**
     * The WAL slots still pending after launch recovery — i.e. saves that could not be committed and
     * are stranded (Safeguard 1: their content is preserved but not yet actionable). Acquires the
     * same journal lock as [saveFile]/[recoverPendingSaves], so a call suspends until launch-time
     * recovery finishes; whatever it returns is, by definition, stranded. Read-only — no slot is
     * discarded and no write-ordering is touched.
     */
    suspend fun strandedSlots(): Result<List<StrandedSlot>>

    /**
     * Rescue a stranded slot ([slotKey]) by writing its **raw staged bytes verbatim** to a new
     * user-chosen [targetUri] (the bytes were already line-ending-processed when staged, so they are
     * NOT re-processed — Safeguard 2), then discarding the slot on success. The currently-open
     * document is never read or modified. Reuses the unchanged file-commit primitive; on failure the
     * slot is kept (never auto-discarded).
     */
    suspend fun saveStrandedSlotToTarget(slotKey: String, targetUri: Uri): Result<Unit>

    /**
     * Explicitly discard a stranded slot ([key]) at the user's request (the "Discard" action). Only
     * ever user-initiated — recovery/error paths must never auto-discard (Safeguard 1).
     */
    suspend fun discardSlot(key: String): Result<Unit>

    // vNext hooks (not implemented in v1, but interface is ready):
    // suspend fun listFiles(treeUri: Uri): Result<List<FileMetadata>>
    // suspend fun openFile(uri: Uri, mode: OpenMode): Result<Pair<Uri, String>>
}
