// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Spanned
import android.text.style.URLSpan
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * GitHub #35: bare `https://…`, `www.…` and e-mail addresses in prose are links. Phone
 * numbers, dates and file names are not; nothing in code is; and the text of a link, an autolink,
 * an HTML `<a>` or an image is never linked a second time (a tap must open the link's destination).
 */
@RunWith(RobolectricTestRunner::class)
class BareUrlLinkTest {

    private val markwon = buildPilcrowMarkwon(ApplicationProvider.getApplicationContext())

    /** Each link span in [markdown] as "linked text -> destination", in reading order. */
    private fun links(markdown: String): List<String> {
        val s: Spanned = markwon.toMarkdown(markdown)
        return s.getSpans(0, s.length, URLSpan::class.java)
            .sortedBy { s.getSpanStart(it) }
            .map { "${s.subSequence(s.getSpanStart(it), s.getSpanEnd(it))} -> ${it.url}" }
    }

    @Test
    fun bareUrlsInProseAreLinks() {
        assertEquals(
            listOf(
                "https://example.com -> https://example.com",
                "www.example.org -> http://www.example.org",
                "editor@example.org -> mailto:editor@example.org",
            ),
            links("Visit https://example.com today and www.example.org or mail editor@example.org"),
        )
        assertEquals(listOf("http://example.com -> http://example.com"), links("plain http://example.com too"))
    }

    @Test
    fun phoneNumbersDatesAndFileNamesStayPlain() {
        assertEquals(emptyList<String>(), links("Call 555 123 4567 or +1 650-253-0000 on 13.12.2026"))
        assertEquals(emptyList<String>(), links("See README.md, notes.md and main.py"))
    }

    /** One unspaced run holding an address, so the length and marker pre-checks pass and the scheme rule decides. */
    @Test
    fun aRunWithAnAddressLinksOnlyTheAddress() {
        assertEquals(
            listOf("a@b.com -> mailto:a@b.com"),
            links("ring:+16502530000,mail:a@b.com"),
        )
        assertEquals(
            listOf("https://a.com -> https://a.com"),
            links("files:README.md,https://a.com"),
        )
        assertEquals(
            listOf("https://a.com -> https://a.com"),
            links("on:13.12.2026,https://a.com"),
        )
    }

    @Test
    fun anAddressKeepsItsUnderscoresAmpersandsAndStarsAndLosesTrailingPunctuation() {
        assertEquals(
            listOf("https://a.com/x_y_z?a=1&b=2*c -> https://a.com/x_y_z?a=1&b=2*c"),
            links("see https://a.com/x_y_z?a=1&b=2*c now"),
        )
        assertEquals(listOf("https://a.com -> https://a.com"), links("(see https://a.com)."))
    }

    @Test
    fun urlsInCodeStayPlain() {
        assertEquals(emptyList<String>(), links("run `curl https://example.com` now"))
        assertEquals(emptyList<String>(), links("```\nhttps://example.com\n```"))
        assertEquals(emptyList<String>(), links("    www.example.org"))
        assertEquals(emptyList<String>(), links("<code>https://example.com</code> and <kbd>www.example.org</kbd>"))
    }

    @Test
    fun anExplicitLinkIsStillOneLink() {
        assertEquals(listOf("site -> https://example.com"), links("[site](https://example.com)"))
        assertEquals(listOf("https://a.com -> https://b.com"), links("[https://a.com](https://b.com)"))
        assertEquals(listOf("https://example.com -> https://example.com"), links("<https://example.com>"))
        assertEquals(listOf("https://a.com -> https://b.com"), links("<a href=\"https://b.com\">https://a.com</a>"))
    }

    @Test
    fun htmlTagsAreMatchedByNameInAnyCaseAndInsideEmphasis() {
        assertEquals(listOf("https://a.com -> https://b.com"), links("<A HREF=\"https://b.com\">https://a.com</A>"))
        assertEquals(listOf("https://a.com -> https://b.com"), links("*<a href=\"https://b.com\">https://a.com</a>*"))
        assertEquals(
            listOf("https://a.com -> https://b.com"),
            links("</code> <a href=\"https://b.com\">https://a.com</a>"),
        )
    }

    /** The HTML tag is a sibling of the emphasis, not of the text, so only the walk up the ancestors finds it. */
    @Test
    fun anAddressInsideEmphasisInsideAnHtmlTagIsNotLinkedAgain() {
        assertEquals(listOf("https://a.com -> https://b.com"), links("<a href=\"https://b.com\">*https://a.com*</a>"))
        assertEquals(emptyList<String>(), links("<code>*https://a.com*</code>"))
    }

    @Test
    fun aStrayClosingTagDoesNotCancelTheNextOpening() {
        assertEquals(
            listOf("https://a.com -> https://b.com"),
            links("</a><a href=\"https://b.com\">https://a.com</a>"),
        )
        assertEquals(emptyList<String>(), links("</code> <code>https://a.com</code>"))
    }

    @Test
    fun aSelfClosingOrLookAlikeTagOpensNothing() {
        assertEquals(listOf("https://c.com -> https://c.com"), links("<a id=\"top\"/> see https://c.com"))
        assertEquals(listOf("https://c.com -> https://c.com"), links("<a-note> see https://c.com"))
    }

    @Test
    fun anUnclosedHtmlTagEndsWithItsParagraph() {
        assertEquals(listOf("https://c.com -> https://c.com"), links("<code>https://a.com\n\nthen https://c.com"))
    }

    @Test
    fun anAddressAfterAClosedHtmlTagIsALink() {
        assertEquals(
            listOf("https://c.com -> https://c.com"),
            links("<code>https://a.com</code> then https://c.com"),
        )
    }

    /** Linkify's web pattern overflowed the stack on this run before the length limit (Safeguard 3). */
    @Test
    fun aVeryLongUnspacedAddressRendersAsPlainText() {
        val markdown = "see https://" + "x".repeat(200_000) + " and https://example.com"
        val rendered = markwon.toMarkdown(markdown)
        assertEquals(markdown.length, rendered.length)
        assertEquals(listOf("https://example.com -> https://example.com"), links(markdown))
    }

    @Test
    fun imageAltTextIsNotLinked() {
        assertEquals(emptyList<String>(), links("![https://x.com](img.png)"))
    }
}
