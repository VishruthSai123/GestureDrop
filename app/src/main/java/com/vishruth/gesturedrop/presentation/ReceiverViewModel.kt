package com.vishruth.gesturedrop.presentation

import android.content.Context
import android.os.Environment
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.vishruth.gesturedrop.domain.crypto.CryptoManager
import com.vishruth.gesturedrop.domain.gesture.GestureEvent
import com.vishruth.gesturedrop.domain.gesture.GestureRecognitionEngine
import com.vishruth.gesturedrop.domain.nearby.NearbyState
import com.vishruth.gesturedrop.domain.nearby.NearbyTransferManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

enum class ReceiverUiState {
    Idle, Advertising, Connected, WaitingTransfer, Receiving, WaitingRelease, RevealAnimation, Completed, Error
}

data class FileMetadata(val name: String, val size: Long, val checksum: String)

class ReceiverViewModel(
    private val nearbyManager: NearbyTransferManager,
    private val cryptoManager: CryptoManager
) : ViewModel() {

    companion object {
        private const val TAG = "ReceiverViewModel"
        private const val TRANSFER_TIMEOUT_MS = 60000L // 60 seconds
    }

    private val _uiState = MutableStateFlow(ReceiverUiState.Idle)
    val uiState: StateFlow<ReceiverUiState> = _uiState.asStateFlow()

    private val _fileMetadata = MutableStateFlow<FileMetadata?>(null)
    val fileMetadata: StateFlow<FileMetadata?> = _fileMetadata.asStateFlow()

    private val _receivedFileUri = MutableStateFlow<String?>(null)
    val receivedFileUri: StateFlow<String?> = _receivedFileUri.asStateFlow()

    private var sharedSecretEstablished = false
    private var streamTransferDeferred: CompletableDeferred<Boolean>? = null
    private var tempFile: File? = null

    init {
        setupNearbyCallbacks()
    }

    private fun setupNearbyCallbacks() {
        viewModelScope.launch {
            nearbyManager.state.collect { state ->
                Log.d(TAG, "Nearby state changed to: $state, current UI: ${_uiState.value}")
                when (state) {
                    NearbyState.CONNECTED -> {
                        _uiState.value = ReceiverUiState.Connected
                        // Send our public key immediately upon connection
                        try {
                            val myPublicKey = cryptoManager.getPublicKeyBytes()
                            Log.d(TAG, "Sending public key to sender")
                            val sent = nearbyManager.sendBytes(myPublicKey)
                            if (!sent) {
                                Log.e(TAG, "Failed to send public key")
                                _uiState.value = ReceiverUiState.Error
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to prepare public key: ${e.message}")
                            _uiState.value = ReceiverUiState.Error
                        }
                    }
                    NearbyState.ERROR -> {
                        _uiState.value = ReceiverUiState.Error
                        streamTransferDeferred?.complete(false)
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
                    if (!sharedSecretEstablished && _uiState.value == ReceiverUiState.Connected) {
                        try {
                            Log.d(TAG, "Received public key from sender")
                            cryptoManager.deriveSharedSecret(bytes)
                            sharedSecretEstablished = true
                            _uiState.value = ReceiverUiState.WaitingTransfer
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to derive shared secret: ${e.message}")
                            _uiState.value = ReceiverUiState.Error
                        }
                    } else if (sharedSecretEstablished && _uiState.value == ReceiverUiState.WaitingTransfer) {
                        // Attempt to decrypt as metadata
                        try {
                            val decrypted = cryptoManager.decryptChunk(bytes)
                            val metaString = String(decrypted)
                            if (metaString.startsWith("META:")) {
                                val parts = metaString.split(":")
                                if (parts.size >= 4) {
                                    val name = parts[1]
                                    val size = parts[2].toLongOrNull() ?: 0L
                                    val checksum = parts[3]
                                    
                                    Log.d(TAG, "Parsed metadata: $name, $size bytes")
                                    _fileMetadata.value = FileMetadata(name, size, checksum)
                                    
                                    // Send META_ACK to unblock sender
                                    Log.d(TAG, "Sending META_ACK")
                                    nearbyManager.sendBytes("META_ACK".toByteArray())
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to parse metadata: ${e.message}", e)
                            _uiState.value = ReceiverUiState.Error
                        }
                    }
                }
            } else if (payload.type == Payload.Type.STREAM) {
                Log.d(TAG, "Incoming stream payload detected")
                _uiState.value = ReceiverUiState.Receiving
                streamTransferDeferred = CompletableDeferred()
                
                val stream = payload.asStream()?.asInputStream()
                if (stream != null) {
                    viewModelScope.launch {
                        processIncomingStream(stream)
                    }
                } else {
                    Log.e(TAG, "Stream payload has null InputStream")
                    _uiState.value = ReceiverUiState.Error
                }
            }
        }
        
        nearbyManager.onPayloadTransferUpdate = { update ->
            // In stream payloads, SUCCESS means the stream was fully written by the sender,
            // but we still need to finish reading it on our side.
            if (update.status == PayloadTransferUpdate.Status.FAILURE || 
                update.status == PayloadTransferUpdate.Status.CANCELED) {
                Log.e(TAG, "Payload transfer failed or canceled mid-stream")
                streamTransferDeferred?.complete(false)
                _uiState.value = ReceiverUiState.Error
            }
        }
    }

    fun startAdvertising() {
        // Reset session state
        sharedSecretEstablished = false
        streamTransferDeferred = null
        tempFile?.delete()
        tempFile = null
        _fileMetadata.value = null
        _receivedFileUri.value = null
        
        _uiState.value = ReceiverUiState.Advertising
        nearbyManager.startAdvertising("Receiver")
    }

    fun onGestureEvent(event: GestureEvent, gestureEngine: GestureRecognitionEngine) {
        if (event == GestureEvent.RELEASE_DETECTED) {
            if (_uiState.value == ReceiverUiState.WaitingRelease) {
                Log.d(TAG, "Release detected, starting reveal animation")
                _uiState.value = ReceiverUiState.RevealAnimation
            }
        }
    }

    fun onRevealAnimationFinished() {
        if (_uiState.value == ReceiverUiState.RevealAnimation) {
            Log.d(TAG, "Reveal animation finished, finalizing transfer")
            viewModelScope.launch {
                finalizeTransfer()
            }
        }
    }

    private suspend fun processIncomingStream(inputStream: java.io.InputStream) {
        withContext(Dispatchers.IO) {
            try {
                // Write stream to a temporary .tmp file chunk by chunk to avoid OOM
                val context = nearbyManager.context
                val tmpDir = context.cacheDir
                val file = java.io.File(tmpDir, "transfer_${System.currentTimeMillis()}.tmp")
                
                val outputStream = java.io.FileOutputStream(file)
                val buffer = ByteArray(64 * 1024) // 64KB buffer
                var bytesRead: Int
                
                Log.d(TAG, "Reading incoming stream into ${file.name}")
                while (true) {
                    try {
                        bytesRead = inputStream.read(buffer)
                        if (bytesRead == -1) break
                        outputStream.write(buffer, 0, bytesRead)
                    } catch (e: IOException) {
                        // This commonly happens if the sender disconnects mid-transfer
                        throw IOException("Stream read failed mid-transfer: ${e.message}", e)
                    }
                }
                
                outputStream.flush()
                outputStream.close()
                inputStream.close()
                
                tempFile = file
                Log.d(TAG, "Stream read complete. Saved ${file.length()} bytes to temp file")
                
                // Move UI to WaitingRelease so user can gesture
                if (_uiState.value != ReceiverUiState.Error) {
                    _uiState.value = ReceiverUiState.WaitingRelease
                }
                
                streamTransferDeferred?.complete(true)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing incoming stream: ${e.message}", e)
                tempFile?.delete()
                tempFile = null
                streamTransferDeferred?.complete(false)
                _uiState.value = ReceiverUiState.Error
            }
        }
    }
    
    private suspend fun finalizeTransfer() {
        withContext(Dispatchers.IO) {
            try {
                // Wait for the background Nearby Connections transfer to complete before decrypting
                Log.d(TAG, "Waiting for stream transfer to complete...")
                val streamSuccess = try {
                    withTimeout(TRANSFER_TIMEOUT_MS) {
                        streamTransferDeferred?.await() ?: false
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.e(TAG, "Timed out waiting for stream transfer to complete")
                    false
                }
                
                if (!streamSuccess) {
                    throw IllegalStateException("Stream transfer did not complete successfully")
                }

                val file = tempFile ?: throw IllegalStateException("Temp file is null")
                val meta = _fileMetadata.value ?: throw IllegalStateException("Metadata is null")
                
                Log.d(TAG, "Decrypting and saving file: ${meta.name}")
                
                // Determine mime type
                val extension = meta.name.substringAfterLast('.', "")
                val mimeType = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
                val isMedia = mimeType.startsWith("image/") || mimeType.startsWith("video/")
                
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val resolver = nearbyManager.context.contentResolver
                    val contentValues = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, meta.name)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        val folder = if (isMedia) android.os.Environment.DIRECTORY_PICTURES else android.os.Environment.DIRECTORY_DOWNLOADS
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "$folder/GestureDrop")
                    }
                    
                    val collection = if (mimeType.startsWith("image/")) android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI 
                                    else if (mimeType.startsWith("video/")) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI 
                                    else android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                                    
                    val uri = resolver.insert(collection, contentValues) ?: throw IllegalStateException("Could not create MediaStore entry")
                    val outputStream = resolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open MediaStore stream")
                    
                    val inputStream = java.io.FileInputStream(file)
                    cryptoManager.decryptFile(inputStream, outputStream)
                    
                    inputStream.close()
                    outputStream.close()
                    
                    Log.d(TAG, "File saved to MediaStore: $uri")
                    _receivedFileUri.value = uri.toString()
                } else {
                    val publicDir = if (isMedia) android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES) 
                                    else android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    val appDir = java.io.File(publicDir, "GestureDrop")
                    appDir.mkdirs()
                    val outputFile = java.io.File(appDir, meta.name)
                    
                    val outputStream = java.io.FileOutputStream(outputFile)
                    val inputStream = java.io.FileInputStream(file)
                    cryptoManager.decryptFile(inputStream, outputStream)
                    
                    inputStream.close()
                    outputStream.close()
                    
                    Log.d(TAG, "File saved to legacy storage: ${outputFile.absolutePath}")
                    _receivedFileUri.value = android.net.Uri.fromFile(outputFile).toString()
                }
                
                // Cleanup temp
                file.delete()
                
                // Send ACK to sender
                Log.d(TAG, "Sending final ACK to sender")
                nearbyManager.sendBytes("ACK".toByteArray())
                
                _uiState.value = ReceiverUiState.Completed
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to finalize transfer: ${e.message}", e)
                _uiState.value = ReceiverUiState.Error
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        Log.d(TAG, "ReceiverViewModel cleared, cleaning up resources")
        tempFile?.delete()
        nearbyManager.disconnect()
        nearbyManager.stopAdvertising()
    }
}
