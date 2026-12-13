# Herbarium Field ID (Offline Android App)

100% offline Android app (Kotlin + Jetpack Compose + ONNX Runtime Mobile) for identifying Tropical African herbarium sheets and fresh cuttings pressed on newspaper in the field — with calibrated **Possible New Species** alerts powered by on-device Relative Mahalanobis Distance (`RMD`).

## Quick Install for Colleagues (2 Minutes over Wi-Fi)

1. **Download & install the Android app (`30 MB`, `arm64-v8a`):**
   - Open the latest release on your Android phone: **[Download HerbariumFieldID-latest-arm64.apk](https://github.com/ggosline/herbarium-field-id/releases/latest/download/HerbariumFieldID-latest-arm64.apk)** *(or scan the QR code in the release notes)*.
   - Tap the downloaded file → allow *"Install unknown apps"* once if prompted.
2. **Download the Offline Model Pack (`397 MB`, once over Wi-Fi):**
   - Open **Herbarium Field ID** → tap the **Model Packs** tab at the bottom.
   - Tap **Download & Activate Pack** (the default Hugging Face URL [`ggosline/herbarium-field-id-packs`](https://huggingface.co/ggosline/herbarium-field-id-packs) for **`AfricaFlora v1` — all `39,002` mainland African species** is pre-filled, with a 1-tap option for the smaller `232 MB` `MegaFlora` pack!).
   - Once downloaded, the app works **100% offline** with zero cell signal!

### Field Tips
- **Hold at herbarium-sheet scale (`~30 × 40 cm` field of view):** Works best on mounted herbarium sheets, fresh specimens pressed on newspaper, and even living leafy twigs at sheet scale.
- **Drag & Drop / Share from Any App:** In split-screen mode, drag any herbarium photo straight into the Identify window (or Result screen), or use **Share → Herbarium Field ID** from Chrome/GBIF, Google Photos, Files, or WhatsApp!
- **Pinch to Zoom:** Tap any identified specimen image to open the `6×` pinch-to-zoom lightbox.
- **Offline Field Logbook:** Automatically tags raw satellite GPS coordinates (no cell signal needed) and exports **BRAHMS CSV** and **GeoJSON** via the Android Share Sheet.

---

## Default Model Pack (`africa_flora_v1`)
- **Hosted on Hugging Face:** [`ggosline/herbarium-field-id-packs`](https://huggingface.co/ggosline/herbarium-field-id-packs)
- **Backbone:** `vit_large_patch16_dinov3` (`640 px`), 4-bit weight-only quantized backbone (`INT4-W4`, `373.5 MB`, `0.00 pt` accuracy loss vs PyTorch).
- **Coverage:** **Full Mainland African Vascular Flora v1 — `39,002` species · `4,536` genera · `351` vascular plant families** (`1,780,683` sheets / `1,434,661` distinct collections; `84.93%` Top-1 / `94.59%` Top-5 / `96.42%` Genus / `98.63%` Family across `278,254` strictly unseen-gathering sheets). The lighter `megaflora_v1` pack (`7,086` spp · `232 MB`) remains available in 1 tap.
- **Per-Family Calibrated RMD Novelty:** `22.1 MB` PCA-256 Ren et al. (2021) centroids across all `39,002` species + per-family robust median/MAD baselines across all `351` families (`3.7%` Tier-1 false-alarm rate across `60,000` unseen-gathering sheets) + `12,988` omitted `<3`-sheet mainland species indexed by genus.

## Building from Source
```bash
./gradlew assembleDebug
# Or signed release APK + Play Store AAB (requires local keystore.properties):
./gradlew assembleRelease bundleRelease
```
