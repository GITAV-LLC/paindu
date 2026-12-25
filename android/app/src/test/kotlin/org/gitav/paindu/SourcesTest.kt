package org.gitav.paindu

import org.gitav.paindu.search.BraveSource
import org.gitav.paindu.search.MarginaliaSource
import org.gitav.paindu.search.MojeekSource
import org.gitav.paindu.search.WikipediaSource
import org.gitav.paindu.shield.FilterLists
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SourcesTest {
    @Test
    fun marginalia() {
        val got = MarginaliaSource.parse(JSONObject("""{"query":"tea","license":"CC-BY-NC-SA 4.0","results":[
            {"url":"https://tea.example/","title":"All about tea","description":"Green &amp; black"},
            {"title":"no url"}]}"""))
        assertEquals(1, got.size)
        assertEquals("Green & black", got[0].snippet)
        assertEquals("marginalia", got[0].source)
    }

    @Test
    fun wikipedia() {
        val got = WikipediaSource.parse(JSONObject("""{"pages":[{"id":1,"key":"Green_tea","title":"Green tea",
            "excerpt":"<span class=\"searchmatch\">Green</span> tea is a type of tea","description":"Type of tea"}]}"""), "en")
        assertEquals("https://en.wikipedia.org/wiki/Green_tea", got[0].url)
        assertEquals("Type of tea. Green tea is a type of tea", got[0].snippet)
    }

    @Test
    fun mojeek() {
        val got = MojeekSource.parse(JSONObject("""{"response":{"status":"OK","results":[
            {"url":"https://a.example/","title":"A","desc":"About A"}]}}"""))
        assertEquals("About A", got[0].snippet)
    }

    @Test
    fun brave() {
        val got = BraveSource.parse(JSONObject("""{"web":{"results":[
            {"url":"https://b.example/","title":"B","description":"<strong>Bold</strong> claim"}]}}"""))
        assertEquals("Bold claim", got[0].snippet)
    }

    @Test
    fun ublacklistListsKeepWholeSiteRulesOnly() {
        val text = """
            ---
            name: test
            ---
            # comment
            *://*.slop.example/*
            *://plain.example/*
            *://*.ai/*
            *://mixed.example/some/path*
            /pinterest.+\/someone/
        """.trimIndent()
        assertEquals(setOf("slop.example", "plain.example"), FilterLists.parse(text.lineSequence(), "ublacklist"))
    }
}
