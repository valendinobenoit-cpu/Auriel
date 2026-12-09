package com.example.network

import com.example.model.DiscoveredWebCompany
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Verifiable public web & company discovery client for MARK AI.
 * Strictly extracts public HTML metadata, Wikipedia encyclopedic entity profiles,
 * social links, and `mailto:` / public corporate emails without ever inventing data.
 */
class MarkResearchNetworkClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val emailRegex = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
    private val titleRegex = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val metaDescRegex = Regex(
        """<meta[^>]+name=["']description["'][^>]+content=["'](.*?)["']""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val ogDescRegex = Regex(
        """<meta[^>]+property=["']og:description["'][^>]+content=["'](.*?)["']""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val socialHrefRegex = Regex(
        """href=["'](https?://(?:www\.)?(?:linkedin\.com|instagram\.com|youtube\.com|x\.com|twitter\.com|tiktok\.com|facebook\.com)/[^"'\s<>]+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val domainInputRegex = Regex("^(?:https?://)?([a-zA-Z0-9-]+\\.[a-zA-Z0-9.-]+)(?:/.*)?$")

    suspend fun discoverCompanies(queryOrDomain: String): Result<List<DiscoveredWebCompany>> =
        withContext(Dispatchers.IO) {
            val clean = queryOrDomain.trim()
            if (clean.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Inserisca un dominio, brand o settore da cercare."))
            }

            val discovered = mutableListOf<DiscoveredWebCompany>()

            // 1. Direct domain inspection if user entered a website or domain (e.g., "ferrari.com" or "https://barilla.com")
            val domainMatch = domainInputRegex.matchEntire(clean.removeSuffix("/"))
            if (domainMatch != null) {
                val domain = domainMatch.groupValues[1].lowercase().removePrefix("www.")
                val direct = inspectPublicWebsite("https://$domain", domain)
                if (direct != null) discovered.add(direct)
            }

            // 2. Real Wikipedia company/organization discovery for broader queries
            if (discovered.isEmpty()) {
                val wikiMatches = searchWikipediaOrganizations(clean)
                for ((title, pageUrl, extract, officialSite) in wikiMatches) {
                    val website = officialSite ?: inspectWikidataOrFallback(pageUrl)
                    val siteInspection = if (website != null) {
                        val dom = website.removePrefix("https://").removePrefix("http://").substringBefore("/").removePrefix("www.")
                        inspectPublicWebsite(website, dom)
                    } else null

                    if (siteInspection != null) {
                        discovered.add(
                            siteInspection.copy(
                                companyName = title,
                                wikiSummary = extract
                            )
                        )
                    } else {
                        val fallbackDomain = title.lowercase().replace(Regex("[^a-z0-9]"), "")
                        discovered.add(
                            DiscoveredWebCompany(
                                companyName = title,
                                domain = fallbackDomain,
                                websiteUrl = pageUrl,
                                pageTitle = title,
                                metaDescription = extract,
                                publicEmails = emptyList(),
                                socialLinks = emptyList(),
                                dataSourceUrl = pageUrl,
                                wikiSummary = extract
                            )
                        )
                    }
                    if (discovered.size >= 3) break
                }
            }

            if (discovered.isEmpty()) {
                Result.failure(
                    IllegalStateException("Nessuna fonte pubblica verificabile trovata per «$clean». Provi con un dominio aziendale (es. barilla.com) o il nome esatto di un brand.")
                )
            } else {
                Result.success(discovered)
            }
        }

    internal fun inspectPublicWebsite(url: String, domain: String): DiscoveredWebCompany? {
        val candidates = listOf(url, "https://www.$domain")
        for (target in candidates.distinct()) {
            try {
                val req = Request.Builder()
                    .url(target)
                    .get()
                    .header("User-Agent", "MarkAiCommercialBot/1.0 (+https://example.org)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) continue
                    val contentType = resp.header("Content-Type").orEmpty()
                    if (!contentType.contains("html", ignoreCase = true)) continue
                    val html = resp.body?.string()?.take(240_000).orEmpty()
                    if (html.isBlank()) continue

                    val title = titleRegex.find(html)?.groupValues?.get(1)
                        ?.replace(Regex("\\s+"), " ")
                        ?.trim()
                        ?.take(140)
                        ?: domain
                    val metaDesc = metaDescRegex.find(html)?.groupValues?.get(1)
                        ?: ogDescRegex.find(html)?.groupValues?.get(1)
                        ?: ""
                    val cleanDesc = metaDesc.replace(Regex("\\s+"), " ").trim().take(500)

                    val emails = emailRegex.findAll(html)
                        .map { it.value.lowercase() }
                        .filterNot {
                            it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".svg") ||
                                it.contains("example.com") || it.contains("wixpress") || it.contains("sentry")
                        }
                        .distinct()
                        .take(5)
                        .toList()

                    val socials = socialHrefRegex.findAll(html)
                        .map { it.groupValues[1] }
                        .distinct()
                        .take(8)
                        .toList()

                    val prettyName = title.substringBefore(" - ").substringBefore(" | ").trim().ifBlank { domain }
                    val finalUrl = resp.request.url.toString()

                    return DiscoveredWebCompany(
                        companyName = prettyName,
                        domain = domain,
                        websiteUrl = finalUrl,
                        pageTitle = title,
                        metaDescription = cleanDesc,
                        publicEmails = emails,
                        socialLinks = socials,
                        dataSourceUrl = finalUrl
                    )
                }
            } catch (_: Exception) {
                // Try next URL candidate
            }
        }
        return null
    }

    private data class WikiOrgMatch(
        val title: String,
        val pageUrl: String,
        val extract: String,
        val officialSite: String?
    )

    private fun searchWikipediaOrganizations(query: String): List<WikiOrgMatch> {
        val results = mutableListOf<WikiOrgMatch>()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val langs = listOf("it", "en")
        for (lang in langs) {
            try {
                val searchUrl = "https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=4&format=json"
                val req = Request.Builder()
                    .url(searchUrl)
                    .get()
                    .header("User-Agent", "MarkAiCommercialBot/1.0")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val arr = json.optJSONObject("query")?.optJSONArray("search") ?: return@use
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").trim()
                        if (title.isEmpty()) continue
                        val summary = fetchWikiSummary(lang, title) ?: continue
                        if (results.none { it.title.equals(summary.title, ignoreCase = true) }) {
                            results.add(summary)
                        }
                        if (results.size >= 3) return results
                    }
                }
            } catch (_: Exception) {
                // Continue to fallback lang
            }
        }
        return results
    }

    private fun fetchWikiSummary(lang: String, title: String): WikiOrgMatch? {
        return try {
            val slug = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
            val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$slug"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "MarkAiCommercialBot/1.0")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val resolvedTitle = obj.optString("title", title)
                val extract = obj.optString("extract").take(500)
                val pageUrl = obj.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page")
                    ?: "https://$lang.wikipedia.org/wiki/$slug"
                if (extract.isBlank()) return null
                WikiOrgMatch(resolvedTitle, pageUrl, extract, null)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectWikidataOrFallback(wikiPageUrl: String): String? {
        return try {
            val req = Request.Builder()
                .url(wikiPageUrl)
                .get()
                .header("User-Agent", "MarkAiCommercialBot/1.0")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val html = resp.body?.string()?.take(180_000).orEmpty()
                val officialMatch = Regex("""Sito web ufficiale.*?href=["'](https?://[^"']+)["']""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)
                    ?: Regex("""Official website.*?href=["'](https?://[^"']+)["']""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                        .find(html)
                val url = officialMatch?.groupValues?.get(1)
                if (url != null && !url.contains("wikipedia.org") && !url.contains("wikimedia.org")) url else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
