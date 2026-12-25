package org.gitav.paindu.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.gitav.paindu.PAINDU_SEARCH
import org.gitav.paindu.R
import org.gitav.paindu.SEARCH_ENGINES
import org.gitav.paindu.Settings
import org.gitav.paindu.SiteRule
import org.gitav.paindu.browser.Browser
import org.gitav.paindu.browser.Tab
import org.gitav.paindu.search.Badge
import org.gitav.paindu.search.PainduSearch
import org.gitav.paindu.search.Ranker
import org.gitav.paindu.search.WikiReferences
import org.gitav.paindu.search.RankedResult
import org.gitav.paindu.search.SearchSession

/** paindu Search's own results page: plain cards, honest notes, no AI-written text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchResults(tab: Tab, session: SearchSession, browser: Browser, settings: Settings) {
    val output = session.output
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(
            session.query,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        if (session.sourcesAsked.isNotEmpty()) Muted("From " + session.sourcesAsked.joinToString(", ") + ", ranked on your phone")

        if (session.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Muted("Asking independent sources…")
        }
        for (problem in session.problems) {
            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        if (output != null && !session.loading) {
            if (output.results.isEmpty()) {
                Text(
                    "No results from these sources.",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            } else {
                Muted(
                    "${output.results.size + output.results.sumOf { it.moreFromSite.size }} results",
                )
            }
            val refs = session.references
            for (result in output.results) {
                ResultCard(result, onOpen = { browser.openResult(tab, it) }, onRule = { site, rule ->
                    browser.search.setSiteRule(session, site, rule)
                })
                if (refs != null && Ranker.normalize(result.url) == Ranker.normalize(refs.articleUrl)) {
                    ReferencesCard(refs) { browser.openResult(tab, it) }
                }
            }

            val hiddenNotes = buildList {
                if (output.hiddenSlop.isNotEmpty()) add("${output.hiddenSlop.size} from sites flagged as AI or spam")
                if (output.hiddenNever > 0) add("${output.hiddenNever} from sites you chose never to show")
                if (output.hiddenMalware > 0) add("${output.hiddenMalware} from malware or scam sites")
            }
            if (hiddenNotes.isNotEmpty()) {
                SectionCard("Left out", painterResource(R.drawable.ic_shield), Help.SEARCH_HIDDEN) {
                    for (note in hiddenNotes) Text(note)
                    if (output.hiddenSlop.isNotEmpty()) {
                        OutlinedButton(onClick = { session.showHidden = !session.showHidden }) {
                            Text(if (session.showHidden) "Hide the flagged results" else "Show the flagged results")
                        }
                    }
                }
                if (session.showHidden) {
                    for (result in output.hiddenSlop) {
                        ResultCard(result, onOpen = { browser.openResult(tab, it) }, onRule = { site, rule ->
                            browser.search.setSiteRule(session, site, rule)
                        })
                    }
                }
            }

            SectionCard("Search elsewhere", painterResource(R.drawable.ic_search_quality)) {
                Muted("The same search with another search engine:")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (engine in SEARCH_ENGINES.filter { it.id != PAINDU_SEARCH }) {
                        OutlinedButton(onClick = { browser.searchElsewhere(tab, session.query, engine) }) { Text(engine.name) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(result: RankedResult, onOpen: (String) -> Unit, onRule: (String, SiteRule) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val flagged = Badge.AI_FLAGGED in result.badges
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (flagged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClickLabel = "Open") { onOpen(result.url) }
                    .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
            ) {
                Text(result.site, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    result.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.snippet.isNotBlank()) {
                    Text(result.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                if (result.badges.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (badge in result.badges) BadgeChip(badge)
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${result.site}")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val trusted = Badge.TRUSTED in result.badges
                    DropdownMenuItem(
                        text = { Text(if (trusted) "Stop ranking ${result.site} higher" else "Rank ${result.site} higher") },
                        onClick = {
                            menu = false
                            onRule(result.site, if (trusted) SiteRule.NONE else SiteRule.ALWAYS)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Never show ${result.site}") },
                        onClick = {
                            menu = false
                            onRule(result.site, SiteRule.NEVER)
                        },
                    )
                }
            }
        }
        if (result.moreFromSite.isNotEmpty()) {
            RowDivider()
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(
                    if (expanded) "Fewer from ${result.site}"
                    else "${result.moreFromSite.size} more from ${result.site}"
                )
            }
            if (expanded) {
                for (more in result.moreFromSite) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "Open") { onOpen(more.url) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(more.title, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (more.snippet.isNotBlank()) Muted(more.snippet.take(160))
                    }
                }
            }
        }
    }
}

/** The sources a Wikipedia article cites, shown under that article's result. */
@Composable
private fun ReferencesCard(refs: WikiReferences, onOpen: (String) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val shown = if (all) refs.references else refs.references.take(10)
    SectionCard("Sources cited by this article", painterResource(R.drawable.ic_book), Help.SEARCH_REFERENCES) {
        Muted("${refs.references.size} sources cited in Wikipedia's article “${refs.article}”, as the article lists them.")
        for ((index, ref) in shown.withIndex()) {
            if (index > 0) RowDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    listOfNotNull(ref.kind, ref.year).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(ref.title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (ref.text != ref.title) {
                    Text(ref.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ref.link?.let { link ->
                        OutlinedButton(onClick = { onOpen(link) }) {
                            Text(if (link.contains("doi.org")) "Open (DOI)" else if (link == ref.pubmed) "PubMed" else "Open")
                        }
                    }
                    if (ref.pubmed != null && ref.pubmed != ref.link) {
                        TextButton(onClick = { onOpen(ref.pubmed) }) { Text("PubMed") }
                    }
                    ref.archive?.let { a -> TextButton(onClick = { onOpen(a) }) { Text("Archived copy") } }
                }
                if (ref.link == null && ref.archive == null) Muted("No link given; often a printed book.")
            }
        }
        if (refs.references.size > 10) {
            OutlinedButton(onClick = { all = !all }) {
                Text(if (all) "Show fewer" else "Show all ${refs.references.size}")
            }
        }
    }
}

@Composable
private fun BadgeChip(badge: Badge) {
    val warn = badge == Badge.AI_FLAGGED || badge == Badge.AD_SITE
    val colors = MaterialTheme.colorScheme
    Text(
        badge.label,
        style = MaterialTheme.typography.labelMedium,
        color = if (warn) colors.onErrorContainer else colors.onSecondaryContainer,
        modifier = Modifier
            .background(if (warn) colors.errorContainer else colors.secondaryContainer, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** The paindu Search section of the Plugins screen, shown when the plugin is on. */
@Composable
fun SearchPluginSettings(search: PainduSearch, settings: Settings, onChanged: () -> Unit = {}) {
    var keyFor by remember { mutableStateOf<String?>(null) }

    if (settings.searchEngine == PAINDU_SEARCH) {
        Text("paindu Search is your search engine.", color = MaterialTheme.colorScheme.primary)
    } else {
        Button(onClick = { settings.chooseSearchEngine(PAINDU_SEARCH) }) { Text("Use paindu Search for my searches") }
        Muted("Your other search engines stay available, in Settings › Browsing and under every set of results.")
    }

    RowDivider()
    SubHeading("Sources")
    SwitchRow(
        "Marginalia",
        settings.searchMarginalia.value,
        onChange = { settings.searchMarginalia.value = it },
        detail = if (search.marginaliaKey.isBlank()) "Independent small-web index. Free; uses the shared key" else "Independent small-web index. Using your key",
        help = Help.SEARCH_MARGINALIA,
    )
    OutlinedButton(onClick = { keyFor = "marginalia" }) {
        Text(if (search.marginaliaKey.isBlank()) "Add my own Marginalia key" else "Change Marginalia key")
    }
    SwitchRow("Wikipedia", settings.searchWikipedia.value, onChange = { settings.searchWikipedia.value = it }, detail = "Encyclopedia article on the subject, in your language. Free")
    KeyedSource("Mojeek", "Large independent index. Needs your own key (paid per search)", search.mojeekKey, settings.searchMojeek.value, { settings.searchMojeek.value = it }, Help.SEARCH_MOJEEK) { keyFor = "mojeek" }
    KeyedSource("Brave", "Largest independent index. Needs your own key (includes monthly free credit)", search.braveKey, settings.searchBrave.value, { settings.searchBrave.value = it }, Help.SEARCH_BRAVE) { keyFor = "brave" }

    RowDivider()
    SubHeading("Quality")
    SwitchRow(
        "Hide sites flagged as AI or spam",
        settings.hideSlop.value,
        onChange = {
            settings.hideSlop.value = it
            onChanged() // Google pages use the same choice
        },
        detail = if (settings.hideSlop.value) "Hidden, with a count and a button to show them" else "Shown lower, with a warning label",
        help = Help.SEARCH_HIDDEN,
    )
    SiteList("Sites you rank higher", settings.alwaysSites, settings)
    SiteList("Sites you never want to see", settings.neverSites, settings)

    keyFor?.let { source ->
        KeyDialog(source, current = when (source) {
            "marginalia" -> search.marginaliaKey
            "mojeek" -> search.mojeekKey
            else -> search.braveKey
        }, onSave = {
            search.setKey(source, it)
            keyFor = null
        }, onDismiss = { keyFor = null })
    }
}

@Composable
private fun KeyedSource(
    name: String,
    detail: String,
    key: String,
    on: Boolean,
    setOn: (Boolean) -> Unit,
    help: String,
    editKey: () -> Unit,
) {
    if (key.isBlank()) {
        ActionRow(name, detail, "Add key", editKey)
    } else {
        SwitchRow(name, on, onChange = setOn, detail = "Using your key", help = help)
        OutlinedButton(onClick = editKey) { Text("Change $name key") }
    }
}

@Composable
private fun SiteList(title: String, sites: Set<String>, settings: Settings) {
    if (sites.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleSmall)
    for (site in sites.sorted()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(site, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { settings.setSiteRule(site, SiteRule.NONE) }) { Text("Remove") }
        }
    }
}

@Composable
private fun KeyDialog(source: String, current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val name = source.replaceFirstChar { it.uppercase() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$name key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (source) {
                        "marginalia" -> "Marginalia gives free personal keys for non-commercial use: email contact@marginalia-search.com. Leave this empty to use the shared key."
                        "mojeek" -> "Get a key from Mojeek's Search API page (pay as you go)."
                        else -> "Get a key from Brave's Search API dashboard (a monthly free credit is included)."
                    }
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Muted("Kept only on this phone, and left out of backups.")
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
