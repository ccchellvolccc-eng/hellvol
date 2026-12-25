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
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/sayfa/" to "Son Eklenen Filmler",
        "$mainUrl/filmler/sayfa/" to "Tüm Filmler",
        "$mainUrl/imdb-7-uzeri/sayfa/" to "IMDb 7+"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page == 1 && request.data.endsWith("/sayfa/")) {
            request.data.removeSuffix("sayfa/")
        } else {
            "${request.data}$page/"
        }

        var response = app.get(url, headers = headers)
        if (response.code == 403 || response.code == 503 || response.text.contains("Just a moment", ignoreCase = true)) {
            response = app.get(url, headers = headers, interceptor = cloudflareKiller)
        }

        val document = response.document
        val home = document.select("div.item-relative a.item, a.item")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(request.name, home)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val href = fixUrlNull(this.attr("href")) ?: return null
        val title = this.attr("data-title").trim()
            .ifBlank { this.selectFirst("div.title")?.text()?.trim() ?: "" }
            .ifBlank { this.selectFirst("img")?.attr("alt")?.trim() ?: "" }
        if (title.isBlank()) return null

        val posterUrl = fixUrlNull(
            this.selectFirst("img.thumbnail, img")?.let { img ->
                img.attr("data-src").ifBlank { img.attr("src") }
            }
        )

        val year = this.selectFirst("div.info span")?.text()?.trim()?.toIntOrNull()

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
            this.year = year
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/arama/?s=$query", headers = headers, interceptor = cloudflareKiller).document
        return document.select("div.item-relative a.item, a.item")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url, headers = headers, interceptor = cloudflareKiller).document

        val title = document.selectFirst("h1")?.text()?.trim() ?: return null
        val poster = fixUrlNull(
            document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
                ?: document.selectFirst("img.thumbnail, div.poster img")?.let {
                    it.attr("data-src").ifBlank { it.attr("src") }
                }
        )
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
        val document = app.get(data, headers = headers, interceptor = cloudflareKiller).document

        document.select("iframe").forEach { iframe ->
            val iframeSrc = fixUrlNull(
                iframe.attr("data-src").ifBlank { iframe.attr("src") }
            ) ?: return@forEach

            loadExtractor(iframeSrc, data, subtitleCallback, callback)
        }

        return true
    }
}
