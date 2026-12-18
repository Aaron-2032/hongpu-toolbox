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

    @Test fun withPermissionPausesA11yAndUsbDebug() {
        val p = BankModePlanner.enable(st(wss = true, wifi = true))
        assertTrue(p.removeA11yViaSettings); assertFalse(p.disableSelf)
        assertTrue(p.turnOffAdb); assertTrue(p.turnOffAdbWifi); assertFalse(p.debugStillOn)
        assertEquals(BankSaved(a11yWasOn = true, turnedOffAdb = true, turnedOffAdbWifi = true), p.saved)
    }

    @Test fun neverTouchesDeveloperOptions() {
        // 開發人員選項開著、其他都關著：不會因為它而去關任何東西
        val p = BankModePlanner.enable(st(wss = true, a11y = false, running = false, adb = false, wifi = false, dev = true))
        assertFalse(p.turnOffAdb); assertFalse(p.turnOffAdbWifi); assertFalse(p.debugStillOn)
        assertEquals(BankSaved(), p.saved)
        assertFalse(EnablePlan::class.java.declaredFields.any { it.name.contains("Dev") })
        assertFalse(BankSaved::class.java.declaredFields.any { it.name.contains("Dev") })
        assertFalse(DisablePlan::class.java.declaredFields.any { it.name.contains("Dev") })
    }

    @Test fun withoutPermissionUsesDisableSelfAndLeavesDebug() {
        val p = BankModePlanner.enable(st(wss = false))
        assertFalse(p.removeA11yViaSettings); assertTrue(p.disableSelf)
        assertFalse(p.turnOffAdb); assertTrue(p.debugStillOn)
        assertEquals(BankSaved(a11yWasOn = true), p.saved)
        assertTrue(BankModePlanner.pausedMessage(p, false).contains("自己把它關掉"))
    }

    @Test fun prefOffKeepsDebug() {
        val p = BankModePlanner.enable(st(wss = true, pref = false))
        assertTrue(p.removeA11yViaSettings); assertFalse(p.turnOffAdb); assertTrue(p.debugStillOn)
        assertTrue(BankModePlanner.pausedMessage(p, true).contains("不自動關閉"))
    }

    @Test fun pausedMessageExplainsHowToResume() {
        val p = BankModePlanner.enable(st(wss = true))
        val m = BankModePlanner.pausedMessage(p, true)
        assertTrue(m, m.startsWith("小工具箱已暫停：小工具箱的協助工具和懸浮鈕、USB 偵錯已關閉，現在可以打開銀行、支付等 App"))
        assertTrue(m, m.contains("切回開啟"))
        val q = BankModePlanner.enable(st(wss = false, adb = false, dev = false))
        assertEquals("小工具箱已暫停：小工具箱的協助工具和懸浮鈕已關閉，現在可以打開銀行、支付等 App。用完後把「小工具總開關」切回開啟，就會自動恢復",
            BankModePlanner.pausedMessage(q, false))
        assertTrue(BankModePlanner.pausedMessage(BankModePlanner.enable(st(wss = false)), false).contains("自己把它關掉"))
        assertFalse(BankModePlanner.ALREADY_PAUSED.contains("銀行模式")); assertFalse(BankModePlanner.ALREADY_RUNNING.contains("銀行模式"))
    }

    @Test fun serviceEnabledButNotRunningWithoutPermission() {
        // 設定裡開著但服務沒在跑、又沒權限：無法自動關，只能記下來
        val p = BankModePlanner.enable(st(wss = false, a11y = true, running = false, adb = false, dev = false))
        assertFalse(p.removeA11yViaSettings); assertFalse(p.disableSelf); assertTrue(p.saved.a11yWasOn)
    }

    @Test fun disableWithPermissionRestoresOnlyWhatWeChanged() {
        val d = BankModePlanner.disable(BankSaved(true, turnedOffAdb = true, turnedOffAdbWifi = false), canWriteSecure = true, a11yEnabledNow = false)
        assertEquals(DisablePlan(addA11yViaSettings = true, openA11ySettings = false, restoreAdb = true, restoreAdbWifi = false), d)
        assertEquals("小工具總開關已開啟：協助工具和 USB 偵錯都恢復了", BankModePlanner.resumedMessage(d))
        val w = BankModePlanner.disable(BankSaved(false, turnedOffAdbWifi = true), canWriteSecure = true, a11yEnabledNow = false)
        assertTrue(w.restoreAdbWifi); assertFalse(w.restoreAdb)
    }

    @Test fun disableWithoutPermissionOpensSettings() {
        val d = BankModePlanner.disable(BankSaved(a11yWasOn = true), canWriteSecure = false, a11yEnabledNow = false)
        assertTrue(d.openA11ySettings); assertFalse(d.addA11yViaSettings); assertFalse(d.restoreAdb)
        assertEquals("小工具總開關已開啟。請把小工具箱的協助工具打開，LINE 抓取才能繼續用", BankModePlanner.resumedMessage(d))
    }

    @Test fun disableNeverTurnsOnThingsThatWereOff() {
        val d = BankModePlanner.disable(BankSaved(), canWriteSecure = true, a11yEnabledNow = false)
        assertEquals(DisablePlan(false, false, false, false), d)
        assertEquals("小工具總開關已開啟：小工具正常運作中", BankModePlanner.resumedMessage(d))
        // 協助工具已經被使用者自己打開：不用再開
        val d2 = BankModePlanner.disable(BankSaved(a11yWasOn = true), canWriteSecure = false, a11yEnabledNow = true)
        assertFalse(d2.openA11ySettings); assertFalse(d2.addA11yViaSettings)
    }

    @Test fun devSettingsRowDoesNotOpenWhenDevOff() {
        assertFalse(BankModePlanner.canOpenDevSettings(devOptionsOn = false))
        assertTrue(BankModePlanner.canOpenDevSettings(devOptionsOn = true))
        assertTrue(BankModePlanner.DEV_OFF_HINT.startsWith("開發人員選項目前是關閉的"))
        assertTrue(BankModePlanner.DEV_OFF_HINT.contains("連點") || BankModePlanner.DEV_OFF_HINT.contains("連續點"))
    }

    @Test fun grantCommandMatchesPackage() {
        assertEquals("adb shell pm grant com.hongpu.autosilent android.permission.WRITE_SECURE_SETTINGS", BankMode.ADB_GRANT)
    }
}
