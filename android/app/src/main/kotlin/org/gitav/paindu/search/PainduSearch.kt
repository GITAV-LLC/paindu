package org.gitav.paindu.search

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.gitav.paindu.Settings
import org.gitav.paindu.SiteRule
import org.gitav.paindu.shield.ShieldEngine
import java.util.Locale

/** One search and its results, shown in place of a web page. */
class SearchSession(val query: String) {
    var loading by mutableStateOf(true)
    var output by mutableStateOf<RankOutput?>(null)
    /** Sources that couldn't answer, with the reason in plain words. */
    var problems by mutableStateOf<List<String>>(emptyList())
    var sourcesAsked by mutableStateOf<List<String>>(emptyList())
    var showHidden by mutableStateOf(false)
    /** The reference list of the top Wikipedia article, once read. */
    var references by mutableStateOf<WikiReferences?>(null)
}

/**
 * paindu Search: asks independent sources straight from the phone, then merges and
 * ranks their results on the phone with [Ranker]. GITAV runs no server for it.
 */
class PainduSearch(context: Context, private val settings: Settings, private val shield: ShieldEngine) {
    // Keys are kept in their own file, which is deliberately left out of Android's backup.
    private val keys = context.getSharedPreferences("paindu-keys", Context.MODE_PRIVATE)

    var marginaliaKey by mutableStateOf(keys.getString("marginalia", "") ?: "")
        private set
    var mojeekKey by mutableStateOf(keys.getString("mojeek", "") ?: "")
        private set
    var braveKey by mutableStateOf(keys.getString("brave", "") ?: "")
        private set

    fun setKey(source: String, value: String) {
        val v = value.trim()
        when (source) {
            "marginalia" -> marginaliaKey = v
            "mojeek" -> mojeekKey = v
            "brave" -> braveKey = v
            else -> return
        }
        keys.edit().putString(source, v).apply()
    }

    /** Lets tests supply their own sources instead of the real services. */
    var sourcesOverride: List<SearchSource>? = null

    /** Lets tests supply a reference list instead of reading Wikipedia. */
    var referencesOverride: ((String, String) -> WikiReferences?)? = null

    fun activeSources(): List<SearchSource> {
        sourcesOverride?.let { return it }
        val out = ArrayList<SearchSource>()
        if (settings.searchMarginalia.value) out.add(MarginaliaSource { marginaliaKey })
        if (settings.searchWikipedia.value) out.add(WikipediaSource())
        if (settings.searchMojeek.value && mojeekKey.isNotBlank()) out.add(MojeekSource { mojeekKey })
        if (settings.searchBrave.value && braveKey.isNotBlank()) out.add(BraveSource { braveKey })
        return out
    }

    private val citedBySession = HashMap<SearchSession, Set<String>>()

    fun rules(session: SearchSession? = null): RankRules = RankRules(
        cited = session?.let { citedBySession[it] }.orEmpty(),
        isSlop = shield::isSlopSite,
        isAdOrTracker = shield::isAdOrTrackerSite,
        isMalware = shield::isMalwareSite,
        never = settings.neverSites,
        always = settings.alwaysSites,
        slopMode = if (settings.hideSlop.value) SlopMode.HIDE else SlopMode.LABEL,
        // Wikipedia is one strong result, not a page of them.
        sourceWeights = mapOf("wikipedia" to 1.2),
    )

    private var lastRaw: Map<SearchSession, List<RawResult>> = emptyMap()

    suspend fun run(session: SearchSession) {
        val sources = activeSources()
        session.sourcesAsked = sources.map { it.name }
        session.loading = true
        if (sources.isEmpty()) {
            session.problems = listOf("No sources are switched on. Choose some under Plugins › paindu Search.")
            session.output = RankOutput(emptyList(), emptyList(), 0, 0)
            session.loading = false
            return
        }
        val language = Locale.getDefault().language.lowercase(Locale.ROOT)
        val answers = withContext(Dispatchers.IO) {
            coroutineScope {
                sources.map { source ->
                    async {
                        try {
                            Result.success(source.search(session.query, language))
                        } catch (e: Exception) {
                            Result.failure<List<RawResult>>(e)
                        }
                    }
                }.awaitAll()
            }
        }
        val raw = ArrayList<RawResult>()
        val problems = ArrayList<String>()
        answers.forEachIndexed { i, answer ->
            answer.onSuccess { raw.addAll(it) }
            answer.onFailure { e ->
                val reason = e.message ?: "${sources[i].name} couldn't be reached"
                problems.add(
                    if (sources[i].id == "marginalia" && marginaliaKey.isBlank() && "busy" in reason)
                        "Marginalia's shared key is busy. A free personal key avoids this (Plugins › paindu Search)."
                    else reason
                )
            }
        }
        lastRaw = lastRaw + (session to raw)
        session.problems = problems
        session.output = Ranker.rank(raw, rules(session))
        session.loading = false

        // Then read the top Wikipedia article's references, and let them lift the results they cite.
        val article = raw.filter { it.source == "wikipedia" }.minByOrNull { it.position } ?: return
        val refs = withContext(Dispatchers.IO) {
            try {
                (referencesOverride ?: { url, title -> WikiReferencesReader.fetch(url, title) })(article.url, article.title)
            } catch (e: Exception) {
                null
            }
        } ?: return
        if (refs.references.isEmpty()) return
        citedBySession[session] = refs.references.flatMap { listOfNotNull(it.link, it.archive) }
            .mapNotNull { Ranker.normalize(it) }.toSet()
        session.references = refs
        session.output = Ranker.rank(raw, rules(session))
    }

    /** Re-rank after the user changes a site rule, without asking the sources again. */
    fun rerank(session: SearchSession) {
        val raw = lastRaw[session] ?: return
        session.output = Ranker.rank(raw, rules(session))
    }

    fun setSiteRule(session: SearchSession, site: String, rule: SiteRule) {
        settings.setSiteRule(site, rule)
        rerank(session)
    }

    /** Forget stored results of searches that are no longer on screen. */
    fun forget(session: SearchSession) {
        lastRaw = lastRaw - session
        citedBySession.remove(session)
    }
}
