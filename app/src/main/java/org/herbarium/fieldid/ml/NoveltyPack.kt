package org.herbarium.fieldid.ml

import android.util.Half
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class RmdResult(
    val rmd: Float,
    val dSpecies: Float,
    val dBackground: Float,
    val percentile: Float,
    val nearestSpeciesIdx: Int
)

/**
 * Exact binary reader & fast on-device scorer for HBNOVEL1 (PCA-256 Ren et al. 2021 RMD).
 * Matches build_pixel8_mobile_pack.py byte-for-byte.
 */
class NoveltyPack private constructor(
    val featDim: Int,
    val projDim: Int,
    val numSpecies: Int,
    private val wSp: FloatArray,
    private val wBg: FloatArray,
    private val muBg: FloatArray,
    private val muSp: FloatArray,
    private val cdfRmd: FloatArray
) {
    fun score(embedding: FloatArray): RmdResult {
        require(embedding.size == featDim) { "Expected $featDim-D embedding, got ${embedding.size}" }

        // 1. Project z_sp = embedding @ W_sp and z_bg = embedding @ W_bg (cache-friendly outer loop)
        val zSp = FloatArray(projDim)
        val zBg = FloatArray(projDim)
        var rowOff = 0
        for (i in 0 until featDim) {
            val zi = embedding[i]
            if (zi != 0f) {
                for (j in 0 until projDim) {
                    val idx = rowOff + j
                    zSp[j] += zi * wSp[idx]
                    zBg[j] += zi * wBg[idx]
                }
            }
            rowOff += projDim
        }

        // 2. Background Euclidean distance in whitened space
        var bgSumSq = 0f
        for (j in 0 until projDim) {
            val d = zBg[j] - muBg[j]
            bgSumSq += d * d
        }
        val dBg = sqrt(bgSumSq)

        // 3. Minimum Euclidean distance across all species centroids
        var minSpSq = Float.POSITIVE_INFINITY
        var bestIdx = 0
        var spOff = 0
        for (c in 0 until numSpecies) {
            var sumSq = 0f
            for (j in 0 until projDim) {
                val d = zSp[j] - muSp[spOff + j]
                sumSq += d * d
            }
            if (sumSq < minSpSq) {
                minSpSq = sumSq
                bestIdx = c
            }
            spOff += projDim
        }
        val dSp = sqrt(minSpSq)
        val rmd = dSp - dBg
        val pct = interpolatePercentile(rmd)
        return RmdResult(rmd = rmd, dSpecies = dSp, dBackground = dBg, percentile = pct, nearestSpeciesIdx = bestIdx)
    }

    private fun interpolatePercentile(rmd: Float): Float {
        val n = cdfRmd.size
        if (n < 2) return 50f
        if (rmd <= cdfRmd[0]) return 0f
        if (rmd >= cdfRmd[n - 1]) return 100f

        var lo = 0
        var hi = n - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (cdfRmd[mid] <= rmd) lo = mid else hi = mid
        }
        val denom = (cdfRmd[hi] - cdfRmd[lo]).coerceAtLeast(1e-8f)
        val frac = ((rmd - cdfRmd[lo]) / denom).coerceIn(0f, 1f)
        return ((lo + frac) * (100f / (n - 1))).coerceIn(0f, 100f)
    }

    companion object {
        fun load(file: File): NoveltyPack {
            val bytes = file.readBytes()
            require(bytes.size > 32) { "novelty_pack.bin too small" }
            val magic = String(bytes, 0, 8, Charsets.US_ASCII)
            require(magic == "HBNOVEL1") { "Invalid novelty pack magic: $magic" }

            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.position(8)
            val version = bb.int
            require(version == 1) { "Unsupported novelty pack version: $version" }
            val featDim = bb.int
            val projDim = bb.int
            val numSpecies = bb.int
            val numCdf = bb.int
            @Suppress("UNUSED_VARIABLE")
            val flags = bb.int

            val wSp = FloatArray(featDim * projDim)
            val wBg = FloatArray(featDim * projDim)
            val muBg = FloatArray(projDim)
            val muSp = FloatArray(numSpecies * projDim)
            val cdfRmd = FloatArray(numCdf)

            val fb = bb.asFloatBuffer()
            fb.get(wSp)
            fb.get(wBg)
            fb.get(muBg)
            bb.position(bb.position() + (wSp.size + wBg.size + muBg.size) * 4)

            // Decode FP16 species centroids once into FP32 array (~7 MB RAM for 7,086 x 256)
            for (i in muSp.indices) {
                muSp[i] = Half.toFloat(bb.short)
            }
            for (i in cdfRmd.indices) {
                cdfRmd[i] = bb.float
            }

            return NoveltyPack(
                featDim = featDim,
                projDim = projDim,
                numSpecies = numSpecies,
                wSp = wSp,
                wBg = wBg,
                muBg = muBg,
                muSp = muSp,
                cdfRmd = cdfRmd
            )
        }
    }
}
