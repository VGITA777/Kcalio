package com.kcalio.app.ui.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeroWavyProgressRingTest {

    @Test
    fun shouldAnimateHeroWave_requiresAllPerformanceAndVisibilityGates() {
        assertTrue(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = true,
                isLifecycleResumed = true,
                isScrollInProgress = false,
                isForegroundActive = true,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = false,
                isVisibleOnScreen = true,
                isLifecycleResumed = true,
                isScrollInProgress = false,
                isForegroundActive = true,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = false,
                isLifecycleResumed = true,
                isScrollInProgress = false,
                isForegroundActive = true,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = true,
                isLifecycleResumed = false,
                isScrollInProgress = false,
                isForegroundActive = true,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = true,
                isLifecycleResumed = true,
                isScrollInProgress = true,
                isForegroundActive = true,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = true,
                isLifecycleResumed = true,
                isScrollInProgress = false,
                isForegroundActive = false,
                systemAnimationsEnabled = true,
            ),
        )
        assertFalse(
            shouldAnimateHeroWave(
                hasActiveProgress = true,
                isVisibleOnScreen = true,
                isLifecycleResumed = true,
                isScrollInProgress = false,
                isForegroundActive = true,
                systemAnimationsEnabled = false,
            ),
        )
    }

    @Test
    fun computeHeroWaveVertexCount_scalesWithCircumferenceAndEnforcesMinimum() {
        // 92dp ring at 1px/dp -> radius = 44, circumference ≈ 276.46, wavelength 15 -> 18 vertices
        assertEquals(
            18,
            computeHeroWaveVertexCount(
                minDimensionPx = 92f,
                strokeWidthPx = 4f,
                wavelengthPx = 15f,
            ),
        )
        assertEquals(
            5,
            computeHeroWaveVertexCount(
                minDimensionPx = 10f,
                strokeWidthPx = 4f,
                wavelengthPx = 15f,
            ),
        )
        assertEquals(
            5,
            computeHeroWaveVertexCount(
                minDimensionPx = 0f,
                strokeWidthPx = 4f,
                wavelengthPx = 15f,
            ),
        )
    }

    @Test
    fun advanceHeroWavePhase_wrapsSmoothlyAndClampsLargeStallDeltas() {
        // 50ms at 100 px/s on 200 px circumference -> +0.025 phase
        val next = advanceHeroWavePhase(
            currentPhase = 0.5f,
            deltaNanos = 50_000_000L,
            waveSpeedPxPerSec = 100f,
            circumferencePx = 200f,
        )
        assertEquals(0.525f, next, 1e-5f)

        // Wraps cleanly around 1.0
        val wrapped = advanceHeroWavePhase(
            currentPhase = 0.99f,
            deltaNanos = 50_000_000L,
            waveSpeedPxPerSec = 100f,
            circumferencePx = 200f,
        )
        assertEquals(0.015f, wrapped, 1e-5f)

        // Clamps 2-second resume stall to 100ms (0.05 phase instead of 1.0)
        val clamped = advanceHeroWavePhase(
            currentPhase = 0.2f,
            deltaNanos = 2_000_000_000L,
            waveSpeedPxPerSec = 100f,
            circumferencePx = 200f,
        )
        assertEquals(0.25f, clamped, 1e-5f)
    }

    @Test
    fun getOrCreateHeroUnitPolygons_cachesByVertexCountAndClampsMinimum() {
        val first = getOrCreateHeroUnitPolygons(18)
        val second = getOrCreateHeroUnitPolygons(18)
        assertTrue(
            "Repeated mounts with identical vertex count must reuse cached unit polygons",
            first === second,
        )
        assertTrue(first.wavyPolygon.cubics.isNotEmpty())
        assertTrue(first.trackPolygon.cubics.isNotEmpty())

        val belowMin = getOrCreateHeroUnitPolygons(2)
        val atMin = getOrCreateHeroUnitPolygons(5)
        assertTrue(
            "Vertex counts below minimum must share the clamped cache entry",
            belowMin === atMin,
        )
    }
}
