package com.hongpu.autosilent.features.bankmode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ME = "com.hongpu.autosilent/com.hongpu.autosilent.features.linerpa.LineRpaAccessibilityService"
private const val ME_SHORT = "com.hongpu.autosilent/.features.linerpa.LineRpaAccessibilityService"
private const val OTHER = "com.example.reader/com.example.reader.ReaderService"
private const val OTHER2 = "com.example.keys/.KeyService"

class A11yListTest {
    @Test fun parseHandlesEmptyAndSpaces() {
        assertEquals(emptyList<String>(), A11yList.parse(null))
        assertEquals(emptyList<String>(), A11yList.parse(""))
        assertEquals(listOf(OTHER, ME), A11yList.parse(" $OTHER :: $ME :"))
    }

    @Test fun shortAndFullFormsMatch() {
        assertTrue(A11yList.same(ME, ME_SHORT))
        assertFalse(A11yList.same(ME, OTHER))
        assertFalse(A11yList.same("garbage", "garbage"))
        assertTrue(A11yList.contains("$OTHER:$ME_SHORT", ME))
        assertFalse(A11yList.contains(OTHER, ME))
        assertFalse(A11yList.contains(null, ME))
    }

    @Test fun removeKeepsOthersInOrder() {
        assertEquals("$OTHER:$OTHER2", A11yList.remove("$OTHER:$ME:$OTHER2", ME))
        assertEquals("$OTHER:$OTHER2", A11yList.remove("$OTHER:$ME_SHORT:$OTHER2", ME))
        assertEquals("", A11yList.remove(ME, ME))
        assertEquals(OTHER, A11yList.remove(OTHER, ME))
        assertEquals("", A11yList.remove(null, ME))
        assertEquals(OTHER, A11yList.remove("$ME:$OTHER:$ME_SHORT", ME)) // 重複的也一起拿掉
    }

    @Test fun addAppendsWithoutDuplicates() {
        assertEquals("$OTHER:$ME", A11yList.add(OTHER, ME))
        assertEquals(ME, A11yList.add(null, ME))
        assertEquals(ME, A11yList.add("", ME))
        assertEquals("$OTHER:$ME_SHORT", A11yList.add("$OTHER:$ME_SHORT", ME))
        assertEquals("$OTHER:$OTHER2:$ME", A11yList.add("$OTHER::$OTHER2", ME))
    }

    @Test fun roundTrip() {
        val orig = "$OTHER:$ME:$OTHER2"
        val off = A11yList.remove(orig, ME)
        assertEquals("$OTHER:$OTHER2:$ME", A11yList.add(off, ME))
        assertTrue(A11yList.contains(A11yList.add(off, ME), ME))
    }
}

class BankModePlannerTest {
    private fun st(wss: Boolean, a11y: Boolean = true, running: Boolean = true, adb: Boolean = true, wifi: Boolean = false, dev: Boolean = true, pref: Boolean = true) =
        BankDeviceState(wss, a11y, running, adb, wifi, dev, pref)

    @Test fun withPermissionTurnsEverythingOff() {
        val p = BankModePlanner.enable(st(wss = true, wifi = true))
        assertTrue(p.removeA11yViaSettings); assertFalse(p.disableSelf)
        assertTrue(p.turnOffAdb); assertTrue(p.turnOffAdbWifi); assertTrue(p.turnOffDev); assertFalse(p.debugStillOn)
        assertEquals(BankSaved(a11yWasOn = true, turnedOffAdb = true, turnedOffAdbWifi = true, turnedOffDev = true), p.saved)
    }

    @Test fun withoutPermissionUsesDisableSelfAndLeavesDebug() {
        val p = BankModePlanner.enable(st(wss = false))
        assertFalse(p.removeA11yViaSettings); assertTrue(p.disableSelf)
        assertFalse(p.turnOffAdb); assertFalse(p.turnOffDev); assertTrue(p.debugStillOn)
        assertEquals(BankSaved(a11yWasOn = true), p.saved)
        assertTrue(BankModePlanner.enabledMessage(p, false).contains("手動關閉"))
    }

    @Test fun prefOffKeepsDebug() {
        val p = BankModePlanner.enable(st(wss = true, pref = false))
        assertTrue(p.removeA11yViaSettings); assertFalse(p.turnOffAdb); assertFalse(p.turnOffDev); assertTrue(p.debugStillOn)
    }

    @Test fun onlyRecordsWhatWasActuallyOn() {
        val p = BankModePlanner.enable(st(wss = true, a11y = false, running = false, adb = false, dev = true))
        assertFalse(p.removeA11yViaSettings); assertFalse(p.disableSelf)
        assertEquals(BankSaved(a11yWasOn = false, turnedOffAdb = false, turnedOffDev = true), p.saved)
        assertFalse(p.debugStillOn)
        assertEquals("銀行模式已開啟：已關閉 USB 偵錯／開發人員選項", BankModePlanner.enabledMessage(p, true))
    }

    @Test fun serviceEnabledButNotRunningWithoutPermission() {
        // 設定裡開著但服務沒在跑、又沒權限：無法自動關，只能記下來
        val p = BankModePlanner.enable(st(wss = false, a11y = true, running = false, adb = false, dev = false))
        assertFalse(p.removeA11yViaSettings); assertFalse(p.disableSelf); assertTrue(p.saved.a11yWasOn)
    }

    @Test fun disableWithPermissionRestoresOnlyWhatWeChanged() {
        val d = BankModePlanner.disable(BankSaved(true, turnedOffAdb = true, turnedOffAdbWifi = false, turnedOffDev = true), canWriteSecure = true, a11yEnabledNow = false)
        assertEquals(DisablePlan(addA11yViaSettings = true, openA11ySettings = false, restoreDev = true, restoreAdb = true, restoreAdbWifi = false), d)
        assertEquals("銀行模式已關閉：協助工具與 USB 偵錯已恢復", BankModePlanner.disabledMessage(d))
    }

    @Test fun disableWithoutPermissionOpensSettings() {
        val d = BankModePlanner.disable(BankSaved(a11yWasOn = true), canWriteSecure = false, a11yEnabledNow = false)
        assertTrue(d.openA11ySettings); assertFalse(d.addA11yViaSettings); assertFalse(d.restoreAdb)
        assertEquals("請把小工具箱的協助工具打開", BankModePlanner.disabledMessage(d))
    }

    @Test fun disableNeverTurnsOnThingsThatWereOff() {
        val d = BankModePlanner.disable(BankSaved(), canWriteSecure = true, a11yEnabledNow = false)
        assertEquals(DisablePlan(false, false, false, false, false), d)
        assertEquals("銀行模式已關閉", BankModePlanner.disabledMessage(d))
        // 協助工具已經被使用者自己打開：不用再開
        val d2 = BankModePlanner.disable(BankSaved(a11yWasOn = true), canWriteSecure = false, a11yEnabledNow = true)
        assertFalse(d2.openA11ySettings); assertFalse(d2.addA11yViaSettings)
    }

    @Test fun grantCommandMatchesPackage() {
        assertEquals("adb shell pm grant com.hongpu.autosilent android.permission.WRITE_SECURE_SETTINGS", BankMode.ADB_GRANT)
    }
}
