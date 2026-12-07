package com.vishruth.gesturedrop.domain.gesture

data class GestureProbabilities(
    val grabProbability: Float,
    val releaseProbability: Float
)

object GestureClassifier {
    
    fun classify(features: HandFeatures): GestureProbabilities {
        // --- Grab Probability Logic ---
        // A solid grab involves:
        // 1. High finger curls (Index, Middle, Ring, Little)
        // 2. Thumb folding in (high thumb curl) OR touching other fingers (low thumbToIndexTip)
        // 3. Compact bounding box area
        // 4. Tight tip cluster density
        
        val avgCurl = (features.indexCurl + features.middleCurl + features.ringCurl + features.littleCurl) / 4f
        val thumbOppositionScore = (1.0f - features.thumbToIndexTip).coerceIn(0f, 1f)
        val thumbScore = maxOf(features.thumbCurl, thumbOppositionScore)
        
        // Lower cluster density means tips are grouped tightly together (fist)
        // Usually, when open, cluster density is around 0.5 - 0.7. When closed, it's < 0.2
        val densityScore = ((0.5f - features.tipClusterDensity) / 0.3f).coerceIn(0f, 1f)
        
        // Bounding box area drops significantly when making a fist.
        // Open hand area ~ 1.5 - 2.5. Fist area ~ 0.5 - 1.0.
        val compactnessScore = ((1.5f - features.boundingBoxArea) / 0.7f).coerceIn(0f, 1f)
        
        // Weighting the probabilities:
        // Finger curl is the strongest indicator (40%)
        // Density is very strong (30%)
        // Compactness is a great secondary check (20%)
        // Thumb score rounds it out (10%)
        
        val grabProbability = (avgCurl * 0.40f) + (densityScore * 0.30f) + (compactnessScore * 0.20f) + (thumbScore * 0.10f)


        // --- Release Probability Logic ---
        // A solid release (open palm) involves:
        // 1. Zero/very low finger curls
        // 2. High bounding box area
        // 3. High tip cluster density (fingers spread apart)
        // 4. Thumb extended
        
        val extensionScore = 1.0f - avgCurl
        val thumbExtensionScore = 1.0f - features.thumbCurl
        
        val expansionScore = ((features.boundingBoxArea - 1.2f) / 1.0f).coerceIn(0f, 1f)
        val spreadScore = ((features.tipClusterDensity - 0.3f) / 0.3f).coerceIn(0f, 1f)
        
        // Weighting:
        // Extension is the primary indicator (40%)
        // Expansion (30%)
        // Spread (20%)
        // Thumb (10%)
        
        val releaseProbability = (extensionScore * 0.40f) + (expansionScore * 0.30f) + (spreadScore * 0.20f) + (thumbExtensionScore * 0.10f)
        
        return GestureProbabilities(
            grabProbability = grabProbability.coerceIn(0f, 1f),
            releaseProbability = releaseProbability.coerceIn(0f, 1f)
        )
    }
}
