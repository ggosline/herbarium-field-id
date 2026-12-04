# Herbarium Field ID (Offline Android App)

100% offline Android app (Kotlin + Jetpack Compose + ONNX Runtime Mobile) for identifying Tropical African herbarium sheets and fresh cuttings pressed on newspaper in the field — with calibrated **Possible New Species** alerts powered by on-device Relative Mahalanobis Distance (`RMD`).

## Quick Install for Colleagues (2 Minutes over Wi-Fi)

1. **Download & install the Android app (`30 MB`, `arm64-v8a`):**
   - Open the latest release on your Android phone: **[Download HerbariumFieldID-latest-arm64.apk](https://github.com/ggosline/herbarium-field-id/releases/latest/download/HerbariumFieldID-latest-arm64.apk)** *(or scan the QR code in the release notes)*.
   - Tap the downloaded file → allow *"Install unknown apps"* once if prompted.
2. **Download the Offline Model Pack (`232 MB`, once over Wi-Fi):**
   - Open **Herbarium Field ID** → tap the **Model Packs** tab at the bottom.
   - Tap **Download & Activate Pack** (the default Hugging Face URL [`ggosline/herbarium-field-id-packs`](https://huggingface.co/ggosline/herbarium-field-id-packs) is pre-filled!).
   - Once downloaded, the app works **100% offline** with zero cell signal!

### Field Tips
- **Hold at herbarium-sheet scale (`~30 × 40 cm` field of view):** Works best on mounted herbarium sheets, fresh specimens pressed on newspaper, and even living leafy twigs at sheet scale.
- **Drag & Drop / Share from Any App:** In split-screen mode, drag any herbarium photo straight into the Identify window (or Result screen), or use **Share → Herbarium Field ID** from Chrome/GBIF, Google Photos, Files, or WhatsApp!
- **Pinch to Zoom:** Tap any identified specimen image to open the `6×` pinch-to-zoom lightbox.
- **Offline Field Logbook:** Automatically tags raw satellite GPS coordinates (no cell signal needed) and exports **BRAHMS CSV** and **GeoJSON** via the Android Share Sheet.

---

## Model Pack Included (`megaflora_v1`)
- **Hosted on Hugging Face:** [`ggosline/herbarium-field-id-packs`](https://huggingface.co/ggosline/herbarium-field-id-packs)
- **Backbone:** `vit_large_patch16_dinov3` (`640 px`), 4-bit weight-only quantized (`INT4-W4`, `226.3 MB`, `0.00 pt` accuracy loss vs FP32).
- **Coverage:** **`7,086` species · `831` genera · `72` families** (Tropical African Ericales, Gentianales, Sapindales, Orchidaceae, Ferns & Gymnosperms). A drop-in **Full Continental African Flora** pack (`~35k–40k` species) will install straight through the same **Model Packs** tab when training finishes!
- **Per-Family Calibrated RMD Novelty:** `5.7 MB` PCA-256 Ren et al. (2021) centroids + per-family robust median/MAD baselines (`1.7%` false-alarm rate across `58,805` held-out sheets; flags `4/4` unseen *Diospyros onanae* sheets).

## Building from Source
```bash
./gradlew assembleDebug
# Or signed release APK + Play Store AAB (requires local keystore.properties):
./gradlew assembleRelease bundleRelease
```
