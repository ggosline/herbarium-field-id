package org.herbarium.fieldid.ml

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages offline ONNX + RMD novelty packs stored in external app files
 * (Android/data/org.herbarium.fieldid/files/packs/<pack_id>/) so packs can be:
 *  1. Pushed over USB-C / Quick Share directly into packs/<pack_id>/
 *  2. Imported offline from any phone folder via Storage Access Framework (SAF)
 *  3. Downloaded over Wi-Fi from a Hugging Face Hub repo or static manifest URL
 */
class PackRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("herbarium_packs", Context.MODE_PRIVATE)

    val packsRoot: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "packs").apply { mkdirs() }

    fun getActivePackId(): String? = prefs.getString("active_pack_id", null)

    fun setActivePackId(packId: String) {
        prefs.edit().putString("active_pack_id", packId).apply()
    }

    fun getManifestUrl(): String {
        val saved = prefs.getString("manifest_url", DEFAULT_HF_MANIFEST_URL) ?: DEFAULT_HF_MANIFEST_URL
        return if (saved.contains("YOUR_ORG") || saved == LEGACY_MEGAFLORA_MANIFEST_URL) DEFAULT_HF_MANIFEST_URL else saved
    }

    fun setManifestUrl(url: String) {
        prefs.edit().putString("manifest_url", url.trim()).apply()
    }

    fun listInstalledPacks(): List<InstalledPack> {
        val dirs = packsRoot.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        val out = mutableListOf<InstalledPack>()
        for (dir in dirs.sortedBy { it.name }) {
            val metaFile = File(dir, "metadata.json")
            val onnxFile = dir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".onnx") }
            if (!metaFile.exists() || onnxFile == null) continue
            val noveltyFile = File(dir, "novelty_pack.bin").takeIf { it.exists() }
            try {
                val root = JSONObject(metaFile.readText())
                val spLen = root.optJSONArray("species")?.length() ?: 0
                val geLen = root.optJSONArray("genus")?.length() ?: 0
                val faLen = root.optJSONArray("family")?.length() ?: 0
                val totalSize = onnxFile.length() + metaFile.length() + (noveltyFile?.length() ?: 0L)
                out += InstalledPack(
                    packId = root.optString("pack_id", dir.name),
                    displayName = root.optString("display_name", dir.name),
                    shortName = root.optString("short_name", dir.name),
                    version = root.optString("version", "1.0.0"),
                    description = root.optString("description", ""),
                    numSpecies = spLen,
                    numGenera = geLen,
                    numFamilies = faLen,
                    totalSizeBytes = totalSize,
                    dir = dir,
                    modelFile = onnxFile,
                    noveltyFile = noveltyFile,
                    metadataFile = metaFile
                )
            } catch (_: Exception) {
                // Skip malformed pack folder
            }
        }
        return out
    }

    /**
     * Offline folder import (e.g. a mobile_pack_v1 folder copied to Downloads or USB via Quick Share).
     */
    suspend fun importPackFromFolder(
        treeUri: Uri,
        onProgress: (String) -> Unit
    ): InstalledPack = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("Could not open selected folder")
        val files = rootDoc.listFiles()
        val metaDoc = files.firstOrNull { it.name == "metadata.json" }
            ?: error("Selected folder is missing metadata.json")
        val onnxDoc = files.firstOrNull { (it.name ?: "").endsWith(".onnx") }
            ?: error("Selected folder is missing an .onnx model file")
        val noveltyDoc = files.firstOrNull { it.name == "novelty_pack.bin" }

        onProgress("Reading metadata.json…")
        val metaText = context.contentResolver.openInputStream(metaDoc.uri)?.bufferedReader()?.readText()
            ?: error("Failed to read metadata.json")
        val packId = JSONObject(metaText).optString("pack_id", rootDoc.name ?: "imported_pack")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")

        val targetDir = File(packsRoot, packId).apply { mkdirs() }
        File(targetDir, "metadata.json").writeText(metaText)

        val destOnnx = File(targetDir, onnxDoc.name ?: "model.onnx")
        if (!destOnnx.exists() || destOnnx.length() != onnxDoc.length()) {
            onProgress("Copying ${onnxDoc.name} (~226 MB)…")
            copyDocToFile(onnxDoc, destOnnx)
        } else {
            onProgress("Reusing existing ${onnxDoc.name} (unchanged)…")
        }

        if (noveltyDoc != null) {
            onProgress("Copying novelty_pack.bin (RMD centroids)…")
            copyDocToFile(noveltyDoc, File(targetDir, "novelty_pack.bin"))
        }

        setActivePackId(packId)
        listInstalledPacks().first { it.packId == packId }
    }

    /**
     * Download a pack directly from a Hugging Face Hub base URL containing
     * manifest.json + model.onnx + novelty_pack.bin + metadata.json.
     */
    suspend fun downloadPackFromManifest(
        manifestUrl: String,
        onProgress: (String, Float) -> Unit
    ): InstalledPack = withContext(Dispatchers.IO) {
        onProgress("Fetching manifest.json…", 0.02f)
        val manifestText = httpGetString(manifestUrl)
        val root = JSONObject(manifestText)
        val packs = root.getJSONArray("packs")
        require(packs.length() > 0) { "Manifest contains no packs" }
        val p = packs.getJSONObject(0)
        val packId = p.getString("pack_id")
        val filesObj = p.getJSONObject("files")
        val baseUrl = manifestUrl.substringBeforeLast("/") + "/"

        val targetDir = File(packsRoot, packId).apply { mkdirs() }

        val metaName = filesObj.getJSONObject("metadata").getString("filename")
        onProgress("Downloading $metaName…", 0.05f)
        downloadFile(baseUrl + metaName, File(targetDir, "metadata.json")) { _, _ -> }

        val novObj = filesObj.optJSONObject("novelty")
        if (novObj != null) {
            val novName = novObj.getString("filename")
            onProgress("Downloading $novName (RMD novelty)…", 0.10f)
            downloadFile(baseUrl + novName, File(targetDir, "novelty_pack.bin")) { _, _ -> }
        }

        val modelObj = filesObj.getJSONObject("model")
        val modelName = modelObj.getString("filename")
        val modelSize = modelObj.optLong("size_bytes", 230_000_000L)
        downloadFile(baseUrl + modelName, File(targetDir, modelName)) { done, total ->
            val denom = if (total > 0) total else modelSize
            val frac = 0.12f + 0.88f * (done.toFloat() / denom.toFloat()).coerceIn(0f, 1f)
            onProgress("Downloading $modelName (${done / 1_000_000} / ${denom / 1_000_000} MB)…", frac)
        }

        setActivePackId(packId)
        listInstalledPacks().first { it.packId == packId }
    }

    private fun copyDocToFile(doc: DocumentFile, dest: File) {
        context.contentResolver.openInputStream(doc.uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
            }
        } ?: error("Cannot read ${doc.name}")
    }

    private fun openFollowingRedirects(urlStr: String, connectMs: Int, readMs: Int): HttpURLConnection {
        var current = urlStr
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectMs
                readTimeout = readMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "HerbariumFieldID-Android/1.0")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                    ?: error("HTTP $code redirect without Location header")
                conn.disconnect()
                current = URL(URL(current), loc).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                val msg = conn.responseMessage
                conn.disconnect()
                error("HTTP $code $msg for $current")
            }
        }
        error("Too many redirects for $urlStr")
    }

    private fun httpGetString(urlStr: String): String {
        val conn = openFollowingRedirects(urlStr, 15_000, 30_000)
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, dest: File, onBytes: (Long, Long) -> Unit) {
        val tmp = File(dest.parentFile, dest.name + ".part")
        val conn = openFollowingRedirects(urlStr, 20_000, 90_000)
        val total = conn.contentLengthLong
        try {
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        done += n
                        onBytes(done, total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (dest.exists()) dest.delete()
        check(tmp.renameTo(dest)) { "Failed to finalize ${dest.name}" }
    }

    companion object {
        const val DEFAULT_HF_MANIFEST_URL =
            "https://huggingface.co/ggosline/herbarium-field-id-packs/resolve/main/africa_flora_v1/manifest.json"
        const val LEGACY_MEGAFLORA_MANIFEST_URL =
            "https://huggingface.co/ggosline/herbarium-field-id-packs/resolve/main/megaflora_v1/manifest.json"
    }
}
