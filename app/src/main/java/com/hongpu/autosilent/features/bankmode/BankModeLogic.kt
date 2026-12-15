package com.hongpu.autosilent.features.bankmode

/**
 * 銀行模式（純邏輯、可單元測試）。
 * 有些銀行 App（例如企業網銀）偵測到「側載 App 的協助工具（無障礙服務）開著」或「USB 偵錯／開發人員選項開著」
 * 就拒絕執行。銀行模式一鍵把小工具箱的協助工具關掉（必要時連 USB 偵錯一起關），用完再一鍵恢復。
 */

/** Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES 這種「冒號分隔的元件清單」的編輯。 */
object A11yList {
    fun parse(s: String?): List<String> = s.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() }

    /** 「pkg/.Cls」與「pkg/pkg.Cls」視為同一個元件。 */
    fun normalize(entry: String): String? {
        val i = entry.indexOf('/')
        if (i <= 0 || i == entry.length - 1) return null
        val pkg = entry.substring(0, i).trim()
        var cls = entry.substring(i + 1).trim()
        if (cls.startsWith(".")) cls = pkg + cls
        return "$pkg/$cls"
    }

    fun same(a: String, b: String): Boolean {
        val na = normalize(a) ?: return false
        return na == normalize(b)
    }

    fun contains(list: String?, me: String) = parse(list).any { same(it, me) }

    /** 移除我們的服務，其他服務原樣保留（順序不變）。 */
    fun remove(list: String?, me: String): String = parse(list).filterNot { same(it, me) }.joinToString(":")

    /** 加回我們的服務（已在清單裡就不重複），其他服務原樣保留。 */
    fun add(list: String?, me: String): String {
        val items = parse(list)
        return if (items.any { same(it, me) }) items.joinToString(":") else (items + me).joinToString(":")
    }
}

/** 目前手機狀態（由 Android 端讀出來）。 */
data class BankDeviceState(
    /** 已用 ADB 授權 WRITE_SECURE_SETTINGS。 */
    val canWriteSecure: Boolean,
    /** 系統設定裡小工具箱的協助工具是開的。 */
    val a11yEnabled: Boolean,
    /** 協助工具服務目前正在執行（可以呼叫 disableSelf）。 */
    val a11yRunning: Boolean,
    val adbOn: Boolean,
    val adbWifiOn: Boolean,
    val devOptionsOn: Boolean,
    /** 設定：開啟銀行模式時一併關閉 USB 偵錯／開發人員選項（預設開）。 */
    val alsoTurnOffDebug: Boolean = true,
)

/** 開啟銀行模式時記下「我們改了什麼」，關閉時只還原這些。 */
data class BankSaved(
    val a11yWasOn: Boolean = false,
    val turnedOffAdb: Boolean = false,
    val turnedOffAdbWifi: Boolean = false,
    val turnedOffDev: Boolean = false,
)

data class EnablePlan(
    /** 直接改系統設定移除服務（需要 WRITE_SECURE_SETTINGS）。 */
    val removeA11yViaSettings: Boolean,
    /** 沒有權限時：請服務自己關閉（AccessibilityService.disableSelf）。 */
    val disableSelf: Boolean,
    val turnOffAdb: Boolean,
    val turnOffAdbWifi: Boolean,
    val turnOffDev: Boolean,
    val saved: BankSaved,
    /** USB 偵錯或開發人員選項還開著、而我們關不掉（沒有權限或設定不關）。 */
    val debugStillOn: Boolean,
)

data class DisablePlan(
    /** 把服務加回系統設定（需要 WRITE_SECURE_SETTINGS）。 */
    val addA11yViaSettings: Boolean,
    /** 沒有權限：打開協助工具設定頁，請使用者自己打開。 */
    val openA11ySettings: Boolean,
    val restoreDev: Boolean,
    val restoreAdb: Boolean,
    val restoreAdbWifi: Boolean,
)

object BankModePlanner {
    fun enable(s: BankDeviceState): EnablePlan {
        val a11yOn = s.a11yEnabled || s.a11yRunning
        val viaSettings = s.canWriteSecure && s.a11yEnabled
        val selfOff = a11yOn && !viaSettings && s.a11yRunning
        val debug = s.canWriteSecure && s.alsoTurnOffDebug
        val offAdb = debug && s.adbOn
        val offWifi = debug && s.adbWifiOn
        val offDev = debug && s.devOptionsOn
        val stillOn = (s.adbOn && !offAdb) || (s.adbWifiOn && !offWifi) || (s.devOptionsOn && !offDev)
        return EnablePlan(viaSettings, selfOff, offAdb, offWifi, offDev, BankSaved(a11yOn, offAdb, offWifi, offDev), stillOn)
    }

    fun disable(saved: BankSaved, canWriteSecure: Boolean, a11yEnabledNow: Boolean): DisablePlan {
        val needA11y = saved.a11yWasOn && !a11yEnabledNow
        return DisablePlan(
            addA11yViaSettings = needA11y && canWriteSecure,
            openA11ySettings = needA11y && !canWriteSecure,
            restoreDev = canWriteSecure && saved.turnedOffDev,
            restoreAdb = canWriteSecure && saved.turnedOffAdb,
            restoreAdbWifi = canWriteSecure && saved.turnedOffAdbWifi,
        )
    }

    /** 開啟後給使用者看的一句話。 */
    fun enabledMessage(p: EnablePlan, canWriteSecure: Boolean): String {
        val parts = ArrayList<String>()
        if (p.removeA11yViaSettings || p.disableSelf) parts += "已關閉小工具箱協助工具"
        if (p.turnOffAdb || p.turnOffAdbWifi || p.turnOffDev) parts += "已關閉 USB 偵錯／開發人員選項"
        val head = "銀行模式已開啟" + if (parts.isEmpty()) "" else "：" + parts.joinToString("、")
        return head + when {
            p.debugStillOn && !canWriteSecure -> "。USB 偵錯仍開著，銀行若還是擋，請到開發人員選項手動關閉"
            p.debugStillOn -> "。USB 偵錯仍開著（設定為不自動關閉）"
            else -> ""
        }
    }

    fun disabledMessage(p: DisablePlan): String = when {
        p.openA11ySettings -> "請把小工具箱的協助工具打開"
        p.addA11yViaSettings && (p.restoreAdb || p.restoreDev) -> "銀行模式已關閉：協助工具與 USB 偵錯已恢復"
        p.addA11yViaSettings -> "銀行模式已關閉：協助工具已恢復"
        p.restoreAdb || p.restoreDev -> "銀行模式已關閉：USB 偵錯已恢復"
        else -> "銀行模式已關閉"
    }
}
