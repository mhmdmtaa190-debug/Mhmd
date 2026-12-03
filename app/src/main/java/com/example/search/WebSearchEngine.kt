package com.example.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class WebSource(
    val title: String,
    val url: String,
    val snippet: String
)

data class WebSearchResult(
    val queryUsed: String,
    val sources: List<WebSource>,
    val combinedContext: String,
    val timedOut: Boolean = false,
    val errorMessage: String? = null
) {
    val hasUsefulContent: Boolean
        get() = sources.isNotEmpty() && combinedContext.isNotBlank()
}

class WebSearchEngine {

    private fun buildClient(timeoutSeconds: Int): OkHttpClient {
        val sec = timeoutSeconds.coerceIn(3, 12).toLong()
        return OkHttpClient.Builder()
            .connectTimeout(sec, TimeUnit.SECONDS)
            .readTimeout(sec, TimeUnit.SECONDS)
            .writeTimeout(sec, TimeUnit.SECONDS)
            .callTimeout(sec + 2L, TimeUnit.SECONDS)
            .build()
    }

    suspend fun search(
        query: String,
        timeoutSeconds: Int = 6,
        isFollowUpExpansion: Boolean = false,
        coveredPoints: List<String> = emptyList(),
        searchOffset: Int = 0
    ): WebSearchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext WebSearchResult(
                queryUsed = cleanQuery,
                sources = emptyList(),
                combinedContext = ""
            )
        }

        val client = buildClient(timeoutSeconds)
        val totalBudgetMs = (timeoutSeconds.coerceIn(3, 12) + 2) * 1000L

        val timedResult = withTimeoutOrNull(totalBudgetMs) {
            try {
                val collectedSources = mutableListOf<WebSource>()

                // 1. Primary open source: Arabic Wikipedia Search + Clean Extracts
                val arWikiSources = fetchWikipediaExtracts(
                    client = client,
                    lang = "ar",
                    query = cleanQuery,
                    offset = if (isFollowUpExpansion) searchOffset else 0,
                    preferDeepBody = isFollowUpExpansion
                )
                collectedSources.addAll(arWikiSources)

                // 2. Secondary open source: DuckDuckGo Instant Answer API
                if (collectedSources.size < 2) {
                    val ddg = fetchDuckDuckGoInstant(client, cleanQuery)
                    if (ddg != null) {
                        collectedSources.add(ddg)
                    }
                }

                // 3. Fallback open source: English Wikipedia for technical / specialized terms
                if (collectedSources.isEmpty()) {
                    val enWikiSources = fetchWikipediaExtracts(
                        client = client,
                        lang = "en",
                        query = cleanQuery,
                        offset = if (isFollowUpExpansion) searchOffset else 0,
                        preferDeepBody = isFollowUpExpansion
                    )
                    collectedSources.addAll(enWikiSources)
                }

                // Filter out redundant sentences already covered in TopicMemory
                val filteredSources = collectedSources.mapNotNull { source ->
                    val filteredText = IntentAndTopicAnalyzer.filterRedundantText(
                        rawText = source.snippet,
                        coveredPoints = coveredPoints,
                        maxChars = 550
                    )
                    if (filteredText.isNotBlank()) {
                        source.copy(snippet = filteredText)
                    } else null
                }.take(3)

                val combined = filteredSources.joinToString("\n\n") { src ->
                    "[${src.title}]: ${src.snippet}"
                }.take(1400)

                WebSearchResult(
                    queryUsed = cleanQuery,
                    sources = filteredSources,
                    combinedContext = combined
                )
            } catch (e: SocketTimeoutException) {
                WebSearchResult(
                    queryUsed = cleanQuery,
                    sources = emptyList(),
                    combinedContext = "",
                    timedOut = true,
                    errorMessage = "انتهت مهلة البحث بسبب بطء الشبكة."
                )
            } catch (e: IOException) {
                WebSearchResult(
                    queryUsed = cleanQuery,
                    sources = emptyList(),
                    combinedContext = "",
                    errorMessage = "تعذّر الاتصال بالشبكة أثناء البحث."
                )
            } catch (e: Exception) {
                WebSearchResult(
                    queryUsed = cleanQuery,
                    sources = emptyList(),
                    combinedContext = "",
                    errorMessage = "حدث خطأ أثناء جلب نتائج الويب."
                )
            }
        }

        timedResult ?: WebSearchResult(
            queryUsed = cleanQuery,
            sources = emptyList(),
            combinedContext = "",
            timedOut = true,
            errorMessage = "تجاوز البحث المهلة الزمنية المحددة (${timeoutSeconds} ثوانٍ)."
        )
    }

    private fun fetchWikipediaExtracts(
        client: OkHttpClient,
        lang: String,
        query: String,
        offset: Int,
        preferDeepBody: Boolean
    ): List<WebSource> {
        val searchUrl = "https://$lang.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("list", "search")
            .addQueryParameter("srsearch", query)
            .addQueryParameter("srlimit", "3")
            .addQueryParameter("sroffset", offset.coerceIn(0, 6).toString())
            .addQueryParameter("utf8", "1")
            .addQueryParameter("format", "json")
            .build()

        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "MidadAndroidGGUF/1.0 (local-llm-assistant)")
            .build()

        val pageIds = mutableListOf<Long>()
        val titlesMap = mutableMapOf<Long, String>()

        client.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return emptyList()
            val json = JSONObject(body)
            val searchArr = json.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
            for (i in 0 until searchArr.length()) {
                val item = searchArr.optJSONObject(i) ?: continue
                val pid = item.optLong("pageid", -1L)
                val title = item.optString("title", "")
                if (pid > 0 && title.isNotBlank()) {
                    pageIds.add(pid)
                    titlesMap[pid] = title
                }
            }
        }

        if (pageIds.isEmpty()) return emptyList()

        val extractUrl = "https://$lang.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("prop", "extracts")
            .addQueryParameter("explaintext", "1")
            .addQueryParameter("exintro", if (preferDeepBody) "0" else "1")
            .addQueryParameter("exchars", if (preferDeepBody) "2200" else "900")
            .addQueryParameter("pageids", pageIds.joinToString("|"))
            .addQueryParameter("format", "json")
            .build()

        val extractReq = Request.Builder()
            .url(extractUrl)
            .header("User-Agent", "MidadAndroidGGUF/1.0 (local-llm-assistant)")
            .build()

        val results = mutableListOf<WebSource>()
        client.newCall(extractReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return emptyList()
            val pagesObj = JSONObject(body)
                .optJSONObject("query")
                ?.optJSONObject("pages") ?: return emptyList()

            for (pid in pageIds) {
                val pageObj = pagesObj.optJSONObject(pid.toString()) ?: continue
                val title = pageObj.optString("title", titlesMap[pid].orEmpty())
                val rawExtract = pageObj.optString("extract", "")
                val cleaned = cleanWebText(rawExtract)
                if (cleaned.length >= 40) {
                    val bodySlice = if (preferDeepBody && cleaned.length > 500) {
                        // Skip the opening summary paragraph when expanding on a topic
                        val afterIntro = cleaned.drop(260)
                        val sentenceBoundary = afterIntro.indexOf('.').takeIf { it in 0..160 } ?: 0
                        afterIntro.drop(sentenceBoundary).trimStart('.', ' ', '\n')
                    } else {
                        cleaned
                    }
                    if (bodySlice.length >= 35) {
                        val wikiSlug = title.replace(' ', '_')
                        results.add(
                            WebSource(
                                title = title,
                                url = "https://$lang.wikipedia.org/wiki/$wikiSlug",
                                snippet = bodySlice.take(750)
                            )
                        )
                    }
                }
            }
        }
        return results
    }

    private fun fetchDuckDuckGoInstant(client: OkHttpClient, query: String): WebSource? {
        val ddgUrl = "https://api.duckduckgo.com/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "json")
            .addQueryParameter("no_html", "1")
            .addQueryParameter("skip_disambig", "1")
            .build()

        val req = Request.Builder()
            .url(ddgUrl)
            .header("User-Agent", "MidadAndroidGGUF/1.0")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            val json = JSONObject(body)
            val abstractText = cleanWebText(json.optString("AbstractText", ""))
            val heading = json.optString("Heading", query).ifBlank { query }
            val url = json.optString("AbstractURL", "https://duckduckgo.com/?q=$query")

            if (abstractText.length >= 35) {
                return WebSource(
                    title = heading,
                    url = url,
                    snippet = abstractText.take(650)
                )
            }

            // Try RelatedTopics first text snippet if AbstractText is empty
            val related = json.optJSONArray("RelatedTopics") ?: return null
            for (i in 0 until related.length().coerceAtMost(3)) {
                val obj = related.optJSONObject(i) ?: continue
                val txt = cleanWebText(obj.optString("Text", ""))
                val firstUrl = obj.optString("FirstURL", url)
                if (txt.length >= 35) {
                    return WebSource(
                        title = heading,
                        url = firstUrl,
                        snippet = txt.take(600)
                    )
                }
            }
        }
        return null
    }

    private fun cleanWebText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\[\\d+]"), "")
            .replace(Regex("={2,}\\s*[^=]+\\s*={2,}"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
