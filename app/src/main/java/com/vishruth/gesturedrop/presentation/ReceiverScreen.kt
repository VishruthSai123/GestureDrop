package com.vishruth.gesturedrop.presentation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vishruth.gesturedrop.presentation.components.PulsingIndicator
import com.vishruth.gesturedrop.presentation.theme.*

@Composable
fun ReceiverScreen(
    viewModel: ReceiverViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val fileMetadata by viewModel.fileMetadata.collectAsState()
    val receivedFileUri by viewModel.receivedFileUri.collectAsState()

    val isImage = remember(fileMetadata) {
        fileMetadata?.name?.let {
            it.endsWith(".jpg", ignoreCase = true) ||
            it.endsWith(".jpeg", ignoreCase = true) ||
            it.endsWith(".png", ignoreCase = true) ||
            it.endsWith(".webp", ignoreCase = true) ||
            it.endsWith(".gif", ignoreCase = true)
        } == true
    }

    LaunchedEffect(Unit) {
        viewModel.startAdvertising()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = uiState,
            label = "receiver_state"
        ) { state ->
            when (state) {
                // ── Idle / Advertising — waiting for a sender ──
                ReceiverUiState.Idle, ReceiverUiState.Advertising -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        PulsingIndicator(color = SecondaryAccent)
                        Spacer(modifier = Modifier.height(32.dp))
                        Text(
                            text = "Waiting",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Listening for nearby transfers…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // ── Connected — handshake in progress ──
                ReceiverUiState.Connected -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        CircularProgressIndicator(
                            color = SecondaryAccent,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(32.dp))
                        Text(
                            text = "Connected",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Securing the connection…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // ── Waiting for transfer / Receiving ──
                ReceiverUiState.WaitingTransfer, ReceiverUiState.Receiving -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        if (state == ReceiverUiState.Receiving) {
                            CircularProgressIndicator(
                                color = SecondaryAccent,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(56.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .background(
                                        SecondaryAccent.copy(alpha = 0.12f),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Secure",
                                    tint = SecondaryAccent,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        Text(
                            text = if (state == ReceiverUiState.Receiving) "Receiving" else "Waiting for Sender",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        if (state == ReceiverUiState.Receiving && fileMetadata != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = fileMetadata?.name ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state == ReceiverUiState.WaitingTransfer) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "The sender hasn't initiated yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // ── Waiting for Release gesture ──
                ReceiverUiState.WaitingRelease -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        PulsingIndicator(color = SecondaryAccent)

                        Spacer(modifier = Modifier.height(32.dp))

                        Text(
                            text = "Incoming File",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (fileMetadata != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = fileMetadata?.name ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "Open your hand for 0.5s to receive",
                            style = MaterialTheme.typography.titleMedium,
                            color = SecondaryAccent,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // ── Reveal Animation ──
                ReceiverUiState.RevealAnimation -> {
                    val transition = updateTransition(targetState = true, label = "reveal_transition")

                    val orbScale by transition.animateFloat(
                        transitionSpec = { tween(durationMillis = 800, easing = FastOutSlowInEasing) },
                        label = "orb_scale"
                    ) { if (it) 20f else 1f }

                    val orbAlpha by transition.animateFloat(
                        transitionSpec = { tween(durationMillis = 1000) },
                        label = "orb_alpha"
                    ) { if (it) 0f else 1f }

                    val cardOffsetY by transition.animateFloat(
                        transitionSpec = { tween(durationMillis = 800, delayMillis = 400, easing = FastOutSlowInEasing) },
                        label = "card_offset"
                    ) { if (it) 0f else 300f }

                    val cardAlpha by transition.animateFloat(
                        transitionSpec = { tween(durationMillis = 500, delayMillis = 400) },
                        label = "card_alpha"
                    ) { if (it) 1f else 0f }

                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(1500)
                        viewModel.onRevealAnimationFinished()
                    }

                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        // Expanding portal
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .scale(orbScale)
                                .alpha(orbAlpha)
                                .background(SecondaryAccent, CircleShape)
                        )

                        // Sliding card
                        Card(
                            modifier = Modifier
                                .width(200.dp)
                                .height(240.dp)
                                .offset(y = cardOffsetY.dp)
                                .alpha(cardAlpha),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = SurfaceContainer
                            ),
                            border = BorderStroke(0.5.dp, GlassBorder)
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Success",
                                        tint = SuccessColor,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = fileMetadata?.name ?: "File",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // ── Completed ──
                ReceiverUiState.Completed -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        // Preview card
                        Card(
                            modifier = Modifier
                                .width(220.dp)
                                .height(260.dp),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = SurfaceContainer
                            ),
                            border = BorderStroke(0.5.dp, GlassBorder)
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (isImage && receivedFileUri != null) {
                                    AsyncImage(
                                        model = receivedFileUri,
                                        contentDescription = "Received Image Preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(MaterialTheme.shapes.large)
                                    )
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Success",
                                            tint = SuccessColor,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = fileMetadata?.name ?: "File",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        Text(
                            text = "Received",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "File saved successfully",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                // ── Error ──
                ReceiverUiState.Error -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .background(
                                    ErrorColor.copy(alpha = 0.12f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = "Error",
                                tint = ErrorColor,
                                modifier = Modifier.size(48.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(32.dp))

                        Text(
                            text = "Something Went Wrong",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "The transfer could not be completed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
