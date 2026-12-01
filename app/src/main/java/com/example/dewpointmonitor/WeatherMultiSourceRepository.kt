package com.example.dewpointmonitor

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class OpenMeteoResponse(
    val current: CurrentWeather?
)

data class CurrentWeather(
    val temperature_2m: Double,
    val dew_point_2m: Double
)

interface MultiModelWeatherApi {
    @GET("v1/dwd-icon")
    suspend fun getIconModel(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double,
        @Query("current") current: String = "temperature_2m,dew_point_2m"
    ): OpenMeteoResponse

    @GET("v1/meteofrance")
    suspend fun getAromeModel(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double,
        @Query("current") current: String = "temperature_2m,dew_point_2m"
    ): OpenMeteoResponse

    @GET("v1/ecmwf")
    suspend fun getEcmwfModel(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double,
        @Query("current") current: String = "temperature_2m,dew_point_2m"
    ): OpenMeteoResponse
}

class WeatherMultiSourceRepository(private val context: Context) {
    private val api: MultiModelWeatherApi = Retrofit.Builder()
        .baseUrl("https://api.open-meteo.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(MultiModelWeatherApi::class.java)

    data class AggregatedWeather(
        val avgDewPoint: Double,
        val avgTemp: Double,
        val details: String
    )

    suspend fun fetchFromMultipleSites(lat: Double, lon: Double): AggregatedWeather = coroutineScope {
        val localSites = loadSavedLocalSites(context)

        val iconDeferred = async { runCatching { api.getIconModel(lat, lon) }.getOrNull() }
        val aromeDeferred = async { runCatching { api.getAromeModel(lat, lon) }.getOrNull() }
        val ecmwfDeferred = async { runCatching { api.getEcmwfModel(lat, lon) }.getOrNull() }

        val scrapedDeferred = localSites.map { site ->
            async { site.name to LocalSiteParser.parseSite(site) }
        }

        val combinedResults = mutableMapOf<String, ParsedWeatherData>()

        iconDeferred.await()?.current?.let {
            combinedResults["DWD-ICON"] = ParsedWeatherData(it.temperature_2m, it.dew_point_2m)
        }
        aromeDeferred.await()?.current?.let {
            combinedResults["AROME"] = ParsedWeatherData(it.temperature_2m, it.dew_point_2m)
        }
        ecmwfDeferred.await()?.current?.let {
            combinedResults["ECMWF"] = ParsedWeatherData(it.temperature_2m, it.dew_point_2m)
        }

        scrapedDeferred.awaitAll().forEach { (siteName, parsedData) ->
            if (parsedData != null) {
                combinedResults[siteName] = parsedData
            }
        }

        if (combinedResults.isEmpty()) {
            throw IllegalStateException("Nessuna sorgente meteo raggiungibile")
        }

        val avgDew = combinedResults.values.map { it.dewPoint }.average()
        val avgTemp = combinedResults.values.map { it.temperature }.average()
        val detailString = combinedResults.entries.joinToString(" | ") { (name, data) ->
            "$name: %.1f°C".format(data.dewPoint)
        }

        AggregatedWeather(avgDew, avgTemp, detailString)
    }

    companion object {
        private const val PREFS_NAME = "dew_prefs"
        private const val KEY_LOCAL_SITES = "local_sites_json"

        fun loadSavedLocalSites(context: Context): List<LocalSiteConfig> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val json = prefs.getString(KEY_LOCAL_SITES, null) ?: return emptyList()
            val type = object : TypeToken<List<LocalSiteConfig>>() {}.type
            return runCatching { Gson().fromJson<List<LocalSiteConfig>>(json, type) }.getOrDefault(emptyList())
        }

        fun saveLocalSites(context: Context, sites: List<LocalSiteConfig>) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_LOCAL_SITES, Gson().toJson(sites)).apply()
        }
    }
}
