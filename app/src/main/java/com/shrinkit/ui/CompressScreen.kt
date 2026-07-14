package com.shrinkit.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shrinkit.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressScreen(
    type: CompressionType,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val compressionEngine = remember { CompressionEngine(context) }

    var selectedFileInfo by remember { mutableStateOf<FileInfo?>(null) }
    var targetSizeMb by remember {
        mutableStateOf(when (type) {
            is CompressionType.Pdf -> 5f
            is CompressionType.Image -> 1f
        })
    }
    var isCompressing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CompressionResult?>(null) }
    var currentStage by remember { mutableStateOf<CompressionStage?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val info = compressionEngine.getFileInfo(uri)
            selectedFileInfo = info
        }
    }

    val mimeTypes = remember(type) {
        when (type) {
            is CompressionType.Pdf -> arrayOf("application/pdf")
            is CompressionType.Image -> arrayOf("image/jpeg", "image/png", "image/webp")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(when (type) {
                        is CompressionType.Pdf -> "Compress PDF"
                        is CompressionType.Image -> "Compress Image"
                    })
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // File picker area
            Card(
                onClick = { if (!isCompressing) filePickerLauncher.launch(mimeTypes) },
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (selectedFileInfo != null)
                        MaterialTheme.colorScheme.secondaryContainer
                    else
                        MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (selectedFileInfo != null) selectedFileInfo!!.name else "Tap to select file",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (selectedFileInfo != null) {
                        Text(
                            text = formatSize(selectedFileInfo!!.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Target size slider
            Text(
                text = "Target Size",
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            var sliderValue by remember { mutableStateOf(targetSizeMb) }

            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                valueRange = when (type) {
                    is CompressionType.Pdf -> 0.5f..50f
                    is CompressionType.Image -> 0.1f..10f
                },
                steps = 0,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isCompressing
            )

            Text(
                text = String.format("%.1f MB", sliderValue),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Progress indicator during compression
            if (isCompressing && currentStage != null) {
                LinearProgressIndicator(
                    progress = { currentStage!!.progressWeight / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentStage!!.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Compress button
            Button(
                onClick = {
                    if (selectedFileInfo == null) {
                        Toast.makeText(context, "Please select a file first", Toast.LENGTH_SHORT).show()
                        return@Button
                    }

                    isCompressing = true
                    result = null
                    currentStage = CompressionStage.ANALYZING

                    val targetBytes = (sliderValue * 1024 * 1024).toLong()
                    val compressionType = when (type) {
                        is CompressionType.Pdf -> CompressionType.Pdf(targetBytes)
                        is CompressionType.Image -> CompressionType.Image(targetBytes)
                    }

                    scope.launch {
                        val compressionResult = withContext(Dispatchers.Default) {
                            compressionEngine.compress(
                                fileInfo = selectedFileInfo!!,
                                type = compressionType,
                                progressCallback = { stage ->
                                    currentStage = stage
                                }
                            )
                        }
                        isCompressing = false
                        currentStage = null
                        result = compressionResult
                    }
                },
                enabled = !isCompressing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                if (isCompressing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (isCompressing) "Compressing..." else "Compress")
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Result display
            when (val compressionResult = result) {
                is CompressionResult.Success -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Compression complete!", style = MaterialTheme.typography.titleSmall)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Original: ${formatSize(compressionResult.originalSize)}")
                            Text("Compressed: ${formatSize(compressionResult.compressedSize)}")
                            val reduction = if (compressionResult.originalSize > 0) {
                                ((1 - compressionResult.compressedSize.toDouble() / compressionResult.originalSize) * 100).toInt()
                            } else 0
                            Text("Reduced by $reduction%", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                is CompressionResult.Error -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = compressionResult.message,
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                null -> { /* No result yet */ }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    }
}