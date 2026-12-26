package com.hellvol

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class FilmMakinesi : MainAPI() {
    override var mainUrl              = "https://filmmakinesi.to"
    override var name                 = "FilmMakinesi"
    override val hasMainPage          = true
    override var lang                 = "tr"
    override val hasQuickSearch       = false
    override val supportedTypes       = setOf(TvType.Movie, TvType.TvSeries)

    override var sequentialMainPage            = true
    override var sequentialMainPageDelay       = 50L
    override var sequentialMainPageScrollDelay = 50L

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7",
        "Referer" to "$mainUrl/",
        "Upgrade-Insecure-Requests" to "1",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to "same-origin",
        "Sec-Fetch-User" to "?1"
    )

    private val cloudflareKiller by lazy { CloudflareKiller() }

    override val mainPage = mainPageOf(
        "${mainUrl}/filmler-fmuyqb/sayfa/"                              to "Son Filmler",
        "${mainUrl}/film-izle/olmeden-izlenmesi-gerekenler-fm1/sayfa/" to "Ölmeden İzle",
        "${mainUrl}/tur/aksiyon-fm363z/film/sayfa/"                    to "Aksiyon",
        "${mainUrl}/tur/bilim-kurgu-fmt2t9/film/sayfa/"                to "Bilim Kurgu",
        "${mainUrl}/tur/macera-fms7km/film/sayfa/"                     to "Macera",
        "${mainUrl}/tur/komedi-fma6cz/film/sayfa/"                     to "Komedi",
        "${mainUrl}/tur/gerilim-fmqd8y/film/sayfa/"                    to "Gerilim",
        "${mainUrl}/tur/korku-fm7564/film/sayfa/"                      to "Korku",
        "${mainUrl}/tur/fantastik-fmd2ks/film/sayfa/"                  to "Fantastik",
        "${mainUrl}/tur/animasyon-fmy3me/film/sayfa/"                  to "Animasyon",
        "${mainUrl}/tur/polisiye-fm74ma/film/sayfa/"                   to "Polisiye",
        "${mainUrl}/tur/romantik-fmsy3r/film/sayfa/"                   to "Romantik",
        "${mainUrl}/tur/belgesel/film/sayfa/"                          to "Belgesel",
        "${mainUrl}/yabanci-dizi-izle-fmjedu/sayfa/"                   to "Diziler"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val cleanedUrl = request.data.removeSuffix("/")
        val url = if (page > 1) {
            "$cleanedUrl/$page/"
        } else {
            cleanedUrl.replace(Regex("/sayfa/?$"), "") + "/"
        }

        var response = app.get(url, headers = headers, timeout = 15)
        if (response.code == 403 || response.text.contains("Just a moment")) {
            response = try {
                app.get(url, headers = headers, interceptor = cloudflareKiller, timeout = 20)
            } catch (e: Exception) {
                response
            }
        }

        val document = response.document
        val home = document.select("div.film-list div.content > div:not([hidden]) div.item-relative, div.item-relative")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        val baslik = if (home.isEmpty()) {
            "${request.name} [${response.code} - ${document.title().take(20)}]"
        } else {
            request.name
        }

        Log.d("FLMM", "Toplam: ${home.size} | Durum: ${response.code} | URL: $url")
        return newHomePageResponse(baslik, home)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val aTag = selectFirst("a.item") ?: return null
        val title = aTag.attr("data-title").takeIf { it.isNotBlank() }
            ?: aTag.selectFirst("div.title")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val href = fixUrlNull(aTag.attr("href")) ?: return null
        val posterUrl = fixUrlNull(aTag.selectFirst("img")?.attr("src"))
        val type = if (href.contains("/dizi/")) TvType.TvSeries else TvType.Movie

        return newMovieSearchResponse(title, href, type) {
            this.posterUrl = posterUrl
        }
    }

    private fun Element.toRecommendResult(): SearchResponse? {
        val title     = this.select("a").last()?.text() ?: return null
        val href      = fixUrlNull(this.select("a").last()?.attr("href")) ?: return null
        val posterUrl = fixUrlNull(this.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        var response = app.get("${mainUrl}/arama/?s=${query}", headers = headers, timeout = 15)
        if (response.code == 403 || response.text.contains("Just a moment")) {
            response = try {
                app.get("${mainUrl}/arama/?s=${query}", headers = headers, interceptor = cloudflareKiller, timeout = 20)
            } catch (e: Exception) {
                response
            }
        }
        return response.document.select("div.item-relative")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        var response = app.get(url, headers = headers, timeout = 15)
        if (response.code == 403 || response.text.contains("Just a moment")) {
            response = try {
                app.get(url, headers = headers, interceptor = cloudflareKiller, timeout = 20)
            } catch (e: Exception) {
                response
            }
        }
        val document = response.document

        val title       = document.selectFirst("h1")?.text()?.trim() ?: return null
        val poster      = fixUrlNull(document.selectFirst("[property='og:image']")?.attr("content"))
        val description = document.select("div.info-description p").last()?.text()?.trim()
        val tags        = document.selectFirst("dt:contains(Tür:) + dd")?.text()?.split(", ")
        val year        = document.selectFirst("dt:contains(Yapım Yılı:) + dd")?.text()?.trim()?.toIntOrNull()

        val durationElement = document.select("dt:contains(Film Süresi:) + dd time").attr("datetime")
        val duration = if (durationElement.startsWith("PT") && durationElement.endsWith("M")) {
            durationElement.drop(2).dropLast(1).toIntOrNull() ?: 0
        } else {
            0
        }

        val recommendations = document.select("div.item-relative").mapNotNull { it.toRecommendResult() }
        val actors = document.selectFirst("dt:contains(Oyuncular:) + dd")?.text()?.split(", ")?.map {
            Actor(it.trim())
        }

        val trailer = document.selectFirst("div.left a.trailer-button")?.attr("data-video_url")?.substringAfter("embed/", "")?.let {
            if (it.isNotEmpty()) "https://www.youtube.com/watch?v=$it" else null
        }

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl       = poster
            this.year            = year
            this.plot            = description
            this.tags            = tags
            this.duration        = duration
            this.recommendations = recommendations
            addActors(actors)
            addTrailer(trailer)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var response = app.get(data, headers = headers, timeout = 15)
        if (response.code == 403 || response.text.contains("Just a moment")) {
            response = try {
                app.get(data, headers = headers, interceptor = cloudflareKiller, timeout = 20)
            } catch (e: Exception) {
                response
            }
        }
        val document = response.document
        val iframeSrc = document.selectFirst("iframe")?.attr("data-src") ?: ""
        val videoUrls = document.select(".video-parts a[data-video_url]").map { it.attr("data-video_url") }
        val allUrls = (if (iframeSrc.isNotEmpty()) listOf(iframeSrc) else emptyList()) + videoUrls

        allUrls.forEach { url ->
            loadExtractor(url, "${mainUrl}/", subtitleCallback, callback)
        }
        return allUrls.isNotEmpty()
    }
}
