// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering.fuzz

import kotlin.random.Random

/**
 * Deterministic generator of hostile Markdown for the renderer fuzz suite (Safeguard 3).
 *
 * Every input is a pure function of `(seed, case)`: [generate] builds its own [Random] from the
 * pair, so a failure is replayed by `generate(seed, case)` alone — no run order, no shared state.
 *
 * Four families, chosen per case:
 *  1. **grammar** — well-formed-ish documents built from every block and inline construct the
 *     reader knows, nested, with unbalanced delimiters and unterminated fences/math/HTML;
 *  2. **mutation** — the [CORPUS] snippets with bytes flipped, deleted, duplicated and syntax
 *     tokens inserted;
 *  3. **unicode** — a grammar document salted with lone surrogates, bidi controls, combining
 *     storms, NUL, CR-only line ends and a BOM mid-text;
 *  4. **latex** — garbage inside `$…$` and `$$…$$`: unknown macros, unbalanced braces, `\begin`
 *     with no `\end`, exponent towers, user macros;
 * plus **pathological** shapes (200-deep lists and quotes, delimiter runs, huge tables).
 */
object MarkdownFuzzGenerator {

    enum class Family { GRAMMAR, MUTATION, UNICODE, LATEX, PATHOLOGICAL }

    class FuzzCase(val seed: Long, val case: Int, val family: Family, val markdown: String, val query: String)

    fun generate(seed: Long, case: Int): FuzzCase {
        val rnd = Random(mix(seed, case))
        val family = when (rnd.nextInt(100)) {
            in 0 until 35 -> Family.GRAMMAR
            in 35 until 60 -> Family.MUTATION
            in 60 until 72 -> Family.UNICODE
            in 72 until 90 -> Family.LATEX
            else -> Family.PATHOLOGICAL
        }
        val markdown = when (family) {
            Family.GRAMMAR -> Grammar(rnd).document()
            Family.MUTATION -> mutate(rnd, CORPUS[rnd.nextInt(CORPUS.size)] + optionalSplice(rnd))
            Family.UNICODE -> salt(rnd, Grammar(rnd).document())
            Family.LATEX -> latexDocument(rnd)
            Family.PATHOLOGICAL -> pathological(rnd)
        }
        return FuzzCase(seed, case, family, markdown, query(rnd, markdown))
    }

    /** SplitMix64 finaliser over the pair, so neighbouring cases get unrelated streams. */
    private fun mix(seed: Long, case: Int): Long {
        var z = seed * -0x61c8864680b583ebL + case.toLong()
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** A search query: usually a slice of the document, sometimes junk, sometimes empty. */
    private fun query(rnd: Random, markdown: String): String = when {
        rnd.nextInt(10) == 0 -> ""
        rnd.nextInt(6) == 0 -> UNICODE_JUNK[rnd.nextInt(UNICODE_JUNK.size)]
        markdown.isEmpty() -> "a"
        else -> {
            val start = rnd.nextInt(markdown.length)
            markdown.substring(start, minOf(markdown.length, start + 1 + rnd.nextInt(8)))
        }
    }

    private fun optionalSplice(rnd: Random): String =
        if (rnd.nextInt(3) == 0) "\n" + CORPUS[rnd.nextInt(CORPUS.size)] else ""

    // ---------------------------------------------------------------------------------------------
    // Family 1: grammar-aware documents
    // ---------------------------------------------------------------------------------------------

    private class Grammar(private val rnd: Random) {

        fun document(): String {
            val sb = StringBuilder()
            if (rnd.nextInt(6) == 0) sb.append(frontMatter())
            repeat(1 + rnd.nextInt(12)) {
                sb.append(block(depth = 0)).append(if (rnd.nextInt(8) == 0) "\n" else "\n\n")
            }
            return sb.toString()
        }

        private fun frontMatter(): String {
            val body = (1..rnd.nextInt(5)).joinToString("\n") { "key$it: ${words(3)}" }
            val close = if (rnd.nextInt(5) == 0) "" else "---\n"
            return "---\n$body\n$close\n"
        }

        @Suppress("CyclomaticComplexMethod") // One arm per block construct, by design.
        fun block(depth: Int): String {
            val choice = rnd.nextInt(if (depth > 4) 8 else 21)
            return when (choice) {
                0, 1, 2 -> paragraph()
                3 -> "#".repeat(1 + rnd.nextInt(7)) + " " + inline(4)
                4 -> inline(3) + "\n" + (if (rnd.nextBoolean()) "===" else "---")
                5 -> listOf("---", "***", "___", "- - -", "* * *")[rnd.nextInt(5)]
                6 -> fence()
                7 -> "    " + words(4) + "\n    " + words(3)
                8 -> quote(depth)
                9 -> callout(depth)
                10 -> list(depth)
                11 -> table()
                12 -> html()
                13 -> blockMath()
                14 -> footnoteDefinition()
                15 -> "[${words(1)}]: http://example.com/${words(1)} \"${words(2)}\""
                16 -> "```mermaid\ngraph TD\n  A-->B\n  B-->${words(1)}\n```"
                17 -> "See [[${words(1)}]] and [[${words(1)}|${words(2)}]] :smile: :+1: :${words(1)}:"
                18 -> details(depth)
                19 -> list(depth)
                else -> quote(depth)
            }
        }

        private fun paragraph(): String = (1..1 + rnd.nextInt(3)).joinToString(
            if (rnd.nextInt(4) == 0) "  \n" else "\n",
        ) { inline(3 + rnd.nextInt(6)) }

        private fun fence(): String {
            val tick = if (rnd.nextInt(4) == 0) "~" else "`"
            val fence = tick.repeat(3 + rnd.nextInt(3))
            val lang = LANGS[rnd.nextInt(LANGS.size)]
            val body = (1..1 + rnd.nextInt(6)).joinToString("\n") { CODE_LINES[rnd.nextInt(CODE_LINES.size)] }
            val close = when (rnd.nextInt(6)) {
                0 -> "" // unterminated
                1 -> tick.repeat(3) // possibly too short to close
                else -> fence
            }
            return "$fence$lang\n$body\n$close"
        }

        private fun quote(depth: Int): String = block(depth + 1).lines().joinToString("\n") { "> $it" }

        private fun callout(depth: Int): String {
            val kind = CALLOUT_KINDS[rnd.nextInt(CALLOUT_KINDS.size)]
            val title = if (rnd.nextBoolean()) " " + inline(2) else ""
            val body = block(depth + 1).lines().joinToString("\n") { "> $it" }
            return "> [!$kind]$title\n$body"
        }

        private fun list(depth: Int): String {
            val ordered = rnd.nextBoolean()
            val start = listOf(1, 0, 7, 999_999_999, 2_147_483_647)[rnd.nextInt(5)]
            val delim = if (rnd.nextBoolean()) "." else ")"
            val bullet = listOf("-", "*", "+")[rnd.nextInt(3)]
            return (0 until 1 + rnd.nextInt(5)).joinToString("\n") { i ->
                val marker = if (ordered) "${start.toLong() + i}$delim" else bullet
                val task = if (rnd.nextInt(4) == 0) listOf("[ ] ", "[x] ", "[X] ", "[] ")[rnd.nextInt(4)] else ""
                val item = "$marker $task${inline(3)}"
                if (rnd.nextInt(3) == 0) {
                    val indent = " ".repeat(marker.length + 1)
                    item + "\n" + block(depth + 1).lines().joinToString("\n") { indent + it }
                } else {
                    item
                }
            }
        }

        fun table(maxRows: Int = 6, maxCols: Int = 5): String {
            val cols = 1 + rnd.nextInt(maxCols)
            val header = row(cols)
            val delimiter = (0 until cols).joinToString("|", "|", "|") {
                listOf("---", ":--", "--:", ":-:", "-", "")[rnd.nextInt(6)]
            }
            val rows = (0 until rnd.nextInt(maxRows + 1)).joinToString("\n") {
                row(if (rnd.nextInt(4) == 0) rnd.nextInt(cols + 3) else cols)
            }
            return if (rnd.nextInt(8) == 0) "$header\n$rows" else "$header\n$delimiter\n$rows"
        }

        private fun row(cols: Int): String =
            (0 until cols).joinToString(" | ", "| ", " |") { if (rnd.nextInt(5) == 0) "" else inline(2) }

        private fun html(): String = HTML_BLOCKS[rnd.nextInt(HTML_BLOCKS.size)].replace("W", words(2))

        private fun details(depth: Int): String {
            val open = if (rnd.nextBoolean()) " open" else ""
            val summary = if (rnd.nextInt(4) == 0) "" else "<summary>${inline(2)}</summary>\n"
            val close = if (rnd.nextInt(4) == 0) "" else "\n\n</details>"
            return "<details$open>\n$summary\n${block(depth + 1)}$close"
        }

        private fun blockMath(): String {
            val close = if (rnd.nextInt(5) == 0) "" else "\n$$"
            return "$$\n${latex(rnd)}$close"
        }

        private fun footnoteDefinition(): String {
            val label = listOf("1", "note", "a b", "", "^", "x".repeat(40))[rnd.nextInt(6)]
            val body = inline(3)
            val continuation = if (rnd.nextBoolean()) "\n\n    ${inline(2)}" else ""
            return "[^$label]: $body$continuation"
        }

        @Suppress("CyclomaticComplexMethod") // One arm per inline construct, by design.
        fun inline(tokens: Int): String = (0 until tokens).joinToString(" ") {
            when (rnd.nextInt(26)) {
                0 -> "*${words(2)}*"
                1 -> "**${words(2)}**"
                2 -> "***${words(1)}"
                3 -> "_${words(2)}"
                4 -> "~~${words(2)}~~"
                5 -> "`${words(2)}`"
                6 -> "``${words(1)}`"
                7 -> "[${words(2)}](http://example.com/${words(1)} \"t\")"
                8 -> "![${words(1)}](img.png)"
                9 -> "<https://example.com/${words(1)}>"
                10 -> "www.${words(1)}.com"
                11 -> "[^${listOf("1", "note", "missing", "")[rnd.nextInt(4)]}]"
                12 -> "[[${words(1)}]]"
                13 -> ":${EMOJI[rnd.nextInt(EMOJI.size)]}:"
                14 -> "\$${latex(rnd)}\$"
                15 -> "$$${latex(rnd)}$$"
                16 -> "\$${rnd.nextInt(100)}"
                17 -> listOf("\\*", "\\_", "\\$", "\\[", "\\\\", "\\")[rnd.nextInt(6)]
                18 -> listOf("&amp;", "&#x1F600;", "&#99999999;", "&bogus;", "&#0;", "&nbsp;")[rnd.nextInt(6)]
                19 -> INLINE_HTML[rnd.nextInt(INLINE_HTML.size)]
                20 -> "\\ce{${listOf("H2O", "2H2 + O2 -> 2H2O", "Fe^{3+}", "A <=> B", "{{", "")[rnd.nextInt(6)]}}"
                21 -> "[${words(1)}][${words(1)}]"
                22 -> DELIMS[rnd.nextInt(DELIMS.size)]
                else -> words(1 + rnd.nextInt(3))
            }
        }

        fun words(n: Int): String = (0 until n).joinToString(" ") { WORDS[rnd.nextInt(WORDS.size)] }
    }

    // ---------------------------------------------------------------------------------------------
    // Family 2: mutation of real Markdown
    // ---------------------------------------------------------------------------------------------

    private fun mutate(rnd: Random, source: String): String {
        val sb = StringBuilder(source)
        repeat(1 + rnd.nextInt(8)) {
            if (sb.isEmpty()) sb.append(TOKENS[rnd.nextInt(TOKENS.size)])
            val at = rnd.nextInt(sb.length)
            val end = minOf(sb.length, at + 1 + rnd.nextInt(24))
            when (rnd.nextInt(6)) {
                0 -> sb.setCharAt(at, (sb[at].code xor (1 shl rnd.nextInt(7))).toChar()) // flip a bit
                1 -> sb.delete(at, end)
                2 -> sb.insert(at, sb.substring(at, end))
                3 -> sb.insert(at, TOKENS[rnd.nextInt(TOKENS.size)])
                4 -> sb.setCharAt(at, rnd.nextInt(0x20, 0x7F).toChar())
                else -> {
                    val other = rnd.nextInt(sb.length)
                    val piece = sb.substring(at, end)
                    sb.delete(at, end)
                    sb.insert(minOf(other, sb.length), piece)
                }
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // Family 3: pathological Unicode
    // ---------------------------------------------------------------------------------------------

    private fun salt(rnd: Random, source: String): String {
        var text = source
        when (rnd.nextInt(5)) {
            0 -> text = text.replace("\n", "\r") // CR-only line ends
            1 -> text = text.replace("\n", "\r\n")
            2 -> text = "\uFEFF" + text
            else -> Unit
        }
        val sb = StringBuilder(text)
        repeat(1 + rnd.nextInt(10)) {
            val at = if (sb.isEmpty()) 0 else rnd.nextInt(sb.length + 1)
            val junk = if (rnd.nextInt(8) == 0) {
                val marks = (0 until 200 + rnd.nextInt(600)).map { (0x300 + rnd.nextInt(0x70)).toChar() }
                "e" + marks.joinToString("")
            } else {
                UNICODE_JUNK[rnd.nextInt(UNICODE_JUNK.size)]
            }
            sb.insert(at, junk)
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // Family 4: LaTeX garbage
    // ---------------------------------------------------------------------------------------------

    private fun latexDocument(rnd: Random): String {
        val grammar = Grammar(rnd)
        return (0 until 1 + rnd.nextInt(6)).joinToString("\n\n") {
            when (rnd.nextInt(4)) {
                0 -> "$$\n${latex(rnd)}\n$$"
                1 -> "${grammar.words(3)} $${latex(rnd)}$ ${grammar.words(2)}"
                2 -> "${grammar.words(2)} $$${latex(rnd)}$$ ${grammar.words(2)}"
                else -> "| a | $${latex(rnd)}$ |\n|---|---|\n| $$${latex(rnd)}$$ | b |"
            }
        }
    }

    fun latex(rnd: Random): String {
        val sb = StringBuilder()
        repeat(1 + rnd.nextInt(8)) {
            sb.append(
                when (rnd.nextInt(12)) {
                    0 -> "x^{".repeat(1 + rnd.nextInt(40)) + "2" + "}".repeat(rnd.nextInt(41))
                    1 -> "{".repeat(rnd.nextInt(60)) + "a" + "}".repeat(rnd.nextInt(60))
                    2 -> "\\begin{${ENVS[rnd.nextInt(ENVS.size)]}} a & b \\\\ c"
                    3 -> newcommand(rnd)
                    4 -> "\\ce{${LATEX_TOKENS[rnd.nextInt(LATEX_TOKENS.size)]}"
                    5 -> "10^{10^{10^{${rnd.nextInt(Int.MAX_VALUE)}}}}"
                    else -> LATEX_TOKENS[rnd.nextInt(LATEX_TOKENS.size)]
                },
            )
        }
        return sb.toString()
    }

    /**
     * A user macro and a use of it. Some bodies invoke the macro itself, directly or inside a box
     * argument: the math engine used to expand those for ever (M-350), and `MacroExpansionLimit`
     * now stops them. The macro table is process-wide, so a name first defined recursively stays
     * recursive for every later case that uses it.
     */
    private fun newcommand(rnd: Random): String {
        val name = "\\r${rnd.nextInt(3)}"
        val body = listOf("x^{2}", "{", "\\frac{1}{2}", "#1", "", name, "\\mbox{$name}")[rnd.nextInt(7)]
        return "\\newcommand{$name}{$body}$name"
    }

    // ---------------------------------------------------------------------------------------------
    // Pathological structures
    // ---------------------------------------------------------------------------------------------

    private fun pathological(rnd: Random): String {
        val depth = 50 + rnd.nextInt(151) // up to 200 deep
        return when (rnd.nextInt(9)) {
            0 -> (0 until depth).joinToString("\n") { "  ".repeat(it) + "- item $it" }
            1 -> (0 until depth).joinToString("\n") { ">".repeat(it + 1) + " quote $it" }
            2 -> ">".repeat(depth) + " " + "- ".repeat(depth) + "deep"
            3 -> DELIMS[rnd.nextInt(DELIMS.size)].repeat(200 + rnd.nextInt(3000)) + " tail"
            4 -> Grammar(rnd).table(maxRows = 300, maxCols = 3)
            5 -> Grammar(rnd).table(maxRows = 3, maxCols = 150)
            6 -> (0 until depth).joinToString("") { "${it + 1}. " } + "nested ordered"
            7 -> "<details>\n".repeat(depth / 4) + "<summary>s</summary>\n\nbody\n" + "</details>\n".repeat(depth / 5)
            else -> "[^${"a".repeat(depth)}]: " + "[^x]".repeat(depth) + "\n\n" + "[^x]: y\n".repeat(depth / 10)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Vocabulary
    // ---------------------------------------------------------------------------------------------

    private val WORDS = listOf(
        "alpha", "beta", "gamma", "delta", "read", "the", "file", "note",
        "za\u017C\u00F3\u0142\u0107", "\u65E5\u672C\u8A9E",
        "\u00E9moji\uD83D\uDE00", "x", "a_b", "snake_case_word", "C++", "O'Brien", "100%", "#tag", "@user", "ok",
    )
    private val LANGS = listOf(
        "", "kotlin", "java", "python", "diff", "patch", "yaml", "json", "mermaid", "latex",
        "unknownlang", " kotlin extra words", "{.class}", "`weird", "c++", "sh",
    )
    private val CODE_LINES = listOf(
        "val x = 1", "fun f() { return }", "+ added", "- removed", "@@ -1,2 +1,3 @@", "graph TD",
        "  A-->B", "\"unterminated string", "/* open comment", "key: value", "\t\ttabs", "",
        "<script>alert(1)</script>", "$$ not math $$",
    )
    private val CALLOUT_KINDS = listOf(
        "NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION", "note", "FOO", "", "!NOTE", "NOTE ",
    )
    private val HTML_BLOCKS = listOf(
        "<div>W</div>", "<div>\nW", "<!-- W -->", "<!-- W", "<script>W", "<pre>W</pre>",
        "<br>", "<br/>W<br>", "<sub>W</sub><sup>W</sup>", "<table><tr><td>W</td></tr></table>",
        "<img src=\"x.png\" alt=\"W\">", "<p align=\"center\">W", "</details>", "<summary>W</summary>",
        "<details><summary>W</summary>W</details>", "<?php W ?>", "<![CDATA[ W", "<!DOCTYPE html>",
        "<ul><li>W<li>W</ul>", "<ol start=\"-5\"><li>W</ol>", "<a href=\"javascript:W\">W</a>",
    )
    private val INLINE_HTML = listOf(
        "<b>", "</b>", "<i>x</i>", "<sub>2</sub>", "<sup>n</sup>", "<br>", "<span style=\"color:red\">r",
        "<kbd>K</kbd>", "<u>u", "<del>d</del>", "<img src=x>", "<a name=\"x\">", "</div>", "<",
    )
    private val EMOJI = listOf("smile", "+1", "rocket", "heart", "no_such_emoji", "", ":")
    private val DELIMS = listOf(
        "*", "_", "**", "__", "~", "~~", "`", "[", "]", "(", ")", "<", ">", "$", "|", "\\", "!", "[^",
    )
    private val ENVS = listOf("matrix", "pmatrix", "array}{ccc", "align", "cases", "nosuchenv", "")

    // No bare `\newcommand` or `\def` here: glued to the next token they define macros that invoke
    // themselves (`\newcommand\ce{\ce{…}}`), the known hang M-350. [newcommand] covers user macros.
    private val LATEX_TOKENS = listOf(
        "\\frac{a}{b}", "\\frac{", "\\frac", "\\sqrt[3]{x}", "\\sqrt[", "^", "_", "^^", "__", "x_{i_{j_{k}}}",
        "\\unknownmacro", "\\foo\\bar", "\\left(", "\\right)", "\\left.", "\\middle|", "\\over", "\\atop",
        "\\text{t}", "\\text{", "\\mathbb{R}", "\\mathcal{", "\\color{red}{x}", "\\color{nosuch}", "\\\\", "&",
        "%", "#", "~", "\\hspace{99999cm}", "\\rule{500cm}{500cm}", "\\end{matrix}", "\\begin{", "}", "{",
        "\\sum_{i=0}^{\\infty}", "\\int", "\\lim_{x\\to0}", "\\overbrace{abc}^{d}", "\\underbrace{",
        "\u00E4", "\uD83D\uDE00",
        "\\ce{H2O}", "\\ce{A ->[", "\\pu{1 m}", "\\\$", "\$", "\\,\\;\\!", "\\operatorname{f}",
        "\\\\\\\\\\\\", "\\\\[", "\\]", "\\(", "\\)", "\\label{x}", "\\tag{1}", "\\displaystyle", "\\big(",
    )
    private val TOKENS = listOf(
        "*", "_", "`", "```", "~~~", "$", "$$", "|", "[", "]", "(", ")", "<", ">", "\n", "\n\n", "#", "\\",
        "[^", "[[", ":", "---", "> [!", "<details>", "</details>", "\r", "\t", "\u0000", "    ", "- ", "1. ",
        "<!--", "-->", "\\begin{", "\\frac{", "{", "}", "&", "![", "](", "<br>", "\u00A0",
    )
    private val UNICODE_JUNK = listOf(
        "\uD800", "\uDC00", "\uDC00\uD800", "\uD83D", "\u202E", "\u202Dab\u202C", "\u2066x\u2069", "\u200F",
        "\u200B", "\u200D", "\u0000", "\r", "\uFEFF", "\u2028", "\u2029", "\uFFFF", "\uFFFE", "\uE000",
        "\uFE0F", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66",
        "\uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08", "\u0085", "\u000B", "\u000C", "\t", "\u00AD",
        "\u0301\u0301\u0301",
        "\uFDFA", "\u3000", "\uD835\uDD4F", "\u061C", "\u034F",
    )

    /** Realistic Markdown to mutate: every construct the reader renders, as users write it. */
    val CORPUS = listOf(
        "---\ntitle: Notes\ntags: [a, b]\n---\n\n# Heading\n\nBody text with *em* and **strong**.\n",
        "# Title\n\n## Sub\n\nSetext\n======\n\nPara\n---\n\n###### Six\n",
        "- one\n- two\n  - nested\n    1. deep\n    2. deeper\n- [ ] todo\n- [x] done\n",
        "3. three\n4. four\n\n1) paren\n2) paren\n",
        "> quote\n> > nested quote\n>\n> - list in quote\n",
        "> [!NOTE]\n> A note.\n\n> [!WARNING] Custom title\n> Mind the gap.\n\n> [!FOO]\n> unknown\n",
        "| a | b | c |\n|:--|:-:|--:|\n| 1 | **2** | `3` |\n| x | [l](u) | \$x^2\$ |\n",
        "```kotlin\nfun main() {\n    println(\"hi\")\n}\n```\n\n~~~diff\n- a\n+ b\n~~~\n",
        "```mermaid\ngraph TD\n  A-->B\n```\n\n```yaml\nk: v\n```\n",
        "Inline \$a^2+b^2=c^2\$ and \$\$\\frac{1}{2}\$\$ and a price of \$5.\n\n\$\$\n\\sum_{i=1}^n i\n\$\$\n",
        "Text with a footnote[^1] and another[^note].\n\n[^1]: The first.\n[^note]: The second\n    continued.\n",
        "<details>\n<summary>More</summary>\n\nHidden body.\n\n</details>\n\n" +
            "<details open><summary>Open</summary>x</details>\n",
        "<div align=\"center\">\n<img src=\"a.png\">\n</div>\n\nH<sub>2</sub>O and x<sup>2</sup><br>line\n",
        "Links: <https://a.com>, www.b.com, [ref][r], ![img](i.png \"t\")\n\n[r]: https://r.com\n",
        "Wiki [[Page]] and [[Page|alias]], emoji :smile: :rocket:, ~~strike~~, \\*escaped\\*.\n",
        "Chem \$\\ce{2H2 + O2 -> 2H2O}\$ and \$\\ce{Fe^{3+}}\$.\n\n***\n\n    indented code\n",
        "Hard break  \nnext line\\\nlast &amp; &copy; &#x1F600;\n",
    )
}
