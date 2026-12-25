package com.hellvol

import com.lagradost.cloudstream3.*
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

    override val mainPage = mainPageOf(
        "$mainUrl/sayfa/" to "Son Eklenen Filmler",
        "$mainUrl/filmler/sayfa/" to "Tüm Filmler",
        "$mainUrl/imdb-7-uzeri/sayfa/" to "IMDb 7+"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
    val url = if (page == 1 && request.data.endsWith("/sayfa/")) {
        request.data.removeSuffix("sayfa/")
    } else {
        "${request.data}$page"
    }

    val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        "Referer" to "$mainUrl/"
    )

    val document = app.get(url, headers = headers).document
    val home = document.select("div.film-list .content .item, div.general-list .content .item, div.item-relative, a.item, div.item")
        .mapNotNull { it.toSearchResult() }
        .distinctBy { it.url }

    return newHomePageResponse(request.name, home)
}

    private fun Element.toSearchResult(): SearchResponse? {
        val linkElement = if (this.tagName() == "a") this else this.selectFirst("a")
        val href = fixUrlNull(linkElement?.attr("href")) ?: return null

        val imgElement = this.selectFirst("img.thumbnail, .thumbnail-outer img, img")
        val title = this.selectFirst(".title, h2, h3, .name")?.text()?.trim()
            ?.ifBlank { null }
            ?: imgElement?.attr("alt")?.trim()?.ifBlank { null }
            ?: linkElement?.attr("title")?.trim()?.ifBlank { null }
            ?: return null

        val posterUrl = fixUrlNull(
            imgElement?.attr("data-src")?.ifBlank { null }
                ?: imgElement?.attr("src")?.ifBlank { null }
        )

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/arama/?s=$query").document
        return document.select("div.film-list .content .item, div.general-list .content .item, div.item-relative, .item")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val title = document.selectFirst("h1")?.text()?.trim() ?: return null
        val poster = fixUrlNull(
            document.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
                ?: document.selectFirst("div.poster img, .thumbnail-outer img, img.thumbnail")?.let {
                    it.attr("data-src").ifBlank { it.attr("src") }
                }
        )
        val plot = document.selectFirst("div.excerpt, div.description, p")?.text()?.trim()
        val year = document.selectFirst("span.date, span.year")?.text()?.trim()?.toIntOrNull()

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
        val document = app.get(data).document

        document.select("iframe").forEach { iframe ->
            val iframeSrc = fixUrlNull(
                iframe.attr("data-src").ifBlank { iframe.attr("src") }
            ) ?: return@forEach

            loadExtractor(iframeSrc, data, subtitleCallback, callback)
        }

        return true
    }
}
