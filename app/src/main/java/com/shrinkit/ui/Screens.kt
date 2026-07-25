package com.shrinkit.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrinkit.data.*
import com.shrinkit.ui.theme.ShrinkItTheme

@Composable
fun ShrinkItApp() {
    ShrinkItTheme {
        var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }

        when (currentScreen) {
            is Screen.Home -> HomeScreen(
                onNavigateToCompress = { type -> currentScreen = Screen.Compress(type) },
                onNavigateToPremium = { currentScreen = Screen.Premium }
            )
            is Screen.Compress -> CompressScreen(
                type = (currentScreen as Screen.Compress).type,
                onBack = { currentScreen = Screen.Home }
            )
            is Screen.Premium -> PremiumScreen(
                onBack = { currentScreen = Screen.Home }
            )
            is Screen.Result -> {
                val result = (currentScreen as Screen.Result).result
                ResultScreen(
                    result = result,
                    onBack = { currentScreen = Screen.Home },
                    onShare = { /* Share intent */ }
                )
            }
        }
    }
}

sealed class Screen {
    data object Home : Screen()
    data class Compress(val type: CompressionType) : Screen()
    data object Premium : Screen()
    data class Result(val result: CompressionResult.Success) : Screen()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToCompress: (CompressionType) -> Unit,
    onNavigateToPremium: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ShrinkIt") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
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
            Spacer(modifier = Modifier.height(32.dp))

            // App branding
            Icon(
                imageVector = Icons.Default.Compress,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "ShrinkIt",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Compress files on-device. Privacy first.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(48.dp))

            // Compress PDF card
            Card(
                onClick = { onNavigateToCompress(CompressionType.Pdf(targetSizeBytes = 5 * 1024 * 1024)) },
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text("Compress PDF", style = MaterialTheme.typography.titleMedium)
                        Text("Reduce PDF size to your target", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Compress Image card
            Card(
                onClick = { onNavigateToCompress(CompressionType.Image(targetSizeBytes = 1 * 1024 * 1024)) },
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text("Compress Image", style = MaterialTheme.typography.titleMedium)
                        Text("JPEG, PNG, WebP — pick your target size", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Privacy info
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "100% on-device — no files leave your phone",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Premium upsell
            TextButton(onClick = onNavigateToPremium) {
                Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Unlimited compression — Go Premium")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
