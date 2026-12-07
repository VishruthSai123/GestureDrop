package com.vishruth.gesturedrop.domain.gesture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.sqrt

enum class TrackingState {
    NO_HAND,
    SEARCHING,
    TRACKING,
    STABLE,
    GESTURE_CANDIDATE,
    GESTURE_CONFIRMED,
    LOCKED,
    LOST
}

enum class GestureEvent {
    HAND_DETECTED,
    HAND_LOST,
    GRAB_DETECTED,
    RELEASE_DETECTED
}

data class DebugInfo(
    val trackingState: TrackingState = TrackingState.NO_HAND,
    val grabProbability: Float = 0f,
    val releaseProbability: Float = 0f,
    val isGestureLocked: Boolean = false,
    val activeGesture: GestureEvent? = null,
    val tipClusterDensity: Float = 0f,
    val fingerCurl: Float = 0f
)

class GestureRecognitionEngine(private val context: Context, private val lifecycleOwner: LifecycleOwner) {

    private var handLandmarker: HandLandmarker? = null
    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val smoother = ExponentialSmoother(alpha = 0.4f) // Smooth the landmarks

    private val _events = MutableSharedFlow<GestureEvent>(extraBufferCapacity = 10)
    val events: SharedFlow<GestureEvent> = _events.asSharedFlow()

    private val _debugInfo = MutableStateFlow(DebugInfo())
    val debugInfo: StateFlow<DebugInfo> = _debugInfo.asStateFlow()

    private var trackingState = TrackingState.NO_HAND
    private var missingFramesCount = 0
    private var trackingFramesCount = 0
    private var isRecognitionEnabled = true
    
    // Active gesture tracking
    private var activeGestureEvent: GestureEvent? = null
    private var isLocked = false

    // Temporal filter buffers (15 frames)
    private val grabHistory = mutableListOf<Float>()
    private val releaseHistory = mutableListOf<Float>()
    private val historySize = 15
    
    // Velocity tracking
    private var lastWristX = 0f
    private var lastWristY = 0f
    private var lastTimestamp = 0L

    init {
        setupHandLandmarker()
    }

    private fun setupHandLandmarker() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .build()

        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setMinHandDetectionConfidence(0.70f)
            .setMinHandPresenceConfidence(0.70f)
            .setMinTrackingConfidence(0.70f)
            .setResultListener(this::onHandLandmarkerResult)
            .setErrorListener { error ->
                error.printStackTrace()
            }
            .build()

        handLandmarker = HandLandmarker.createFromOptions(context, options)
    }

    fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

            val imageAnalyzer = ImageAnalysis.Builder()
                .setTargetResolution(Size(1280, 720))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(backgroundExecutor, ::analyzeImage)
                }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    imageAnalyzer
                )
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stopCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            cameraProviderFuture.get().unbindAll()
        }, ContextCompat.getMainExecutor(context))
    }

    fun setRecognitionEnabled(enabled: Boolean) {
        isRecognitionEnabled = enabled
        if (!enabled) {
            resetTracking()
            isLocked = true
            updateDebugInfo(isGestureLocked = true)
        }
    }

    fun unlockGesture() {
        isLocked = false
        activeGestureEvent = null
        updateDebugInfo(isGestureLocked = false, activeGesture = null)
    }

    private fun analyzeImage(imageProxy: ImageProxy) {
        val bitmap = imageProxy.toBitmap()
        val matrix = Matrix().apply {
            postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
            postScale(-1f, 1f)
        }
        val rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        val mpImage = BitmapImageBuilder(rotatedBitmap).build()
        
        handLandmarker?.detectAsync(mpImage, imageProxy.imageInfo.timestamp)
        imageProxy.close()
    }

    private fun onHandLandmarkerResult(result: HandLandmarkerResult, mpImage: com.google.mediapipe.framework.image.MPImage) {
        if (!isRecognitionEnabled) return

        if (result.landmarks().isEmpty()) {
            handleMissingHand()
            return
        }

        handleDetectedHand(result, result.timestampMs())
    }

    private fun handleMissingHand() {
        missingFramesCount++
        if (missingFramesCount > 5) {
            if (trackingState != TrackingState.NO_HAND && trackingState != TrackingState.LOST) {
                emitEvent(GestureEvent.HAND_LOST)
            }
            resetTracking()
            updateDebugInfo(trackingState = TrackingState.NO_HAND)
        }
    }

    private fun handleDetectedHand(result: HandLandmarkerResult, timestamp: Long) {
        missingFramesCount = 0
        val rawLandmarks = result.landmarks()[0]
        val smoothedLandmarks = smoother.smooth(rawLandmarks)
        
        // Velocity Tracking
        val wrist = smoothedLandmarks[0]
        val dt = if (lastTimestamp > 0) timestamp - lastTimestamp else 1L
        val dx = wrist.x() - lastWristX
        val dy = wrist.y() - lastWristY
        val velocity = sqrt(dx * dx + dy * dy) / dt.toFloat()
        
        lastWristX = wrist.x()
        lastWristY = wrist.y()
        lastTimestamp = timestamp

        // State Machine Progression
        if (trackingState == TrackingState.NO_HAND || trackingState == TrackingState.LOST) {
            trackingState = TrackingState.SEARCHING
        }

        trackingFramesCount++
        if (trackingState == TrackingState.SEARCHING && trackingFramesCount > 5) {
            trackingState = TrackingState.TRACKING
            emitEvent(GestureEvent.HAND_DETECTED)
        }
        
        if (trackingState == TrackingState.TRACKING && trackingFramesCount > 15) {
            trackingState = TrackingState.STABLE
        }

        if (isLocked) {
            trackingState = TrackingState.LOCKED
        }

        if (trackingState == TrackingState.STABLE || trackingState == TrackingState.GESTURE_CANDIDATE || trackingState == TrackingState.GESTURE_CONFIRMED) {
            evaluateGestures(smoothedLandmarks)
        } else {
            updateDebugInfo(trackingState = trackingState)
        }
    }

    private fun evaluateGestures(landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>) {
        // 1. Extract Features
        val features = FeatureExtractor.extract(landmarks)
        
        // 2. Classify Probabilities
        val probs = GestureClassifier.classify(features)
        
        // 3. Temporal Averaging (15 frames)
        grabHistory.add(probs.grabProbability)
        releaseHistory.add(probs.releaseProbability)
        
        if (grabHistory.size > historySize) grabHistory.removeAt(0)
        if (releaseHistory.size > historySize) releaseHistory.removeAt(0)
        
        val avgGrab = grabHistory.average().toFloat()
        val avgRelease = releaseHistory.average().toFloat()
        
        // 4. Hysteresis & Event Emission
        // Trigger thresholds: Grab 0.50, Release 0.92
        // Loss thresholds: Grab 0.35, Release 0.70
        
        if (activeGestureEvent == null) {
            if (avgGrab > 0.50f) {
                trackingState = TrackingState.GESTURE_CONFIRMED
                activeGestureEvent = GestureEvent.GRAB_DETECTED
                emitEvent(GestureEvent.GRAB_DETECTED)
            } else if (avgRelease > 0.92f) {
                trackingState = TrackingState.GESTURE_CONFIRMED
                activeGestureEvent = GestureEvent.RELEASE_DETECTED
                emitEvent(GestureEvent.RELEASE_DETECTED)
            } else if (avgGrab > 0.35f || avgRelease > 0.75f) {
                trackingState = TrackingState.GESTURE_CANDIDATE
            } else {
                trackingState = TrackingState.STABLE
            }
        } else {
            // Hysteresis release
            if (activeGestureEvent == GestureEvent.GRAB_DETECTED && avgGrab < 0.35f) {
                activeGestureEvent = null
                trackingState = TrackingState.STABLE
            } else if (activeGestureEvent == GestureEvent.RELEASE_DETECTED && avgRelease < 0.70f) {
                activeGestureEvent = null
                trackingState = TrackingState.STABLE
            } else {
                trackingState = TrackingState.GESTURE_CONFIRMED
            }
        }

        val avgCurl = (features.indexCurl + features.middleCurl + features.ringCurl + features.littleCurl) / 4f

        updateDebugInfo(
            trackingState = trackingState,
            grabProbability = avgGrab,
            releaseProbability = avgRelease,
            tipClusterDensity = features.tipClusterDensity,
            fingerCurl = avgCurl
        )
    }

    private fun emitEvent(event: GestureEvent) {
        _events.tryEmit(event)
        updateDebugInfo(activeGesture = event)
    }

    private fun resetTracking() {
        trackingState = TrackingState.NO_HAND
        missingFramesCount = 0
        trackingFramesCount = 0
        smoother.reset()
        grabHistory.clear()
        releaseHistory.clear()
        lastTimestamp = 0L
        activeGestureEvent = null
    }

    private fun updateDebugInfo(
        trackingState: TrackingState? = null,
        grabProbability: Float? = null,
        releaseProbability: Float? = null,
        isGestureLocked: Boolean? = null,
        activeGesture: GestureEvent? = null,
        tipClusterDensity: Float? = null,
        fingerCurl: Float? = null
    ) {
        val current = _debugInfo.value
        _debugInfo.value = current.copy(
            trackingState = trackingState ?: current.trackingState,
            grabProbability = grabProbability ?: current.grabProbability,
            releaseProbability = releaseProbability ?: current.releaseProbability,
            isGestureLocked = isGestureLocked ?: current.isGestureLocked,
            activeGesture = activeGesture ?: current.activeGesture,
            tipClusterDensity = tipClusterDensity ?: current.tipClusterDensity,
            fingerCurl = fingerCurl ?: current.fingerCurl
        )
    }
}
