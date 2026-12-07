package com.vishruth.gesturedrop.domain.crypto

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

class CryptoManager {

    private var keyPair: KeyPair? = null
    private var sharedSecret: ByteArray? = null

    companion object {
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH = 128
    }

    init {
        generateKeyPair()
    }

    private fun generateKeyPair() {
        val keyPairGenerator = KeyPairGenerator.getInstance("EC")
        keyPairGenerator.initialize(256)
        keyPair = keyPairGenerator.generateKeyPair()
    }

    fun getPublicKeyBytes(): ByteArray {
        return keyPair?.public?.encoded ?: throw IllegalStateException("KeyPair not initialized")
    }

    fun deriveSharedSecret(peerPublicKeyBytes: ByteArray) {
        val keyFactory = KeyFactory.getInstance("EC")
        val x509KeySpec = X509EncodedKeySpec(peerPublicKeyBytes)
        val peerPublicKey: PublicKey = keyFactory.generatePublic(x509KeySpec)

        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(keyPair?.private)
        keyAgreement.doPhase(peerPublicKey, true)

        val rawSharedSecret = keyAgreement.generateSecret()
        
        // Use SHA-256 to derive a 256-bit AES key from the raw shared secret
        val digest = MessageDigest.getInstance("SHA-256")
        sharedSecret = digest.digest(rawSharedSecret)
    }

    fun encryptChunk(data: ByteArray): ByteArray {
        val secret = sharedSecret ?: throw IllegalStateException("Shared secret not established")
        val secretKeySpec = SecretKeySpec(secret, "AES")

        val iv = ByteArray(GCM_IV_LENGTH)
        SecureRandom().nextBytes(iv)
        val gcmParameterSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKeySpec, gcmParameterSpec)

        val encryptedData = cipher.doFinal(data)
        
        // Prepend IV to the encrypted data
        return iv + encryptedData
    }

    fun decryptChunk(encryptedDataWithIv: ByteArray): ByteArray {
        val secret = sharedSecret ?: throw IllegalStateException("Shared secret not established")
        val secretKeySpec = SecretKeySpec(secret, "AES")

        val iv = encryptedDataWithIv.copyOfRange(0, GCM_IV_LENGTH)
        val encryptedData = encryptedDataWithIv.copyOfRange(GCM_IV_LENGTH, encryptedDataWithIv.size)
        
        val gcmParameterSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKeySpec, gcmParameterSpec)

        return cipher.doFinal(encryptedData)
    }

    fun calculateSha256(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(data)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun encryptFile(inputStream: java.io.InputStream, outputStream: java.io.OutputStream) {
        val secret = sharedSecret ?: throw IllegalStateException("Shared secret not established")
        val secretKeySpec = SecretKeySpec(secret, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        
        val dataOut = java.io.DataOutputStream(outputStream)
        val buffer = ByteArray(64 * 1024) // 64KB chunks
        var bytesRead: Int
        
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val iv = ByteArray(GCM_IV_LENGTH)
            SecureRandom().nextBytes(iv)
            val gcmParameterSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.ENCRYPT_MODE, secretKeySpec, gcmParameterSpec)
            
            val encryptedChunk = cipher.doFinal(buffer, 0, bytesRead)
            
            dataOut.writeInt(encryptedChunk.size)
            dataOut.write(iv)
            dataOut.write(encryptedChunk)
        }
        dataOut.flush()
    }

    fun decryptFile(inputStream: java.io.InputStream, outputStream: java.io.OutputStream) {
        val secret = sharedSecret ?: throw IllegalStateException("Shared secret not established")
        val secretKeySpec = SecretKeySpec(secret, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        
        val dataIn = java.io.DataInputStream(inputStream)
        
        try {
            while (true) {
                // Read the length of the next encrypted chunk
                val chunkSize = dataIn.readInt()
                
                // Read the IV
                val iv = ByteArray(GCM_IV_LENGTH)
                dataIn.readFully(iv)
                
                // Read the encrypted chunk
                val encryptedChunk = ByteArray(chunkSize)
                dataIn.readFully(encryptedChunk)
                
                val gcmParameterSpec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
                cipher.init(Cipher.DECRYPT_MODE, secretKeySpec, gcmParameterSpec)
                
                val decryptedChunk = cipher.doFinal(encryptedChunk)
                outputStream.write(decryptedChunk)
            }
        } catch (e: java.io.EOFException) {
            // Reached end of file normally
        }
        outputStream.flush()
    }
}
