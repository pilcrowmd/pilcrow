// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.markdown

import org.junit.Assert.assertEquals
import org.junit.Test

/** S8-A181: when `\( … \)` and `\[ … \]` are formulas, and when they stay escaped brackets. */
class BracketFormulaRuleTest {

    /** The source of every formula found in [markdown]. */
    private fun formulas(markdown: String): List<String> =
        InlineMathDelimiters.mathRanges(markdown).map { markdown.substring(it) }

    private fun assertFormula(formula: String, before: String = "", after: String = "") =
        assertEquals(listOf(formula), formulas(before + formula + after))

    private fun assertText(markdown: String) = assertEquals("text: $markdown", emptyList<String>(), formulas(markdown))

    @Test
    fun `round signs hold a formula, with or without spaces inside`() {
        """
            \(x\)
            \( x \)
            \(O(n)\)
            \( x_1 + y_2 \)
            \(a*b*c\)
            \( NPV \)
            \( 5 \)
            \(2x\)
            \(10\%\)
            \(\alpha\)
            \(\Delta x\)
            \( a = b \)
            \( price = cost + tax \)
            \( Revenue > Cost \)
            \( a \\b \)
            \( \$500 + \$200 \)
            \( x ∈ ℝ \)
        """.trimIndent().lines().forEach {
            assertFormula(it, before = "so ", after = ", then")
        }
    }

    @Test
    fun `square signs hold a formula on one line or several`() {
        val oneLine = """
            \[ x \]
            \[ E = mc^2 \]
            \[E = mc^2\]
            \[a=b\]
            \[\frac{a}{b}\]
            \[ Profit = Revenue - Cost \]
        """.trimIndent().lines()
        val several = listOf("\\[\nE = mc^2 \\\\\na_1 = b_2\n\\]", "\\[\na \\\\[2pt]\nb^2\n\\]")
        (oneLine + several).forEach { assertFormula(it, before = "so\n", after = "\nthen") }
    }

    @Test
    fun `escaped square brackets in prose stay text`() = """
        \[not a link\]
        \[x\](url)
        \[x^2\](url)
        \[x^2\][ref]
        \[x^2\]: later
        \[ ]
        \[ \]
        - \[x\] done
        \[1\]
        \[0-9\]
        \[^1\]
        \[citation needed\]
        \[key=value\]
        \[foo\_bar\]
        \[snake_case\]
        \[ see below \]
        \[\w+\]
        \[ TODO \]
        \[2024-01-01\]
    """.trimIndent().lines().forEach(::assertText)

    @Test
    fun `escaped round brackets in prose stay text`() = """
        f\(x\)
        item\(s\)
        log2\(n\)
        [a]\(b\)
        \(see below\)
        \(optional\)
        \(EU\)
        \(EU, UK\)
        \(e.g.\)
        \(R&D\)
        \(C#\)
        \(key=value\)
        \(x_axis\)
        \(iv\)
        \(2019\)
        \(2019\-2020\)
        \(10%\)
        \(\)
        \( \)
        \(https://a.b/?x=1\)
        \(\d+\)
        \(例\)
        \(never closed
    """.trimIndent().lines().forEach(::assertText)

    @Test
    fun `a letter of a script without spaces may stand before a formula`() =
        assertFormula("""\(x\)""", before = "设", after = "为")

    @Test
    fun `an escaped backslash is no sign`() {
        assertText("""\\(x\\)""")
        assertText("""\\[ x^2 \\]""")
        assertFormula("""\(a\\)b\)""")
    }

    @Test
    fun `code keeps its signs`() {
        listOf("""`\(x\)`""", """`\[ x^2 \]`""", """\[ see `x^2` \]""", """\( `x \)`""").forEach(::assertText)
    }

    @Test
    fun `a formula ends with its paragraph`() = listOf(
        "\\[ a^2\n\nb \\]",
        "> \\[ a^2\n>\n> b \\]",
    ).forEach(::assertText)

    @Test
    fun `a formula runs over the lines of a quote`() {
        assertEquals(1, formulas("> \\[\n> a^2\n> \\]").size)
        assertEquals(1, formulas("> \\(\n> NPV\n>\\)").size)
        assertEquals("the marks are no part of what is read", 0, formulas("> \\(x\n> y\\)").size)
    }

    @Test
    fun `an opening sign inside another takes over`() {
        assertEquals(listOf("""\(x^2\)"""), formulas("""\[see \(x^2\) here\]"""))
        assertEquals(listOf("""\(y\)"""), formulas("""\( x^2 and \(y\)"""))
    }

    @Test
    fun `dollar formulas and prices stay as they were`() {
        assertEquals(listOf("\$x^2\$"), formulas("""\(see ${'$'}x^2${'$'}\)"""))
        assertEquals(listOf("\$\$x^2\$\$"), formulas("""\[ see ${'$'}${'$'}x^2${'$'}${'$'} \]"""))
        assertEquals(listOf("\$a \\(b\\) c\$"), formulas("""${'$'}a \(b\) c${'$'}"""))
        assertText("""${'$'}5 \(net\) and ${'$'}10""")
        assertEquals(listOf("""\(x\)"""), formulas("""${'$'}5 for \(x\) and ${'$'}10"""))
    }

    /** Each opening sign is looked at once, so a long line of them costs no more than its length. */
    @Test(timeout = 10_000)
    fun `many signs that never close are read quickly`() {
        assertText("""\( a """.repeat(200_000))
        assertText("""\[ a ${'$'} """.repeat(200_000))
        assertText("\\".repeat(400_000) + "(")
    }
}
