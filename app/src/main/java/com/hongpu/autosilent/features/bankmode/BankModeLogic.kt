package com.hongpu.autosilent.features.bankmode

/**
 * 「小工具總開關」（純邏輯、可單元測試）。舊稱銀行模式，v2.21 改名並把開關方向改成直覺的：
 * 總開關「開啟」＝小工具正常運作；總開關「關閉（暫停中）」＝要開銀行、支付等會擋的 App 前，
 * 暫停小工具箱的協助工具、懸浮鈕（已授權時連 USB 偵錯、無線偵錯一起關）；切回「開啟」就自動恢復。
 * 內部仍用 isOn 表示「已暫停」（沿用舊資料，升級不會亂掉）。
 * 「開發人員選項」完全不動：實機（Android 15）驗證 App 關得掉、但開不回來，會讓人困惑。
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
    /** 設定：總開關關閉（暫停）時一併關閉 USB 偵錯（含無線偵錯）（預設開）。 */
    val alsoTurnOffDebug: Boolean = true,
)

/** 暫停時記下「我們改了什麼」，恢復時只還原這些。 */
data class BankSaved(
    val a11yWasOn: Boolean = false,
    val turnedOffAdb: Boolean = false,
    val turnedOffAdbWifi: Boolean = false,
)

data class EnablePlan(
    /** 直接改系統設定移除服務（需要 WRITE_SECURE_SETTINGS）。 */
    val removeA11yViaSettings: Boolean,
    /** 沒有權限時：請服務自己關閉（AccessibilityService.disableSelf）。 */
    val disableSelf: Boolean,
    val turnOffAdb: Boolean,
    val turnOffAdbWifi: Boolean,
    val saved: BankSaved,
    /** USB 偵錯還開著、而我們沒關（沒有權限或設定不關）。 */
    val debugStillOn: Boolean,
)

data class DisablePlan(
    /** 把服務加回系統設定（需要 WRITE_SECURE_SETTINGS）。 */
    val addA11yViaSettings: Boolean,
    /** 沒有權限：打開協助工具設定頁，請使用者自己打開。 */
    val openA11ySettings: Boolean,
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
        val stillOn = (s.adbOn && !offAdb) || (s.adbWifiOn && !offWifi)
        return EnablePlan(viaSettings, selfOff, offAdb, offWifi, BankSaved(a11yOn, offAdb, offWifi), stillOn)
    }

    fun disable(saved: BankSaved, canWriteSecure: Boolean, a11yEnabledNow: Boolean): DisablePlan {
        val needA11y = saved.a11yWasOn && !a11yEnabledNow
        return DisablePlan(
            addA11yViaSettings = needA11y && canWriteSecure,
            openA11ySettings = needA11y && !canWriteSecure,
            restoreAdb = canWriteSecure && saved.turnedOffAdb,
            restoreAdbWifi = canWriteSecure && saved.turnedOffAdbWifi,
        )
    }

    /** 暫停後（總開關切成關閉）給使用者看的一句話（Toast）。 */
    fun pausedMessage(p: EnablePlan, canWriteSecure: Boolean): String {
        val parts = ArrayList<String>()
        if (p.removeA11yViaSettings || p.disableSelf) parts += "小工具箱的協助工具和懸浮鈕"
        if (p.turnOffAdb || p.turnOffAdbWifi) parts += "USB 偵錯"
        val head = "小工具箱已暫停" + (if (parts.isEmpty()) "" else "：" + parts.joinToString("、") + "已關閉") + "，現在可以打開銀行、支付等 App"
        return head + when {
            p.debugStillOn && !canWriteSecure -> "。USB 偵錯還開著；如果還是被擋，請自己把它關掉"
            p.debugStillOn -> "。USB 偵錯還開著（設定成不自動關閉）"
            else -> ""
        } + "。用完後把「小工具總開關」切回開啟，就會自動恢復"
    }

    /** 恢復後（總開關切回開啟）給使用者看的一句話（Toast）。 */
    fun resumedMessage(p: DisablePlan): String = when {
        p.openA11ySettings -> "小工具總開關已開啟。請把小工具箱的協助工具打開，LINE 抓取才能繼續用"
        p.addA11yViaSettings && (p.restoreAdb || p.restoreAdbWifi) -> "小工具總開關已開啟：協助工具和 USB 偵錯都恢復了"
        p.addA11yViaSettings -> "小工具總開關已開啟：小工具箱的協助工具已恢復"
        p.restoreAdb || p.restoreAdbWifi -> "小工具總開關已開啟：USB 偵錯已恢復"
        else -> "小工具總開關已開啟：小工具正常運作中"
    }

    const val ALREADY_PAUSED = "小工具箱本來就是暫停的。用完後把「小工具總開關」切回開啟就會恢復"
    const val ALREADY_RUNNING = "小工具總開關本來就是開啟的，小工具正常運作中"

    /** 點「開發人員選項」／「USB 偵錯」那一列時：開發人員選項關著就不要硬開設定頁（三星會跳英文錯誤）。 */
    const val DEV_OFF_HINT = "開發人員選項目前是關閉的。如需開啟，請到 設定 → 關於手機 → 軟體資訊，連續點「版本號碼」7 次"
    fun canOpenDevSettings(devOptionsOn: Boolean) = devOptionsOn
}
