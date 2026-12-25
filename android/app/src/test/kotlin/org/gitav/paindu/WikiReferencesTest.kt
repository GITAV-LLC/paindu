package org.gitav.paindu

import org.gitav.paindu.search.Badge
import org.gitav.paindu.search.RankRules
import org.gitav.paindu.search.Ranker
import org.gitav.paindu.search.RawResult
import org.gitav.paindu.search.WikiReferencesReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WikiReferencesTest {
    companion object {
        /** Shaped like Wikipedia's article HTML (Parsoid), trimmed to the reference list. */
        val ARTICLE = """
            <html><body><section><p>Neuroplasticity is …<sup><a href="#cite_note-1">[1]</a></sup></p></section>
            <ol class="mw-references references">
              <li id="cite_note-1"><span class="mw-cite-backlink"><a href="#cite_ref-1">↑</a></span>
                <span class="mw-reference-text reference-text"><cite class="citation journal cs1">Costandi M (2016).
                  "<a rel="mw:ExtLink nofollow" href="https://example-journal.org/neuro/123">Neuroplasticity in adults</a>".
                  <i>Journal of Neuro</i>. <b>12</b> (3): 1–9.
                  <a href="https://doi.org/10.1000/xyz123">doi:10.1000/xyz123</a>.
                  <a href="https://pubmed.ncbi.nlm.nih.gov/12345/">PMID 12345</a>.</cite></span></li>
              <li id="cite_note-2"><span class="mw-reference-text reference-text"><cite class="citation book cs1">Doidge N (2007).
                  <i>The Brain That Changes Itself</i>. Viking. <a href="https://www.worldcat.org/oclc/1">OCLC 1</a>.</cite></span></li>
              <li id="cite_note-3"><span class="mw-reference-text reference-text"><cite class="citation web cs1">
                  "<a href="https://tea.example/guide">How the brain rewires</a>". Brain Facts. 2019.
                  <a href="https://web.archive.org/web/2020/https://tea.example/guide">Archived</a> from the original.</cite></span></li>
              <li id="cite_note-4"><span class="mw-reference-text reference-text">Lecture notes, University of Lahore, 1998.</span></li>
              <li id="cite_note-5"><span class="mw-reference-text reference-text"> </span></li>
            </ol></body></html>
        """.trimIndent()
    }

    @Test
    fun readsEachReferenceAsTheArticleGivesIt() {
        val refs = WikiReferencesReader.parse(ARTICLE)
        assertEquals(4, refs.size)

        val journal = refs[0]
        assertEquals("Neuroplasticity in adults", journal.title)
        assertEquals("Journal article", journal.kind)
        assertEquals("2016", journal.year)
        assertEquals("https://doi.org/10.1000/xyz123", journal.link)
        assertEquals("https://pubmed.ncbi.nlm.nih.gov/12345/", journal.pubmed)

        val book = refs[1]
        assertEquals("The Brain That Changes Itself", book.title)
        assertEquals("Book", book.kind)
        assertNull("a library catalogue is not the source itself", book.link)

        val web = refs[2]
        assertEquals("Website", web.kind)
        assertEquals("https://tea.example/guide", web.link)
        assertTrue(web.archive!!.startsWith("https://web.archive.org/"))

        val plain = refs[3]
        assertEquals("Source", plain.kind)
        assertNull(plain.link)
        assertEquals("1998", plain.year)
    }

    @Test
    fun findsTheArticleInAWikipediaAddress() {
        assertEquals("en" to "Neuroplasticity", WikiReferencesReader.articleOf("https://en.wikipedia.org/wiki/Neuroplasticity"))
        assertEquals("ur" to "دماغ", WikiReferencesReader.articleOf("https://ur.wikipedia.org/wiki/%D8%AF%D9%85%D8%A7%D8%BA"))
        assertNull(WikiReferencesReader.articleOf("https://example.org/wiki/Neuroplasticity"))
        assertNull(WikiReferencesReader.articleOf("https://en.wikipedia.org/w/index.php?title=X"))
    }

    @Test
    fun citedResultsAreMarkedAndMoveUp() {
        val raw = listOf(
            RawResult("marginalia", "https://other.example/a", "Other", "", 0),
            RawResult("marginalia", "https://tea.example/guide?utm_source=x", "Brain rewires", "", 1),
        )
        val cited = setOf(Ranker.normalize("https://tea.example/guide")!!)
        val out = Ranker.rank(raw, RankRules(isSlop = { false }, isAdOrTracker = { false }, isMalware = { false }, never = emptySet(), always = emptySet(), cited = cited))
        assertEquals("tea.example", out.results.first().site)
        assertTrue(Badge.CITED in out.results.first().badges)
    }
}
