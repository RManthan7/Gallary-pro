package com.amoled.gallery.phase2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceClusteringMathTest {

    @Test
    fun cosineSimilarity_matchesIdenticalAndOrthogonalVectors() {
        val a = FaceClusteringMath.normalize(floatArrayOf(1f, 2f, 3f))
        val b = FaceClusteringMath.normalize(floatArrayOf(2f, 4f, 6f))
        val ortho = FaceClusteringMath.normalize(floatArrayOf(1f, -0.5f, 0f))

        assertEquals(1f, FaceClusteringMath.cosineSimilarity(a, b), 0.001f)
        assertEquals(0f, FaceClusteringMath.cosineSimilarity(a, ortho), 0.001f)
    }

    @Test
    fun averageVectors_preservesUnitLength() {
        val a = FaceClusteringMath.normalize(floatArrayOf(1f, 0f, 0f))
        val b = FaceClusteringMath.normalize(floatArrayOf(0f, 1f, 0f))
        val avg = FaceClusteringMath.averageVectors(a, 1, b)
        val norm = FaceClusteringMath.cosineSimilarity(avg, avg)
        assertTrue(norm in 0.99f..1.01f)
    }

    @Test
    fun consolidateClusters_separatesDistinctPeopleAndMergesCloseMatches() {
        val personA1 = FaceClusteringMath.normalize(floatArrayOf(1f, 0f, 0f, 0f))
        val personA2 = FaceClusteringMath.normalize(floatArrayOf(0.84f, 0.54f, 0f, 0f)) // cos ~0.84 -> same person
        val personB = FaceClusteringMath.normalize(floatArrayOf(0.55f, 0.83f, 0f, 0f))  // cos ~0.55 vs A1 -> separate person
        val personC = FaceClusteringMath.normalize(floatArrayOf(0f, 0f, 1f, 0f))        // orthogonal -> separate person

        val merged = FaceClusteringMath.consolidateClusters(
            listOf(
                FaceCluster("1", "Person 1", null, emptyList(), null, personA1),
                FaceCluster("2", "Person 2", null, emptyList(), null, personA2),
                FaceCluster("3", "Person 3", null, emptyList(), null, personB),
                FaceCluster("4", "Person 4", null, emptyList(), null, personC),
            )
        )
        assertEquals(3, merged.size)
    }
}
