// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.EventListener
import coil.decode.DataSource
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.pilcrowmd.R
import com.pilcrowmd.repository.DocumentFolders
import com.pilcrowmd.repository.ImageLookup
import com.pilcrowmd.repository.RelativeImageResolver
import io.noties.markwon.Markwon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * S8-A200: a picture keeps its height while its pixels load again, and the cache never answers with another
 * picture. A load ends on the main looper, which runs here only when a test says so ([load]), so what is
 * measured before that is the block as the reader first lays it out.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureHeightTest {

    private lateinit var activity: Activity
    private lateinit var screen: FrameLayout
    private lateinit var files: Files
    private lateinit var images: ReaderImages
    private lateinit var markwon: Markwon
    private var started = 0
    private val sources = CopyOnWriteArrayList<DataSource>()
    private val found = ConcurrentHashMap<Pair<Uri, String>, ImageLookup>()
    private val resolved = CopyOnWriteArrayList<Uri>()

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        screen = FrameLayout(activity).also { activity.setContentView(it) }
        files = provider(DocumentFolders.EXTERNAL_STORAGE)
        val watcher = object : EventListener {
            override fun onStart(request: ImageRequest) {
                started++
            }

            override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                sources += result.dataSource
            }
        }
        val resolver = RelativeImageResolver { note, path ->
            resolved += note
            found[note to path] ?: ImageLookup.Unavailable
        }
        val loader = MarkdownImageLoader.createImageLoader(activity, eventListener = watcher, relativeImages = resolver)
        images = ReaderImages(loader, ImageBase().apply { noteUri = NOTE })
        markwon = buildPilcrowMarkwon(activity, images = images)
    }

    // --- Found again in the cache, and never the wrong picture

    @Test
    fun `an embedded picture is found again in the cache`() = assertCachedOnSecondBind(embedded(png(40, 30)))

    @Test
    fun `a content picture is found again in the cache`() {
        files.put("photo.png", png(40, 30), date = 1_000)
        assertCachedOnSecondBind(files.uri("photo.png").toString())
    }

    @Test
    fun `a relative picture is found again in the cache`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        assertCachedOnSecondBind("images/hut.png")
    }

    private fun assertCachedOnSecondBind(destination: String) {
        load(bind("![Hut]($destination)"))
        val again = load(bind("![Hut]($destination)"))

        assertEquals(40, bitmapOf(again).width)
        assertEquals(2, sources.size)
        assertEquals(DataSource.MEMORY_CACHE, sources[1])
    }

    @Test
    fun `two embedded pictures are two pictures in the cache`() {
        load(bind("![A](${embedded(png(40, 30))})"))
        assertEquals(24, bitmapOf(load(bind("![B](${embedded(png(24, 12))})"))).width)
    }

    @Test
    fun `another note's picture at the same relative path is its own`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        load(bind("![Hut](images/hut.png)"))
        images.base.noteUri = OTHER_NOTE
        relative("images/hut.png", png(24, 12), date = 1_000, note = OTHER_NOTE, name = "other.png")

        val other = bind("![Hut](images/hut.png)")
        assertFalse("no room held at the first note's size", other.picture().isHeld())
        assertEquals(24, bitmapOf(load(other)).width)
    }

    @Test
    fun `a relative picture changed on disk shows the new one, at its own size`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        load(bind("![Hut](images/hut.png)"))
        relative("images/hut.png", png(24, 12), date = 2_000)

        val changed = load(bind("![Hut](images/hut.png)"))
        assertEquals(24, bitmapOf(changed).width)
        assertEquals(px(12), changed.picture().bounds.height())
    }

    @Test
    fun `a content picture changed on disk shows the new one`() {
        files.put("photo.png", png(40, 30), date = 1_000)
        load(bind("![Photo](${files.uri("photo.png")})"))
        files.put("photo.png", png(24, 12), date = 2_000)

        assertEquals(24, bitmapOf(load(bind("![Photo](${files.uri("photo.png")})"))).width)
    }

    @Test
    fun `a picture whose provider gives no date is read again every time`() {
        files.put("photo.png", png(40, 30), date = null)
        load(bind("![Photo](${files.uri("photo.png")})"))
        // As many bytes as the first one, so that only the missing date can tell that it may have changed.
        files.put("photo.png", png(24, 12).copyOf(png(40, 30).size), date = null)

        assertEquals(24, bitmapOf(load(bind("![Photo](${files.uri("photo.png")})"))).width)
    }

    // --- The height is there from the first layout

    @Test
    fun `a picture seen before has its final height before it is loaded, also out of the cache`() {
        for (markdown in everyPlace(embedded(png(300, 200)))) {
            val seen = load(bind(markdown))
            images.loader.memoryCache?.clear()

            val again = bind(markdown)
            assertFalse("not loaded yet: $markdown", again.picture().result is BitmapDrawable)
            assertEquals(markdown.take(20), seen.height, again.height)
            assertEquals(markdown.take(20), seen.height, load(again).height)
        }
    }

    @Test
    fun `a used view, laid out at another width, gives a seen picture its final height at once`() {
        val markdown = "![Hut](${embedded(png(2_000, 1_000))})"
        val seen = load(bind(markdown))
        val used = bind("Some words.", width = WIDTH / 2)

        markwon.setMarkdown(used, markdown)
        layOut(used, WIDTH)

        assertEquals(seen.height, used.height)
        assertTrue("fills the column: ${seen.height}", seen.height >= WIDTH / 2)
    }

    @Test
    fun `a used view of the same width gives a seen picture its final height at once`() {
        val markdown = "![Hut](${embedded(png(2_000, 1_000))})"
        val seen = load(bind(markdown))
        val used = bind("Some words.")

        markwon.setMarkdown(used, markdown)
        layOut(used, WIDTH)

        assertEquals(seen.height, used.height)
    }

    @Test
    fun `a loaded picture follows a new width both ways`() {
        val view = load(bind("![Hut](${embedded(png(2_000, 1_000))})"))
        val before = view.height
        layOut(view, WIDTH / 2)
        assertEquals(WIDTH / 2, view.picture().bounds.width())
        layOut(view, WIDTH)
        assertEquals(before, view.height)
    }

    @Test
    fun `a picture measured ahead has its final height the first time it is shown`() {
        relative("images/wide.png", png(3_000, 1_100), date = 1_000)
        files.put("tall.png", png(300, 9_001), date = 1_000)
        val small = embedded(png(33, 21))
        val pictures = listOf("images/wide.png", files.uri("tall.png").toString(), small)
        measure(pictures)

        for (picture in pictures) {
            val view = bind("![Hut]($picture)")
            val first = view.height
            assertFalse("not loaded yet", view.picture().result is BitmapDrawable)
            assertTrue("held: $first", first >= px(21))
            assertEquals(picture.take(30), first, load(view).height)
            assertTrue(view.picture().result is BitmapDrawable)
        }
    }

    @Test
    fun `a picture another note has in the cache is measured all the same`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        images.base.noteUri = OTHER_NOTE
        found[OTHER_NOTE to "images/hut.png"] = found.getValue(NOTE to "images/hut.png")
        load(bind("![Hut](images/hut.png)"))
        images.base.noteUri = NOTE
        measure(listOf("images/hut.png"))

        assertEquals(px(30), bind("![Hut](images/hut.png)").picture().bounds.height())
    }

    @Test
    fun `a photo stored on its side is measured upright, as it is shown`() {
        val photo = embedded(turnedJpeg(300, 200), "image/jpeg")
        measure(listOf(photo))

        val view = bind("![Photo]($photo)")
        assertEquals(px(200) to px(300), view.picture().bounds.width() to view.picture().bounds.height())
        val shown = bitmapOf(load(view))
        assertEquals(200 to 300, shown.width to shown.height)
    }

    /** Android's reader of rotation data stops at this block with an exception that is no IOException. */
    @Test
    fun `a photo with broken rotation data is measured as upright, and shows no placeholder first`() {
        val photo = embedded(jpegWithExif(300, 200, BROKEN_TIFF), "image/jpeg")
        assertThrows(NumberFormatException::class.java) {
            ExifInterface(jpegWithExif(300, 200, BROKEN_TIFF).inputStream())
        }
        measure(listOf(photo))

        val view = bind("![Photo]($photo)")
        assertFalse("no placeholder", view.picture().result is ImagePlaceholderDrawable)
        assertEquals(px(300) to px(200), view.picture().bounds.width() to view.picture().bounds.height())
        val shown = bitmapOf(load(view))
        assertEquals(300 to 200, shown.width to shown.height)
    }

    @Test
    fun `measuring ahead leaves a provider alone that may have to download`() {
        val cloud = provider("com.example.cloud")
        cloud.put("photo.png", png(40, 30), date = 1_000)
        measure(listOf(cloud.uri("photo.png").toString()))

        assertEquals("files opened", 0, cloud.opened)
        assertEquals("rows asked for", 0, cloud.queried)
        assertEquals(40, bitmapOf(load(bind("![Photo](${cloud.uri("photo.png")})"))).width)
    }

    @Test
    fun `measuring ahead does not look for the pictures of a note in a cloud folder`() {
        val inTree = Uri.parse("content://com.example.cloud/tree/notes/document/trip.md")
        val picked = Uri.parse("content://com.example.cloud/document/trip.md")
        for (note in listOf(inTree, picked)) {
            relative("images/hut.png", png(40, 30), date = 1_000, note = note)
            measure(listOf("images/hut.png", "images/lake.png"), note)
        }

        assertEquals("notes looked up", emptyList<Uri>(), resolved)
    }

    @Test
    fun `a note another app shared is measured when it is in a folder on the device`() {
        val shared = Uri.parse("content://com.example.files/shared/trip.md")
        relative("images/hut.png", png(40, 30), date = 1_000, note = shared)
        measure(listOf("images/hut.png"), shared)

        images.base.noteUri = shared
        assertEquals(px(30), bind("![Hut](images/hut.png)").picture().bounds.height())
    }

    @Test
    fun `a picture that cannot be shown has its placeholder at once, and shows once it can`() {
        found[NOTE to "images/hut.png"] = ImageLookup.NeedsFolder
        val waiting = load(bind("![Hut](images/hut.png)"))

        val again = bind("![Hut](images/hut.png)")
        assertEquals(waiting.height, again.height)
        val placeholder = again.picture().result as ImagePlaceholderDrawable
        assertEquals(ImagePlaceholderDrawable.TAP_TO_SHOW, placeholder.actionLabel)

        relative("images/hut.png", png(40, 30), date = 1_000)
        assertEquals(40, bitmapOf(load(bind("![Hut](images/hut.png)"))).width)
    }

    // --- The picture itself still comes

    @Test
    fun `a picture that lands in the room held for it sets the text again, so it is drawn`() {
        val markdown = "![Hut](${embedded(png(300, 200))})"
        load(bind(markdown))
        // A used view of the same width: its first layout has nothing to correct, so posts no text of its own.
        val again = bind("Some words.")
        markwon.setMarkdown(again, markdown)
        layOut(again, WIDTH)
        var set = 0
        again.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (again.picture().result is BitmapDrawable) set++
            }
        })
        load(again)

        assertTrue("text set after the picture came: $set", set > 0)
    }

    @Test
    fun `a view taken off screen before its picture came loads it when it is back`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        val view = PictureTextView(activity, null)
        screen.addView(view)
        markwon.setMarkdown(view, "![Hut](images/hut.png)")
        screen.removeView(view) // Markwon stops the load
        settle()
        assertFalse("stopped", view.picture().hasResult())

        screen.addView(view)

        assertEquals(40, bitmapOf(load(view)).width)
    }

    /** The reader's own bind marks search hits after the text is set, and the list attaches the view after that. */
    @Test
    fun `a new block loads its picture once, with a search hit in it too`() {
        relative("images/hut.png", png(40, 30), date = 1_000)
        for (query in listOf("", "words")) {
            started = 0
            val list = RecyclerView(activity)
            list.layoutManager = LinearLayoutManager(activity)
            list.adapter = RecyclerAdapterEntries
                .buildMarkdownAdapter(activity, markwon, searchHighlight = SearchHighlight(query))
                .also { it.setMarkdown(markwon, "Some words. ![Hut](images/hut.png)") }
            screen.addView(list, WIDTH, WIDTH)
            idle()
            list.measure(exactly(WIDTH), exactly(WIDTH))
            list.layout(0, 0, WIDTH, WIDTH)
            load(list.findViewById(R.id.text_view))

            assertEquals("loads started, looking for '$query'", 1, started)
        }
    }

    /** A picture alone, in a list, in a quote, as a link and as an HTML tag with a size of its own. */
    private fun everyPlace(destination: String) = listOf(
        "![Hut]($destination)",
        "- one\n- ![Hut]($destination)",
        "> ![Hut]($destination)",
        "[![Hut]($destination)](https://example.com)",
        "<img src=\"$destination\" width=\"50%\">",
    )

    private fun bind(markdown: String, width: Int = WIDTH): TextView = PictureTextView(activity, null).also {
        markwon.setMarkdown(it, markdown)
        screen.addView(it, width, FrameLayout.LayoutParams.WRAP_CONTENT)
        layOut(it, width)
    }

    private fun layOut(view: TextView, width: Int) {
        view.layoutParams.width = width // so a layout pass of the screen keeps it
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

    /** Waits until the picture itself (or, with none to show, a placeholder that is not held) is there. */
    private fun load(view: TextView): TextView {
        val picture = view.picture()
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!picture.hasResult() || picture.isHeld()) {
            check(System.currentTimeMillis() < deadline) { "picture did not load within $TIMEOUT_MS ms" }
            idle()
            Thread.sleep(POLL_MS)
        }
        idle() // Markwon sets the text again in a post
        layOut(view, view.width.takeIf { it > 0 } ?: WIDTH)
        return view
    }

    private fun measure(destinations: List<String>, note: Uri = NOTE) {
        val job = CoroutineScope(Dispatchers.Default).launch { images.measure(activity, note, destinations) }
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!job.isCompleted) {
            check(System.currentTimeMillis() < deadline) { "not measured within $TIMEOUT_MS ms" }
            idle()
            Thread.sleep(POLL_MS)
        }
    }

    /** Lets a load that was not stopped come through, for a test that says it was. */
    private fun settle() = repeat(SETTLE_POLLS) {
        idle()
        Thread.sleep(POLL_MS)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun TextView.picture(): ReaderPicture = (text as Spanned).pictures().single()

    private fun bitmapOf(view: TextView): Bitmap = (view.picture().result as BitmapDrawable).bitmap

    private fun px(dp: Int) = (dp * activity.resources.displayMetrics.density).toInt()

    private fun relative(path: String, bytes: ByteArray, date: Long, note: Uri = NOTE, name: String = "hut.png") {
        files.put(name, bytes, date)
        found[note to path] = ImageLookup.Found(files.uri(name), date, bytes.size.toLong())
    }

    private fun png(width: Int, height: Int): ByteArray = compressed(width, height, Bitmap.CompressFormat.PNG)

    private fun compressed(width: Int, height: Int, format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        return ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
    }

    /** A JPEG with an EXIF block that says: turn a quarter to show (orientation 6). */
    private fun turnedJpeg(width: Int, height: Int): ByteArray {
        val header = byteArrayOf(0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8)
        val tiff = header + byteArrayOf(0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        return jpegWithExif(width, height, tiff)
    }

    private fun jpegWithExif(width: Int, height: Int, tiff: ByteArray): ByteArray {
        val jpeg = compressed(width, height, Bitmap.CompressFormat.JPEG)
        val body = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val marker = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (body.size + 2).toByte())
        return jpeg.copyOfRange(0, 2) + marker + body + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun embedded(bytes: ByteArray, type: String = "image/png") =
        "data:$type;base64," + Base64.getEncoder().encodeToString(bytes)

    private fun provider(authority: String): Files =
        Robolectric.buildContentProvider(Files::class.java).create(authority).get().also { it.authority = authority }

    /** A documents provider's two answers about a file: its row and its bytes. */
    class Files : ContentProvider() {
        lateinit var authority: String

        @Volatile
        var opened = 0

        @Volatile
        var queried = 0
        private val dates = ConcurrentHashMap<String, Long>()

        fun uri(name: String): Uri = Uri.parse("content://$authority/document/$name")

        fun put(name: String, bytes: ByteArray, date: Long?) {
            file(name).writeBytes(bytes)
            if (date != null) dates[name] = date else dates.remove(name)
        }

        private fun file(name: String) = File((context as Context).cacheDir, "$authority-$name")

        override fun onCreate() = true

        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            queried++
            val name = u.lastPathSegment.orEmpty()
            val columns = arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED, OpenableColumns.SIZE)
            return MatrixCursor(columns).apply { addRow(arrayOf<Any?>(dates[name], file(name).length())) }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            opened++
            val file = file(uri.lastPathSegment.orEmpty())
            if (!file.exists()) throw FileNotFoundException(file.name)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String = "image/png"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private companion object {
        val NOTE: Uri = Uri.parse("content://${DocumentFolders.EXTERNAL_STORAGE}/document/trip.md")
        val OTHER_NOTE: Uri = Uri.parse("content://${DocumentFolders.EXTERNAL_STORAGE}/document/other.md")

        /** An EXIF block whose compression tag has two values where one belongs. */
        @OptIn(ExperimentalStdlibApi::class)
        val BROKEN_TIFF = (
            "49492a00080000000400110105000100000014000000030108000800000008000000" +
                "16010000ffff0000060000000301040006000000ffffffffffff000070"
            ).hexToByteArray()
        const val WIDTH = 300
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
        const val SETTLE_POLLS = 30
    }
}
