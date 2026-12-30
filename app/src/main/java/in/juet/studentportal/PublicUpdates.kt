package `in`.juet.studentportal

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import java.util.Locale

internal const val JUET_HOME = "https://www.juet.ac.in/"
internal const val JUET_ANNOUNCEMENTS = "https://www.juet.ac.in/jaypee/Announcement"
internal const val JUET_CALENDAR = "https://www.juet.ac.in/jaypee/Acalendar"
private const val MAX_BYTES = 4 * 1024 * 1024
internal enum class UpdateCategory(val label: String) {
    Announcements("Announcements"), Events("Events"), Important("Important")
}
internal enum class UpdateSource(val key: String, val label: String, val url: String) {
    Notices("announcements", "Official notices", JUET_ANNOUNCEMENTS),
    Calendar("calendar", "Academic calendar", JUET_CALENDAR),
    Website("home", "University website", JUET_HOME)
}
internal data class UniversityUpdate(val title: String, val link: String, val category: UpdateCategory, val source: UpdateSource)
internal data class MirrorSnapshot(val items: List<UniversityUpdate>, val publishedAt: Instant)

internal fun officialUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
        (uri.port == -1 || uri.port == 443) &&
        uri.host?.lowercase(Locale.ROOT) in setOf("www.juet.ac.in", "juet.ac.in") &&
        !url.contains('\\') && url.none { it.isISOControl() }
}.getOrDefault(false)

internal fun resolveOfficialUrl(value: String, page: String): String? = runCatching {
    if (value.isBlank() || value.startsWith("#") || value.contains('\\') || value.any { it.isISOControl() }) return null
    val url = URI(page).resolve(value.replace(" ", "%20")).toASCIIString().substringBefore('#')
    url.takeIf(::officialUrl)
}.getOrNull()

private val important = Regex("fee|registration|semester|exam|result|calendar|deadline|allotment|recruitment|placement", RegexOption.IGNORE_CASE)
private val event = Regex("workshop|training program|seminar|hackathon|conference|fest|event|competition|challenge|mission", RegexOption.IGNORE_CASE)
private fun category(title: String) = when {
    important.containsMatchIn(title) -> UpdateCategory.Important
    event.containsMatchIn(title) -> UpdateCategory.Events
    else -> UpdateCategory.Announcements
}

internal fun extractUniversityUpdates(doc: Document, source: UpdateSource): List<UniversityUpdate> = buildList {
    fun addRow(title: String, href: String, kind: UpdateCategory? = null) {
        val text = title.trim().replace(Regex("\\s+"), " ")
        val link = resolveOfficialUrl(href, doc.baseUri()) ?: return
        if (text.length in 6..350) add(UniversityUpdate(text, link, kind ?: category(text), source))
    }
    if (source != UpdateSource.Calendar) {
        doc.select(".announcement-item").forEach { row ->
            val title = row.selectFirst(".text")?.text() ?: return@forEach
            val link = row.selectFirst("a.action[href]")?.attr("href") ?: return@forEach
            addRow(title, link)
        }
    }
    if (source == UpdateSource.Calendar) {
        doc.select("#simplecontent tr").forEach { row ->
            val cells = row.select("td")
            if (cells.size < 3 || !cells[1].text().contains("Academic Calendar", true)) return@forEach
            val link = cells[2].selectFirst("a[href]")?.attr("href") ?: return@forEach
            addRow(cells[1].text(), link, UpdateCategory.Important)
        }
    }
    if (source == UpdateSource.Website) {
        doc.select(".acdemic-news").forEach { news ->
            val index = news.select("a[href]").firstOrNull { it.text().contains("View All News", true) }
            news.select(".tab-pane .heading h2").forEach { heading ->
                addRow(heading.text(), index?.attr("href") ?: JUET_HOME)
            }
        }
        doc.select("a[href]").filter { a ->
            a.text().contains("Recruitment", true) && a.attr("href").contains("Career.php", true)
        }.forEach { a -> addRow(a.text(), a.attr("href"), UpdateCategory.Important) }
    }
}

private fun limitedBody(connection: HttpURLConnection): String = connection.inputStream.use { stream ->
    val result = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = stream.read(buffer)
        if (count == -1) break
        check(result.size() + count <= MAX_BYTES) { "Response too large" }
        result.write(buffer, 0, count)
    }
    result.toString(Charsets.UTF_8.name())
}

internal fun getUniversityPage(source: UpdateSource): Document {
    var target = source.url
    repeat(3) {
        check(officialUrl(target)) { "Non-official URL" }
        val connection = (URL(target).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "text/html")
            setRequestProperty("User-Agent", "JUET-App-public-updates/2.0")
        }
        try {
            if (connection.responseCode in 300..399) {
                target = resolveOfficialUrl(connection.getHeaderField("Location") ?: error("Invalid redirect"), target)
                    ?: error("Non-official redirect")
            } else {
                check(connection.responseCode == 200) { "Website returned HTTP ${connection.responseCode}" }
                check(connection.contentType.orEmpty().substringBefore(';').trim().equals("text/html", true))
                return Jsoup.parse(limitedBody(connection), target)
            }
        } finally { connection.disconnect() }
    }
    error("Too many redirects")
}

internal fun fetchMirror(): MirrorSnapshot {
    // This fixed, read-only feed is the project's GitHub mirror. Do not follow redirects.
    val connection = (URL(BuildConfig.PUBLIC_INFO_URL).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 8_000
        instanceFollowRedirects = false
        setRequestProperty("Cache-Control", "no-cache")
        setRequestProperty("Accept", "application/json")
    }
    try {
        check(connection.responseCode == 200)
        return decodeMirror(limitedBody(connection))
    } finally { connection.disconnect() }
}

internal fun decodeUpdates(json: String?): List<UniversityUpdate> = runCatching {
    val items = JSONArray(json ?: "[]")
    (0 until minOf(items.length(), 120)).mapNotNull { index ->
        val item = items.optJSONObject(index) ?: return@mapNotNull null
        val url = item.optString("url")
        val title = item.optString("title").trim()
        val source = UpdateSource.entries.firstOrNull { it.key == item.optString("section") } ?: return@mapNotNull null
        val category = UpdateCategory.entries.firstOrNull { it.name == item.optString("category") } ?: return@mapNotNull null
        if (!officialUrl(url) || title.length !in 6..350) null else UniversityUpdate(title, url, category, source)
    }
}.getOrDefault(emptyList())

internal fun decodeMirror(json: String): MirrorSnapshot {
    val obj = JSONObject(json)
    check(obj.optInt("schemaVersion") == 2) { "Incompatible mirror format" }
    check(obj.optString("source") == JUET_ANNOUNCEMENTS) { "Unexpected mirror source" }
    val entries = decodeUpdates(obj.getJSONArray("announcements").toString())
    check(UpdateSource.entries.all { source -> entries.any { it.source == source } }) { "Incomplete mirror" }
    val published = Instant.parse(obj.getString("updatedAt"))
    check(published.isBefore(Instant.now().plusSeconds(300))) { "Invalid mirror date" }
    return MirrorSnapshot(entries, published)
}

internal fun encodeUpdates(list: List<UniversityUpdate>): String = JSONArray(list.map {
    JSONObject().put("title", it.title).put("url", it.link).put("category", it.category.name).put("section", it.source.key)
}).toString()

/** Replace each successfully read source, retaining saved data for unavailable sources. */
internal fun mergeUpdates(
    live: Map<UpdateSource, List<UniversityUpdate>?>,
    mirror: MirrorSnapshot?,
    cached: List<UniversityUpdate>,
): List<UniversityUpdate> = UpdateSource.entries.flatMap { source ->
    live[source]?.takeIf { it.isNotEmpty() }
        ?: mirror?.items?.filter { it.source == source }?.takeIf { it.isNotEmpty() }
        ?: cached.filter { it.source == source }
}.distinctBy { Triple(it.source, it.title.lowercase(Locale.ROOT), it.link) }.take(120)

internal fun visibleUpdates(items: List<UniversityUpdate>, filter: UpdateCategory?, search: String): List<UniversityUpdate> =
    items.filter { (filter == null || it.category == filter) && it.title.contains(search.trim(), ignoreCase = true) }
        .distinctBy { it.title.lowercase(Locale.ROOT) to it.link }
