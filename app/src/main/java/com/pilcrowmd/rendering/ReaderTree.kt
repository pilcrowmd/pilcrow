// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import com.pilcrowmd.domain.markdown.NestedFences
import com.pilcrowmd.domain.markdown.ParagraphSeams
import com.pilcrowmd.domain.markdown.ReaderDocument
import com.pilcrowmd.domain.markdown.TooDeepDocument
import io.noties.markwon.Markwon
import org.commonmark.node.Node

/** The tree the PDF export paints for [content] (the reader takes `PrepareReaderModelUseCase`'s model). */
object ReaderTree {

    /**
     * [plain]: the verbatim chunk tree, no parser. Otherwise the parsed tree with the shared post-parse
     * passes — or, for a document nested past `NestingLimit.MAX_DEPTH`, the same verbatim chunk tree,
     * because rendering it as Markdown would overflow the stack (NEW-11, Safeguard 3). A long paragraph
     * is NOT split here (M-328): the PDF lays its pages out off the main thread and prints it whole,
     * and for the same reason a long line of the chunk tree is not cut either (S8-A61).
     *
     * [seams] (S8-A184, the export): the code blocks inside list items are lifted out of their lists, as the
     * reader draws them, and this learns how deep each sat ([ParagraphSeams.listDepth]) and which quotes run on
     * beside a lifted table (S8-A208). Null keeps the code blocks in their lists.
     */
    fun build(markwon: Markwon, content: String, plain: Boolean, seams: ParagraphSeams? = null): Node {
        if (plain) return PlainTextBlocks.build(content, maxLineChars = Int.MAX_VALUE)
        val parsed = markwon.parse(content)
        if (parsed is TooDeepDocument) return PlainTextBlocks.build(content, maxLineChars = Int.MAX_VALUE)
        seams?.let { NestedFences.liftAll(parsed, it.listDepths) }
        return ReaderDocument.transform(
            parsed,
            splitLongParagraphs = false,
            inlineSource = ::calloutTitleSource,
            seams = seams,
        )
    }
}
