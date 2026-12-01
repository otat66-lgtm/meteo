package com.example.dewpointmonitor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import kotlin.math.ln

data class LocalSiteConfig(
    val name: String,
    val url: String,
    val dewPointCssSelector: String? = null,
    val tempCssSelector: String? = null,
    val humidityCssSelector: String? = null
)

data class ParsedWeatherData(
    val temperature: Double,
    val dewPoint: Double
)

object LocalSiteParser {

    fun calculateDewPoint(tempCelsius: Double, relativeHumidity: Double): Double {
        val a = 17.625
        val b = 243.04
        val rh = relativeHumidity.coerceIn(1.0, 100.0)
        val alpha = ln(rh / 100.0) + ((a * tempCelsius) / (b + tempCelsius))
        return (b * alpha) / (a - alpha)
    }

    private fun extractNumber(rawText: String?): Double? {
        if (rawText.isNullOrBlank()) return null
        val normalized = rawText.replace(",", ".")
        val match = Regex("""[-+]?\d+(\.\d+)?""").find(normalized)
        return match?.value?.toDoubleOrNull()
    }

    suspend fun parseSite(config: LocalSiteConfig): ParsedWeatherData? = withContext(Dispatchers.IO) {
        runCatching {
            val doc = Jsoup.connect(config.url)
                .userAgent("Mozilla/5.0 (Android; DewPointMonitor/1.0)")
                .timeout(10_000)
                .get()

            val temp = config.tempCssSelector?.takeIf { it.isNotBlank() }?.let { selector ->
                extractNumber(doc.selectFirst(selector)?.text())
            }

            val directDew = config.dewPointCssSelector?.takeIf { it.isNotBlank() }?.let { selector ->
                extractNumber(doc.selectFirst(selector)?.text())
            }
            if (directDew != null) {
                return@runCatching ParsedWeatherData(
                    temperature = temp ?: directDew,
                    dewPoint = directDew
                )
            }

            val humidity = config.humidityCssSelector?.takeIf { it.isNotBlank() }?.let { selector ->
                extractNumber(doc.selectFirst(selector)?.text())
            }

            if (temp != null && humidity != null) {
                val computedDew = calculateDewPoint(temp, humidity)
                return@runCatching ParsedWeatherData(
                    temperature = temp,
                    dewPoint = computedDew
                )
            }

            null
        }.getOrNull()
    }
}
