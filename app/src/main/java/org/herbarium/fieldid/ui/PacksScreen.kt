package org.herbarium.fieldid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.herbarium.fieldid.ui.theme.AppBg
import org.herbarium.fieldid.ui.theme.ForestBorder
import org.herbarium.fieldid.ui.theme.ForestPrimary
import org.herbarium.fieldid.ui.theme.ForestSoft
import org.herbarium.fieldid.ui.theme.InkDark
import org.herbarium.fieldid.ui.theme.InkSoft
import org.herbarium.fieldid.ui.theme.LineSubtle
import java.util.Locale

@Composable
fun PacksScreen(vm: FieldViewModel, state: FieldUiState) {
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) vm.importPackFolder(treeUri)
    }

    val totalMb = state.installedPacks.sumOf { it.totalSizeBytes } / 1_000_000.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        // Offline Storage Summary
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, LineSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Offline Model Packs Installed", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = InkDark)
                    Text("${"%.1f".format(Locale.US, totalMb)} MB", fontWeight = FontWeight.Black, fontSize = 13.sp, color = ForestPrimary)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Packs live in: ${vm.packRepo.packsRoot.absolutePath}",
                    fontSize = 10.5.sp,
                    color = InkSoft
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { folderPicker.launch(null) },
                        colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("📂 Import Local Folder", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = { vm.refreshAll() }) {
                        Text("↻ Rescan", fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Installed Packs List
        if (state.installedPacks.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, LineSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("No Offline Packs Installed Yet", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = InkDark)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tap Download & Activate Pack below over Wi-Fi for AfricaFlora v1 (~397 MB, 39,002 African species across 351 families) — or import a local pack folder from Downloads / USB-C.",
                        fontSize = 12.sp,
                        color = InkSoft
                    )
                }
            }
        } else {
            state.installedPacks.forEach { pack ->
                val isActive = pack.packId == state.activePack?.packId
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (isActive) Color(0xFFF6FCF8) else Color.White),
                    border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) ForestBorder else LineSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pack.displayName, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = InkDark, modifier = Modifier.weight(1f))
                            if (isActive) {
                                Surface(color = ForestSoft, shape = RoundedCornerShape(999.dp)) {
                                    Text("● ACTIVE", color = ForestPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                                }
                            } else {
                                Button(
                                    onClick = { vm.loadPackAsync(pack) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary)
                                ) {
                                    Text("Activate", fontSize = 11.5.sp)
                                }
                            }
                        }
                        if (pack.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(pack.description, fontSize = 11.5.sp, color = InkSoft)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${pack.numSpecies} spp · ${pack.numGenera} gen · ${pack.numFamilies} fam · ${"%.1f".format(Locale.US, pack.totalSizeBytes / 1_000_000.0)} MB · ${if (pack.noveltyFile != null) "RMD Novelty ✓" else "MSP Only"}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ForestPrimary
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        // Wi-Fi Download from Hugging Face Hub / Static Manifest
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, LineSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("⬇ Download Pack Over Wi-Fi (HF Hub Manifest)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = InkDark)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { vm.updateManifestUrl(org.herbarium.fieldid.ml.PackRepository.DEFAULT_HF_MANIFEST_URL) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("AfricaFlora v1 (39k)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { vm.updateManifestUrl(org.herbarium.fieldid.ml.PackRepository.LEGACY_MEGAFLORA_MANIFEST_URL) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("MegaFlora (7k)", fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = state.manifestUrl,
                    onValueChange = vm::updateManifestUrl,
                    label = { Text("manifest.json URL", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.downloadPackFromUrl(state.manifestUrl) },
                    enabled = state.manifestUrl.startsWith("http"),
                    colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Download & Activate Pack", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Novelty Threshold Summary
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, LineSubtle),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("⚙ On-Device Novelty Rules (Validated AUROC 0.965)", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = InkDark)
                Spacer(Modifier.height(5.dp))
                Text("• Tier 1 (★ Possible New): Genus ≥ 70% AND (Species < 45% w/ family-RMD ≥ 80%, OR Species < 58% w/ Gap ≥ 25% & family-RMD ≥ 88%, OR Species < 65% w/ family-RMD ≥ 95%)", fontSize = 11.5.sp, color = InkSoft)
                Text("• Tier 2 (Uncertain Species): Genus ≥ 55% AND Species < 65%", fontSize = 11.5.sp, color = InkSoft)
                Text("• Tier 3 (Low Confidence): Genus < 50% OR Family < 60%", fontSize = 11.5.sp, color = InkSoft)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
