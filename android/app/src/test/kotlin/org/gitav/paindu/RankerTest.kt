package org.gitav.paindu

import org.gitav.paindu.search.Badge
import org.gitav.paindu.search.RankRules
import org.gitav.paindu.search.Ranker
import org.gitav.paindu.search.RawResult
import org.gitav.paindu.search.SlopMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RankerTest {
    private fun r(source: String, url: String, pos: Int, title: String = url) = RawResult(source, url, title, "", pos)

    @Test
    fun samePageFromTwoSourcesIsOneResultAndRanksHigher() {
        val out = Ranker.rank(
            listOf(
                r("marginalia", "https://alpha.example/one", 0),
                r("marginalia", "https://beta.example/two", 1),
                r("mojeek", "http://www.beta.example/two/?utm_source=x", 3),
            ),
            RankRules(),
        )
        assertEquals(2, out.results.size)
        assertEquals("beta.example", out.results[0].site)
        assertEquals(listOf("marginalia", "mojeek"), out.results[0].sources)
        assertTrue(Badge.SEVERAL_SOURCES in out.results[0].badges)
    }

    @Test
    fun noMoreThanTwoResultsPerSiteAtTheTop() {
        val raw = (0 until 5).map { r("brave", "https://big.example.com/page$it", it) } +
            listOf(r("brave", "https://small.example/a", 5), r("brave", "https://news.big.example.com/x", 6))
        val out = Ranker.rank(raw, RankRules(perSite = 2))
        val sites = out.results.map { it.site }
        assertEquals(listOf("example.com", "example.com", "small.example"), sites)
        // The rest of the big site is tucked under the second result, not lost.
        assertEquals(4, out.results[1].moreFromSite.size)
        assertTrue(out.results[0].moreFromSite.isEmpty())
    }

    @Test
    fun slopIsHiddenOrLabelledAndMalwareAndNeverAreRemoved() {
        val raw = listOf(
            r("brave", "https://slop.example/a", 0),
            r("brave", "https://good.example/a", 1),
            r("brave", "https://bad.example/a", 2),
            r("brave", "https://blocked.example/a", 3),
        )
        val rules = RankRules(
            isSlop = { it == "slop.example" },
            isMalware = { it == "bad.example" },
            never = setOf("blocked.example"),
        )
        val hidden = Ranker.rank(raw, rules)
        assertEquals(listOf("good.example"), hidden.results.map { it.site })
        assertEquals(1, hidden.hiddenSlop.size)
        assertEquals(1, hidden.hiddenMalware)
        assertEquals(1, hidden.hiddenNever)

        val labelled = Ranker.rank(raw, RankRules(isSlop = rules.isSlop, isMalware = rules.isMalware, never = rules.never, slopMode = SlopMode.LABEL))
        assertEquals(listOf("good.example", "slop.example"), labelled.results.map { it.site })
        assertTrue(Badge.AI_FLAGGED in labelled.results[1].badges)
    }

    @Test
    fun adSitesMoveDownAndTrustedSitesMoveUp() {
        val raw = listOf(
            r("brave", "https://ads.example/a", 0),
            r("brave", "https://plain.example/a", 1),
            r("brave", "https://loved.example/a", 2),
        )
        val out = Ranker.rank(raw, RankRules(isAdOrTracker = { it == "ads.example" }, always = setOf("loved.example")))
        assertEquals(listOf("loved.example", "plain.example", "ads.example"), out.results.map { it.site })
        assertTrue(Badge.TRUSTED in out.results[0].badges)
        assertTrue(Badge.AD_SITE in out.results[2].badges)
    }

    @Test
    fun normalizeIgnoresSchemeWwwSlashFragmentAndTrackingTags() {
        assertEquals(
            Ranker.normalize("https://example.com/a?b=1"),
            Ranker.normalize("http://www.EXAMPLE.com/a/?utm_medium=x&b=1&fbclid=y#top"),
        )
        assertNull(Ranker.normalize("javascript:alert(1)"))
        assertNull(Ranker.normalize("not a url"))
        assertFalse(Ranker.normalize("https://example.com/a?id=1") == Ranker.normalize("https://example.com/a?id=2"))
    }
}
