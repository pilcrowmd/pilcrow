// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.mermaid

import android.annotation.SuppressLint
import android.os.SystemClock
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The page's `pilcrowRasterise` on a real WebView, fed a hand-made SVG so the picture's size is
 * decided by the script's own arithmetic and not by what Mermaid happens to draw. The Mermaid script
 * is not needed, so nothing is loaded for it.
 */
@RunWith(AndroidJUnit4::class)
class MermaidRasteriseTest {

    private lateinit var view: WebView

    @SuppressLint("SetJavaScriptEnabled") // the page's whole purpose
    @Before
    fun setUp() {
        val loaded = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = WebView(InstrumentationRegistry.getInstrumentation().targetContext)
            view.settings.javaScriptEnabled = true
            view.settings.blockNetworkLoads = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) = loaded.countDown()
            }
            view.loadDataWithBaseURL(MermaidPage.BASE_URL, MermaidPage.html, "text/html", "utf-8", null)
        }
        assertTrue("page loaded", loaded.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    }

    @After
    fun tearDown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { view.destroy() }
    }

    private fun evaluate(script: String): String {
        val answer = arrayOfNulls<String>(1)
        val done = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view.evaluateJavascript(script) {
                answer[0] = it
                done.countDown()
            }
        }
        assertTrue("script answered", done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
        return answer[0].orEmpty()
    }

    /** Rasterises a `viewBox`-only SVG and returns the picture's size as {w, h} (or {error}). */
    private fun rasterise(viewBox: String, width: Int, density: Float, zoom: Int): JSONObject {
        evaluate("window.__t = null;")
        evaluate(
            "pilcrowRasterise('<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"$viewBox\"></svg>', " +
                "$width, $density, $zoom).then(" +
                "function (r) { window.__t = { w: r.w, h: r.h }; }, " +
                "function (e) { window.__t = { error: String(e) }; });",
        )
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            val answer = evaluate("JSON.stringify(window.__t)")
            // evaluateJavascript hands back a JSON string literal, here a string holding JSON.
            val json = JSONTokener(answer).nextValue() as? String
            if (json != null && json != "null") return JSONObject(json)
            Thread.sleep(POLL_MS)
        }
        error("no picture within $TIMEOUT_MS ms")
    }

    /**
     * A 5x picture 4000 px wide whose height is 7451.5718 px before the pixel budget: fit is 0.75025, the
     * width floors to 3001, and the height 5590.54 used to round UP to 5591, so 3001 x 5591 =
     * 16,778,591 px, 1,375 over [MermaidPage.MAX_PIXELS].
     */
    @Test
    fun zoomedPictureThatRoundsUpStaysWithinThePixelBudget() {
        val picture = rasterise("0 0 800 1490.31436", width = 800, density = 1f, zoom = 5)
        assertTrue(picture.toString(), !picture.has("error"))
        val w = picture.getLong("w")
        val h = picture.getLong("h")
        assertTrue("picture ${w}x$h = ${w * h} px", w * h <= MermaidPage.MAX_PIXELS)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 100L
    }
}
