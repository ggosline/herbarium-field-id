package org.herbarium.fieldid.ml

import org.json.JSONObject
import java.io.File

enum class NoveltyTier(val level: Int, val label: String) {
    POSSIBLE_NEW_SPECIES(1, "POSSIBLE NEW SPECIES"),
    NOVEL_UNCERTAIN_SPECIES(2, "NOVEL / UNCERTAIN SPECIES"),
    OUT_OF_DISTRIBUTION(3, "OUT-OF-DISTRIBUTION TAXON"),
    RECOGNISED_TAXON(4, "RECOGNISED TAXON")
}

data class RankedPrediction(
    val name: String,
    val probability: Float,
    val index: Int
)

data class RmdThresholds(
    val tier1GenusMin: Float = 0.70f,
    val tier1RmdPctHigh: Float = 95.0f,
    val tier1SpeciesLow: Float = 0.50f,
    val tier1RmdPctMid: Float = 88.0f,
    val tier2GenusMin: Float = 0.55f,
    val tier2SpeciesLow: Float = 0.60f,
    val tier2RmdPct: Float = 90.0f,
    val tier3GenusMax: Float = 0.65f,
    val tier3FamilyMax: Float = 0.75f
)

data class PackMetadata(
    val packId: String,
    val displayName: String,
    val shortName: String,
    val version: String,
    val description: String,
    val coveredSummary: String,
    val imgSize: Int,
    val mean: FloatArray,
    val std: FloatArray,
    val temperature: Float,
    val temperatureGenus: Float = 0.670f,
    val temperatureFamily: Float = 0.590f,
    val recommendedTau: Float,
    val thresholds: RmdThresholds,
    val species: List<String>,
    val genus: List<String>,
    val family: List<String>,
    val logPrior: FloatArray,
    val speciesToGenus: IntArray,
    val genusToFamily: IntArray,
    val excludedByGenus: Map<String, List<String>>,
    val familyRmdMedian: FloatArray = FloatArray(0),
    val familyRmdMadSd: FloatArray = FloatArray(0)
) {
    companion object {
        fun fromJsonFile(file: File): PackMetadata {
            val root = JSONObject(file.readText())
            fun jsonFloatArray(key: String, defaultArr: FloatArray? = null): FloatArray {
                if (!root.has(key)) return defaultArr ?: FloatArray(0)
                val arr = root.getJSONArray(key)
                return FloatArray(arr.length()) { arr.getDouble(it).toFloat() }
            }
            fun jsonIntArray(key: String): IntArray {
                if (!root.has(key)) return IntArray(0)
                val arr = root.getJSONArray(key)
                return IntArray(arr.length()) { arr.getInt(it) }
            }
            fun jsonStringList(key: String): List<String> {
                if (!root.has(key)) return emptyList()
                val arr = root.getJSONArray(key)
                return List(arr.length()) { arr.getString(it) }
            }

            val thObj = root.optJSONObject("rmd_thresholds")
            val thresholds = if (thObj != null) {
                RmdThresholds(
                    tier1GenusMin = thObj.optDouble("tier1_genus_min", 0.70).toFloat(),
                    tier1RmdPctHigh = thObj.optDouble("tier1_rmd_pct_high", 95.0).toFloat(),
                    tier1SpeciesLow = thObj.optDouble("tier1_species_low", 0.50).toFloat(),
                    tier1RmdPctMid = thObj.optDouble("tier1_rmd_pct_mid", 88.0).toFloat(),
                    tier2GenusMin = thObj.optDouble("tier2_genus_min", 0.55).toFloat(),
                    tier2SpeciesLow = thObj.optDouble("tier2_species_low", 0.60).toFloat(),
                    tier2RmdPct = thObj.optDouble("tier2_rmd_pct", 90.0).toFloat(),
                    tier3GenusMax = thObj.optDouble("tier3_genus_max", 0.65).toFloat(),
                    tier3FamilyMax = thObj.optDouble("tier3_family_max", 0.75).toFloat()
                )
            } else RmdThresholds()

            val exclMap = mutableMapOf<String, List<String>>()
            val exclObj = root.optJSONObject("excluded_species_by_genus")
            if (exclObj != null) {
                val keys = exclObj.keys()
                while (keys.hasNext()) {
                    val g = keys.next()
                    val arr = exclObj.getJSONArray(g)
                    exclMap[g] = List(arr.length()) { arr.getString(it) }
                }
            }

            return PackMetadata(
                packId = root.optString("pack_id", "local_pack"),
                displayName = root.optString("display_name", "Herbarium Pack"),
                shortName = root.optString("short_name", "Herbarium · INT4"),
                version = root.optString("version", "1.0.0"),
                description = root.optString("description", ""),
                coveredSummary = root.optString("covered_summary", ""),
                imgSize = root.optInt("img_size", 640),
                mean = jsonFloatArray("mean", floatArrayOf(0.485f, 0.456f, 0.406f)),
                std = jsonFloatArray("std", floatArrayOf(0.229f, 0.224f, 0.225f)),
                temperature = root.optDouble("temperature", 0.6845).toFloat(),
                temperatureGenus = root.optDouble("temperature_genus", 0.670).toFloat(),
                temperatureFamily = root.optDouble("temperature_family", 0.590).toFloat(),
                recommendedTau = root.optDouble("recommended_tau", -0.5).toFloat(),
                thresholds = thresholds,
                species = jsonStringList("species"),
                genus = jsonStringList("genus"),
                family = jsonStringList("family"),
                logPrior = jsonFloatArray("log_prior"),
                speciesToGenus = jsonIntArray("species_to_genus"),
                genusToFamily = jsonIntArray("genus_to_family"),
                excludedByGenus = exclMap,
                familyRmdMedian = jsonFloatArray("family_rmd_median"),
                familyRmdMadSd = jsonFloatArray("family_rmd_mad_sd")
            )
        }
    }
}

data class InstalledPack(
    val packId: String,
    val displayName: String,
    val shortName: String,
    val version: String,
    val description: String,
    val numSpecies: Int,
    val numGenera: Int,
    val numFamilies: Int,
    val totalSizeBytes: Long,
    val dir: File,
    val modelFile: File,
    val noveltyFile: File?,
    val metadataFile: File
)

data class IdentificationResult(
    val tier: NoveltyTier,
    val headline: String,
    val explanation: String,
    val reasonChips: List<String>,
    val rmdScore: Float,
    val rmdPercentile: Float,
    val hasRmd: Boolean,
    val topFamilies: List<RankedPrediction>,
    val topGenera: List<RankedPrediction>,
    val topSpecies: List<RankedPrediction>,
    val excludedInPredictedGenus: List<String>,
    val inferenceMs: Long,
    val packDisplayName: String,
    val photoPath: String?,
    val sourceFilename: String? = null
)
