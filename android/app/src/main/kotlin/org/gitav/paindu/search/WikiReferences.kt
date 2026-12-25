package org.gitav.paindu.search

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** One source cited by a Wikipedia article, as the article gives it. */
data class Reference(
    val title: String,
    /** The full citation text, for context (authors, journal, publisher, dates). */
    val text: String,
    /** A plain label: Journal article, Book, News, Website and so on. */
    val kind: String,
    val year: String?,
    /** Where to read the source: its DOI if it has one, otherwise its own address. */
    val link: String?,
    val pubmed: String?,
    /** An archived copy, for when the original has gone. */
    val archive: String?,
)

data class WikiReferences(val article: String, val articleUrl: String, val references: List<Reference>)

/**
 * Reads the reference list of a Wikipedia article. One request, to the same
 * Wikipedia service paindu Search already uses; the parsing happens on the phone.
 */
object WikiReferencesReader {
    private const val MAX = 300
    private val YEAR = Regex("\\b(1[5-9]\\d\\d|20\\d\\d)\\b")
    private val ARCHIVE_HOSTS = listOf("web.archive.org", "archive.org", "archive.today", "archive.ph", "archive.is", "webcitation.org")

    /** Language and page key from an article address such as https://en.wikipedia.org/wiki/Neuroplasticity. */
    fun articleOf(url: String): Pair<String, String>? {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return null
        }
        val host = uri.host ?: return null
        val lang = host.removeSuffix(".wikipedia.org").takeIf { it != host && it.matches(Regex("[a-z]{2,3}(-[a-z]+)?")) } ?: return null
        val path = uri.rawPath ?: return null
        if (!path.startsWith("/wiki/")) return null
        val key = URLDecoder.decode(path.removePrefix("/wiki/"), "UTF-8").replace(' ', '_')
        return if (key.isEmpty()) null else lang to key
    }

    fun fetch(articleUrl: String, title: String): WikiReferences? {
        val (lang, key) = articleOf(articleUrl) ?: return null
        val address = "https://$lang.wikipedia.org/w/rest.php/v1/page/${URLEncoder.encode(key, "UTF-8").replace("+", "%20")}/html"
        val conn = URL(address).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "paindu (GITAV; https://github.com/GITAV-LLC/paindu)")
        return try {
            if (conn.responseCode !in 200..299) return null
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            WikiReferences(title, articleUrl, parse(html))
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun parse(html: String): List<Reference> {
        val doc = Jsoup.parse(html)
        val out = ArrayList<Reference>()
        val items = doc.select("ol.references > li, ol.mw-references > li")
        for (li in items) {
            if (out.size >= MAX) break
            val body = li.selectFirst(".mw-reference-text, .reference-text") ?: li
            val text = body.text().replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty()) continue
            val cite = body.selectFirst("cite")
            val links = body.select("a[href]").map { it to it.absUrl("href").ifEmpty { it.attr("href") } }
                .filter { (_, href) -> href.startsWith("http://") || href.startsWith("https://") || href.startsWith("//") }
                .map { (a, href) -> a to (if (href.startsWith("//")) "https:$href" else href) }
                .filter { (_, href) -> !hostOf(href).endsWith("wikipedia.org") && !hostOf(href).endsWith("wikimedia.org") && !hostOf(href).endsWith("wikidata.org") }
            val doi = links.firstOrNull { (_, h) -> hostOf(h).endsWith("doi.org") }?.second
            val pubmed = links.firstOrNull { (_, h) -> hostOf(h) == "pubmed.ncbi.nlm.nih.gov" || h.contains("ncbi.nlm.nih.gov/pubmed") }?.second
            val archive = links.firstOrNull { (_, h) -> ARCHIVE_HOSTS.any { hostOf(h).endsWith(it) } }?.second
            // The source's own address: not a DOI, archive, catalogue or identifier lookup.
            val own = links.firstOrNull { (_, h) ->
                val host = hostOf(h)
                !host.endsWith("doi.org") && ARCHIVE_HOSTS.none { host.endsWith(it) } &&
                    !host.endsWith("ncbi.nlm.nih.gov") && !host.endsWith("worldcat.org") &&
                    !host.endsWith("handle.net") && !host.endsWith("semanticscholar.org") &&
                    !(host.endsWith("jstor.org") && !h.contains("/stable/"))
            }
            out.add(
                Reference(
                    title = titleOf(body, cite, text, own?.first),
                    text = text,
                    kind = kindOf(cite),
                    year = YEAR.find(text)?.value,
                    link = doi ?: own?.second ?: pubmed,
                    pubmed = pubmed,
                    archive = archive,
                )
            )
        }
        return out
    }

    private fun hostOf(url: String): String = try {
        URI(url).host?.lowercase()?.removePrefix("www.") ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun clean(s: String): String = s.trim().trim('"', '“', '”', '\'', '‘', '’', ' ', '.', ',')

    private fun titleOf(body: Element, cite: Element?, text: String, ownLink: Element?): String {
        // Citation templates link the title of the work; books put it in italics.
        val linked = ownLink?.text()?.let(::clean)
        if (!linked.isNullOrBlank() && linked.length > 3 && !linked.startsWith("http")) return linked
        val quoted = Regex("[\"“]([^\"”]{4,300})[\"”]").find(cite?.text() ?: text)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return clean(quoted)
        val italic = (cite ?: body).selectFirst("i")?.text()?.let(::clean)
        if (!italic.isNullOrBlank() && italic.length > 3) return italic
        return if (text.length <= 140) text else text.take(137).trimEnd() + "…"
    }

    private fun kindOf(cite: Element?): String {
        val classes = cite?.classNames().orEmpty()
        return when {
            "journal" in classes || "citation-journal" in classes -> "Journal article"
            "book" in classes -> "Book"
            "news" in classes || "newspaper" in classes || "magazine" in classes -> "News"
            "thesis" in classes -> "Thesis"
            "conference" in classes -> "Conference paper"
            "report" in classes || "techreport" in classes -> "Report"
            "web" in classes -> "Website"
            "arxiv" in classes || "biorxiv" in classes || "medrxiv" in classes || "ssrn" in classes -> "Preprint"
            else -> "Source"
        }
    }
}
