package com.buddhilive.aira.pubmed

import com.buddhilive.aira.model.PUBMED_MAX_ABSTRACT_CHARS
import com.buddhilive.aira.model.PubMedArticle
import com.buddhilive.aira.model.PubMedKeyValidationResult
import com.buddhilive.aira.model.PubMedSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import javax.xml.parsers.DocumentBuilderFactory

object PubMedClient {
    private const val BASE_URL = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/"
    private const val TOOL_NAME = "aira"
    private const val NO_KEY_MIN_INTERVAL_MS = 350L // <= 3 req/s
    private const val WITH_KEY_MIN_INTERVAL_MS = 110L // <= 10 req/s

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs = 0L

    private suspend fun throttle(hasApiKey: Boolean) {
        val minInterval = if (hasApiKey) WITH_KEY_MIN_INTERVAL_MS else NO_KEY_MIN_INTERVAL_MS
        rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = minInterval - (now - lastRequestAtMs)
            if (waitMs > 0L) {
                delay(waitMs)
            }
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8)

    private fun buildUrl(endpoint: String, params: Map<String, String>): String {
        val qs = params.entries.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        return "$BASE_URL$endpoint?$qs"
    }

    suspend fun searchAndFetch(
        query: String,
        apiKey: String,
        maxResults: Int,
    ): PubMedSearchResult {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) {
            return PubMedSearchResult.NoResults(cleanedQuery, "Empty PubMed search query.")
        }
        val cleanedKey = apiKey.trim()

        val pmids = try {
            esearch(cleanedQuery, cleanedKey, maxResults)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            return PubMedSearchResult.Error(
                query = cleanedQuery,
                message = formatPubMedError(t),
            )
        }

        if (pmids.isEmpty()) {
            return PubMedSearchResult.NoResults(
                query = cleanedQuery,
                message = "No PubMed articles matched the search query.",
            )
        }

        return try {
            val articles = efetch(pmids, cleanedKey)
            if (articles.isEmpty()) {
                PubMedSearchResult.NoResults(
                    query = cleanedQuery,
                    message = "PubMed returned IDs but no readable article metadata.",
                )
            } else {
                PubMedSearchResult.Success(
                    query = cleanedQuery,
                    articles = articles,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            PubMedSearchResult.Error(
                query = cleanedQuery,
                message = formatPubMedError(t),
            )
        }
    }

    suspend fun validateApiKey(apiKey: String): PubMedKeyValidationResult {
        val cleanedKey = apiKey.trim()
        if (cleanedKey.isEmpty()) {
            return PubMedKeyValidationResult.Invalid("Enter a PubMed API key to verify.")
        }
        return try {
            throttle(hasApiKey = true)
            val url = buildUrl(
                "esearch.fcgi",
                mapOf(
                    "db" to "pubmed",
                    "term" to "aspirin",
                    "retmax" to "1",
                    "retmode" to "json",
                    "tool" to TOOL_NAME,
                    "api_key" to cleanedKey,
                ),
            )
            val response = executeGet(url)
            val body = response.body().orEmpty()
            when {
                response.statusCode() == 200 -> {
                    val hasError = body.contains("\"error\"", ignoreCase = true) &&
                        body.contains("API key", ignoreCase = true)
                    if (hasError) {
                        PubMedKeyValidationResult.Invalid("Invalid NCBI API key. Check your key and try again.")
                    } else {
                        PubMedKeyValidationResult.Valid("Verified · Rate limit increased to 10 requests/sec.")
                    }
                }
                response.statusCode() in setOf(400, 401, 403) &&
                    body.contains("API key", ignoreCase = true) -> {
                    PubMedKeyValidationResult.Invalid("Invalid NCBI API key. Check your key and try again.")
                }
                response.statusCode() == 429 -> {
                    PubMedKeyValidationResult.Error("NCBI rate limit reached (HTTP 429). Wait a moment and retry.")
                }
                else -> {
                    PubMedKeyValidationResult.Error("NCBI returned HTTP ${response.statusCode()}. Please try again.")
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            PubMedKeyValidationResult.Error(formatPubMedError(t))
        }
    }

    private suspend fun esearch(
        query: String,
        apiKey: String,
        maxResults: Int,
    ): List<String> {
        throttle(hasApiKey = apiKey.isNotEmpty())
        val params = linkedMapOf(
            "db" to "pubmed",
            "term" to query,
            "sort" to "relevance",
            "retmax" to maxResults.coerceIn(1, 10).toString(),
            "retmode" to "json",
            "tool" to TOOL_NAME,
        )
        if (apiKey.isNotEmpty()) {
            params["api_key"] = apiKey
        }
        val response = executeGet(buildUrl("esearch.fcgi", params))
        val status = response.statusCode()
        val body = response.body().orEmpty()
        if (status == 429) {
            throw IllegalStateException("PubMed rate limit reached (HTTP 429). Add an API key in Settings for higher quota.")
        }
        if (status !in 200..299) {
            throw IllegalStateException("PubMed ESearch failed (HTTP $status).")
        }
        val root = json.parseToJsonElement(body).jsonObject
        val errMsg = root["error"]?.jsonPrimitive?.content
        if (!errMsg.isNullOrBlank()) {
            throw IllegalStateException("PubMed error: $errMsg")
        }
        val idList = root["esearchresult"]?.jsonObject?.get("idlist")?.jsonArray
            ?: return emptyList()
        return idList.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
    }

    private suspend fun efetch(
        pmids: List<String>,
        apiKey: String,
    ): List<PubMedArticle> {
        throttle(hasApiKey = apiKey.isNotEmpty())
        val params = linkedMapOf(
            "db" to "pubmed",
            "id" to pmids.joinToString(","),
            "retmode" to "xml",
            "tool" to TOOL_NAME,
        )
        if (apiKey.isNotEmpty()) {
            params["api_key"] = apiKey
        }
        val response = executeGet(buildUrl("efetch.fcgi", params))
        val status = response.statusCode()
        val body = response.body().orEmpty()
        if (status == 429) {
            throw IllegalStateException("PubMed rate limit reached (HTTP 429). Add an API key in Settings for higher quota.")
        }
        if (status !in 200..299) {
            throw IllegalStateException("PubMed EFetch failed (HTTP $status).")
        }
        return parsePubMedXml(body, pmids)
    }

    private suspend fun executeGet(url: String): HttpResponse<String> = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", "AIRA/1.0 (MedGemma Local Research Assistant)")
            .GET()
            .build()
        httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
    }

    private fun parsePubMedXml(xml: String, orderedPmids: List<String>): List<PubMedArticle> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            // PubMed EFetch XML includes a <!DOCTYPE PubmedArticleSet ...> header;
            // allow DOCTYPE while blocking external DTD/entity resolution for XXE safety.
            runCatching { setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val articleNodes = doc.getElementsByTagName("PubmedArticle")
        val byPmid = mutableMapOf<String, PubMedArticle>()

        for (i in 0 until articleNodes.length) {
            val node = articleNodes.item(i) as? Element ?: continue
            val pmid = firstChildText(node, "PMID")?.trim().orEmpty()
            if (pmid.isEmpty()) continue

            val title = normalizeWhitespace(firstChildText(node, "ArticleTitle").orEmpty())
                .ifBlank { "Untitled article ($pmid)" }
            val authors = parseAuthors(node)
            val journal = parseJournal(node)
            val year = parseYear(node)
            val abstractText = parseAbstract(node)

            byPmid[pmid] = PubMedArticle(
                index = 0,
                pmid = pmid,
                title = title,
                authors = authors,
                journal = journal,
                year = year,
                abstractText = abstractText,
            )
        }

        // Preserve ESearch relevance order
        val ordered = orderedPmids.mapNotNull { byPmid[it] }
        val finalArticles = if (ordered.isNotEmpty()) ordered else byPmid.values.toList()
        return finalArticles.mapIndexed { idx, article -> article.copy(index = idx + 1) }
    }

    private fun parseAuthors(articleEl: Element): String {
        val authorList = articleEl.getElementsByTagName("Author")
        if (authorList.length == 0) return ""
        val names = mutableListOf<String>()
        for (i in 0 until authorList.length) {
            val authorEl = authorList.item(i) as? Element ?: continue
            val collective = firstDirectText(authorEl, "CollectiveName")
            if (!collective.isNullOrBlank()) {
                names += normalizeWhitespace(collective)
            } else {
                val lastName = firstDirectText(authorEl, "LastName").orEmpty().trim()
                val initials = firstDirectText(authorEl, "Initials").orEmpty().trim()
                val combined = "$lastName $initials".trim()
                if (combined.isNotEmpty()) names += combined
            }
            if (names.size >= 4) break
        }
        return when {
            names.isEmpty() -> ""
            names.size > 3 -> "${names.take(3).joinToString(", ")} et al."
            else -> names.joinToString(", ")
        }
    }

    private fun parseJournal(articleEl: Element): String {
        val iso = firstChildText(articleEl, "ISOAbbreviation")?.trim()
        if (!iso.isNullOrBlank()) return normalizeWhitespace(iso)
        val medlineTa = firstChildText(articleEl, "MedlineTA")?.trim()
        if (!medlineTa.isNullOrBlank()) return normalizeWhitespace(medlineTa)
        val title = firstChildText(articleEl, "Title")?.trim()
        return normalizeWhitespace(title.orEmpty())
    }

    private fun parseYear(articleEl: Element): String {
        val pubDateNodes = articleEl.getElementsByTagName("PubDate")
        if (pubDateNodes.length > 0) {
            val pubDate = pubDateNodes.item(0) as? Element
            if (pubDate != null) {
                val year = firstDirectText(pubDate, "Year")?.trim()
                if (!year.isNullOrBlank()) return year
                val medlineDate = firstDirectText(pubDate, "MedlineDate")?.trim()
                if (!medlineDate.isNullOrBlank()) {
                    val match = Regex("\\b(19|20)\\d{2}\\b").find(medlineDate)
                    if (match != null) return match.value
                }
            }
        }
        return ""
    }

    private fun parseAbstract(articleEl: Element): String {
        val nodes = articleEl.getElementsByTagName("AbstractText")
        if (nodes.length == 0) return ""
        val parts = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val text = normalizeWhitespace(el.textContent.orEmpty())
            if (text.isEmpty()) continue
            val label = el.getAttribute("Label").orEmpty().trim()
            parts += if (label.isNotEmpty()) "$label: $text" else text
        }
        val joined = parts.joinToString(" ")
        return if (joined.length > PUBMED_MAX_ABSTRACT_CHARS) {
            joined.take(PUBMED_MAX_ABSTRACT_CHARS).substringBeforeLast(' ').ifBlank {
                joined.take(PUBMED_MAX_ABSTRACT_CHARS)
            } + "…"
        } else {
            joined
        }
    }

    private fun firstChildText(parent: Element, tagName: String): String? {
        val nodes = parent.getElementsByTagName(tagName)
        return if (nodes.length > 0) nodes.item(0)?.textContent else null
    }

    private fun firstDirectText(parent: Element, tagName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && child.nodeName == tagName) {
                return child.textContent
            }
        }
        return null
    }

    private fun normalizeWhitespace(input: String): String =
        input.replace(Regex("\\s+"), " ").trim()

    private fun formatPubMedError(t: Throwable): String {
        val raw = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName ?: "Network error"
        return when {
            raw.contains("UnknownHost", ignoreCase = true) ||
                raw.contains("unresolved", ignoreCase = true) ->
                "Unable to reach PubMed (offline or DNS error)."
            raw.contains("timed out", ignoreCase = true) ||
                raw.contains("timeout", ignoreCase = true) ->
                "PubMed request timed out."
            else -> raw
        }
    }
}
