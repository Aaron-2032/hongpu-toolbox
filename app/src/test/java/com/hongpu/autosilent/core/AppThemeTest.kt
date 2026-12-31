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
        assertEquals(AppTheme.LULL, AppTheme.parse("lull"))
        assertEquals(AppTheme.LULL, AppTheme.parse("LULL"))
    }

    @Test
    fun fourThemeOptionsInOrder() {
        assertEquals(listOf("Apple", "瑞士", "粗獷", "lull"), AppTheme.values().map { it.label })
    }

    @Test
    fun lullShapeGrowsFromCircleToFlower() {
        assertEquals(0, AppThemeLogic.lullLobes(0))
        assertEquals(0, AppThemeLogic.lullLobes(1))
        assertEquals(4, AppThemeLogic.lullLobes(2))
        assertEquals(6, AppThemeLogic.lullLobes(3))
        assertEquals(8, AppThemeLogic.lullLobes(4))
        assertEquals(10, AppThemeLogic.lullLobes(5))
        assertEquals(10, AppThemeLogic.lullLobes(9))
    }

    @Test
    fun lullDotColorsCycle() {
        assertEquals(AppThemeLogic.LULL_BLUE, AppThemeLogic.lullDotColor(0))
        assertEquals(AppThemeLogic.LULL_BLUE, AppThemeLogic.lullDotColor(7))
        assertEquals(AppThemeLogic.LULL_LAVENDER, AppThemeLogic.lullDotColor(-1))
    }

    @Test
    fun swissAndBrutalAlwaysUseLightStatusBarEvenInSystemDarkMode() {
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.APPLE, systemNight = false))
        assertFalse(AppThemeLogic.isLightStatusBar(AppTheme.APPLE, systemNight = true))

        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.SWISS, systemNight = false))
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.SWISS, systemNight = true))

        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.BRUTAL, systemNight = false))
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.BRUTAL, systemNight = true))

        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.LULL, systemNight = false))
        assertTrue(AppThemeLogic.isLightStatusBar(AppTheme.LULL, systemNight = true))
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
    fun nextCyclesAllFourThemes() {
        assertEquals(AppTheme.SWISS, AppThemeLogic.next(AppTheme.APPLE))
        assertEquals(AppTheme.BRUTAL, AppThemeLogic.next(AppTheme.SWISS))
        assertEquals(AppTheme.LULL, AppThemeLogic.next(AppTheme.BRUTAL))
        assertEquals(AppTheme.APPLE, AppThemeLogic.next(AppTheme.LULL))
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
        assertEquals(0xFFF5F5F5.toInt(), AppThemeLogic.LULL_BG)
        assertEquals(0xFF1C1C1E.toInt(), AppThemeLogic.LULL_INK)
    }
}
