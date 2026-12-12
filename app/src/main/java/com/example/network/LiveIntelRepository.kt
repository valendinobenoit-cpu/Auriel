package com.example.network

import android.util.Log
import android.util.Xml
import com.example.model.CryptoQuote
import com.example.model.CurrencyRate
import com.example.model.DailyForecast
import com.example.model.HourlyTemp
import com.example.model.MarketSnapshot
import com.example.model.NewsArticle
import com.example.model.WeatherSnapshot
import com.example.model.WikipediaVisual
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "LiveIntelRepo"

class LiveIntelRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private fun getString(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AIButlerAurel/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} su $url")
            }
            return resp.body?.string().orEmpty()
        }
    }

    suspend fun searchCity(query: String): Triple<String, Double, Double>? = withContext(Dispatchers.IO) {
        try {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=it&format=json"
            val body = getString(url)
            val json = JSONObject(body)
            val results = json.optJSONArray("results") ?: return@withContext null
            if (results.length() == 0) return@withContext null
            val first = results.getJSONObject(0)
            val name = first.getString("name")
            val country = first.optString("country", "")
            val display = if (country.isNotBlank()) "$name, $country" else name
            Triple(display, first.getDouble("latitude"), first.getDouble("longitude"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Geocoding failed for $query", e)
            null
        }
    }

    suspend fun fetchWeather(
        cityName: String,
        latitude: Double,
        longitude: Double
    ): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        try {
            val url =
                "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                    "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                    "&hourly=temperature_2m,weather_code" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=7"
            val raw = getString(url)
            val root = JSONObject(raw)
            val current = root.getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            val apparent = current.getDouble("apparent_temperature")
            val humidity = current.getInt("relative_humidity_2m")
            val code = current.getInt("weather_code")
            val wind = current.getDouble("wind_speed_10m")

            val hourlyObj = root.getJSONObject("hourly")
            val hTimes = hourlyObj.getJSONArray("time")
            val hTemps = hourlyObj.getJSONArray("temperature_2m")
            val hCodes = hourlyObj.getJSONArray("weather_code")
            val hourlyList = (0 until minOf(24, hTimes.length())).map { i ->
                val rawTime = hTimes.getString(i)
                val hourLabel = rawTime.substringAfter("T", rawTime).take(5)
                HourlyTemp(
                    hourLabel = hourLabel,
                    tempC = hTemps.getDouble(i),
                    weatherCode = hCodes.getInt(i)
                )
            }

            val dailyObj = root.getJSONObject("daily")
            val dTimes = dailyObj.getJSONArray("time")
            val dCodes = dailyObj.getJSONArray("weather_code")
            val dMax = dailyObj.getJSONArray("temperature_2m_max")
            val dMin = dailyObj.getJSONArray("temperature_2m_min")
            val dPrecip = dailyObj.optJSONArray("precipitation_probability_max")
            val dailyList = (0 until minOf(7, dTimes.length())).map { i ->
                val dateStr = dTimes.getString(i)
                val formatted = try {
                    val ld = LocalDate.parse(dateStr)
                    ld.format(DateTimeFormatter.ofPattern("EEE dd", Locale.ITALIAN))
                        .replaceFirstChar { it.uppercase() }
                } catch (_: Exception) {
                    dateStr
                }
                DailyForecast(
                    dateLabel = formatted,
                    maxTempC = dMax.getDouble(i),
                    minTempC = dMin.getDouble(i),
                    weatherCode = dCodes.getInt(i),
                    precipitationProb = dPrecip?.optInt(i, 0) ?: 0
                )
            }

            Result.success(
                WeatherSnapshot(
                    cityName = cityName,
                    latitude = latitude,
                    longitude = longitude,
                    currentTempC = temp,
                    apparentTempC = apparent,
                    humidityPercent = humidity,
                    windSpeedKmh = wind,
                    weatherCode = code,
                    conditionLabelIt = wmoCodeToItalian(code),
                    hourly = hourlyList,
                    daily = dailyList,
                    fetchedAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Weather fetch failed", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLiveNews(): Result<List<NewsArticle>> = withContext(Dispatchers.IO) {
        val feeds = listOf(
            Triple("ANSA Top News", "Italia", "https://www.ansa.it/sito/notizie/topnews/topnews_rss.xml"),
            Triple("ANSA Economia", "Economia", "https://www.ansa.it/sito/notizie/economia/economia_rss.xml"),
            Triple("ANSA Tecnologia", "Tecnologia & AI", "https://www.ansa.it/sito/notizie/tecnologia/tecnologia_rss.xml"),
            Triple("BBC World", "Mondo", "https://feeds.bbci.co.uk/news/world/rss.xml")
        )
        try {
            val allArticles = coroutineScope {
                feeds.map { (sourceName, category, url) ->
                    async {
                        try {
                            val xml = getString(url)
                            parseRssFeed(xml, sourceName, category).take(5)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "RSS feed failed: $sourceName", e)
                            emptyList()
                        }
                    }
                }.awaitAll().flatten()
            }
            if (allArticles.isEmpty()) {
                Result.failure(IllegalStateException("Nessuna notizia raggiungibile dai feed verificati."))
            } else {
                Result.success(allArticles)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseRssFeed(xml: String, sourceName: String, category: String): List<NewsArticle> {
        val articles = mutableListOf<NewsArticle>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var insideItem = false
        var title = ""
        var description = ""
        var link = ""
        var pubDate = ""
        var imageUrl: String? = null

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tagName = parser.name?.lowercase(Locale.ROOT).orEmpty()
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (tagName) {
                        "item" -> {
                            insideItem = true
                            title = ""
                            description = ""
                            link = ""
                            pubDate = ""
                            imageUrl = null
                        }
                        "enclosure", "media:content", "media:thumbnail" -> {
                            if (insideItem && imageUrl == null) {
                                val candidate = parser.getAttributeValue(null, "url")
                                if (!candidate.isNullOrBlank() &&
                                    (candidate.startsWith("https://") || candidate.startsWith("http://"))
                                ) {
                                    imageUrl = candidate
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (tagName == "item" && insideItem) {
                        insideItem = false
                        if (title.isNotBlank() && link.isNotBlank()) {
                            val cleanDesc = description
                                .replace(Regex("<[^>]*>"), " ")
                                .replace(Regex("\\s+"), " ")
                                .trim()
                            articles.add(
                                NewsArticle(
                                    title = title,
                                    summary = cleanDesc.take(260),
                                    sourceName = sourceName,
                                    sourceUrl = link,
                                    imageUrl = imageUrl,
                                    category = category,
                                    publishedAt = pubDate.take(25)
                                )
                            )
                        }
                    }
                }
            }
            if (eventType == XmlPullParser.START_TAG && insideItem) {
                when (tagName) {
                    "title" -> title = safeNextText(parser)
                    "description" -> description = safeNextText(parser)
                    "link" -> link = safeNextText(parser)
                    "pubdate" -> pubDate = safeNextText(parser)
                }
            }
            eventType = parser.next()
        }
        return articles
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().trim()
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun fetchLiveMarkets(): Result<MarketSnapshot> = withContext(Dispatchers.IO) {
        try {
            val endDate = LocalDate.now()
            val startDate = endDate.minusDays(10)
            val fxUrl =
                "https://api.frankfurter.app/${startDate}..${endDate}?from=EUR&to=USD,GBP,CHF,JPY"
            val fxJson = JSONObject(getString(fxUrl))
            val ratesObj = fxJson.getJSONObject("rates")
            val sortedDates = ratesObj.keys().asSequence().toList().sorted()

            val pairs = listOf("USD", "GBP", "CHF", "JPY")
            val currencyRates = pairs.mapNotNull { code ->
                val history = sortedDates.mapNotNull { d ->
                    ratesObj.optJSONObject(d)?.optDouble(code)?.takeIf { !it.isNaN() }
                }
                if (history.isNotEmpty()) {
                    CurrencyRate(
                        pair = "EUR/$code",
                        rate = history.last(),
                        history = history
                    )
                } else null
            }

            val cryptos: List<CryptoQuote> = try {
                val cgUrl =
                    "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=eur&include_24hr_change=true"
                val cgJson = JSONObject(getString(cgUrl))
                buildList {
                    cgJson.optJSONObject("bitcoin")?.let { btc ->
                        add(
                            CryptoQuote(
                                symbol = "BTC",
                                name = "Bitcoin",
                                priceEur = btc.optDouble("eur", 0.0),
                                change24hPercent = btc.optDouble("eur_24h_change", 0.0)
                            )
                        )
                    }
                    cgJson.optJSONObject("ethereum")?.let { eth ->
                        add(
                            CryptoQuote(
                                symbol = "ETH",
                                name = "Ethereum",
                                priceEur = eth.optDouble("eur", 0.0),
                                change24hPercent = eth.optDouble("eur_24h_change", 0.0)
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "CoinGecko fetch optional error", e)
                emptyList()
            }

            Result.success(
                MarketSnapshot(
                    baseCurrency = "EUR",
                    fxDate = sortedDates.lastOrNull() ?: endDate.toString(),
                    rates = currencyRates,
                    cryptos = cryptos,
                    fetchedAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Markets fetch failed", e)
            Result.failure(e)
        }
    }

    suspend fun fetchWikipediaVisual(query: String): WikipediaVisual? = withContext(Dispatchers.IO) {
        val clean = query.trim().replace(" ", "_")
        if (clean.isBlank()) return@withContext null
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "_")
        val endpoints = listOf(
            "https://it.wikipedia.org/api/rest_v1/page/summary/$encoded",
            "https://en.wikipedia.org/api/rest_v1/page/summary/$encoded"
        )
        for (url in endpoints) {
            try {
                val json = JSONObject(getString(url))
                val title = json.optString("title", query)
                val extract = json.optString("extract", "")
                val thumb = json.optJSONObject("originalimage")?.optString("source")
                    ?: json.optJSONObject("thumbnail")?.optString("source")
                val pageUrl = json.optJSONObject("content_urls")
                    ?.optJSONObject("desktop")
                    ?.optString("page")
                    ?: "https://it.wikipedia.org/wiki/$encoded"
                if (extract.isNotBlank() || !thumb.isNullOrBlank()) {
                    return@withContext WikipediaVisual(
                        title = title,
                        extract = extract.take(260),
                        imageUrl = thumb,
                        sourceUrl = pageUrl,
                        isAuthenticPhoto = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Try next language endpoint
            }
        }
        null
    }

    companion object {
        fun wmoCodeToItalian(code: Int): String = when (code) {
            0 -> "Cielo sereno"
            1, 2 -> "Poco nuvoloso"
            3 -> "Nuvoloso"
            45, 48 -> "Nebbia"
            51, 53, 55 -> "Pioviggine"
            61, 63, 65 -> "Pioggia"
            71, 73, 75 -> "Neve"
            80, 81, 82 -> "Rovesci"
            95, 96, 99 -> "Temporale"
            else -> "Variabile"
        }
    }
}
