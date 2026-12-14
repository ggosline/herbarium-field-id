package org.herbarium.fieldid.ui

import android.Manifest
import android.app.Activity
import android.content.ClipDescription
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.herbarium.fieldid.ml.HerbariumClassifier
import org.herbarium.fieldid.ml.IdentificationResult
import org.herbarium.fieldid.ml.NoveltyTier
import org.herbarium.fieldid.ml.RankedPrediction
import org.herbarium.fieldid.ui.theme.AmberBg
import org.herbarium.fieldid.ui.theme.AmberBorder
import org.herbarium.fieldid.ui.theme.AmberInk
import org.herbarium.fieldid.ui.theme.AppBg
import org.herbarium.fieldid.ui.theme.CrimsonDeep
import org.herbarium.fieldid.ui.theme.CrimsonMid
import org.herbarium.fieldid.ui.theme.ForestBorder
import org.herbarium.fieldid.ui.theme.ForestPrimary
import org.herbarium.fieldid.ui.theme.ForestSoft
import org.herbarium.fieldid.ui.theme.GoldAccent
import org.herbarium.fieldid.ui.theme.InkDark
import org.herbarium.fieldid.ui.theme.InkSoft
import org.herbarium.fieldid.ui.theme.LineSubtle
import org.herbarium.fieldid.ui.theme.OrangeBg
import org.herbarium.fieldid.ui.theme.OrangeBorder
import org.herbarium.fieldid.ui.theme.OrangeInk
import java.io.File
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IdentifyScreen(vm: FieldViewModel, state: FieldUiState) {
    val context = LocalContext.current
    val activity = context as? Activity
    var isDragOver by remember { mutableStateOf(false) }

    val imageDropTarget = remember(vm, activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                isDragOver = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDragOver = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isDragOver = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDragOver = false
                val androidEvent = event.toAndroidDragEvent()
                val clip = androidEvent.clipData ?: return false
                if (clip.itemCount <= 0) return false
                val uri = clip.getItemAt(0).uri ?: return false
                val perms = activity?.requestDragAndDropPermissions(androidEvent)
                vm.handleSharedOrDroppedUri(uri)
                // Keep permissions alive briefly while IO thread copies stream into app photosDir
                if (perms != null) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        { try { perms.release() } catch (_: Exception) {} },
                        5_000L
                    )
                }
                return true
            }
        }
    }

    // Native Pixel / Android Camera (full HDR+, macro autofocus, zoom, review checkmark!)
    var pendingNativePhotoFile by remember { mutableStateOf<File?>(null) }
    val nativeCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingNativePhotoFile
        if (success && file != null && file.exists() && file.length() > 0L) {
            vm.classifyCapturedFile(file, cropToGuide = false)
        }
    }

    // Modern Android Photo Picker (smooth grid, never gets trapped in DocumentsUI search!)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) vm.classifyGalleryUri(uri)
    }

    // OpenDocument opens Android's Files browser where filenames are visible (optional)
    val filesPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.classifyGalleryUri(uri)
    }

    fun launchNativeCamera() {
        val outFile = File(vm.logStore.photosDir, "pixel_cam_${System.currentTimeMillis()}.jpg")
        pendingNativePhotoFile = outFile
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        nativeCameraLauncher.launch(uri)
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(state.submode, state.latestResult) {
        if (state.submode == IdentifySubmode.RESULT) {
            scrollState.scrollTo(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg)
            .verticalScroll(scrollState)
            .padding(12.dp)
    ) {
        // Sub-mode Toggle (Camera vs Latest Result)
        Surface(
            color = Color(0xFFE6EDE8),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(3.dp)) {
                SubmodePill(
                    label = "📷 Camera Viewfinder",
                    selected = state.submode == IdentifySubmode.CAMERA,
                    modifier = Modifier.weight(1f),
                    onClick = { vm.setSubmode(IdentifySubmode.CAMERA) }
                )
                SubmodePill(
                    label = "🔬 Latest Result",
                    selected = state.submode == IdentifySubmode.RESULT,
                    modifier = Modifier.weight(1f),
                    onClick = { vm.setSubmode(IdentifySubmode.RESULT) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (state.activePack == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = AmberBg),
                border = BorderStroke(1.dp, AmberBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "📦 No Offline Model Pack Loaded Yet",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.5.sp,
                        color = AmberInk
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Download AfricaFlora v1 (~397 MB, 39,002 spp) over Wi-Fi or import a pack folder in the Model Packs tab.",
                        fontSize = 12.sp,
                        color = AmberInk
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.selectTab(AppTab.PACKS) },
                            colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary)
                        ) {
                            Text("Open Model Packs", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { vm.loadDemoPossibleNewPreview() }) {
                            Text("Preview Alert UI", fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (state.submode == IdentifySubmode.CAMERA) {
            // Drag-and-Drop / Tap ID Photo Window (supports Android split-screen drag & drop + Share-to-App!)
            val dropBg = if (isDragOver) ForestSoft else Color.White
            val dropBorder = if (isDragOver) ForestPrimary else ForestBorder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(dropBg)
                    .dragAndDropTarget(
                        shouldStartDragAndDrop = { event ->
                            event.mimeTypes().any {
                                it.startsWith("image/") || it == ClipDescription.MIMETYPE_TEXT_URILIST
                            }
                        },
                        target = imageDropTarget
                    )
                    .clickable {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                    drawRoundRect(
                        color = dropBorder,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                        style = Stroke(
                            width = if (isDragOver) 5f else 3f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
                        )
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = ForestPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isDragOver) "Release to Identify Specimen!" else "Drop Image Here or Tap to Pick",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        color = ForestPrimary
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Drag from Chrome/GBIF or Photos in split-screen, or use Share → Herbarium Field ID",
                        fontSize = 11.sp,
                        color = InkSoft,
                        lineHeight = 14.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Primary Capture Card: Native Pixel Camera (HDR+ / Autofocus) + Gallery / Files Picker
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, LineSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "Capture or Select Herbarium Specimen",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        color = InkDark
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Uses your Pixel's native Camera (full HDR+ & autofocus). Hold at herbarium-sheet scale (~30×40 cm) — works on pressed sheets, fresh cuttings on newspaper, or living branches.",
                        fontSize = 12.sp,
                        color = InkSoft,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { launchNativeCamera() },
                        colors = ButtonDefaults.buttonColors(containerColor = ForestPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Take Photo (Pixel Camera · HDR+)", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photos", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = { filesPickerLauncher.launch(arrayOf("image/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Text("📂 Files (Names)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            var showQuickViewfinder by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { showQuickViewfinder = !showQuickViewfinder },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (showQuickViewfinder) "Hide Quick In-App Viewfinder ▴" else "Or Open Quick In-App 2:3 Viewfinder ▾",
                    fontSize = 12.sp,
                    color = InkSoft
                )
            }
            if (showQuickViewfinder) {
                Spacer(Modifier.height(8.dp))
                CameraCapturePane(
                    vm = vm,
                    onPickGallery = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            }
        } else {
            val res = state.latestResult
            if (res == null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, LineSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("No identification yet", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Snap a photo of a pressed specimen (mounted or on newspaper), pick from Gallery, or preview the Possible New Species alert.",
                            fontSize = 12.5.sp,
                            color = InkSoft
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.setSubmode(IdentifySubmode.CAMERA) }) {
                                Text("Open Camera")
                            }
                            OutlinedButton(onClick = { vm.loadDemoPossibleNewPreview() }) {
                                Text("🌟 Preview Demo")
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .dragAndDropTarget(
                            shouldStartDragAndDrop = { event ->
                                event.mimeTypes().any {
                                    it.startsWith("image/") || it == ClipDescription.MIMETYPE_TEXT_URILIST
                                }
                            },
                            target = imageDropTarget
                        )
                ) {
                    ResultDetailPane(
                        vm = vm,
                        state = state,
                        res = res
                    )
                }
            }
        }
    }
}

@Composable
private fun SubmodePill(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        color = if (selected) Color.White else Color.Transparent,
        shape = RoundedCornerShape(9.dp),
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) ForestPrimary else InkSoft
            )
        }
    }
}

@Composable
private fun CameraCapturePane(vm: FieldViewModel, onPickGallery: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasCameraPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    val imageCapture = remember(flashMode) {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setFlashMode(flashMode)
            .build()
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF101512)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            // 3:4 portrait viewfinder matching native camera sensor + UseCaseGroup ViewPort
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(Color(0xFF18201B)),
                contentAlignment = Alignment.Center
            ) {
                if (hasCameraPerm) {
                    val previewView = remember {
                        PreviewView(context).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                    }
                    DisposableEffect(lifecycleOwner, imageCapture) {
                        val providerFuture = ProcessCameraProvider.getInstance(context)
                        val executor = ContextCompat.getMainExecutor(context)
                        val listener = Runnable {
                            try {
                                val provider = providerFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                provider.unbindAll()
                                val vp = previewView.viewPort
                                if (vp != null) {
                                    val group = UseCaseGroup.Builder()
                                        .addUseCase(preview)
                                        .addUseCase(imageCapture)
                                        .setViewPort(vp)
                                        .build()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        group
                                    )
                                } else {
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        imageCapture
                                    )
                                }
                            } catch (_: Exception) {}
                        }
                        providerFuture.addListener(listener, executor)
                        onDispose {
                            try { providerFuture.get().unbindAll() } catch (_: Exception) {}
                        }
                    }
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        "Camera permission needed to capture sheets.\nYou can still pick photos from Gallery below.",
                        color = Color(0xFFD1FAE5),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(20.dp)
                    )
                }

                // True 2:3 full herbarium sheet guide (matches cropToCenteredSheetFrame 1:1!)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val sheetAspect = 2f / 3f
                    var boxH = size.height * 0.90f
                    var boxW = boxH * sheetAspect
                    if (boxW > size.width * 0.94f) {
                        boxW = size.width * 0.94f
                        boxH = boxW / sheetAspect
                    }
                    val left = (size.width - boxW) / 2f
                    val top = (size.height - boxH) / 2f
                    val scrim = Color.Black.copy(alpha = 0.38f)

                    // Dim outer desk/table margin outside the 2:3 sheet rectangle
                    drawRect(scrim, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(size.width, top))
                    drawRect(scrim, topLeft = Offset(0f, top + boxH), size = androidx.compose.ui.geometry.Size(size.width, size.height - top - boxH))
                    drawRect(scrim, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, boxH))
                    drawRect(scrim, topLeft = Offset(left + boxW, top), size = androidx.compose.ui.geometry.Size(size.width - left - boxW, boxH))

                    // Crisp dashed 2:3 sheet border
                    drawRect(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(boxW, boxH),
                        style = Stroke(
                            width = 3.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                        )
                    )
                }

                Surface(
                    color = Color(0xCC101512),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                ) {
                    Text(
                        "ALIGN FULL SHEET / NEWSPAPER (2:3)",
                        color = Color(0xFFD1FAE5),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }

                Surface(
                    color = Color(0xCC101512),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp)
                ) {
                    Text(
                        "Auto-trimmed to 2:3 sheet · Max Quality · 640 px",
                        color = GoldAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            // Camera Controls Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121815))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.clickable(onClick = onPickGallery)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gallery", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Shutter Button
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(enabled = hasCameraPerm) {
                            val outFile = File(vm.logStore.photosDir, "field_${System.currentTimeMillis()}.jpg")
                            val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                            imageCapture.takePicture(
                                opts,
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                        vm.classifyCapturedFile(outFile, cropToGuide = true)
                                    }
                                    override fun onError(exc: ImageCaptureException) {
                                        // Surface error via gallery fallback or status
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Capture", tint = ForestPrimary, modifier = Modifier.size(26.dp))
                }

                // Flash Toggle
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.clickable {
                        flashMode = when (flashMode) {
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                            else -> ImageCapture.FLASH_MODE_AUTO
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val icon = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn
                            ImageCapture.FLASH_MODE_OFF -> Icons.Default.FlashOff
                            else -> Icons.Default.FlashAuto
                        }
                        val label = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> "On"
                            ImageCapture.FLASH_MODE_OFF -> "Off"
                            else -> "Auto"
                        }
                        Icon(icon, contentDescription = "Flash", tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultDetailPane(
    vm: FieldViewModel,
    state: FieldUiState,
    res: IdentificationResult
) {
    Column(modifier = Modifier.fillMaxWidth()) {
    // 1. PROMINENT 4-TIER NOVELTY HERO BANNER (Always First!)
    NoveltyHeroCard(
        res = res,
        isFlagged = state.flagNewChecked,
        onFlagNewClicked = {
            vm.updateFlagNew(true)
            vm.updateSilica(true)
        }
    )

    Spacer(Modifier.height(10.dp))

    // 2. Large, Crisp Specimen Viewer + Filename Bar + Tap-to-Zoom Full-Screen Lightbox
    val bmp = remember(res.photoPath) {
        res.photoPath?.let { p ->
            val f = File(p)
            if (f.exists()) HerbariumClassifier.decodeExifOrientedBitmap(f) else null
        }
    }
    var showZoomDialog by remember(res.photoPath) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, LineSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            if (bmp != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(310.dp)
                        .background(Color(0xFF141A16))
                        .clickable { showZoomDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Identified specimen",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color(0xCC101512),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom", tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tap to Zoom", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (!res.sourceFilename.isNullOrBlank()) {
                    Text(
                        text = "📄 ${res.sourceFilename}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp,
                        color = InkDark,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    "${res.packDisplayName} · ${"%.2f".format(Locale.US, res.inferenceMs / 1000.0)} s · τ=-0.50",
                    fontSize = 11.sp,
                    color = InkSoft
                )
                state.latestGps?.let { gps ->
                    Text("📍 ${gps.formatShort()}", fontSize = 11.sp, color = ForestPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showZoomDialog && bmp != null) {
        FullScreenZoomLightbox(
            bmp = bmp,
            title = res.sourceFilename ?: res.headline,
            onDismiss = { showZoomDialog = false }
        )
    }

    // 3. Genus-Scoped Excluded Species Warning (from space/app.py!)
    if (res.excludedInPredictedGenus.isNotEmpty()) {
        Spacer(Modifier.height(9.dp))
        var expanded by remember(res.headline) { mutableStateOf(false) }
        val genName = res.topGenera.firstOrNull()?.name ?: "this genus"
        Card(
            colors = CardDefaults.cardColors(containerColor = AmberBg),
            border = BorderStroke(1.dp, AmberBorder),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
        ) {
            Column(modifier = Modifier.padding(11.dp)) {
                Text(
                    "⚠ ${res.excludedInPredictedGenus.size} rare $genName species omitted from training — tap to verify ${if (expanded) "▴" else "▾"}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = AmberInk
                )
                if (expanded) {
                    Spacer(Modifier.height(6.dp))
                    res.excludedInPredictedGenus.take(20).forEach { sp ->
                        Text("• $sp", fontSize = 11.5.sp, fontStyle = FontStyle.Italic, color = AmberInk)
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // 4. Ranked Taxonomic Cards (Family -> Genus [Highlighted] -> Species)
    RankPredictionCard(
        title = "FAMILY",
        tag = "Top 3",
        items = res.topFamilies,
        italic = false,
        highlighted = false
    )
    Spacer(Modifier.height(8.dp))
    RankPredictionCard(
        title = "GENUS",
        tag = "★ Most Reliable Rank",
        items = res.topGenera,
        italic = true,
        highlighted = true
    )
    Spacer(Modifier.height(8.dp))
    RankPredictionCard(
        title = "SPECIES (CALIBRATED)",
        tag = "Top 5 · τ = -0.50",
        items = res.topSpecies,
        italic = true,
        highlighted = false
    )

    Spacer(Modifier.height(10.dp))

    // 5. Offline Field Collection Form + Save to Logbook
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, LineSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("📍 Field Collection Record (Offline)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = InkDark)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.collectorInput,
                    onValueChange = vm::updateCollector,
                    label = { Text("Collector #", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = state.localityInput,
                    onValueChange = vm::updateLocality,
                    label = { Text("Locality / Forest", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = state.notesInput,
                onValueChange = vm::updateNotes,
                label = { Text("Field notes (bark, flower colour, duplicates, newspaper)", fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.flagNewChecked, onCheckedChange = vm::updateFlagNew)
                Text("🌟 Flag Possible New", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Checkbox(checked = state.silicaChecked, onCheckedChange = vm::updateSilica)
                Text("🧪 Silica Leaf", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.saveLatestToLogbook() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.flagNewChecked) CrimsonMid else ForestPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (state.flagNewChecked) "🌟 Save Flagged to Logbook" else "💾 Save to Logbook",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                }
                OutlinedButton(onClick = { vm.setSubmode(IdentifySubmode.CAMERA) }) {
                    Text("📷 Retake", fontSize = 12.sp)
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoveltyHeroCard(
    res: IdentificationResult,
    isFlagged: Boolean,
    onFlagNewClicked: () -> Unit
) {
    val isTier1 = res.tier == NoveltyTier.POSSIBLE_NEW_SPECIES
    val textColor = when (res.tier) {
        NoveltyTier.POSSIBLE_NEW_SPECIES -> Color.White
        NoveltyTier.NOVEL_UNCERTAIN_SPECIES -> AmberInk
        NoveltyTier.OUT_OF_DISTRIBUTION -> OrangeInk
        NoveltyTier.RECOGNISED_TAXON -> Color(0xFF14532D)
    }
    val kickerBg = when (res.tier) {
        NoveltyTier.POSSIBLE_NEW_SPECIES -> GoldAccent
        NoveltyTier.NOVEL_UNCERTAIN_SPECIES -> AmberBorder
        NoveltyTier.OUT_OF_DISTRIBUTION -> Color(0xFFEA580C)
        NoveltyTier.RECOGNISED_TAXON -> Color(0xFF16A34A)
    }
    val kickerText = if (isTier1) Color(0xFF450A0A) else Color.White
    val borderColor = when (res.tier) {
        NoveltyTier.POSSIBLE_NEW_SPECIES -> GoldAccent
        NoveltyTier.NOVEL_UNCERTAIN_SPECIES -> AmberBorder
        NoveltyTier.OUT_OF_DISTRIBUTION -> OrangeBorder
        NoveltyTier.RECOGNISED_TAXON -> ForestBorder
    }
    val bgBrush = when (res.tier) {
        NoveltyTier.POSSIBLE_NEW_SPECIES -> Brush.linearGradient(listOf(CrimsonDeep, CrimsonMid, Color(0xFF9A3412)))
        NoveltyTier.NOVEL_UNCERTAIN_SPECIES -> Brush.linearGradient(listOf(AmberBg, Color(0xFFFEF3C7)))
        NoveltyTier.OUT_OF_DISTRIBUTION -> Brush.linearGradient(listOf(OrangeBg, Color(0xFFFFEDD5)))
        NoveltyTier.RECOGNISED_TAXON -> Brush.linearGradient(listOf(Color(0xFFECFDF5), Color(0xFFDCFCE7)))
    }
    val kickerLabel = when (res.tier) {
        NoveltyTier.POSSIBLE_NEW_SPECIES -> "★ POSSIBLE NEW SPECIES"
        NoveltyTier.NOVEL_UNCERTAIN_SPECIES -> "UNCERTAIN SPECIES"
        NoveltyTier.OUT_OF_DISTRIBUTION -> "LOW CONFIDENCE / UNTRAINED"
        NoveltyTier.RECOGNISED_TAXON -> "✓ RECOGNISED SPECIES"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bgBrush)
            .border(2.dp, borderColor, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Column {
            Surface(color = kickerBg, shape = RoundedCornerShape(999.dp)) {
                Text(
                    text = kickerLabel,
                    color = kickerText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = res.headline,
                color = textColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 22.sp
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = res.explanation,
                color = textColor.copy(alpha = 0.94f),
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )

            // Show RMD meter on Tier 1, Tier 2, and high-family-confidence Tier 3 (e.g. novel species in a rare genus!)
            val topFamConf = res.topFamilies.firstOrNull()?.probability ?: 0f
            val showRmdMeter = res.hasRmd && (
                isTier1 ||
                res.tier == NoveltyTier.NOVEL_UNCERTAIN_SPECIES ||
                (res.tier == NoveltyTier.OUT_OF_DISTRIBUTION && topFamConf >= 0.90f)
            )
            if (showRmdMeter) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = if (isTier1) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("RMD Embedding Novelty", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = textColor)
                            Text(
                                "${"%.1f".format(Locale.US, res.rmdPercentile)}th percentile",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                color = textColor
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        val pctFrac = (res.rmdPercentile / 100f).coerceIn(0.02f, 0.98f)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                        ) {
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    listOf(Color(0xFF22C55E), Color(0xFFEAB308), Color(0xFFF97316), Color(0xFFEF4444))
                                ),
                                topLeft = Offset(0f, 3.dp.toPx()),
                                size = androidx.compose.ui.geometry.Size(size.width, 6.dp.toPx())
                            )
                            val cx = size.width * pctFrac
                            drawCircle(Color.Black, radius = 6.dp.toPx(), center = Offset(cx, 6.dp.toPx()))
                            drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(cx, 6.dp.toPx()))
                        }
                    }
                }
            }

            Spacer(Modifier.height(9.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                res.reasonChips.forEach { chip ->
                    Surface(
                        color = if (isTier1) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = chip,
                            color = textColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (isTier1) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onFlagNewClicked,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldAccent,
                        contentColor = Color(0xFF450A0A)
                    ),
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isFlagged) "Flagged as Possible New in Logbook" else "Flag as Possible New Species",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RankPredictionCard(
    title: String,
    tag: String,
    items: List<RankedPrediction>,
    italic: Boolean,
    highlighted: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = if (highlighted) Color(0xFFF6FCF8) else Color.White),
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, if (highlighted) ForestBorder else LineSubtle),
        shape = RoundedCornerShape(13.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = InkDark)
                Surface(
                    color = if (highlighted) ForestSoft else Color(0xFFEEF2EF),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        tag,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (highlighted) ForestPrimary else InkSoft,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            items.forEachIndexed { idx, pred ->
                val pct = (pred.probability * 100f).coerceIn(0f, 100f)
                val barColor = when {
                    idx == 0 && pct < 55f -> Color(0xFFD97706)
                    idx == 0 -> ForestPrimary
                    else -> Color(0xFF7DA68D)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = pred.name,
                        fontSize = 13.sp,
                        fontWeight = if (idx == 0) FontWeight.ExtraBold else FontWeight.Medium,
                        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                        color = InkDark
                    )
                    Text(
                        text = "${"%.1f".format(Locale.US, pct)}%",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (idx == 0) barColor else InkSoft
                    )
                }
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFEAF0EC))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((pct / 100f).coerceAtLeast(0.02f))
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                    )
                }
                if (idx != items.lastIndex) Spacer(Modifier.height(7.dp))
            }
        }
    }
}

@Composable
private fun FullScreenZoomLightbox(
    bmp: Bitmap,
    title: String,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF50A0E0C))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.8f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 6f)
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) {
                            Offset.Zero
                        } else {
                            Offset(offset.x + pan.x, offset.y + pan.y)
                        }
                    }
                }
        ) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
            // Top bar with filename + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0xBB0A0E0C))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
            // Bottom zoom hint
            Surface(
                color = Color(0xAA0A0E0C),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = "Pinch to zoom (${"%.1f".format(Locale.US, scale)}×) · Double-tap to reset",
                    color = Color(0xFFD1FAE5),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}
