package com.vishruth.gesturedrop.domain.gesture

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.acos
import kotlin.math.sqrt

enum class FingerState { OPEN, CLOSED, UNKNOWN }

data class FingerAnalysis(val state: FingerState, val confidence: Float)

class ExponentialSmoother(private val alpha: Float = 0.5f) {
    private var smoothedLandmarks: MutableList<NormalizedLandmark>? = null

    fun smooth(rawLandmarks: List<NormalizedLandmark>): List<NormalizedLandmark> {
        if (smoothedLandmarks == null || smoothedLandmarks!!.size != rawLandmarks.size) {
            smoothedLandmarks = rawLandmarks.toMutableList()
            return smoothedLandmarks!!
        }

        for (i in rawLandmarks.indices) {
            val raw = rawLandmarks[i]
            val prev = smoothedLandmarks!![i]
            
            val newX = prev.x() + alpha * (raw.x() - prev.x())
            val newY = prev.y() + alpha * (raw.y() - prev.y())
            val newZ = prev.z() + alpha * (raw.z() - prev.z())
            
            smoothedLandmarks!![i] = NormalizedLandmark.create(newX, newY, newZ)
        }
        
        return smoothedLandmarks!!
    }
    
    fun reset() {
        smoothedLandmarks = null
    }
}

object Kinematics {

    private fun calculateAngle(a: NormalizedLandmark, b: NormalizedLandmark, c: NormalizedLandmark): Float {
        val baX = a.x() - b.x()
        val baY = a.y() - b.y()
        val bcX = c.x() - b.x()
        val bcY = c.y() - b.y()
        
        val dotProduct = baX * bcX + baY * bcY
        val magnitudeBa = sqrt(baX * baX + baY * baY)
        val magnitudeBc = sqrt(bcX * bcX + bcY * bcY)
        
        if (magnitudeBa == 0f || magnitudeBc == 0f) return 0f
        
        val cosAngle = (dotProduct / (magnitudeBa * magnitudeBc)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosAngle.toDouble())).toFloat()
    }

    private fun calculateDistance(a: NormalizedLandmark, b: NormalizedLandmark): Float {
        val dx = a.x() - b.x()
        val dy = a.y() - b.y()
        return sqrt(dx * dx + dy * dy)
    }

    fun analyzeFinger(
        mcp: NormalizedLandmark, 
        pip: NormalizedLandmark, 
        dip: NormalizedLandmark, 
        tip: NormalizedLandmark,
        wrist: NormalizedLandmark,
        isThumb: Boolean = false
    ): FingerAnalysis {
        
        if (isThumb) {
            // mcp arg = CMC(1), pip arg = MCP(2), dip arg = IP(3), tip arg = Tip(4)
            return analyzeThumb(tip, wrist, dip) // dip is IP(3)
        }

        val tipToWrist = calculateDistance(tip, wrist)
        val pipToWrist = calculateDistance(pip, wrist)
        
        // A robust heuristic for closed fingers is that the tip curls inward towards the palm,
        // making it closer to the wrist than the PIP joint.
        
        val state: FingerState
        var confidence = 0f

        // OPEN: Tip is significantly further from wrist than PIP
        if (tipToWrist > pipToWrist * 1.2f) {
            state = FingerState.OPEN
            confidence = ((tipToWrist / pipToWrist - 1.2f) / 0.4f).coerceIn(0f, 1f)
        } 
        // CLOSED: Tip is curled in, closer to wrist than PIP
        else if (tipToWrist < pipToWrist * 1.0f) {
            state = FingerState.CLOSED
            confidence = ((1.0f - tipToWrist / pipToWrist) / 0.3f).coerceIn(0f, 1f)
        } else {
            state = FingerState.UNKNOWN
        }

        return FingerAnalysis(state, confidence)
    }

    private fun analyzeThumb(tip: NormalizedLandmark, wrist: NormalizedLandmark, ip: NormalizedLandmark): FingerAnalysis {
        val tipToWrist = calculateDistance(tip, wrist)
        val ipToWrist = calculateDistance(ip, wrist)
        
        // Thumb folds laterally, so distance to wrist doesn't shrink as drastically as other fingers.
        // But when open, tipToWrist is much larger than ipToWrist.
        // When closed, tipToWrist is similar or slightly smaller than ipToWrist.
        
        if (tipToWrist <= ipToWrist * 1.05f) {
            // Thumb folded in
            val conf = ((ipToWrist * 1.05f - tipToWrist) / (ipToWrist * 0.2f)).coerceIn(0f, 1f)
            return FingerAnalysis(FingerState.CLOSED, conf)
        } else if (tipToWrist > ipToWrist * 1.15f) {
            // Thumb extended out
            val conf = ((tipToWrist - ipToWrist * 1.15f) / (ipToWrist * 0.3f)).coerceIn(0f, 1f)
            return FingerAnalysis(FingerState.OPEN, conf)
        }
        
        return FingerAnalysis(FingerState.UNKNOWN, 0f)
    }
}
