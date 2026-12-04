package org.herbarium.fieldid.ui

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.herbarium.fieldid.data.FieldLogEntry
import org.herbarium.fieldid.ui.theme.AppBg
import org.herbarium.fieldid.ui.theme.CrimsonMid
import org.herbarium.fieldid.ui.theme.ForestPrimary
import org.herbarium.fieldid.ui.theme.GoldSoft
import org.herbarium.fieldid.ui.theme.InkDark
import org.herbarium.fieldid.ui.theme.InkSoft
import org.herbarium.fieldid.ui.theme.LineSubtle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LogbookScreen(vm: FieldViewModel, state: FieldUiState) {
    val context = LocalContext.current
    val all = state.logEntries
    val newCount = all.count { it.flagPossibleNew }
    val silicaCount = all.count { it.silicaCollected }

    val filtered = when (state.logFilter) {
        LogFilter.ALL -> all
        LogFilter.POSSIBLE_NEW -> all.filter { it.flagPossibleNew }
        LogFilter.SILICA -> all.filter { it.silicaCollected }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg)
            .padding(12.dp)
    ) {
        // Summary counters
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatBox("Saved Offline", "${all.size}", InkDark, Modifier.weight(1f))
            StatBox("🌟 Possible New", "$newCount", CrimsonMid, Modifier.weight(1f))
            StatBox("🧪 Silica Tagged", "$silicaCount", ForestPrimary, Modifier.weight(1f))
        }

        Spacer(Modifier.height(8.dp))

        // Filter Chips
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = state.logFilter == LogFilter.ALL,
                onClick = { vm.setLogFilter(LogFilter.ALL) },
                label = { Text("All", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
            )
            FilterChip(
                selected = state.logFilter == LogFilter.POSSIBLE_NEW,
                onClick = { vm.setLogFilter(LogFilter.POSSIBLE_NEW) },
                label = { Text("🌟 Possible New Only", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CrimsonMid,
                    selectedLabelColor = GoldSoft
                )
            )
            FilterChip(
                selected = state.logFilter == LogFilter.SILICA,
                onClick = { vm.setLogFilter(LogFilter.SILICA) },
                label = { Text("🧪 Silica", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
            )
        }

        Spacer(Modifier.height(6.dp))

        if (filtered.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, LineSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (all.isEmpty()) "No field captures saved yet. Identify a specimen and tap Save to Logbook." else "No captures match this filter.",
                    color = InkSoft,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(18.dp)
                )
            }
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    LogEntryCard(entry = entry, onDelete = { vm.deleteLogEntry(entry.id) })
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // BRAHMS CSV + GeoJSON Export Buttons
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val intent = vm.logStore.exportCsvAndShare(all)
                    context.startActivity(Intent.createChooser(intent, "Share BRAHMS CSV"))
                },
                enabled = all.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary),
                modifier = Modifier.weight(1f)
            ) {
                Text("⬇ Export CSV", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    val intent = vm.logStore.exportGeoJsonAndShare(all)
                    context.startActivity(Intent.createChooser(intent, "Share GeoJSON"))
                },
                enabled = all.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Text("🗺 Export GeoJSON", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, color: Color, modifier: Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, LineSubtle),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Black, color = color)
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = InkSoft)
        }
    }
}

@Composable
private fun LogEntryCard(entry: FieldLogEntry, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (entry.flagPossibleNew) Color(0xFFFFFAFA) else Color.White
        ),
        border = BorderStroke(
            width = if (entry.flagPossibleNew) 1.5.dp else 1.dp,
            color = if (entry.flagPossibleNew) CrimsonMid else LineSubtle
        ),
        shape = RoundedCornerShape(13.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(11.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val title = if (entry.flagPossibleNew) {
                        "${entry.genus} sp. nov.? (cf. ${entry.topSpecies} ${(entry.speciesProb * 100f).roundToInt()}%)"
                    } else {
                        "${entry.topSpecies} (${(entry.speciesProb * 100f).roundToInt()}%)"
                    }
                    Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic, color = InkDark)
                    Text(
                        "${entry.collectorNumber} · ${entry.locality}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkSoft
                    )
                    val rmdStr = if (entry.hasRmd) " · RMD ${"%.1f".format(Locale.US, entry.rmdPercentile)}th pct" else ""
                    Text(
                        "${entry.family} · ${entry.genus} (${(entry.genusProb * 100f).roundToInt()}%)$rmdStr",
                        fontSize = 11.sp,
                        color = InkSoft
                    )
                    if (entry.latitude != null && entry.longitude != null) {
                        Text(
                            "📍 ${"%.4f".format(Locale.US, entry.latitude)}, ${"%.4f".format(Locale.US, entry.longitude)} · ${entry.timestampIso.take(16).replace("T", " ")}",
                            fontSize = 10.5.sp,
                            color = InkSoft
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (entry.flagPossibleNew) {
                        Surface(color = CrimsonMid, shape = RoundedCornerShape(999.dp)) {
                            Text(
                                "🌟 POSSIBLE NEW",
                                color = GoldSoft,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (entry.silicaCollected) {
                        Spacer(Modifier.height(4.dp))
                        Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                "🧪 Silica",
                                color = Color(0xFF166534),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = InkSoft)
                    }
                }
            }
            if (entry.notes.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Surface(color = Color(0xFFF4F7F5), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "📝 ${entry.notes}",
                        fontSize = 11.5.sp,
                        color = InkDark,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}
