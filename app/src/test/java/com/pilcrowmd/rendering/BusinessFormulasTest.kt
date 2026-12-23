// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.rendering

import android.text.Spanned
import androidx.test.core.app.ApplicationProvider
import com.pilcrowmd.domain.markdown.InlineMathDelimiters
import io.noties.markwon.ext.latex.JLatexAsyncDrawableSpan
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/**
 * S8-A181: common business formulas in all four pairs of signs. Each must be found as one formula, by the
 * reader and by search, and be drawn, not shown as its source.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BusinessFormulasTest {

    private val markwon = buildPilcrowMarkwon(ApplicationProvider.getApplicationContext())

    @Before
    fun setUp() {
        // Robolectric does not run the library's self-init ContentProvider (see PdfExporterTest).
        JLatexMathAndroid.init(ApplicationProvider.getApplicationContext())
    }

    private fun notDrawn(open: String, close: String): List<String> = FORMULAS.filterNot { (_, latex) ->
        val markdown = "so $open$latex$close holds"
        val spans = (markwon.toMarkdown(markdown) as Spanned).let {
            it.getSpans(0, it.length, JLatexAsyncDrawableSpan::class.java)
        }
        spans.size == 1 && InlineMathDelimiters.mathRanges(markdown).size == 1 && draws(latex)
    }.keys.toList()

    private fun draws(latex: String): Boolean =
        runCatching { JLatexMathDrawable.builder(latex).textSize(40f).build().intrinsicWidth > 0 }.getOrDefault(false)

    @Test
    fun `every formula is drawn in all four pairs of signs`() {
        val brackets = listOf("\\( " to " \\)", "\\[ " to " \\]", "\\(" to "\\)", "\\[\n" to "\n\\]")
        val pairs = brackets + listOf("$" to "$", "$$" to "$$")
        assertEquals(
            pairs.associateWith { emptyList<String>() },
            pairs.associateWith { (open, close) -> notDrawn(open, close) },
        )
    }

    private companion object {
        val FORMULAS = mapOf(
            "NPV" to """NPV = \sum_{t=0}^{n} \frac{CF_t}{(1+r)^t}""",
            "WACC" to """\text{WACC} = \frac{E}{V} \cdot R_e + \frac{D}{V} \cdot R_d \cdot (1 - T_c)""",
            "ROI" to """\text{ROI} = \frac{\text{Gain} - \text{Cost}}{\text{Cost}} \times 100\%""",
            "CAPM" to """E(R_i) = R_f + \beta_i \left( E(R_m) - R_f \right)""",
            "break-even" to """Q_{BE} = \frac{\text{Fixed Costs}}{\text{Price} - \text{Variable Cost}}""",
            "IRR" to """0 = \sum_{t=0}^{n} \frac{CF_t}{(1+IRR)^t}""",
            "CAGR" to """\text{CAGR} = \left(\frac{V_f}{V_i}\right)^{\frac{1}{n}} - 1""",
            "compound interest" to """A = P\left(1 + \frac{r}{n}\right)^{nt}""",
            "gross margin" to """\text{Margin} = \frac{\text{Revenue} - \text{COGS}}{\text{Revenue}} = 42\%""",
            "Gordon growth" to """P_0 = \frac{D_1}{r - g}""",
            "dollars" to """\$1{,}200 + \$300 = \$1{,}500""",
            "euros and pounds" to """€500 + £20 \approx \text{€}523""",
            "aligned" to """\begin{aligned} \text{Profit} &= \text{Revenue} - \text{Cost} \\""" +
                """ &= \$500 - \$300 \end{aligned}""",
            "EOQ" to """\text{EOQ} = \sqrt{\frac{2DS}{H}}""",
            "elasticity" to """E_d = \frac{\% \Delta Q}{\% \Delta P}""",
        )
    }
}
