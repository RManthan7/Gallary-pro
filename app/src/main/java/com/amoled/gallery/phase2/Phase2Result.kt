package com.amoled.gallery.phase2

/**
 * Shared contract result type for optional Phase 2 on-device ML capabilities.
 * Keeps Phase 1 lightweight while guaranteeing clean API boundaries.
 */
sealed interface Phase2Result<out T> {
    data class Success<T>(val value: T) : Phase2Result<T>
    data class NotImplemented(
        val featureName: String,
        val detail: String = "$featureName is scheduled for Phase 2 on-device ML integration."
    ) : Phase2Result<Nothing>
    data class Unavailable(val reason: String) : Phase2Result<Nothing>
}
