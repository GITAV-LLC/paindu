package org.gitav.paindu.search

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A place results come from. Every source is asked directly from the phone. */
interface SearchSource {
    val id: String
    val name: String

    /** Throws [SourceException] with a plain-words reason when the source can't answer. */
    fun search(query: String, language: String): List<RawResult>
}

class SourceException(message: String) : IOException(message)

/** Plain text from a snippet that may contain HTML highlighting or entities. */
internal fun plain(html: String): String =
    html.replace(Regex("<[^>]*>"), "")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** GET a JSON document. Answers in plain words when the service refuses. */
internal fun getJson(address: String, headers: Map<String, String> = emptyMap(), service: String): JSONObject {
    val conn = URL(address).openConnection() as HttpURLConnection
    conn.connectTimeout = 6000
    conn.readTimeout = 8000
    conn.setRequestProperty("User-Agent", "paindu (GITAV; https://github.com/GITAV-LLC/paindu)")
    conn.setRequestProperty("Accept", "application/json")
    for ((k, v) in headers) conn.setRequestProperty(k, v)
    try {
        val code = conn.responseCode
        when {
            code == 401 || code == 403 -> throw SourceException("$service didn't accept the key")
            code == 429 || code == 503 -> throw SourceException("$service is busy right now")
            code !in 200..299 -> throw SourceException("$service answered $code")
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(text)
    } catch (e: SourceException) {
        throw e
    } catch (e: Exception) {
        throw SourceException("$service couldn't be reached")
    } finally {
        conn.disconnect()
    }
}

/**
 * Marginalia Search: an independent, open-source index of the small, text-heavy,
 * non-commercial web. A shared "public" key works for light use; a free personal
 * key can be requested from Marginalia.
 */
class MarginaliaSource(private val key: () -> String) : SearchSource {
    override val id = "marginalia"
    override val name = "Marginalia"

    override fun search(query: String, language: String): List<RawResult> {
        val json = getJson(
            "https://api2.marginalia-search.com/search?query=${enc(query)}&count=20&dc=3",
            mapOf("API-Key" to key().ifBlank { "public" }),
            name,
        )
        return parse(json)
    }

    companion object {
        fun parse(json: JSONObject): List<RawResult> {
            val arr = json.optJSONArray("results") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                RawResult("marginalia", url, plain(o.optString("title")), plain(o.optString("description")), i)
            }
        }
    }
}

/** Wikipedia in the phone's language, for the encyclopedia article on the subject. */
class WikipediaSource : SearchSource {
    override val id = "wikipedia"
    override val name = "Wikipedia"

    override fun search(query: String, language: String): List<RawResult> {
        val lang = language.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        val json = getJson("https://$lang.wikipedia.org/w/rest.php/v1/search/page?q=${enc(query)}&limit=3", service = name)
        return parse(json, lang)
    }

    companion object {
        fun parse(json: JSONObject, lang: String): List<RawResult> {
            val arr = json.optJSONArray("pages") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val key = o.optString("key").ifBlank { return@mapNotNull null }
                val description = plain(o.optString("description").let { if (it == "null") "" else it })
                val excerpt = plain(o.optString("excerpt"))
                RawResult(
                    "wikipedia",
                    "https://$lang.wikipedia.org/wiki/${enc(key).replace("+", "_")}",
                    plain(o.optString("title")),
                    listOf(description, excerpt).filter { it.isNotEmpty() }.joinToString(". "),
                    i,
                )
            }
        }
    }
}

/** Mojeek: a large independent index with its own crawler. Needs the user's own API key. */
class MojeekSource(private val key: () -> String) : SearchSource {
    override val id = "mojeek"
    override val name = "Mojeek"

    override fun search(query: String, language: String): List<RawResult> {
        val k = key().ifBlank { throw SourceException("Mojeek needs a key") }
        val lb = language.takeIf { it.matches(Regex("[a-z]{2}")) }?.uppercase()
        val json = getJson(
            "https://api.mojeek.com/search?q=${enc(query)}&fmt=json&t=20&api_key=${enc(k)}" +
                (if (lb != null) "&lb=$lb&lbb=100" else ""),
            service = name,
        )
        return parse(json)
    }

    companion object {
        fun parse(json: JSONObject): List<RawResult> {
            val response = json.optJSONObject("response") ?: json
            val arr = response.optJSONArray("results") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                RawResult("mojeek", url, plain(o.optString("title")), plain(o.optString("desc")), i)
            }
        }
    }
}

/** Brave Search: the largest independent index. Needs the user's own API key. */
class BraveSource(private val key: () -> String) : SearchSource {
    override val id = "brave"
    override val name = "Brave"

    override fun search(query: String, language: String): List<RawResult> {
        val k = key().ifBlank { throw SourceException("Brave needs a key") }
        val json = getJson(
            "https://api.search.brave.com/res/v1/web/search?q=${enc(query)}&count=20",
            mapOf("X-Subscription-Token" to k),
            name,
        )
        return parse(json)
    }

    companion object {
        fun parse(json: JSONObject): List<RawResult> {
            val arr = json.optJSONObject("web")?.optJSONArray("results") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                RawResult("brave", url, plain(o.optString("title")), plain(o.optString("description")), i)
            }
        }
    }
}
