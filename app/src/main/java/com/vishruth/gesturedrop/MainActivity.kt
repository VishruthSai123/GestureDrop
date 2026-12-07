package com.vishruth.gesturedrop

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vishruth.gesturedrop.domain.crypto.CryptoManager
import com.vishruth.gesturedrop.domain.gesture.GestureRecognitionEngine
import com.vishruth.gesturedrop.domain.nearby.NearbyTransferManager
import com.vishruth.gesturedrop.presentation.ReceiverScreen
import com.vishruth.gesturedrop.presentation.ReceiverViewModel
import com.vishruth.gesturedrop.presentation.SenderScreen
import com.vishruth.gesturedrop.presentation.SenderViewModel
import com.vishruth.gesturedrop.presentation.theme.GestureDropTheme
import com.vishruth.gesturedrop.presentation.theme.PrimaryAccent

class MainActivity : ComponentActivity() {


    private lateinit var nearbyTransferManager: NearbyTransferManager
    private lateinit var gestureEngine: GestureRecognitionEngine

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        // Handle permissions
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        

        nearbyTransferManager = NearbyTransferManager(this)
        gestureEngine = GestureRecognitionEngine(this, this)

        requestPermissions()

        setContent {
            GestureDropTheme {
                val navController = rememberNavController()

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(navController = navController, startDestination = "home") {
                        composable("home") {
                            HomeScreen(
                                onSenderClick = {
                                    nearbyTransferManager.resetForNewSession()
                                    gestureEngine.startCamera()
                                    navController.navigate("sender")
                                },
                                onReceiverClick = {
                                    nearbyTransferManager.resetForNewSession()
                                    gestureEngine.startCamera()
                                    navController.navigate("receiver")
                                }
                            )
                        }
                        composable("sender") {
                            val senderViewModel: SenderViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return SenderViewModel(nearbyTransferManager, CryptoManager()) as T
                                }
                            })
                            
                            LaunchedEffect(Unit) {
                                gestureEngine.events.collect { event ->
                                    senderViewModel.onGestureEvent(event, this@MainActivity, gestureEngine)
                                }
                            }
                            
                            SenderScreen(viewModel = senderViewModel)
                        }
                        composable("receiver") {
                            val receiverViewModel: ReceiverViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    return ReceiverViewModel(nearbyTransferManager, CryptoManager()) as T
                                }
                            })
                            
                            LaunchedEffect(Unit) {
                                gestureEngine.events.collect { event ->
                                    receiverViewModel.onGestureEvent(event, gestureEngine)
                                }
                            }
                            
                            ReceiverScreen(viewModel = receiverViewModel)
                        }
                    }

                    if (false) { // TODO: Tie to build flavors or preferences in the future
                        DebugOverlay(gestureEngine)
                    }
                }
            }
        }
    }

    private fun requestPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            permissions.add(Manifest.permission.BLUETOOTH)
            permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        permissionLauncher.launch(permissions.toTypedArray())
    }

    override fun onDestroy() {
        super.onDestroy()
        gestureEngine.stopCamera()
    }
}

@Composable
fun HomeScreen(onSenderClick: () -> Unit, onReceiverClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // App Title
            Text(
                text = "GestureDrop",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Transfer files with a gesture",
                style = MaterialTheme.typography.bodyMedium,
                color = com.vishruth.gesturedrop.presentation.theme.TextSecondary
            )

            Spacer(modifier = Modifier.height(72.dp))

            // Send Button — Primary
            Button(
                onClick = onSenderClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(
                    containerColor = com.vishruth.gesturedrop.presentation.theme.PrimaryAccent
                )
            ) {
                Text(
                    "Send",
                    style = MaterialTheme.typography.labelLarge,
                    color = com.vishruth.gesturedrop.presentation.theme.DarkBackground
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Receive Button — Secondary / Outlined
            OutlinedButton(
                onClick = onReceiverClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = MaterialTheme.shapes.extraLarge,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    com.vishruth.gesturedrop.presentation.theme.BorderMedium
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground
                )
            ) {
                Text(
                    "Receive",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
fun DebugOverlay(engine: com.vishruth.gesturedrop.domain.gesture.GestureRecognitionEngine) {
    val debugInfo by engine.debugInfo.collectAsState()
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.TopStart
    ) {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = com.vishruth.gesturedrop.presentation.theme.SurfaceContainer.copy(alpha = 0.85f)
            ),
            border = androidx.compose.foundation.BorderStroke(
                0.5.dp,
                com.vishruth.gesturedrop.presentation.theme.GlassBorder
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Tracking: ${debugInfo.trackingState.name}",
                    color = com.vishruth.gesturedrop.presentation.theme.TextPrimary,
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    "Active Gesture: ${debugInfo.activeGesture?.name ?: "NONE"}",
                    color = com.vishruth.gesturedrop.presentation.theme.InfoColor,
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Grab Prob: ${(debugInfo.grabProbability * 100).toInt()}%",
                    color = if (debugInfo.grabProbability > 0.9f) com.vishruth.gesturedrop.presentation.theme.SuccessColor else com.vishruth.gesturedrop.presentation.theme.TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    "Release Prob: ${(debugInfo.releaseProbability * 100).toInt()}%",
                    color = if (debugInfo.releaseProbability > 0.9f) com.vishruth.gesturedrop.presentation.theme.SuccessColor else com.vishruth.gesturedrop.presentation.theme.TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Finger Curl: ${(debugInfo.fingerCurl * 100).toInt()}%",
                    color = com.vishruth.gesturedrop.presentation.theme.TextTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    "Cluster Density: String.format(\"%.3f\", debugInfo.tipClusterDensity)",
                    color = com.vishruth.gesturedrop.presentation.theme.TextTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    "Locked: ${debugInfo.isGestureLocked}",
                    color = if (debugInfo.isGestureLocked) com.vishruth.gesturedrop.presentation.theme.ErrorColor else com.vishruth.gesturedrop.presentation.theme.TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}