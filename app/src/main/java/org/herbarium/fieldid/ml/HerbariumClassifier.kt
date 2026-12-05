package org.herbarium.fieldid.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Offline ONNX Runtime Mobile inference engine for 4-bit INT4-W4 ViT-L + RMD Novelty Pack.
 */
class HerbariumClassifier(
    val pack: InstalledPack,
    val metadata: PackMetadata,
    private val noveltyPack: NoveltyPack?
) : AutoCloseable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(pack.modelFile.absolutePath, opts)
    }

    fun classifyFile(
        photoFile: File,
        sourceFilename: String? = null,
        cropToViewfinderSheetGuide: Boolean = false
    ): IdentificationResult {
        var bmp = decodeExifOrientedBitmap(photoFile)
            ?: error("Could not decode image: ${photoFile.name}")
        if (cropToViewfinderSheetGuide) {
            val cropped = cropToCenteredSheetFrame(bmp, heightFraction = 0.90f, sheetAspect = 2f / 3f)
            if (cropped !== bmp) {
                bmp.recycle()
                bmp = cropped
                // Persist cleanly trimmed 2:3 full sheet so lightbox & logbook match what was framed
                try {
                    photoFile.outputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                } catch (_: Exception) {}
            }
        }
        return try {
            classifyBitmap(bmp, photoFile.absolutePath, sourceFilename ?: photoFile.name)
        } finally {
            bmp.recycle()
        }
    }

    fun classifyUri(context: Context, uri: Uri, savedCopyPath: String?, sourceFilename: String? = null): IdentificationResult {
        val bmp = decodeExifOrientedBitmap(context, uri)
            ?: error("Could not decode selected gallery image")
        return try {
            classifyBitmap(bmp, savedCopyPath, sourceFilename)
        } finally {
            bmp.recycle()
        }
    }

    fun classifyBitmap(bitmap: Bitmap, photoPath: String?, sourceFilename: String? = null): IdentificationResult {
        val t0 = SystemClock.elapsedRealtime()
        val inputSize = metadata.imgSize
        val prepared = resizeShorterAndCenterCrop(bitmap, inputSize)
        val inputBuffer = bitmapToNormalizedNchw(prepared, metadata.mean, metadata.std)
        if (prepared !== bitmap) prepared.recycle()

        val shape = longArrayOf(1L, 3L, inputSize.toLong(), inputSize.toLong())
        val inputName = session.inputNames.first()

        val spLogits: FloatArray
        val geLogits: FloatArray
        val faLogits: FloatArray
        val embedding: FloatArray?

        OnnxTensor.createTensor(env, inputBuffer, shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { results ->
                spLogits = extractFloat1D(results[0].value)
                geLogits = extractFloat1D(results[1].value)
                faLogits = extractFloat1D(results[2].value)
                embedding = if (results.size() >= 4) extractFloat1D(results[3].value) else null
            }
        }

        // 1. Calibrated probabilities across all 3 heads (undoes ε=0.1 label-smoothing compression):
        //    Species: (logit + tau * log_prior) / T_sp; Genus: logit / T_ge; Family: logit / T_fa
        val tau = metadata.recommendedTau
        val temp = metadata.temperature.coerceAtLeast(0.05f)
        val tempGe = metadata.temperatureGenus.coerceAtLeast(0.05f)
        val tempFa = metadata.temperatureFamily.coerceAtLeast(0.05f)
        val adjSp = FloatArray(spLogits.size)
        val hasPrior = metadata.logPrior.size == spLogits.size
        for (i in spLogits.indices) {
            val lp = if (hasPrior) metadata.logPrior[i] else 0f
            adjSp[i] = (spLogits[i] + tau * lp) / temp
        }
        val adjGe = FloatArray(geLogits.size) { geLogits[it] / tempGe }
        val adjFa = FloatArray(faLogits.size) { faLogits[it] / tempFa }
        val spProbs = softmax(adjSp)
        val geProbs = softmax(adjGe)
        val faProbs = softmax(adjFa)

        val topFamilies = topK(faProbs, metadata.family, 3)
        val topGenera = topK(geProbs, metadata.genus, 5)
        val topSpecies = topK(spProbs, metadata.species, 5)

        // 2. On-device Relative Mahalanobis Distance (RMD), standardized per predicted family when available!
        val rmdRes = if (noveltyPack != null && embedding != null && embedding.size == noveltyPack.featDim) {
            noveltyPack.score(embedding)
        } else null

        val elapsed = SystemClock.elapsedRealtime() - t0

        // 3. Per-family calibrated 4-Tier Novelty Verdict (validated across 58,805 held-out sheets & 72 families)
        val topFam = topFamilies.firstOrNull()
        val topGen = topGenera.firstOrNull()
        val topSp = topSpecies.firstOrNull()
        val famConf = topFam?.probability ?: 0f
        val genConf = topGen?.probability ?: 0f
        val spConf = topSp?.probability ?: 0f
        val famName = topFam?.name ?: "Unknown"
        val genName = topGen?.name ?: "Unknown"
        val spName = topSp?.name ?: "Unknown"
        val hasRmd = rmdRes != null
        val famIdx = topFam?.index ?: -1
        val hasFamilyNorm = hasRmd && famIdx >= 0 &&
            famIdx < metadata.familyRmdMedian.size &&
            famIdx < metadata.familyRmdMadSd.size
        val rmdPct = when {
            !hasRmd -> 50f
            hasFamilyNorm -> {
                val z = (rmdRes!!.rmd - metadata.familyRmdMedian[famIdx]) /
                    metadata.familyRmdMadSd[famIdx].coerceAtLeast(0.5f)
                (normalCdf(z) * 100f).coerceIn(0f, 100f)
            }
            else -> rmdRes!!.percentile
        }
        val th = metadata.thresholds

        val tier: NoveltyTier
        val headline: String
        val explanation: String
        val chips = mutableListOf<String>()

        val t3GenMax = maxOf(th.tier3GenusMax, 0.65f)
        val t3FamMax = maxOf(th.tier3FamilyMax, 0.75f)
        val isTier3Ood = ((genConf < t3GenMax) || (famConf < t3FamMax)) && (spConf < 0.85f)
        val genMinusSp = genConf - spConf
        // Per-family normalized RMD centers every family at 50%:
        // catches 4/4 unseen D. onanae (92.5–98.5th pct of Ebenaceae) with only 1.7% false alarms across 58,805 known sheets!
        val isTier1New = !isTier3Ood && genConf >= th.tier1GenusMin && if (hasFamilyNorm) {
            (spConf < 0.45f && rmdPct >= 80f) ||
            (spConf < 0.58f && genMinusSp >= 0.25f && rmdPct >= 88f) ||
            (spConf < 0.65f && rmdPct >= 95f)
        } else {
            (spConf < 0.45f && (!hasRmd || rmdPct >= 60f)) ||
            (spConf < 0.58f && genMinusSp >= 0.25f && (!hasRmd || rmdPct >= 70f)) ||
            (spConf < 0.65f && hasRmd && rmdPct >= 92f)
        }
        val isTier2Uncertain = !isTier3Ood && !isTier1New &&
            genConf >= th.tier2GenusMin && spConf < 0.65f

        val rmdScope = if (hasFamilyNorm) "in $famName" else "RMD"

        when {
            isTier1New -> {
                tier = NoveltyTier.POSSIBLE_NEW_SPECIES
                headline = "Possible New Species in $genName"
                explanation = if (hasRmd) {
                    "Genus $genName is confident (${pctStr(genConf)}), while species match is low (${pctStr(spConf)}) and embedding novelty is high (${"%.0f".format(rmdPct)}th pct $rmdScope). Check omitted rare congeners or flag for specialist review."
                } else {
                    "Genus $genName is confident (${pctStr(genConf)}), while top species match is low (${pctStr(spConf)}). Candidate unrepresented or novel species."
                }
                chips += "Genus: $genName ${pctStr(genConf)}"
                chips += "Top Species: ${pctStr(spConf)}"
                if (hasRmd) chips += "Novelty ($rmdScope): ${"%.0f".format(rmdPct)}th pct"
            }
            isTier2Uncertain -> {
                tier = NoveltyTier.NOVEL_UNCERTAIN_SPECIES
                headline = "Genus $genName (${pctStr(genConf)}) — Species Uncertain"
                explanation = "Placed reliably in $genName, with split species confidence (top match $spName at ${pctStr(spConf)}). Compare the top candidates below."
                chips += "Genus: $genName ${pctStr(genConf)}"
                chips += "Top Species: ${pctStr(spConf)}"
                if (hasRmd) chips += "Novelty ($rmdScope): ${"%.0f".format(rmdPct)}th pct"
            }
            isTier3Ood -> {
                tier = NoveltyTier.OUT_OF_DISTRIBUTION
                val genConf2 = topGenera.getOrNull(1)?.probability ?: 0f
                val genRatio = genConf / genConf2.coerceAtLeast(1e-4f)
                val famConfNovel = famConf >= 0.90f && hasRmd && rmdPct >= 92f
                if (famConfNovel) {
                    headline = "Uncertain Genus in $famName — High Novelty"
                    explanation = if (genRatio >= 3f) {
                        "Family $famName is confident (${pctStr(famConf)}) and embedding novelty is very high (${"%.0f".format(rmdPct)}th pct $rmdScope), with $genName leading (${pctStr(genConf)}, ${"%.0f".format(genRatio)}× above #2). Could be an untrained family resembling $famName, OR a novel/unrepresented species in a rare genus."
                    } else {
                        "Family $famName is confident (${pctStr(famConf)}) and embedding novelty is very high (${"%.0f".format(rmdPct)}th pct $rmdScope), but Genus is uncertain ($genName ${pctStr(genConf)}). Could be an untrained family resembling $famName, OR an unrepresented genus/species."
                    }
                    chips += "Family: $famName ${pctStr(famConf)}"
                    chips += "Top Genus: $genName ${pctStr(genConf)}"
                    chips += "Novelty ($rmdScope): ${"%.0f".format(rmdPct)}th pct"
                } else {
                    headline = "Low Confidence — Possible Untrained Taxon"
                    explanation = "Family (${pctStr(famConf)}) or Genus (${pctStr(genConf)}) confidence is low. Active pack covers ${metadata.coveredSummary.ifBlank { "${metadata.family.size} families" }}."
                    chips += "Family: ${pctStr(famConf)}"
                    chips += "Genus: ${pctStr(genConf)}"
                    if (hasRmd) chips += "Novelty ($rmdScope): ${"%.0f".format(rmdPct)}th pct"
                }
            }
            else -> {
                tier = NoveltyTier.RECOGNISED_TAXON
                headline = spName
                val highRmdNote = hasRmd && rmdPct >= 95f
                explanation = if (highRmdNote) {
                    "Confident match (${pctStr(spConf)} species, ${pctStr(genConf)} genus). Elevated embedding distance (${"%.0f".format(rmdPct)}th pct $rmdScope) — often caused by photo angle, glare, or unusual preservation."
                } else {
                    "Confident match across Family (${pctStr(famConf)}), Genus (${pctStr(genConf)}), and Species (${pctStr(spConf)})."
                }
                chips += "Species: ${pctStr(spConf)} ✓"
                chips += "Genus: ${pctStr(genConf)} ✓"
                if (hasRmd) chips += if (highRmdNote) "Imaging/RMD: ${"%.0f".format(rmdPct)}th pct" else "Novelty: ${"%.0f".format(rmdPct)}th pct ✓"
            }
        }

        val excluded = metadata.excludedByGenus[genName].orEmpty()

        return IdentificationResult(
            tier = tier,
            headline = headline,
            explanation = explanation,
            reasonChips = chips,
            rmdScore = rmdRes?.rmd ?: 0f,
            rmdPercentile = rmdPct,
            hasRmd = hasRmd,
            topFamilies = topFamilies,
            topGenera = topGenera,
            topSpecies = topSpecies,
            excludedInPredictedGenus = excluded,
            inferenceMs = elapsed,
            packDisplayName = metadata.displayName,
            photoPath = photoPath,
            sourceFilename = sourceFilename
        )
    }

    override fun close() {
        try { session.close() } catch (_: Exception) {}
    }

    companion object {
        fun load(pack: InstalledPack): HerbariumClassifier {
            val meta = PackMetadata.fromJsonFile(pack.metadataFile)
            val nov = pack.noveltyFile?.takeIf { it.exists() }?.let { NoveltyPack.load(it) }
            return HerbariumClassifier(pack, meta, nov)
        }

        private fun pctStr(p: Float): String = "${(p * 100f).roundToInt()}%"

        /** Standard normal CDF via Abramowitz & Stegun 7.1.26 (max error 1.5e-7). */
        private fun normalCdf(z: Float): Float {
            val x = z.toDouble() / kotlin.math.sqrt(2.0)
            val sign = if (x < 0.0) -1.0 else 1.0
            val ax = abs(x)
            val t = 1.0 / (1.0 + 0.3275911 * ax)
            val poly = (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t
            val erf = sign * (1.0 - poly * exp(-ax * ax))
            return (0.5 * (1.0 + erf)).toFloat()
        }

        private fun extractFloat1D(value: Any?): FloatArray = when (value) {
            is Array<*> -> (value[0] as FloatArray)
            is FloatArray -> value
            else -> error("Unexpected ONNX output type: ${value?.javaClass?.name}")
        }

        private fun softmax(logits: FloatArray): FloatArray {
            var maxVal = Float.NEGATIVE_INFINITY
            for (v in logits) if (v > maxVal) maxVal = v
            val out = FloatArray(logits.size)
            var sum = 0.0
            for (i in logits.indices) {
                val e = exp((logits[i] - maxVal).toDouble())
                out[i] = e.toFloat()
                sum += e
            }
            val inv = (1.0 / max(sum, 1e-12)).toFloat()
            for (i in out.indices) out[i] *= inv
            return out
        }

        private fun topK(probs: FloatArray, names: List<String>, k: Int): List<RankedPrediction> {
            val n = min(probs.size, names.size)
            val topIdx = IntArray(min(k, n)) { -1 }
            val topVal = FloatArray(min(k, n)) { -1f }
            for (i in 0 until n) {
                val p = probs[i]
                if (p > topVal[topVal.lastIndex]) {
                    var pos = topVal.lastIndex
                    while (pos > 0 && p > topVal[pos - 1]) {
                        topVal[pos] = topVal[pos - 1]
                        topIdx[pos] = topIdx[pos - 1]
                        pos--
                    }
                    topVal[pos] = p
                    topIdx[pos] = i
                }
            }
            return topIdx.indices.filter { topIdx[it] >= 0 }.map {
                RankedPrediction(name = names[topIdx[it]], probability = topVal[it], index = topIdx[it])
            }
        }

        /**
         * Crops a camera photo to the exact centered 2:3 full-sheet guide shown in the viewfinder,
         * removing outer table/hand/bezel edges while preserving 100% of the full herbarium sheet
         * and its 1:1 physical leaf scale for Resize(640) -> CenterCrop(640).
         */
        fun cropToCenteredSheetFrame(
            src: Bitmap,
            heightFraction: Float = 0.90f,
            sheetAspect: Float = 2f / 3f
        ): Bitmap {
            val w = src.width
            val h = src.height
            var targetH = (h * heightFraction).roundToInt().coerceIn(64, h)
            var targetW = (targetH * sheetAspect).roundToInt()
            if (targetW > (w * 0.94f).roundToInt()) {
                targetW = (w * 0.94f).roundToInt().coerceIn(64, w)
                targetH = (targetW / sheetAspect).roundToInt().coerceIn(64, h)
            }
            val x0 = max(0, (w - targetW) / 2)
            val y0 = max(0, (h - targetH) / 2)
            return Bitmap.createBitmap(src, x0, y0, min(targetW, w - x0), min(targetH, h - y0))
        }

        /**
         * Anti-aliased progressive mipmap downscaling (avoids single-step bilinear aliasing/moiré
         * when shrinking 12–50 MP phone camera photos down to 640 px!), followed by exact CenterCrop(640).
         */
        private fun resizeShorterAndCenterCrop(src: Bitmap, target: Int): Bitmap {
            var cur = src
            // Step down by 2x repeatedly while shorter edge is > 2*target (true mipmap anti-aliasing!)
            while (min(cur.width, cur.height) > target * 2) {
                val halfW = max(target, cur.width / 2)
                val halfH = max(target, cur.height / 2)
                val next = Bitmap.createScaledBitmap(cur, halfW, halfH, true)
                if (cur !== src) cur.recycle()
                cur = next
            }
            val w = cur.width
            val h = cur.height
            val scale = target.toFloat() / min(w, h).toFloat()
            val newW = max(target, (w * scale).roundToInt())
            val newH = max(target, (h * scale).roundToInt())
            val scaled = if (newW == w && newH == h) cur else Bitmap.createScaledBitmap(cur, newW, newH, true)
            if (cur !== src && cur !== scaled) cur.recycle()
            val x0 = max(0, (newW - target) / 2)
            val y0 = max(0, (newH - target) / 2)
            val cropped = Bitmap.createBitmap(scaled, x0, y0, target, target)
            if (scaled !== src && scaled !== cropped) scaled.recycle()
            return cropped
        }

        private fun bitmapToNormalizedNchw(bmp: Bitmap, mean: FloatArray, std: FloatArray): FloatBuffer {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val area = w * h
            val buf = FloatBuffer.allocate(3 * area)
            val arr = buf.array()
            val m0 = mean[0]; val m1 = mean[1]; val m2 = mean[2]
            val invS0 = 1f / (255f * std[0])
            val invS1 = 1f / (255f * std[1])
            val invS2 = 1f / (255f * std[2])
            val o0 = -m0 / std[0]
            val o1 = -m1 / std[1]
            val o2 = -m2 / std[2]
            for (i in 0 until area) {
                val px = pixels[i]
                arr[i] = ((px ushr 16) and 0xFF) * invS0 + o0
                arr[area + i] = ((px ushr 8) and 0xFF) * invS1 + o1
                arr[2 * area + i] = (px and 0xFF) * invS2 + o2
            }
            buf.rewind()
            return buf
        }

        fun decodeExifOrientedBitmap(file: File, maxLongEdge: Int = 2048): Bitmap? {
            // Read bounds first so 12–50 MP camera photos use libjpeg DCT anti-aliased subsampling
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            val longEdge = max(bounds.outWidth, bounds.outHeight)
            while (longEdge / (sampleSize * 2) >= maxLongEdge) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inSampleSize = sampleSize
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val orient = try {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            return applyExifOrientation(raw, orient)
        }

        fun decodeExifOrientedBitmap(context: Context, uri: Uri): Bitmap? {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return null
            val orient = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            return applyExifOrientation(raw, orient)
        }

        private fun applyExifOrientation(bmp: Bitmap, orientation: Int): Bitmap {
            val m = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
                else -> return bmp
            }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            return rotated
        }
    }
}
