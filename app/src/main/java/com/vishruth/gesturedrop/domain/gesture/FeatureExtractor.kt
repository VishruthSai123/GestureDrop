package com.vishruth.gesturedrop.domain.gesture

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class HandFeatures(
    val palmSize: Float,
    val boundingBoxArea: Float,
    val boundingBoxAspectRatio: Float,
    val tipClusterDensity: Float,
    
    // 0.0 means fully extended, 1.0 means fully curled (touching palm)
    val thumbCurl: Float,
    val indexCurl: Float,
    val middleCurl: Float,
    val ringCurl: Float,
    val littleCurl: Float,
    
    // Distance from thumb tip to other finger tips normalized by palm size
    val thumbToIndexTip: Float,
    val thumbToMiddleTip: Float
)

object FeatureExtractor {

    private fun distance(a: NormalizedLandmark, b: NormalizedLandmark): Float {
        val dx = a.x() - b.x()
        val dy = a.y() - b.y()
        val dz = a.z() - b.z()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun extract(landmarks: List<NormalizedLandmark>): HandFeatures {
        val wrist = landmarks[0]
        val middleMcp = landmarks[9]
        
        // 1. Palm Size (Reference for normalization)
        val palmSize = distance(wrist, middleMcp).coerceAtLeast(0.0001f)
        
        // 2. Bounding Box Area and Aspect Ratio
        var minX = Float.MAX_VALUE; var maxX = Float.MIN_VALUE
        var minY = Float.MAX_VALUE; var maxY = Float.MIN_VALUE
        
        for (lm in landmarks) {
            minX = min(minX, lm.x())
            maxX = max(maxX, lm.x())
            minY = min(minY, lm.y())
            maxY = max(maxY, lm.y())
        }
        val width = (maxX - minX).coerceAtLeast(0.0001f)
        val height = (maxY - minY).coerceAtLeast(0.0001f)
        val boundingBoxArea = (width * height) / (palmSize * palmSize) // Normalized
        val boundingBoxAspectRatio = max(width / height, height / width)
        
        // 3. Tip Cluster Density (Standard deviation of tip positions)
        val tips = listOf(landmarks[4], landmarks[8], landmarks[12], landmarks[16], landmarks[20])
        val avgX = tips.map { it.x() }.average().toFloat()
        val avgY = tips.map { it.y() }.average().toFloat()
        val avgZ = tips.map { it.z() }.average().toFloat()
        
        var variance = 0f
        for (tip in tips) {
            val dx = tip.x() - avgX
            val dy = tip.y() - avgY
            val dz = tip.z() - avgZ
            variance += dx * dx + dy * dy + dz * dz
        }
        val tipClusterDensity = (sqrt(variance / tips.size)) / palmSize
        
        // 4. Finger Curls
        // Curl is calculated as: 1.0 - (tipToWrist / maxFingerReach)
        // Max finger reach is approximated using MCP to Wrist + finger length, but simpler:
        // we use pipToWrist as a baseline. If tip is closer to wrist than PIP, curl is high.
        
        val indexCurl = calculateCurl(landmarks[5], landmarks[6], landmarks[8], wrist, palmSize)
        val middleCurl = calculateCurl(landmarks[9], landmarks[10], landmarks[12], wrist, palmSize)
        val ringCurl = calculateCurl(landmarks[13], landmarks[14], landmarks[16], wrist, palmSize)
        val littleCurl = calculateCurl(landmarks[17], landmarks[18], landmarks[20], wrist, palmSize)
        
        // Thumb curl is unique since it folds laterally
        val thumbCurl = calculateThumbCurl(landmarks[1], landmarks[3], landmarks[4], wrist, palmSize)
        
        // 5. Thumb opposition
        val thumbToIndexTip = distance(landmarks[4], landmarks[8]) / palmSize
        val thumbToMiddleTip = distance(landmarks[4], landmarks[12]) / palmSize

        return HandFeatures(
            palmSize = palmSize,
            boundingBoxArea = boundingBoxArea,
            boundingBoxAspectRatio = boundingBoxAspectRatio,
            tipClusterDensity = tipClusterDensity,
            thumbCurl = thumbCurl,
            indexCurl = indexCurl,
            middleCurl = middleCurl,
            ringCurl = ringCurl,
            littleCurl = littleCurl,
            thumbToIndexTip = thumbToIndexTip,
            thumbToMiddleTip = thumbToMiddleTip
        )
    }
    
    private fun calculateCurl(
        mcp: NormalizedLandmark, 
        pip: NormalizedLandmark, 
        tip: NormalizedLandmark, 
        wrist: NormalizedLandmark,
        palmSize: Float
    ): Float {
        val tipToWrist = distance(tip, wrist)
        val pipToWrist = distance(pip, wrist)
        
        // Ratio of tipToWrist / pipToWrist. 
        // When fully extended, tipToWrist is much larger (e.g. 1.8x pipToWrist).
        // When fully closed (fist), tipToWrist is smaller than pipToWrist (e.g. 0.8x pipToWrist).
        val ratio = tipToWrist / pipToWrist.coerceAtLeast(0.0001f)
        
        // Map ratio to 0.0 (Open) to 1.0 (Closed)
        // Ratio > 1.3 -> 0.0 (Open)
        // Ratio < 0.9 -> 1.0 (Closed)
        return ((1.3f - ratio) / (1.3f - 0.9f)).coerceIn(0f, 1f)
    }
    
    private fun calculateThumbCurl(
        cmc: NormalizedLandmark,
        ip: NormalizedLandmark,
        tip: NormalizedLandmark,
        wrist: NormalizedLandmark,
        palmSize: Float
    ): Float {
        val tipToWrist = distance(tip, wrist)
        val ipToWrist = distance(ip, wrist)
        
        val ratio = tipToWrist / ipToWrist.coerceAtLeast(0.0001f)
        
        // Thumb closed (folded across palm): ratio < 1.0
        // Thumb open (extended): ratio > 1.3
        return ((1.3f - ratio) / (1.3f - 1.0f)).coerceIn(0f, 1f)
    }
}
