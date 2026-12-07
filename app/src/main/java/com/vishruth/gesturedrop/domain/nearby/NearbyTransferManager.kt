package com.vishruth.gesturedrop.domain.nearby

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NearbyState {
    IDLE,
    ADVERTISING,
    DISCOVERING,
    ENDPOINT_FOUND,
    CONNECTING,
    CONNECTED,
    TRANSFERRING,
    SUCCESS,
    ERROR
}

class NearbyTransferManager(val context: Context) {

    companion object {
        private const val TAG = "NearbyTransfer"
        private const val MAX_RETRY_ATTEMPTS = 3
        private val RETRY_DELAYS_MS = longArrayOf(500, 1500, 3000)
    }

    private val connectionsClient: ConnectionsClient = Nearby.getConnectionsClient(context)
    private val STRATEGY = Strategy.P2P_POINT_TO_POINT
    private val SERVICE_ID = "com.vishruth.gesturedrop"

    private val _state = MutableStateFlow(NearbyState.IDLE)
    val state: StateFlow<NearbyState> = _state.asStateFlow()

    private var connectedEndpointId: String? = null

    // Callbacks for payloads
    var onPayloadReceived: ((Payload) -> Unit)? = null
    var onPayloadTransferUpdate: ((PayloadTransferUpdate) -> Unit)? = null

    // Track active payload IDs for failure correlation
    private val activePayloadIds = mutableSetOf<Long>()

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            Log.d(TAG, "Payload received: type=${payload.type}, id=${payload.id}, from=$endpointId")
            activePayloadIds.add(payload.id)
            onPayloadReceived?.invoke(payload)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            when (update.status) {
                PayloadTransferUpdate.Status.IN_PROGRESS -> {
                    _state.value = NearbyState.TRANSFERRING
                }
                PayloadTransferUpdate.Status.SUCCESS -> {
                    Log.d(TAG, "Payload transfer SUCCESS: id=${update.payloadId}, bytes=${update.totalBytes}")
                    activePayloadIds.remove(update.payloadId)
                    _state.value = NearbyState.SUCCESS
                }
                PayloadTransferUpdate.Status.FAILURE -> {
                    Log.e(TAG, "Payload transfer FAILURE: id=${update.payloadId}")
                    activePayloadIds.remove(update.payloadId)
                    _state.value = NearbyState.ERROR
                }
                PayloadTransferUpdate.Status.CANCELED -> {
                    Log.w(TAG, "Payload transfer CANCELED: id=${update.payloadId}")
                    activePayloadIds.remove(update.payloadId)
                    _state.value = NearbyState.ERROR
                }
            }
            onPayloadTransferUpdate?.invoke(update)
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            Log.d(TAG, "Connection initiated with $endpointId (name=${info.endpointName})")
            _state.value = NearbyState.CONNECTING
            // Automatically accept connection for this app
            connectionsClient.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to accept connection: ${e.message}")
                    _state.value = NearbyState.ERROR
                }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                Log.d(TAG, "Connection SUCCESS with $endpointId")
                connectedEndpointId = endpointId
                _state.value = NearbyState.CONNECTED
                // Stop advertising/discovery to free BT resources
                connectionsClient.stopAdvertising()
                connectionsClient.stopDiscovery()
            } else {
                Log.e(TAG, "Connection FAILED with $endpointId: status=${result.status.statusCode}")
                _state.value = NearbyState.ERROR
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.w(TAG, "Disconnected from $endpointId (current state=${_state.value})")
            if (connectedEndpointId == endpointId) {
                connectedEndpointId = null
                // If we were mid-transfer or connected, this is an error
                val currentState = _state.value
                if (currentState == NearbyState.TRANSFERRING ||
                    currentState == NearbyState.CONNECTED ||
                    currentState == NearbyState.SUCCESS) {
                    _state.value = NearbyState.ERROR
                } else {
                    _state.value = NearbyState.IDLE
                }
            }
        }
    }

    /**
     * Tear down all Nearby Connections resources (advertising, discovery, active connections).
     * Must be called before starting a new advertising/discovery session.
     */
    private fun stopAllEndpoints() {
        Log.d(TAG, "stopAllEndpoints()")
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectedEndpointId?.let { endpointId ->
            connectionsClient.disconnectFromEndpoint(endpointId)
        }
        connectedEndpointId = null
        activePayloadIds.clear()
    }

    /**
     * Reset all state for a fresh session. Call this before navigating to sender/receiver.
     */
    fun resetForNewSession() {
        Log.d(TAG, "resetForNewSession()")
        stopAllEndpoints()
        _state.value = NearbyState.IDLE
        onPayloadReceived = null
        onPayloadTransferUpdate = null
    }

    fun startAdvertising(endpointName: String, attempt: Int = 1) {
        if (attempt == 1) {
            // Clean up any stale resources before starting fresh
            stopAllEndpoints()
        }

        val advertisingOptions = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        _state.value = NearbyState.ADVERTISING
        Log.d(TAG, "startAdvertising(name=$endpointName, attempt=$attempt)")

        connectionsClient.startAdvertising(
            endpointName, SERVICE_ID, connectionLifecycleCallback, advertisingOptions
        ).addOnSuccessListener {
            Log.d(TAG, "Advertising started successfully")
        }.addOnFailureListener { e ->
            Log.e(TAG, "startAdvertising FAILED (attempt $attempt): ${e.message}")
            if (attempt < MAX_RETRY_ATTEMPTS) {
                // Retry with exponential backoff
                val delayMs = RETRY_DELAYS_MS[attempt - 1]
                Log.d(TAG, "Retrying startAdvertising in ${delayMs}ms...")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (_state.value == NearbyState.ADVERTISING || _state.value == NearbyState.ERROR) {
                        startAdvertising(endpointName, attempt + 1)
                    }
                }, delayMs)
            } else {
                Log.e(TAG, "startAdvertising EXHAUSTED all $MAX_RETRY_ATTEMPTS attempts")
                _state.value = NearbyState.ERROR
            }
        }
    }

    fun stopAdvertising() {
        Log.d(TAG, "stopAdvertising()")
        connectionsClient.stopAdvertising()
        if (_state.value == NearbyState.ADVERTISING) {
            _state.value = NearbyState.IDLE
        }
    }

    fun startDiscovery(attempt: Int = 1) {
        if (attempt == 1) {
            // Clean up any stale resources before starting fresh
            stopAllEndpoints()
        }

        val discoveryOptions = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        _state.value = NearbyState.DISCOVERING
        Log.d(TAG, "startDiscovery(attempt=$attempt)")

        connectionsClient.startDiscovery(
            SERVICE_ID,
            object : EndpointDiscoveryCallback() {
                override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                    Log.d(TAG, "Endpoint found: $endpointId (name=${info.endpointName})")
                    _state.value = NearbyState.ENDPOINT_FOUND
                    // Auto connect to first found endpoint
                    connectionsClient.requestConnection(
                        "Sender", endpointId, connectionLifecycleCallback
                    ).addOnFailureListener { e ->
                        Log.e(TAG, "requestConnection FAILED: ${e.message}")
                        _state.value = NearbyState.ERROR
                    }
                }

                override fun onEndpointLost(endpointId: String) {
                    Log.w(TAG, "Endpoint lost: $endpointId")
                    // If we haven't connected yet, keep discovering
                    if (connectedEndpointId == null && _state.value == NearbyState.ENDPOINT_FOUND) {
                        _state.value = NearbyState.DISCOVERING
                    }
                }
            },
            discoveryOptions
        ).addOnSuccessListener {
            Log.d(TAG, "Discovery started successfully")
        }.addOnFailureListener { e ->
            Log.e(TAG, "startDiscovery FAILED (attempt $attempt): ${e.message}")
            if (attempt < MAX_RETRY_ATTEMPTS) {
                val delayMs = RETRY_DELAYS_MS[attempt - 1]
                Log.d(TAG, "Retrying startDiscovery in ${delayMs}ms...")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (_state.value == NearbyState.DISCOVERING || _state.value == NearbyState.ERROR) {
                        startDiscovery(attempt + 1)
                    }
                }, delayMs)
            } else {
                Log.e(TAG, "startDiscovery EXHAUSTED all $MAX_RETRY_ATTEMPTS attempts")
                _state.value = NearbyState.ERROR
            }
        }
    }

    fun stopDiscovery() {
        Log.d(TAG, "stopDiscovery()")
        connectionsClient.stopDiscovery()
        if (_state.value == NearbyState.DISCOVERING) {
            _state.value = NearbyState.IDLE
        }
    }

    fun sendBytes(data: ByteArray): Boolean {
        val endpointId = connectedEndpointId
        if (endpointId == null) {
            Log.e(TAG, "sendBytes: No connected endpoint!")
            return false
        }
        Log.d(TAG, "sendBytes: ${data.size} bytes to $endpointId")
        connectionsClient.sendPayload(endpointId, Payload.fromBytes(data))
            .addOnFailureListener { e ->
                Log.e(TAG, "sendBytes FAILED: ${e.message}")
                _state.value = NearbyState.ERROR
            }
        return true
    }

    fun sendFile(file: java.io.File): Long {
        val endpointId = connectedEndpointId
        if (endpointId == null) {
            Log.e(TAG, "sendFile: No connected endpoint!")
            return -1L
        }
        // Use Payload.fromStream to avoid Android 10+ scoped storage/UID permission
        // issues where Play Services cannot read the app's cache directory.
        val inputStream = java.io.FileInputStream(file)
        val payload = Payload.fromStream(inputStream)
        Log.d(TAG, "sendFile: ${file.name} (${file.length()} bytes), payloadId=${payload.id}")
        activePayloadIds.add(payload.id)
        connectionsClient.sendPayload(endpointId, payload)
            .addOnFailureListener { e ->
                Log.e(TAG, "sendFile FAILED: ${e.message}")
                activePayloadIds.remove(payload.id)
                _state.value = NearbyState.ERROR
            }
        return payload.id
    }

    fun isConnected(): Boolean = connectedEndpointId != null

    fun disconnect() {
        Log.d(TAG, "disconnect()")
        connectedEndpointId?.let { endpointId ->
            connectionsClient.disconnectFromEndpoint(endpointId)
            connectedEndpointId = null
        }
        _state.value = NearbyState.IDLE
    }
}
