package org.herbarium.fieldid.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.herbarium.fieldid.ml.NoveltyTier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FieldLogEntry(
    val id: String,
    val timestampIso: String,
    val collectorNumber: String,
    val locality: String,
    val latitude: Double?,
    val longitude: Double?,
    val altitudeM: Double?,
    val gpsAccuracyM: Float?,
    val family: String,
    val familyProb: Float,
    val genus: String,
    val genusProb: Float,
    val topSpecies: String,
    val speciesProb: Float,
    val tierLevel: Int,
    val tierLabel: String,
    val rmdPercentile: Float,
    val hasRmd: Boolean,
    val flagPossibleNew: Boolean,
    val silicaCollected: Boolean,
    val notes: String,
    val packName: String,
    val photoPath: String?
)

/**
 * Offline persistent Field Logbook + BRAHMS CSV & QGIS/GBIF GeoJSON exporter.
 */
class FieldLogStore(private val context: Context) {

    private val storeFile: File
        get() = File(context.filesDir, "field_logbook.json")

    val photosDir: File
        get() = File(context.filesDir, "photos").apply { mkdirs() }

    private val exportsDir: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    fun loadAll(): List<FieldLogEntry> {
        if (!storeFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(storeFile.readText())
            List(arr.length()) { i -> fromJson(arr.getJSONObject(i)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun append(entry: FieldLogEntry): List<FieldLogEntry> {
        val current = loadAll().toMutableList()
        current.add(0, entry)
        saveAll(current)
        return current
    }

    fun delete(id: String): List<FieldLogEntry> {
        val current = loadAll().filterNot { it.id == id }
        saveAll(current)
        return current
    }

    private fun saveAll(entries: List<FieldLogEntry>) {
        val arr = JSONArray()
        entries.forEach { arr.put(toJson(it)) }
        storeFile.writeText(arr.toString(2))
    }

    fun exportCsvAndShare(entries: List<FieldLogEntry>): Intent {
        val cols = listOf(
            "timestamp_utc", "collector_number", "locality",
            "decimalLatitude", "decimalLongitude", "elevation_m", "coordinateUncertaintyInMeters",
            "family", "family_prob", "genus", "genus_prob", "top_species", "species_prob",
            "novelty_tier", "rmd_percentile", "flag_possible_new", "silica_collected",
            "field_notes", "model_pack", "photo_filename"
        )
        fun esc(v: Any?): String = "\"${(v?.toString() ?: "").replace("\"", "\"\"")}\""
        val sb = StringBuilder()
        sb.appendLine(cols.joinToString(","))
        for (e in entries) {
            val row = listOf(
                e.timestampIso, e.collectorNumber, e.locality,
                e.latitude?.let { "%.6f".format(Locale.US, it) } ?: "",
                e.longitude?.let { "%.6f".format(Locale.US, it) } ?: "",
                e.altitudeM?.let { "%.1f".format(Locale.US, it) } ?: "",
                e.gpsAccuracyM?.let { "%.1f".format(Locale.US, it) } ?: "",
                e.family, "%.4f".format(Locale.US, e.familyProb),
                e.genus, "%.4f".format(Locale.US, e.genusProb),
                e.topSpecies, "%.4f".format(Locale.US, e.speciesProb),
                e.tierLabel, if (e.hasRmd) "%.1f".format(Locale.US, e.rmdPercentile) else "",
                e.flagPossibleNew, e.silicaCollected,
                e.notes, e.packName, e.photoPath?.let { File(it).name } ?: ""
            )
            sb.appendLine(row.joinToString(",") { esc(it) })
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val outFile = File(exportsDir, "herbarium_field_logbook_$stamp.csv")
        outFile.writeText(sb.toString())
        return shareIntentForFile(outFile, "text/csv", "Herbarium Field Logbook CSV")
    }

    fun exportGeoJsonAndShare(entries: List<FieldLogEntry>): Intent {
        val features = JSONArray()
        for (e in entries) {
            val feat = JSONObject().apply {
                put("type", "Feature")
                if (e.latitude != null && e.longitude != null) {
                    put("geometry", JSONObject().apply {
                        put("type", "Point")
                        put("coordinates", JSONArray().apply {
                            put(e.longitude)
                            put(e.latitude)
                            if (e.altitudeM != null) put(e.altitudeM)
                        })
                    })
                } else {
                    put("geometry", JSONObject.NULL)
                }
                put("properties", JSONObject().apply {
                    put("collector_number", e.collectorNumber)
                    put("locality", e.locality)
                    put("family", e.family)
                    put("genus", e.genus)
                    put("top_species", e.topSpecies)
                    put("species_prob", e.speciesProb)
                    put("genus_prob", e.genusProb)
                    put("novelty_tier", e.tierLabel)
                    put("rmd_percentile", if (e.hasRmd) e.rmdPercentile else JSONObject.NULL)
                    put("flag_possible_new", e.flagPossibleNew)
                    put("silica_collected", e.silicaCollected)
                    put("notes", e.notes)
                    put("timestamp", e.timestampIso)
                })
            }
            features.put(feat)
        }
        val fc = JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val outFile = File(exportsDir, "herbarium_field_logbook_$stamp.geojson")
        outFile.writeText(fc.toString(2))
        return shareIntentForFile(outFile, "application/geo+json", "Herbarium Field Logbook GeoJSON")
    }

    private fun shareIntentForFile(file: File, mime: String, title: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun toJson(e: FieldLogEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("timestampIso", e.timestampIso)
        put("collectorNumber", e.collectorNumber)
        put("locality", e.locality)
        put("latitude", e.latitude ?: JSONObject.NULL)
        put("longitude", e.longitude ?: JSONObject.NULL)
        put("altitudeM", e.altitudeM ?: JSONObject.NULL)
        put("gpsAccuracyM", e.gpsAccuracyM ?: JSONObject.NULL)
        put("family", e.family)
        put("familyProb", e.familyProb)
        put("genus", e.genus)
        put("genusProb", e.genusProb)
        put("topSpecies", e.topSpecies)
        put("speciesProb", e.speciesProb)
        put("tierLevel", e.tierLevel)
        put("tierLabel", e.tierLabel)
        put("rmdPercentile", e.rmdPercentile)
        put("hasRmd", e.hasRmd)
        put("flagPossibleNew", e.flagPossibleNew)
        put("silicaCollected", e.silicaCollected)
        put("notes", e.notes)
        put("packName", e.packName)
        put("photoPath", e.photoPath ?: JSONObject.NULL)
    }

    private fun fromJson(o: JSONObject): FieldLogEntry = FieldLogEntry(
        id = o.optString("id"),
        timestampIso = o.optString("timestampIso"),
        collectorNumber = o.optString("collectorNumber"),
        locality = o.optString("locality"),
        latitude = if (o.isNull("latitude")) null else o.optDouble("latitude"),
        longitude = if (o.isNull("longitude")) null else o.optDouble("longitude"),
        altitudeM = if (o.isNull("altitudeM")) null else o.optDouble("altitudeM"),
        gpsAccuracyM = if (o.isNull("gpsAccuracyM")) null else o.optDouble("gpsAccuracyM").toFloat(),
        family = o.optString("family"),
        familyProb = o.optDouble("familyProb", 0.0).toFloat(),
        genus = o.optString("genus"),
        genusProb = o.optDouble("genusProb", 0.0).toFloat(),
        topSpecies = o.optString("topSpecies"),
        speciesProb = o.optDouble("speciesProb", 0.0).toFloat(),
        tierLevel = o.optInt("tierLevel", NoveltyTier.RECOGNISED_TAXON.level),
        tierLabel = o.optString("tierLabel"),
        rmdPercentile = o.optDouble("rmdPercentile", 50.0).toFloat(),
        hasRmd = o.optBoolean("hasRmd", false),
        flagPossibleNew = o.optBoolean("flagPossibleNew", false),
        silicaCollected = o.optBoolean("silicaCollected", false),
        notes = o.optString("notes"),
        packName = o.optString("packName"),
        photoPath = if (o.isNull("photoPath")) null else o.optString("photoPath")
    )
}
