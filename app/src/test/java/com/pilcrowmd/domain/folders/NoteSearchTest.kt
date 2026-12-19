// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.domain.folders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search by note name in the ticked folder and all its subfolders. */
class NoteSearchTest {

    private fun note(name: String, id: String = name) = NoteEntry(id, name, lastModified = null, size = null)

    private fun folder(name: String, vararg notes: String, folders: List<FolderEntry> = emptyList()) =
        FolderEntry("$name-id", name, folders, notes.map { note(it) })

    /** Name of each hit, best first. */
    private fun NoteSearch.names(query: String) = find(query).map { it.note.name }

    private fun search(vararg notes: String, folders: List<FolderEntry> = emptyList()) =
        NoteSearch(folder("root", *notes, folders = folders))

    @Test
    fun `a name starting with the query comes before one that only holds it`() {
        val s = search("my plan.md", "plan.md", "plans 2026.md")
        assertEquals(listOf("plan.md", "plans 2026.md", "my plan.md"), s.names("plan"))
        assertEquals(MatchTier.NAME_START, s.find("plan").first().tier)
        assertEquals(MatchTier.NAME, s.find("plan").last().tier)
    }

    @Test
    fun `an exact name comes before longer names in its tier`() {
        val s = search("plan B.md", "plan-2.md", "plan.md", "plan.markdown")
        assertEquals(listOf("plan.markdown", "plan.md", "plan B.md", "plan-2.md"), s.names("plan"))
    }

    @Test
    fun `every word in any order matches after the whole query`() {
        val s = search("plan for trip.md", "trip plan.md", "trip.md")
        assertEquals(listOf("trip plan.md", "plan for trip.md"), s.names("trip plan"))
        assertEquals(listOf(MatchTier.NAME_START, MatchTier.WORDS), s.find("trip plan").map { it.tier })
    }

    @Test
    fun `words can match the folder path too`() {
        val projects = folder("Projects", "plan.md", folders = listOf(folder("2026", "budget.md")))
        val s = search("plan for projects.md", folders = listOf(projects))
        val hits = s.find("projects plan")
        assertEquals(listOf("plan for projects.md", "plan.md"), hits.map { it.note.name })
        assertEquals(listOf(MatchTier.WORDS, MatchTier.PATH_WORDS), hits.map { it.tier })
        assertEquals(listOf("Projects"), hits.last().folders)
        assertEquals(listOf("Projects", "2026"), s.find("budget").single().folders)
        assertEquals(listOf("budget.md"), s.names("2026 budget"))
    }

    @Test
    fun `a slash in the query matches across a folder boundary`() {
        val s = search(folders = listOf(folder("Projects", "plan.md")))
        assertEquals(listOf("plan.md"), s.names("projects/plan"))
    }

    @Test
    fun `words never span two folder names`() {
        val s = search(folders = listOf(folder("ab", "x.md"), folder("cd", "y.md")))
        assertEquals(emptyList<String>(), s.names("bc"))
    }

    @Test
    fun `within a tier names come in natural order, then by folder path`() {
        val b = FolderEntry("b-id", "b", emptyList(), listOf(note("note 1.md", id = "b1")))
        val a = FolderEntry("a-id", "a", emptyList(), listOf(note("note 1.md", id = "a1")))
        val s = search("note 10.md", "note 2.md", folders = listOf(b, a))
        val hits = s.find("note")
        assertEquals(listOf("note 1.md", "note 1.md", "note 2.md", "note 10.md"), hits.map { it.note.name })
        // Same name: the one in "a" before the one in "b".
        assertEquals(listOf(listOf("a"), listOf("b")), hits.take(2).map { it.folders })
    }

    @Test
    fun `a note listed in two folders comes once, at its best tier`() {
        val shared = NoteEntry("doc-1", "trip plan.md", null, null)
        val root = FolderEntry(
            "root",
            "root",
            listOf(
                FolderEntry("a", "plan", emptyList(), listOf(shared)),
                FolderEntry("b", "other", emptyList(), listOf(shared)),
            ),
            emptyList(),
        )
        val hits = NoteSearch(root).find("trip plan")
        assertEquals(1, hits.size)
        assertEquals(MatchTier.NAME_START, hits.single().tier)
    }

    @Test
    fun `one hit per note even when it fits several tiers`() {
        val s = search("plan plan.md")
        assertEquals(1, s.find("plan").size)
    }

    @Test
    fun `case and accents are ignored both ways`() {
        val s = search("Café Ölmühle.md", "resume.md", "Résumé.md")
        assertEquals(listOf("Café Ölmühle.md"), s.names("cafe olmuhle"))
        assertEquals(listOf("Café Ölmühle.md"), s.names("CAFÉ"))
        assertEquals(listOf("resume.md", "Résumé.md"), s.names("résumé"))
    }

    @Test
    fun `Polish letters fold to Latin, l-stroke included`() {
        val s = search("Łódź.md", "Zażółć gęślą jaźń.md")
        assertEquals(listOf("Łódź.md"), s.names("lodz"))
        assertEquals(listOf("Łódź.md"), s.names("ŁÓDŹ"))
        assertEquals(listOf("Zażółć gęślą jaźń.md"), s.names("zazolc gesla"))
    }

    @Test
    fun `German sharp s and other whole letters fold to their plain spelling`() {
        val s = search("Straße.md", "Æsir.md", "Œuvre.md", "Søren.md", "Đorđe.md")
        assertEquals(listOf("Straße.md"), s.names("strasse"))
        assertEquals(listOf("Straße.md"), s.names("STRASSE"))
        assertEquals(listOf("Æsir.md"), s.names("aesir"))
        assertEquals(listOf("Œuvre.md"), s.names("oeuvre"))
        assertEquals(listOf("Søren.md"), s.names("soren"))
        assertEquals(listOf("Đorđe.md"), s.names("dorde"))
    }

    @Test
    fun `a name stored decomposed matches a query typed composed`() {
        val s = search("Cafe\u0301.md")
        assertEquals(listOf("Cafe\u0301.md"), s.names("café"))
    }

    @Test
    fun `Cyrillic and Greek accents are ignored`() {
        val s = search("Київ.md", "Ёлка.md", "Αθήνα.md")
        assertEquals(listOf("Київ.md"), s.names("киів"))
        assertEquals(listOf("Ёлка.md"), s.names("елка"))
        assertEquals(listOf("Αθήνα.md"), s.names("ΑΘΗΝΑ"))
    }

    @Test
    fun `Devanagari vowel signs are letters, not accents`() {
        val s = search("क.md", "के.md", "कि.md", "कुछ.md")
        assertEquals(listOf("के.md"), s.names("के"))
        assertEquals(emptyList<String>(), s.names("कछ"))
        assertEquals(listOf("कुछ.md"), s.names("कुछ"))
    }

    @Test
    fun `the kana voicing mark is part of the letter`() {
        assertEquals(emptyList<String>(), search("か.md").names("が"))
        assertEquals(emptyList<String>(), search("が.md").names("か"))
        // Stored decomposed, the mark still joins its kana.
        assertEquals(listOf("か\u3099.md"), search("か\u3099.md").names("が"))
    }

    @Test
    fun `Hangul stored decomposed matches a query typed composed`() {
        val s = search("\u1112\u1161\u11AB\u1100\u1173\u11AF.md")
        assertEquals(1, s.find("한글").size)
        assertEquals(0..5, s.find("한글").single().match)
    }

    @Test
    fun `dash, underscore, dot and spaces separate words`() {
        val s = search("trip_plan-2026.v2.md")
        assertEquals(listOf("trip_plan-2026.v2.md"), s.names("2026 trip"))
        assertEquals(listOf("trip_plan-2026.v2.md"), s.names("plan-trip"))
        assertEquals(listOf("trip_plan-2026.v2.md"), s.names("v2  trip"))
        assertEquals(listOf("trip_plan-2026.v2.md"), s.names("plan_trip.v2"))
    }

    @Test
    fun `the extension is not part of the name`() {
        val s = search("readme.md", "notes.MARKDOWN", "md files.md")
        assertEquals(emptyList<String>(), s.names("markdown"))
        assertEquals(listOf("md files.md"), s.names("md"))
    }

    @Test
    fun `a query typed with the extension matches the name without it`() {
        val s = search("readme.md", "notes.MARKDOWN", "readme 2.md")
        assertEquals(listOf("readme.md", "readme 2.md"), s.names("readme.md"))
        assertEquals(MatchTier.NAME_START, s.find("README.MD").first().tier)
        assertEquals(listOf("notes.MARKDOWN"), s.names("notes.markdown"))
        assertEquals(listOf("notes.MARKDOWN"), s.names("tes.markdown "))
        // The extension alone is kept as typed, and no name holds it.
        assertEquals(emptyList<String>(), s.names(".md"))
    }

    @Test
    fun `a blank query finds nothing`() {
        val s = search("plan.md")
        assertEquals(emptyList<NoteHit>(), s.find(""))
        assertEquals(emptyList<NoteHit>(), s.find("   "))
    }

    @Test
    fun `a query of separators only matches as a whole, never as no words`() {
        val s = search("a-b.md", "ab.md")
        assertEquals(listOf("a-b.md"), s.names("-"))
        assertEquals(emptyList<String>(), s.names("_"))
    }

    @Test
    fun `spaces around and inside the query are evened out`() {
        val s = search("my plan.md")
        assertEquals(MatchTier.NAME_START, s.find("  my   plan ").single().tier)
    }

    @Test
    fun `runs of any spaces in names and queries count as one space`() {
        val s = search("plan  b.md", "trip\u00A0plan.md")
        val hit = s.find("plan b").single()
        assertEquals(MatchTier.NAME_START, hit.tier)
        assertEquals(0..6, hit.match)
        assertEquals(listOf("plan  b.md"), s.names("plan\u00A0b"))
        assertEquals(MatchTier.NAME_START, s.find("trip plan").single().tier)
        assertEquals(listOf("trip\u00A0plan.md"), s.names("plan trip"))
    }

    @Test
    fun `the match covers the original letters of the name`() {
        val s = search("My Straße plan.md", "Café.md", "Cafe\u0301 2.md")
        assertEquals(3..8, s.find("strasse").single().match)
        assertEquals(0..3, s.find("cafe").first { it.note.name == "Café.md" }.match)
        // The dropped combining accent stays with its letter.
        assertEquals(0..4, s.find("cafe").first { it.note.name == "Cafe\u0301 2.md" }.match)
    }

    @Test
    fun `a word or path match has no highlighted span`() {
        val s = search("trip plan.md", folders = listOf(folder("Projects", "budget.md")))
        assertNull(s.find("plan trip").single().match)
        assertNull(s.find("projects budget").single().match)
    }

    @Test
    fun `a whole subtree is searched, at any depth`() {
        var deep = folder("level64", "bottom.md")
        for (i in 63 downTo 1) deep = folder("level$i", folders = listOf(deep))
        val hits = search(folders = listOf(deep)).find("bottom")
        assertEquals(64, hits.single().folders.size)
    }

    @Test
    fun `fold keeps a span per char`() {
        val folded = fold("Aß")
        assertEquals("ass", folded.text)
        assertEquals(1..1, folded.originalRange(1, 2))
        assertEquals(1..1, folded.originalRange(2, 3))
        assertTrue(fold("İ").text == "i")
    }
}
