package com.hongpu.autosilent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeTest {

    @Test
    fun parseDefaultsToAppleOnNullOrUnknown() {
        assertEquals(AppTheme.APPLE, AppTheme.parse(null))
        assertEquals(AppTheme.APPLE, AppTheme.parse(""))
        assertEquals(AppTheme.APPLE, AppTheme.parse("unknown"))
        assertEquals(AppTheme.APPLE, AppTheme.parse("apple"))
        assertEquals(AppTheme.SWISS, AppTheme.parse("swiss"))
        assertEquals(AppTheme.SWISS, AppTheme.parse("SWISS"))
        assertEquals(AppTheme.BRUTAL, AppTheme.parse("brutal"))
        assertEquals(AppTheme.BRUTAL, AppTheme.parse("Brutal"))
    }

    @Test
    fun swissAndBrutalAlwaysUseLightStatusBarEvenInSystemDarkMode() {
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.APPLE, systemNight = false))
        assertFalse(AppThemeLogic.isLightStatusBar(AppTheme.APPLE, systemNight = true))

        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.SWISS, systemNight = false))
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.SWISS, systemNight = true))

        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.BRUTAL, systemNight = false))
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.BRUTAL, systemNight = true))
    }

    @Test
    fun brutalCardColorsCycleDeterministically() {
        assertEquals(AppThemeLogic.BRUTAL_BLUE, AppThemeLogic.brutalCardColor(0))
        assertEquals(AppThemeLogic.BRUTAL_ORANGE, AppThemeLogic.brutalCardColor(1))
        assertEquals(AppThemeLogic.BRUTAL_LAVENDER, AppThemeLogic.brutalCardColor(2))
        assertEquals(AppThemeLogic.BRUTAL_YELLOW, AppThemeLogic.brutalCardColor(3))
        assertEquals(AppThemeLogic.BRUTAL_PINK, AppThemeLogic.brutalCardColor(4))
        assertEquals(AppThemeLogic.BRUTAL_LIME, AppThemeLogic.brutalCardColor(5))
        assertEquals(AppThemeLogic.BRUTAL_BLUE, AppThemeLogic.brutalCardColor(6))
        assertEquals(AppThemeLogic.BRUTAL_LIME, AppThemeLogic.brutalCardColor(-1))
    }

    @Test
    fun nextCyclesAllThreeThemes() {
        assertEquals(AppTheme.SWISS, AppThemeLogic.next(AppTheme.APPLE))
        assertEquals(AppTheme.BRUTAL, AppThemeLogic.next(AppTheme.SWISS))
        assertEquals(AppTheme.APPLE, AppThemeLogic.next(AppTheme.BRUTAL))
    }

    @Test
    fun indexLabelPadsTwoDigits() {
        assertEquals("00", AppThemeLogic.indexLabel(0))
        assertEquals("01", AppThemeLogic.indexLabel(1))
        assertEquals("06", AppThemeLogic.indexLabel(6))
        assertEquals("12", AppThemeLogic.indexLabel(12))
    }

    @Test
    fun paletteMatchesDesignSpecs() {
        assertEquals(0xFFF6F4EF.toInt(), AppThemeLogic.SWISS_BG)
        assertEquals(0xFF101010.toInt(), AppThemeLogic.SWISS_INK)
        assertEquals(0xFFE1251B.toInt(), AppThemeLogic.SWISS_RED)
        assertEquals(0xFFFFFDF4.toInt(), AppThemeLogic.BRUTAL_BG)
        assertEquals(0xFF111111.toInt(), AppThemeLogic.BRUTAL_INK)
        assertEquals(0xFFC8FF3D.toInt(), AppThemeLogic.BRUTAL_LIME)
    }
}
