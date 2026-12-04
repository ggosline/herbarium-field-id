package org.herbarium.fieldid

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.herbarium.fieldid.ui.AppTab
import org.herbarium.fieldid.ui.FieldViewModel
import org.herbarium.fieldid.ui.IdentifyScreen
import org.herbarium.fieldid.ui.LogbookScreen
import org.herbarium.fieldid.ui.PacksScreen
import org.herbarium.fieldid.ui.theme.CrimsonMid
import org.herbarium.fieldid.ui.theme.ForestDeep
import org.herbarium.fieldid.ui.theme.ForestPrimary
import org.herbarium.fieldid.ui.theme.HerbariumTheme

class MainActivity : ComponentActivity() {
    private val fieldVm: FieldViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            HerbariumTheme {
                HerbariumAppRoot(vm = fieldVm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                fieldVm.handleSharedOrDroppedUri(uri)
            }
        }
    }
}

@Composable
fun HerbariumAppRoot(vm: FieldViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.refreshAll() }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    LaunchedEffect(state.statusBanner, state.errorMessage) {
        val msg = state.errorMessage ?: state.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearMessages()
        }
    }

    val newSpeciesCount = state.logEntries.count { it.flagPossibleNew }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(ForestDeep, ForestPrimary)))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "🌿 Herbarium Field ID",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Offline INT4-W4 ViT-L · RMD Novelty",
                            color = Color(0xFFB7E4CA),
                            fontSize = 11.sp
                        )
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable { vm.selectTab(AppTab.PACKS) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (state.activePack != null) Color(0xFF4ADE80) else Color(0xFFFBBF24))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = state.activePack?.shortName ?: "No Pack",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(
                    selected = state.activeTab == AppTab.IDENTIFY,
                    onClick = { vm.selectTab(AppTab.IDENTIFY) },
                    icon = { Icon(Icons.Default.CameraAlt, contentDescription = "Identify") },
                    label = { Text("Identify", fontWeight = FontWeight.Bold) }
                )
                NavigationBarItem(
                    selected = state.activeTab == AppTab.LOGBOOK,
                    onClick = { vm.selectTab(AppTab.LOGBOOK) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (newSpeciesCount > 0) {
                                    Badge(containerColor = CrimsonMid) {
                                        Text("$newSpeciesCount", color = Color.White)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Book, contentDescription = "Logbook")
                        }
                    },
                    label = { Text("Logbook", fontWeight = FontWeight.Bold) }
                )
                NavigationBarItem(
                    selected = state.activeTab == AppTab.PACKS,
                    onClick = { vm.selectTab(AppTab.PACKS) },
                    icon = { Icon(Icons.Default.Inventory2, contentDescription = "Model Packs") },
                    label = { Text("Model Packs", fontWeight = FontWeight.Bold) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state.activeTab) {
                AppTab.IDENTIFY -> IdentifyScreen(vm = vm, state = state)
                AppTab.LOGBOOK -> LogbookScreen(vm = vm, state = state)
                AppTab.PACKS -> PacksScreen(vm = vm, state = state)
            }

            // Busy Overlay for Inference / Model Load / Pack Download
            if (state.isInferring || state.isLoadingModel) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xD90E1812)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF17261D),
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Color(0xFF34D399))
                            Spacer(Modifier.size(16.dp))
                            Text(
                                text = state.progressMessage ?: "Working offline…",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            state.downloadProgress?.let { frac ->
                                Spacer(Modifier.size(12.dp))
                                LinearProgressIndicator(
                                    progress = { frac.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFFFBBF24)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
