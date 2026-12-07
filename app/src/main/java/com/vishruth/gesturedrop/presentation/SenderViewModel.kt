package com.vishruth.gesturedrop.presentation

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.nearby.connection.Payload
import com.vishruth.gesturedrop.domain.crypto.CryptoManager
import com.vishruth.gesturedrop.domain.gesture.GestureEvent
import com.vishruth.gesturedrop.domain.gesture.GestureRecognitionEngine
import com.vishruth.gesturedrop.domain.nearby.NearbyState
import com.vishruth.gesturedrop.domain.nearby.NearbyTransferManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

enum class SenderUiState {
    Idle, FileSelected, Searching, Connected, WaitingForGrab, GrabDetected, Sending, WaitingAck, Completed, Error
}

class SenderViewModel(
    private val nearbyManager: NearbyTransferManager,
    private val cryptoManager: CryptoManager
) : ViewModel() {

    companion object {
        private const val TAG = "SenderViewModel"
        private const val META_ACK_TIMEOUT_MS = 5000L
    }

    private val _uiState = MutableStateFlow(SenderUiState.Idle)
    val uiState: StateFlow<SenderUiState> = _uiState.asStateFlow()
    
    private val _selectedFileUri = MutableStateFlow<Uri?>(null)
    val selectedFileUri: StateFlow<Uri?> = _selectedFileUri.asStateFlow()

    private var peerPublicKeyReceived = false
    private var metaAckDeferred: CompletableDeferred<Boolean>? = null
    private var activePayloadId: Long? = null
    private var tempEncryptedFile: java.io.File? = null

    init {
        setupNearbyCallbacks()
    }

    private fun setupNearbyCallbacks() {
        viewModelScope.launch {
            nearbyManager.state.collect { state ->
                Log.d(TAG, "Nearby state changed to: $state, current UI: ${_uiState.value}")
                when (state) {
                    NearbyState.DISCOVERING -> {
                        if (_uiState.value == SenderUiState.FileSelected || _uiState.value == SenderUiState.Searching || _uiState.value == SenderUiState.Error) {
                            _uiState.value = SenderUiState.Searching
                        }
                    }
                    NearbyState.CONNECTED -> {
                        if (_uiState.value == SenderUiState.Searching) {
                            _uiState.value = SenderUiState.Connected
                        }
                    }
                    NearbyState.SUCCESS -> {
                        if (_uiState.value == SenderUiState.Sending && activePayloadId != null) {
                            _uiState.value = SenderUiState.WaitingAck
                        }
                    }
                    NearbyState.ERROR -> {
                        // If nearby drops into error state, propagate to UI
                        _uiState.value = SenderUiState.Error
                        metaAckDeferred?.complete(false)
                    }
                    NearbyState.IDLE -> {
                        // Handled cleanly when intentionally disconnecting
                    }
                    else -> {}
                }
            }
        }

        nearbyManager.onPayloadReceived = { payload ->
            if (payload.type == Payload.Type.BYTES) {
                val bytes = payload.asBytes()
                if (bytes != null) {
                    if (!peerPublicKeyReceived && _uiState.value == SenderUiState.Connected) {
                        try {
                            Log.d(TAG, "Received public key from peer")
                            cryptoManager.deriveSharedSecret(bytes)
                            peerPublicKeyReceived = true
                            
                            // Send our public key back
                            val myPublicKey = cryptoManager.getPublicKeyBytes()
                            val sent = nearbyManager.sendBytes(myPublicKey)
                            
                            if (sent) {
                                // Move to WaitingForGrab now that secure handshake is done
                                _uiState.value = SenderUiState.WaitingForGrab
                            } else {
                                Log.e(TAG, "Failed to send public key")
                                _uiState.value = SenderUiState.Error
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to process public key: ${e.message}")
                            _uiState.value = SenderUiState.Error
                        }
                    } else if (_uiState.value == SenderUiState.Sending || _uiState.value == SenderUiState.GrabDetected) {
                        // Check for META_ACK
                        val message = String(bytes)
                        if (message == "META_ACK") {
                            Log.d(TAG, "Received META_ACK")
                            metaAckDeferred?.complete(true)
                        }
                    } else if (_uiState.value == SenderUiState.WaitingAck) {
                        // The receiver sends an ACK byte payload when they finish decryption and verification.
                        val message = String(bytes)
                        if (message == "ACK") {
                            Log.d(TAG, "Received final ACK")
                            _uiState.value = SenderUiState.Completed
                        }
                    }
                }
            }
        }
    }

    fun selectFile(uri: Uri) {
        // Reset session state before starting a new transfer
        peerPublicKeyReceived = false
        metaAckDeferred = null
        tempEncryptedFile?.delete()
        tempEncryptedFile = null
        activePayloadId = null
        
        _selectedFileUri.value = uri
        _uiState.value = SenderUiState.FileSelected
        
        // Use the hardened transfer manager which cleans up stale endpoints automatically
        nearbyManager.startDiscovery()
    }

    fun onGestureEvent(event: GestureEvent, context: Context, gestureEngine: GestureRecognitionEngine) {
        if (_uiState.value == SenderUiState.WaitingForGrab && event == GestureEvent.GRAB_DETECTED) {
            _uiState.value = SenderUiState.GrabDetected
            startSecureTransfer(context)
        }
    }

    private fun startSecureTransfer(context: Context) {
        val uri = _selectedFileUri.value
        if (uri == null) {
            Log.e(TAG, "No file selected")
            _uiState.value = SenderUiState.Error
            return
        }
        if (!peerPublicKeyReceived) {
            Log.e(TAG, "Cannot start transfer: shared secret not established")
            _uiState.value = SenderUiState.Error
            return
        }
        
        _uiState.value = SenderUiState.Sending
        metaAckDeferred = CompletableDeferred()
        
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                // Determine file name and size
                var fileName = "unknown_file"
                var fileSize = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIndex >= 0) fileName = cursor.getString(nameIndex)
                        if (sizeIndex >= 0) fileSize = cursor.getLong(sizeIndex)
                    }
                }

                // Send metadata first (Format: META:filename:size:none)
                Log.d(TAG, "Sending metadata: META:$fileName:$fileSize:none")
                val metaString = "META:$fileName:$fileSize:none"
                val encryptedMeta = cryptoManager.encryptChunk(metaString.toByteArray())
                
                val metaSent = nearbyManager.sendBytes(encryptedMeta)
                if (!metaSent) {
                    throw IllegalStateException("Failed to enqueue metadata bytes")
                }
                
                // Wait strictly for metadata ACK from receiver
                try {
                    withTimeout(META_ACK_TIMEOUT_MS) {
                        val acked = metaAckDeferred?.await() ?: false
                        if (!acked) throw IllegalStateException("Receiver rejected metadata")
                    }
                } catch (e: TimeoutCancellationException) {
                    throw IllegalStateException("Timed out waiting for META_ACK from receiver")
                }

                Log.d(TAG, "Metadata ACK received, encrypting file...")

                // Create a temporary file in the cache directory
                val tmpDir = context.cacheDir
                val file = java.io.File(tmpDir, "encrypted_transfer_${System.currentTimeMillis()}.tmp")
                
                // Stream from content resolver to the temp file with encryption
                val inputStream = context.contentResolver.openInputStream(uri)
                val outputStream = java.io.FileOutputStream(file)
                
                if (inputStream != null) {
                    cryptoManager.encryptFile(inputStream, outputStream)
                    inputStream.close()
                } else {
                    outputStream.close()
                    throw IllegalStateException("Could not open input stream for selected file")
                }
                outputStream.close()
                
                tempEncryptedFile = file

                // Send the file payload natively via Nearby Connections
                Log.d(TAG, "Sending encrypted payload...")
                val payloadId = nearbyManager.sendFile(file)
                if (payloadId == -1L) {
                    throw IllegalStateException("Failed to enqueue file payload")
                }
                
                activePayloadId = payloadId
                
                // Do not set WaitingAck here yet; wait for NearbyState.SUCCESS from the TransferManager
                // (which happens when PayloadTransferUpdate says SUCCESS). The flow collector handles this.
                Log.d(TAG, "File enqueued for transfer, waiting for Nearby Connections to report SUCCESS")
                
            } catch (e: Exception) {
                Log.e(TAG, "Secure transfer failed: ${e.message}", e)
                _uiState.value = SenderUiState.Error
                metaAckDeferred?.complete(false)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        Log.d(TAG, "SenderViewModel cleared, cleaning up resources")
        tempEncryptedFile?.delete()
        nearbyManager.disconnect()
        nearbyManager.stopDiscovery()
    }
}
