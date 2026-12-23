// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.usecase

import com.pilcrowmd.domain.markdown.AdapterBlocks
import com.pilcrowmd.domain.markdown.CodeBlockPiece
import com.pilcrowmd.domain.markdown.CodeBlockSplitter
import com.pilcrowmd.domain.markdown.NestingLimit
import com.pilcrowmd.domain.model.SearchMatch
import com.pilcrowmd.testing.bigParagraph
import com.pilcrowmd.testing.fencedCode
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for SearchMarkdownUseCase.
 * Verifies behavior parity with the ViewModel's original findSearchMatches method.
 * Particularly tests case-insensitivity and the per-block occurrence ordinal.
 */
class SearchMarkdownUseCaseTest {
    private val parseHeadingsUseCase = ParseMarkdownHeadingsUseCase()
    private val useCase = SearchMarkdownUseCase(parseHeadingsUseCase)

    @Test
    fun testFindSearchMatchesWithSingleMatch() {
        val content = "Hello world"
        val query = "world"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(1, matches.size)
        assertEquals("world", matches[0].content)
        assertEquals(6, matches[0].startIndex)
        assertEquals(0, matches[0].occurrenceInBlock)
    }

    @Test
    fun testFindSearchMatchesWithMultipleMatches() {
        val content = "apple is great and apple pie"
        val query = "apple"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(2, matches.size)
        // First match
        assertEquals(0, matches[0].startIndex)
        // Both should be found
        assertEquals("apple", matches[0].content)
        assertEquals("apple", matches[1].content)
    }

    @Test
    fun testFindSearchMatchesCaseInsensitive() {
        val content = "Hello WORLD hello"
        val query = "HELLO"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(2, matches.size)
        assertEquals("Hello", matches[0].content)
        assertEquals("hello", matches[1].content)
    }

    @Test
    fun testFindSearchMatchesEmptyQuery() {
        val content = "Some content"
        val query = ""
        val matches = useCase.findSearchMatches(content, query)

        assertTrue(matches.isEmpty())
    }

    @Test
    fun testFindSearchMatchesNoMatches() {
        val content = "The quick brown fox"
        val query = "zebra"
        val matches = useCase.findSearchMatches(content, query)

        assertTrue(matches.isEmpty())
    }

    @Test
    fun testFindSearchMatchesEmptyContent() {
        val content = ""
        val query = "search"
        val matches = useCase.findSearchMatches(content, query)

        assertTrue(matches.isEmpty())
    }

    @Test
    fun testFindSearchMatchesWithOverlappingMatches() {
        val content = "aaa"
        val query = "aa"
        val matches = useCase.findSearchMatches(content, query)

        // Should find overlapping matches
        assertEquals(2, matches.size)
        assertEquals(0, matches[0].startIndex)
        assertEquals(1, matches[1].startIndex)
    }

    @Test
    fun testFindSearchMatchesPreservesContent() {
        val content = "The quick brown fox jumps over the lazy dog"
        val query = "the"
        val matches = useCase.findSearchMatches(content, query)

        // Should find "The" and "the" (case-insensitive)
        assertTrue(matches.size >= 2)
        // Verify that content field matches the actual matched substring
        assertEquals(content.substring(matches[0].startIndex, matches[0].startIndex + 3), matches[0].content)
    }

    @Test
    fun testFindSearchMatchesWithPunctuation() {
        val content = "Hello, world! Hello?"
        val query = "hello"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(2, matches.size)
        assertEquals("Hello", matches[0].content)
        assertEquals("Hello", matches[1].content)
    }

    @Test
    fun testFindSearchMatchesWithLargeContent() {
        // Build a larger content string with multiple paragraphs
        val sb = StringBuilder()
        for (i in 0..20) {
            sb.append("test content line $i\n\n")
        }
        val content = sb.toString()
        val query = "test"
        val matches = useCase.findSearchMatches(content, query)

        // Should find "test" in every line
        assertTrue(matches.size > 10)
    }

    @Test
    fun testFindSearchMatchesSpecialCharacterEscaping() {
        val content = "Email: user@example.com"
        val query = "@"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(1, matches.size)
        assertEquals("@", matches[0].content)
        assertTrue(matches[0].startIndex > 10) // @ is at position 12
    }

    @Test
    fun testFindSearchMatchesOccurrenceOrderingCritical() {
        // Test that occurrence ordinals are assigned correctly
        val content = "apple and apple"
        val query = "apple"
        val matches = useCase.findSearchMatches(content, query)

        assertEquals(2, matches.size)
        // Both in same block - should have different occurrence numbers
        assertTrue(matches[0].occurrenceInBlock < matches[1].occurrenceInBlock)
    }

    /**
     * REGRESSION: a match after a GFM table must resolve to the correct
     * RecyclerView block, not overshoot. The old text-literal-length block model put match offsets
     * (raw source) and block starts (text-only) in different coordinate systems, so a match after a
     * markup-dense table mapped to a far-too-high adapter position → scroll-to-match jumped to the
     * bottom of the document with the real match off-screen.
     *
     * Top-level blocks (markwon adapter / parity parser):
     *   0 = intro paragraph, 1 = table, 2 = "Tail native.", 3..6 = filler paragraphs.
     * "native" occurs in block 0 (intro), block 1 (a table cell), block 2 (tail) → adapterPosition
     * must be exactly [0, 1, 2].
     */
    @Test
    fun testFindSearchMatchesAfterTableMapsToCorrectBlock() {
        val content = buildString {
            append("Intro paragraph mentions native once.\n\n")
            append("| Alpha Column | Beta Column  | Gamma Column |\n")
            append("| ------------ | ------------ | ------------ |\n")
            append("| native here  | padding xxxx | padding yyyy |\n")
            append("| row two aaaa | padding xxxx | padding yyyy |\n")
            append("| row three bb | padding xxxx | padding yyyy |\n")
            append("| row four ccc | padding xxxx | padding yyyy |\n")
            append("| row five ddd | padding xxxx | padding yyyy |\n")
            append("| row six eeee | padding xxxx | padding yyyy |\n\n")
            append("Tail native.\n\n")
            append("Filler one.\n\nFiller two.\n\nFiller three.\n\nFiller four.")
        }
        val matches = useCase.findSearchMatches(content, "native")

        assertEquals(3, matches.size)
        assertEquals("intro match → block 0", 0, matches[0].adapterPosition)
        assertEquals("table-cell match → block 1", 1, matches[1].adapterPosition)
        assertEquals("post-table match → block 2 (not an overshoot past it)", 2, matches[2].adapterPosition)
    }

    /**
     * REGRESSION: consecutive code blocks must map matches to the
     * correct block. Fenced/indented code blocks store their content in `.literal`, not as child
     * `Text` nodes, so the original `firstTextLiteral` (Text-only visitor) returned null for them →
     * `locateBlockStart` fell back to the unchanged cursor → consecutive code blocks collapsed to
     * DUPLICATE offsets in `blockStarts`. With the binary search resolving ties to the largest index,
     * a match inside the FIRST of two consecutive code blocks mis-mapped to the SECOND.
     *
     * Top-level blocks: 0 = intro paragraph, 1 = first code block (contains the match), 2 = second
     * code block, 3 = closing paragraph. The single "targetzz" lives only in block 1 → adapterPosition
     * must be exactly 1 (was 2 before the fix).
     */
    @Test
    fun testFindSearchMatchesInFirstOfConsecutiveCodeBlocksMapsToCorrectBlock() {
        val content = buildString {
            append("Intro paragraph here.\n\n")
            append("```\n")
            append("val codeAlpha = targetzz\n")
            append("```\n\n")
            append("```\n")
            append("val codeBravo = plain\n")
            append("```\n\n")
            append("Closing paragraph here.\n")
        }
        val matches = useCase.findSearchMatches(content, "targetzz")

        assertEquals(1, matches.size)
        assertEquals("match in the first code block → block 1, not the second", 1, matches[0].adapterPosition)
    }

    /**
     * DEFECT 1: a hit inside a link DESTINATION is not rendered as visible text — the reader
     * shows only the link label. Counting it inflates the result count and creates a phantom match the
     * highlighter/scroll can never reach. Only the visible label occurrence must count.
     *
     * "Visit [Free trial](https://free.example.org/free) now." — raw has "free" 3× (label + host + path);
     * rendered prose shows "Visit Free trial now." → exactly 1 visible "Free" (the label, at raw offset 7).
     */
    @Test
    fun testLinkDestinationOccurrencesAreNotCounted() {
        val content = "Visit [Free trial](https://free.example.org/free) now."
        val matches = useCase.findSearchMatches(content, "free")

        assertEquals(1, matches.size)
        assertEquals("startIndex points at the visible label, not the URL", 7, matches[0].startIndex)
        assertEquals(0, matches[0].occurrenceInBlock)
        assertEquals("Free", matches[0].content)
    }

    /**
     * DEFECT 1/2: the highlighter scans the whole concatenated TextView, so a query straddling
     * two inline nodes of different styling (`**fre**e` → rendered "free") IS painted. The use case must
     * count it too, or per-block occurrence ordinals diverge from the highlighter. So the search space
     * is the block's ASSEMBLED visible text, not individual literals.
     */
    @Test
    fun testCrossNodeStyledMatchIsCounted() {
        val content = "This is **fre**e text."
        val matches = useCase.findSearchMatches(content, "free")

        assertEquals(1, matches.size)
        assertEquals("free", matches[0].content)
        assertEquals(0, matches[0].occurrenceInBlock)
    }

    /**
     * DEFECT 1: image ALT text is not rendered into the TextView (Markwon draws an ImageSpan),
     * so a hit in the alt must NOT count — it would be a phantom. Only the visible prose hit counts.
     *
     * "![free banner](pic.png) and free text." → rendered shows "[img] and free text" → 1 visible "free".
     */
    @Test
    fun testImageAltTextIsNotCounted() {
        val content = "![free banner](pic.png) and free text."
        val matches = useCase.findSearchMatches(content, "free")

        assertEquals(1, matches.size)
        assertEquals("free", matches[0].content)
    }

    /**
     * DEFECT 1/2: a soft line break renders as a SPACE in the TextView. A multi-word query
     * spanning the break ("hello world" over "hello\nworld") is found by the highlighter, so the
     * assembled search text must insert that space too — otherwise the domain misses the match and all
     * later ordinals in the block diverge.
     */
    @Test
    fun testSoftBreakRendersAsSpaceForMultiWordQuery() {
        val content = "hello\nworld"
        val matches = useCase.findSearchMatches(content, "hello world")

        assertEquals(1, matches.size)
        assertEquals(0, matches[0].startIndex)
    }

    /**
     * DEFECT 2/3: table matches must thread their per-block occurrence ordinal ACROSS cells in
     * row-major order (the exact order TableBlockEntry paints + the scroll resolver walks), so the
     * focused colour and the scroll anchor land on the right cell when several cells match.
     *
     * Single top-level block (the table, index 0) with "reaction" in two body cells → two matches, same
     * adapterPosition, occurrenceInBlock 0 then 1.
     */
    @Test
    fun testTableMatchesThreadOccurrenceAcrossCells() {
        val content = buildString {
            append("| Step | Note          |\n")
            append("| ---- | ------------- |\n")
            append("| one  | reaction here |\n")
            append("| two  | a reaction up |\n")
        }
        val matches = useCase.findSearchMatches(content, "reaction")

        assertEquals(2, matches.size)
        assertEquals(0, matches[0].adapterPosition)
        assertEquals(0, matches[1].adapterPosition)
        assertEquals(0, matches[0].occurrenceInBlock)
        assertEquals(1, matches[1].occurrenceInBlock)
    }

    /**
     * Raw-offset robustness: a decoded HTML entity (`&amp;` → "&")
     * makes the assembled visible text differ from raw source. The reconstructed offsets must stay sane
     * and monotonic — the bounded forward-locate must never snap a literal to a distant identical string
     * and corrupt later offsets. (Offsets through a contracted entity are approximate by design; the
     * guarantee tested here is in-bounds + non-decreasing, never a runaway jump or a crash.)
     */
    @Test
    fun testRawOffsetsStaySaneThroughDecodedEntities() {
        val content = "Tom &amp; Jerry &amp; Jerry again."
        val matches = useCase.findSearchMatches(content, "Jerry")

        assertEquals(2, matches.size)
        assertEquals("Jerry", matches[0].content)
        assertTrue("startIndex within source bounds", matches[0].startIndex in 0..content.length)
        assertTrue("startIndex within source bounds", matches[1].startIndex in 0..content.length)
        assertTrue("offsets stay monotonic", matches[1].startIndex > matches[0].startIndex)
    }

    // --- math is not searchable text: it renders as a formula image ---

    @Test
    fun testInlineMathContentIsNotSearchable() {
        // prose "x" counts once; the "x" inside `$x$` (rendered as a formula) does not.
        val matches = useCase.findSearchMatches("the x value is \$x\$ here", "x")
        assertEquals(1, matches.size)
        assertEquals("the prose x, not the math one", 4, matches[0].startIndex)
    }

    @Test
    fun testDisplayMathContentIsNotSearchable() {
        // prose "y" in "yields" counts; the "y" inside `$$y$$` does not.
        val matches = useCase.findSearchMatches("yields \$\$y\$\$ done", "y")
        assertEquals(1, matches.size)
        assertEquals(0, matches[0].startIndex)
    }

    @Test
    fun testCurrencyStaysSearchable() {
        // `$5` is not math, so it remains literal, searchable text.
        val matches = useCase.findSearchMatches("pay \$5 now", "5")
        assertEquals(1, matches.size)
    }

    @Test
    fun testEscapedDollarMathStaysSearchable() {
        // `\$x\$` is escaped (literal `$x$` in the preview), so its "x" is still searchable.
        val matches = useCase.findSearchMatches("lit \\\$x\\\$ end", "x")
        assertEquals(1, matches.size)
    }

    @Test
    fun testCodeBlockDollarsStaySearchable() {
        // `$x$` inside a fenced code block renders literally (not math) → searchable.
        val matches = useCase.findSearchMatches("```\n\$x\$\n```", "x")
        assertEquals(1, matches.size)
    }

    // --- one U+FFFC per contiguous MATH RUN, not per inline node ---
    //
    // The mask collapses each contiguous run of formula source to a SINGLE U+FFFC so the prose
    // around it cannot merge into a phantom word. That rule is per *math run*, not per *node*.
    // It matters because the parity parser has no inline-math processor: `$a **b** c$` reaches the
    // scanner as THREE inline nodes (Text / StrongEmphasis / Text) while the renderer paints ONE
    // formula image. One placeholder per node would model three images where the TextView paints
    // one — a divergence from the "search sees what the renderer paints" contract.
    //
    // U+FFFC cannot be produced by a realistic user query, which is also what makes it the only
    // public probe of the assembled visible text. These tests use it for exactly that.

    @Test
    fun testMathRunSplitAcrossInlineNodesYieldsOnePlaceholder() {
        // Split by emphasis: three inline nodes, one rendered formula ⇒ one placeholder.
        assertEquals(1, useCase.findSearchMatches("foo \$a **b** c\$ bar", "\uFFFC").size)
        // Control: the same math unsplit already yielded one.
        assertEquals(1, useCase.findSearchMatches("foo \$abc\$ bar", "\uFFFC").size)
        // Display math splits the same way.
        assertEquals(1, useCase.findSearchMatches("yy \$\$a **b** c\$\$ zz", "\uFFFC").size)
    }

    @Test
    fun testSeparateMathRunsStaySeparatePlaceholders() {
        // Collapsing per run must not over-collapse: two distinct formulas keep two placeholders,
        // even when the first one is the split kind.
        assertEquals(2, useCase.findSearchMatches("p \$q **r** s\$ mid \$t\$ end", "\uFFFC").size)
    }

    @Test
    fun testMathRunsOnConsecutiveLinesStaySeparatePlaceholders() {
        // The hazard of tracking "am I inside a math run" across nodes: a soft line break must end
        // the run. Math scanning is single-line, so a formula ending line 1 and another opening
        // line 2 are two runs — they must not merge into one placeholder (which would also lose the
        // second formula's raw offset).
        assertEquals(2, useCase.findSearchMatches("a \$x\$\nb \$y\$ c", "\uFFFC").size)
    }

    @Test
    fun testMultiLineDisplayMathIsOnePlaceholderWithNoSearchableInterior() {
        // A display `$$…$$` range spans newlines, and the renderer paints the whole region as ONE
        // image. The parity parser sees Text / SoftLineBreak / Text / SoftLineBreak / Text, so the
        // interior breaks must be absorbed into the run rather than appended as searchable spaces.
        val content = "before\n\n\$\$\n\\int x\n\$\$\n\nafter"
        assertEquals(1, useCase.findSearchMatches(content, "\uFFFC").size)
        // The formula's interior line breaks are not searchable whitespace.
        assertEquals(0, useCase.findSearchMatches(content, " ").size)
        // ...and the prose on either side is untouched, at its exact raw offset.
        assertEquals(0, useCase.findSearchMatches(content, "before")[0].startIndex)
        assertEquals(content.indexOf("after"), useCase.findSearchMatches(content, "after")[0].startIndex)
    }

    @Test
    fun testImageBetweenTwoFormulasDoesNotMergeThem() {
        // An Image contributes no visible text and returns early, so it must still terminate the
        // math run — otherwise the two formulas either side collapse into a single placeholder.
        assertEquals(2, useCase.findSearchMatches("\$x\$ ![alt](u) \$y\$", "\uFFFC").size)
    }

    @Test
    fun testSplitMathRunDoesNotDisturbLaterRawOffsets() {
        // Regression guard: whatever the placeholder count, every later match keeps its exact
        // raw-source offset (each appended char records its own offset, so the walk stays aligned).
        val content = "alpha \$x **y** z\$ beta gamma"
        assertEquals(content.indexOf("beta"), useCase.findSearchMatches(content, "beta")[0].startIndex)
        assertEquals(content.indexOf("gamma"), useCase.findSearchMatches(content, "gamma")[0].startIndex)
    }

    // --- footnote raw-offset invariants, pinned BEFORE the transform exists ---
    //
    // The footnote work splits a prose Text node into Text / FootnoteReference / Text. Splitting a
    // literal is exactly what can derail `appendLiteral`'s monotonic cursor, so these pin the
    // property that must survive it: EVERY match keeps its exact raw-source offset, before and
    // after. They pass today (where `[^1]` is literal text) and must still pass once the marker
    // replaces it — that is the point of writing them first.

    @Test
    fun testOffsetsAroundAFootnoteReferenceAreExact() {
        val content = "Text with a footnote[^1] and a tail word."
        assertEquals(content.indexOf("footnote"), useCase.findSearchMatches(content, "footnote")[0].startIndex)
        assertEquals(content.indexOf("tail"), useCase.findSearchMatches(content, "tail")[0].startIndex)
        assertEquals(content.indexOf("word"), useCase.findSearchMatches(content, "word")[0].startIndex)
    }

    @Test
    fun testOffsetsAfterMultipleReferencesStayExact() {
        // Several splits in one block is the case where a cursor slip compounds.
        val content = "A[^1] then B[^two] then C[^3] and finally the marker word here."
        assertEquals(content.indexOf("finally"), useCase.findSearchMatches(content, "finally")[0].startIndex)
        assertEquals(content.indexOf("here"), useCase.findSearchMatches(content, "here")[0].startIndex)
    }

    @Test
    fun testOffsetsWithAReferenceInsideATableCellStayExact() {
        // Cells are scanned as separate chunks with a threaded ordinal; a split must not disturb it.
        val content = "| a[^1] | b |\n|---|---|\n| c | d[^2] |\n\nafter the table."
        assertEquals(content.indexOf("after"), useCase.findSearchMatches(content, "after")[0].startIndex)
        assertEquals(1, useCase.findSearchMatches(content, "d").size)
    }

    @Test
    fun testFootnoteDefinitionBodyIsSearchableAndOffsetExact() {
        // Today the multi-word definition renders as a stray paragraph; after the transform it is a
        // styled block. Either way its BODY text is visible, so it must stay searchable at its exact
        // raw offset — the transform must not hide user-written content.
        val content = "Ref[^1].\n\n[^1]: The footnote body text.\n"
        val m = useCase.findSearchMatches(content, "body text")
        assertEquals(1, m.size)
        assertEquals(content.indexOf("body text"), m[0].startIndex)
    }

    @Test
    fun testFootnoteMarkerIsSearchableAsItsOrdinal() {
        // The screen paints the ORDINAL, so search must see the ordinal — not nothing, and not the
        // raw `[^label]`. The reference is `[^note]` but it is the first, so it paints "1".
        val content = "Alpha[^note] beta.\n\n[^note]: body\n"
        assertEquals(1, useCase.findSearchMatches(content, "1").size)
        assertEquals("no raw label is searchable", 0, useCase.findSearchMatches(content, "note]").size)
    }

    @Test
    fun testFootnoteMarkerAnchorsEveryDigitOnTheOpeningBracket() {
        // Ten distinct references so the tenth marker paints TWO digits. The prose letters carry no
        // digits, so "10" can only be that marker — and both of its characters must anchor on the
        // `[` of its source, never on invented offsets.
        val letters = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j")
        val refs = letters.mapIndexed { index, letter -> letter + "[^n" + (index + 1) + "]" }.joinToString(" ")
        val defs = (1..10).joinToString("\n") { "[^n" + it + "]: body" }
        val content = refs + "\n\n" + defs + "\n"

        val matches = useCase.findSearchMatches(content, "10")
        assertEquals("only the tenth marker paints \"10\"", 1, matches.size)
        assertEquals(content.indexOf("[^n10]"), matches[0].startIndex)

        // ...and the prose either side keeps its exact offsets despite ten splits in one block.
        assertEquals(content.indexOf("j"), useCase.findSearchMatches(content, "j")[0].startIndex)
    }

    @Test
    fun testFootnoteMarkerInsideMathContributesNothing() {
        // A `[^1]`-shaped token inside a formula must not make the formula's interior searchable.
        val content = "eq \$a[^1]b\$ tail.\n\n[^1]: body\n"
        assertEquals("the math run stays one placeholder", 1, useCase.findSearchMatches(content, "\uFFFC").size)
        assertEquals(content.indexOf("tail"), useCase.findSearchMatches(content, "tail")[0].startIndex)
    }

    @Test
    fun testMathDoesNotMergeAdjacentWords() {
        // "foo$x$bar": the excluded `$x$` must not merge "foo"+"bar" into a phantom "foobar"
        // (a U+FFFC placeholder keeps them apart). The real words stay searchable.
        assertEquals(0, useCase.findSearchMatches("foo\$x\$bar", "foobar").size)
        assertEquals(1, useCase.findSearchMatches("foo\$x\$bar", "foo").size)
        assertEquals(1, useCase.findSearchMatches("foo\$x\$bar", "bar").size)
    }

    @Test
    fun testLinkReferenceDefinitionTakesNoAdapterPosition() {
        // M-214: the adapter has no item for the definition, so "needle here" is its item 1.
        val matches = useCase.findSearchMatches("[r]: https://x.test\n\n# Head\n\nneedle here", "needle")

        assertEquals(1, matches.size)
        assertEquals(1, matches[0].adapterPosition)
    }

    private fun textOf(node: Node): String = buildString {
        fun walk(x: Node) {
            if (x is Text) append(x.literal)
            generateSequence(x.firstChild) { it.next }.forEach { walk(it) }
        }
        walk(node)
    }

    @Test
    fun `a match in a later piece of a split paragraph reports that piece's adapter position`() {
        // The needle sits in repetition 40, about child 360 of the paragraph: the third piece.
        val content = "# One\n\n" + bigParagraph(450, tailAt = 40, tail = " needleword") + "\n\n## Two needleword\n"

        val matches = useCase.findSearchMatches(content, "needleword")

        val blocks = AdapterBlocks.of(parseHeadingsUseCase.parseDocument(content)!!)
        val piece = blocks.indexOfFirst { textOf(it).contains("needleword") }
        assertTrue("the paragraph was cut: the needle is past block 2, got $piece", piece > 2)
        assertTrue("many pieces, got ${blocks.size} blocks", blocks.size > 5)
        assertEquals(2, matches.size)
        assertEquals(piece, matches[0].adapterPosition)
        assertEquals(0, matches[0].occurrenceInBlock)
        assertEquals("the heading follows every piece", blocks.size - 1, matches[1].adapterPosition)
        assertEquals(0, matches[1].occurrenceInBlock)
    }

    /**
     * Past the nesting limit (MAX_DEPTH + 50) and shallow enough to parse unguarded. After the deep
     * line, 100 "x" paragraphs fill the first plain-text chunk; the last "needle" opens the second.
     * As Markdown that needle would be block 100, so only the plain chunk split can answer 1.
     */
    private val tooDeep = ">".repeat(NestingLimit.MAX_DEPTH + 50) + " needle\n" + "x\n\n".repeat(100) + "needle"

    @Test
    fun testTooDeepDocumentIsSearchedOverThePaintedPlainTextChunks() {
        val matches = useCase.findSearchMatches(tooDeep, "needle")

        assertEquals(
            listOf(
                SearchMatch(
                    "needle",
                    startIndex = NestingLimit.MAX_DEPTH + 51,
                    adapterPosition = 0,
                    occurrenceInBlock = 0,
                ),
                SearchMatch("needle", startIndex = tooDeep.length - "needle".length, adapterPosition = 1),
            ),
            matches,
        )
    }

    @Test
    fun testTooDeepDocumentHasNoContents() {
        // Plain text has no headings: the deep document's contents stay empty although it opens with one.
        assertEquals(emptyList<Any>(), parseHeadingsUseCase.extractHeadings("# Title\n\n" + tooDeep))
    }

    /**
     * M-228: a Mermaid fence is drawn as a picture (M-70), so its source is not on screen and search
     * must not count it. Every other fence, including one that only mentions mermaid later in its
     * info string, stays searchable. The info string is read the way the reader routes it: first word,
     * any case, attributes after it.
     */
    @Test
    fun mermaidFenceSourceIsNotSearchable() {
        val content = buildString {
            append("temperature in prose\n\n")
            append("```mermaid\nflowchart TD\n  A[temperature] --> B\n```\n\n")
            append("```Mermaid {.wide}\npie title temperature\n```\n\n")
            append("```python mermaid\ntemperature = 3\n```\n")
        }

        val matches = useCase.findSearchMatches(content, "temperature")

        assertEquals("prose + the python fence only", 2, matches.size)
        assertEquals(0, matches[0].startIndex)
        assertEquals(content.indexOf("temperature = 3"), matches[1].startIndex)
    }

    /**
     * M-228: only a Mermaid fence that is its own adapter block is drawn as a picture. S8-A167: the reader
     * lifts a fence after an item's first block out of its list, so it is a top-level block, drawn, and
     * not counted; the prose after it is in the next list piece (position 2), its first occurrence.
     */
    @Test
    fun mermaidFenceLiftedOutOfAListIsDrawnAndNotCounted() {
        val content = "- item\n\n  ```mermaid\n  flowchart TD\n    A[temperature]\n  ```\n\n  temperature after\n"

        val matches = useCase.findSearchMatches(content, "temperature")

        assertEquals("the prose only", 1, matches.size)
        assertEquals(2, matches.single().adapterPosition)
        assertEquals(0, matches.single().occurrenceInBlock)
    }

    /**
     * S8-A167: a code block lifted out of a list is its own adapter block, between the list's pieces, so a
     * hit in it scrolls to it, and the hits after it count from 0 in the next piece.
     */
    @Test
    fun hitsInAndAfterALiftedCodeBlockPointAtTheirOwnBlocks() {
        val content = "1. step\n   ```bash\n   needle\n   ```\n   needle after\n2. two needle\n"

        val matches = useCase.findSearchMatches(content, "needle")

        assertEquals(listOf(1, 2, 2), matches.map { it.adapterPosition })
        assertEquals(listOf(0, 0, 1), matches.map { it.occurrenceInBlock })
    }

    /**
     * M-228: a Mermaid fence that stays in its list (first in its item, S8-A167) is painted by Markwon as
     * text inside the list's block, so it stays searchable, and the prose match after it is that block's
     * second occurrence, as the highlighter counts it.
     */
    @Test
    fun mermaidFenceNestedInAListStaysSearchable() {
        val content = "- ```mermaid\n  flowchart TD\n    A[temperature]\n  ```\n\n  temperature after\n"

        val matches = useCase.findSearchMatches(content, "temperature")

        assertEquals("the nested fence and the prose", 2, matches.size)
        assertEquals(listOf(0, 0), matches.map { it.adapterPosition })
        assertEquals(listOf(0, 1), matches.map { it.occurrenceInBlock })
    }

    /**
     * S8-A31 lead 4: a Mermaid fence past Mermaid's own size limit is shown as source, in pieces, so its
     * text IS on screen and search must count it (the screen would otherwise paint matches the counter
     * skips, or the counter would skip text the user can read). The needle sits in a late line, so it is
     * in a piece after the first; the same text within the limit stays a picture and is not searchable.
     */
    @Test
    fun mermaidFencePastTheDrawLimitIsSearchableInItsPieces() {
        fun diagram(lines: Int) = buildString {
            for (n in 1..lines) append(if (n == 4_000) "  needle$n --> B\n" else "  A$n --> B$n\n")
        }
        val over = diagram(5_000)
        assertTrue("fixture: past the limit", over.length > CodeBlockSplitter.MERMAID_MAX_CHARS)

        val content = "```mermaid\n$over```\n"
        val matches = useCase.findSearchMatches(content, "needle")

        assertEquals(1, matches.size)
        assertEquals(content.indexOf("needle"), matches.single().startIndex)
        val position = matches.single().adapterPosition
        assertTrue("it is in a piece after the first: $position", position > 0)

        val within = "```mermaid\n" + diagram(500) + "```\n"
        assertTrue("control: within the limit it is a picture", within.length < 50_000)
        assertEquals(emptyList<Any>(), useCase.findSearchMatches(within, "needle"))
    }

    /**
     * Issue #17: a long code block is several adapter items, and a match is reported against the piece
     * it is in (250 lines of 60 chars: 15,000 chars, in pieces of 100, 100 and 50 lines). The needle is
     * in the last line of the first piece (line 100) and in the first line of the second (line 101), so
     * the cut falls between two matches; the paragraph after the block has a third. The heading before
     * the block shifts every piece by one.
     */
    private val seamDoc = "# Head\n\n" + fencedCode(250, width = 60, mark = mapOf(100 to "needle", 101 to "needle")) +
        "\nAfter the block, one more needle.\n"

    @Test
    fun `matches on both sides of a code block seam are reported against their own pieces`() {
        val matches = useCase.findSearchMatches(seamDoc, "needle")

        val blocks = AdapterBlocks.of(parseHeadingsUseCase.parseDocument(seamDoc)!!)
        val pieces = blocks.indices.filter { blocks[it] is CodeBlockPiece }
        assertEquals("250 short lines in pieces of 100, 100 and 50", listOf(1, 2, 3), pieces)
        val first = seamDoc.indexOf("needle")
        val second = seamDoc.indexOf("needle", first + 1)
        val third = seamDoc.indexOf("needle", second + 1)
        assertEquals(
            listOf(
                SearchMatch("needle", startIndex = first, adapterPosition = 1, occurrenceInBlock = 0),
                SearchMatch("needle", startIndex = second, adapterPosition = 2, occurrenceInBlock = 0),
                SearchMatch("needle", startIndex = third, adapterPosition = 4, occurrenceInBlock = 0),
            ),
            matches,
        )
        assertEquals("the paragraph is the item after the last piece", pieces.last() + 1, matches[2].adapterPosition)
        assertTrue(
            "the paragraph is the block after the code",
            blocks[matches[2].adapterPosition] is org.commonmark.node.Paragraph,
        )
        assertEquals(
            "the match starts at its text in the source",
            "needle",
            seamDoc.substring(
                second,
                second + "needle".length,
            ),
        )
    }

    @Test
    fun `two matches in one piece count their own occurrences from zero`() {
        val doc =
            "# Head\n\n" + fencedCode(250, width = 60, mark = mapOf(150 to "needle", 160 to "needle", 240 to "needle"))

        val matches = useCase.findSearchMatches(doc, "needle")

        assertEquals(listOf(2, 2, 3), matches.map { it.adapterPosition })
        assertEquals(listOf(0, 1, 0), matches.map { it.occurrenceInBlock })
        val at = doc.indexOf("needle")
        assertEquals(
            listOf(at, doc.indexOf("needle", at + 1), doc.lastIndexOf("needle")),
            matches.map {
                it.startIndex
            },
        )
    }

    @Test
    fun `a code block that is not long is one item and reports one position`() {
        val doc = "# Head\n\n" + fencedCode(60, mark = mapOf(5 to "needle", 55 to "needle"))

        val matches = useCase.findSearchMatches(doc, "needle")

        assertEquals(listOf(1, 1), matches.map { it.adapterPosition })
        assertEquals(listOf(0, 1), matches.map { it.occurrenceInBlock })
        assertTrue(AdapterBlocks.of(parseHeadingsUseCase.parseDocument(doc)!!).none { it is CodeBlockPiece })
    }

    @Test
    fun `the pieces of a long block are code blocks to everything that walks the tree`() {
        val blocks = AdapterBlocks.of(parseHeadingsUseCase.parseDocument(seamDoc)!!)

        assertTrue(blocks.filterIsInstance<CodeBlockPiece>().all { it is FencedCodeBlock })
    }

    // S8-A61: one unbroken run is cut into pieces by characters, so a word can straddle a cut. The
    // fixture puts three needles in one run: one inside the first piece, one across the first cut,
    // one inside the second piece. Only the character cut makes them land in two blocks.

    private val maxChars = com.pilcrowmd.domain.markdown.LongLineCut.MAX_BLOCK_CHARS

    /** An unspaced run: NEEDLE at 0, NEEDLE across [maxChars], NEEDLE inside the second piece. */
    private val straddlingRun: String =
        "NEEDLE" + "a".repeat(maxChars - 9) + "NEEDLE" + "b".repeat(100) + "NEEDLE" + "c".repeat(12_000)

    @Test
    fun `a word across a character cut is found, in the piece where it starts`() {
        val content = "# T\n\n" + straddlingRun + "\n"

        val matches = useCase.findSearchMatches(content, "needle")

        val blocks = AdapterBlocks.of(parseHeadingsUseCase.parseDocument(content)!!)
        assertTrue("the run was cut into pieces, got ${blocks.size} blocks", blocks.size >= 4)
        assertEquals("all three needles, including the one across the cut", 3, matches.size)
        val runStart = content.indexOf("NEEDLE")
        val starts = listOf(runStart, runStart + maxChars - 3, runStart + maxChars + 103)
        assertEquals(starts, matches.map { it.startIndex })
        assertEquals("the first two start in the first piece", listOf(1, 1, 2), matches.map { it.adapterPosition })
        // The one across the cut comes after the first piece's own.
        assertEquals(listOf(0, 1, 0), matches.map { it.occurrenceInBlock })
        assertTrue("the second piece's needle is its own", textOf(blocks[2]).contains("NEEDLE"))
    }

    @Test
    fun `a query across a cut at a space is not joined over the seam`() {
        // A cut after a space is a word boundary: the head ends with the space, the next piece starts on
        // the word. Nothing is joined there, as for the cuts by child count (M-328).
        val content = "a".repeat(maxChars - 2) + " bword " + "z".repeat(10_000)

        assertEquals(0, useCase.findSearchMatches(content, "a bw").size)
        assertEquals(1, useCase.findSearchMatches(content, "bword").size)
    }

    @Test
    fun `plain text search does not join a query over a cut at a space`() {
        val content = "a".repeat(maxChars - 2) + " bword " + "z".repeat(10_000)
        val literals = com.pilcrowmd.domain.markdown.PlainTextChunks.split(content)

        assertEquals(0, useCase.findPlainSearchMatches(content, literals, "a bw").size)
        assertEquals(1, useCase.findPlainSearchMatches(content, literals, "bword").size)
    }

    @Test
    fun `a match after a capped table cell keeps its true offset`() {
        val content = "| a | b |\n|---|---|\n| " + "z".repeat(20_000) + " | short |\n\nafter needle\n"

        val matches = useCase.findSearchMatches(content, "needle")

        assertEquals(1, matches.size)
        assertEquals(content.indexOf("needle"), matches.single().startIndex)
        assertEquals(content.indexOf("short"), useCase.findSearchMatches(content, "short").single().startIndex)
    }

    @Test
    fun `a match after a capped cell whose dropped part is mostly markup keeps its true offset`() {
        // S8-A62: the dropped part is about 7,000 chars of text in 21,000 of source (`**x** `), so a
        // cursor stepped by the dropped TEXT would end up far further back than search looks forward.
        val cell = "z".repeat(9_990) + " " + "**x** ".repeat(3_500)
        val content = "| a | b |\n|---|---|\n| $cell | short |\n\nafter needle\n"

        val needle = useCase.findSearchMatches(content, "needle").single()
        val short = useCase.findSearchMatches(content, "short").single()

        assertEquals(content.indexOf("needle"), needle.startIndex)
        assertEquals(content.indexOf("short"), short.startIndex)
    }

    @Test
    fun `plain text search finds a word across a cut inside a line, at its true offset`() {
        val content = "intro\n" + straddlingRun + "\noutro NEEDLE\n"
        val literals = com.pilcrowmd.domain.markdown.PlainTextChunks.split(content)
        assertTrue(literals.size >= 3)

        val matches = useCase.findPlainSearchMatches(content, literals, "needle")

        val expected = Regex("NEEDLE").findAll(content).map { it.range.first }.toList()
        assertEquals("every needle, at its offset in the file", expected, matches.map { it.startIndex })
        assertEquals(listOf(0, 0, 1, 2), matches.map { it.adapterPosition })
        assertEquals(listOf(0, 1, 0, 0), matches.map { it.occurrenceInBlock })
        matches.forEach { assertEquals("NEEDLE", content.substring(it.startIndex, it.startIndex + 6)) }
    }

    /**
     * S8-A96: table cells share one text buffer, cleared per cell. Every cell's matches must stay
     * exactly as before: overlapping hits inside a cell, no hit made from a previous cell's leftover
     * text ("aaa" then "a" would read "aaaa"), none across two cells, and one ordinal threaded in
     * row-major order with exact raw offsets.
     */
    @Test
    fun `multi-cell table matches are unchanged by the shared cell buffer`() {
        val content = "| aaa | a |\n|---|---|\n| a | xaa |\n"
        val matches = useCase.findSearchMatches(content, "aa")

        assertEquals(listOf(2, 3, 29), matches.map { it.startIndex })
        assertEquals(listOf(0, 1, 2), matches.map { it.occurrenceInBlock })
        assertEquals(listOf(0, 0, 0), matches.map { it.adapterPosition })
        matches.forEach { assertEquals("aa", content.substring(it.startIndex, it.startIndex + 2)) }
    }
}
