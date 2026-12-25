package com.hellvol

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class FilmMakinesi : MainAPI() {
    override var mainUrl = "https://filmmakinesi.to"
    override var name = "FilmMakinesi"
    override val hasMainPage = true
    override var lang = "tr"
    override val hasQuickSearch = false
    override val hasChromecastSupport = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val cloudflareKiller by lazy { CloudflareKiller() }

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "$mainUrl" to "Son Eklenen Filmler",
        "$mainUrl/filmler" to "Tüm Filmler"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) {
            request.data + "/"
        } else {
            "${request.data}/sayfa/$page/"
        }

        val (home, displayTitle) = try {
            val response = app.get(
                url,
                headers = headers,
                interceptor = cloudflareKiller,
                timeout = 15
            )
            val document = response.document
            val items = document.select("div.item-relative a.item, a.item")
                .mapNotNull { it.toSearchResult() }
                .distinctBy { it.url }

            val title = if (items.isEmpty()) {
                "${request.name} [${response.code}: ${document.title().take(20)}]"
            } else {
                request.name
            }
            items to title
        } catch (e: Exception) {
            emptyList<SearchResponse>() to "${request.name} [HATA: ${e.message?.take(35)}]"
        }

        return newHomePageResponse(displayTitle, home)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val rawHref = this.attr("href").trim()
        if (rawHref.isBlank()) return null
        val href = fixUrl(rawHref)

        val title = this.attr("data-title").trim()
            .ifBlank { this.selectFirst("div.title")?.text()?.trim() ?: "" }
            .ifBlank { this.selectFirst("img")?.attr("alt")?.trim() ?: "" }
        if (title.isBlank()) return null

        val rawPoster = this.selectFirst("img.thumbnail, img")?.let { img ->
            img.attr("data-src").ifBlank { img.attr("src") }
        }?.trim()
        val posterUrl = if (!rawPoster.isNullOrBlank()) fixUrl(rawPoster) else null

        val year = this.selectFirst("div.info span")?.text()?.trim()?.toIntOrNull()

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
            this.year = year
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get(
            "$mainUrl/arama/?s=$query",
            headers = headers,
            interceptor = cloudflareKiller,
            timeout = 20
        ).document

        return document.select("div.item-relative a.item, a.item")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(
            url,
            headers = headers,
            interceptor = cloudflareKiller,
            timeout = 20
        ).document

        val title = document.selectFirst("h1")?.text()?.trim() ?: return null
        val rawPoster = document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
            ?: document.selectFirst("img.thumbnail, div.poster img")?.let {
                it.attr("data-src").ifBlank { it.attr("src") }
            }
        val poster = if (!rawPoster.isNullOrBlank()) fixUrl(rawPoster) else null
        val plot = document.selectFirst("div.excerpt, div.description, p")?.text()?.trim()
        val year = document.selectFirst("span.date, span.year, div.info span")?.text()?.trim()?.toIntOrNull()

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(
            data,
            headers = headers,
            interceptor = cloudflareKiller,
            timeout = 20
        ).document

        document.select("iframe").forEach { iframe ->
            val rawSrc = iframe.attr("data-src").ifBlank { iframe.attr("src") }.trim()
            if (rawSrc.isBlank()) return@forEach
            val iframeSrc = fixUrl(rawSrc)
            loadExtractor(iframeSrc, data, subtitleCallback, callback)
        }

        return true
    }
}
