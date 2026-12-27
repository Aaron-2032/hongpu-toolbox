package com.hongpu.autosilent.features.bankmode

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.hongpu.autosilent.core.Ui

/**
 * 本機「自動暫停名單」App 選擇頁：
 * 透過 PackageManager 列出手機上所有可啟動的桌面 App（排除自家 App），
 * 支援即時搜尋、已勾選自動排在最上方、勾選立即存於本機 SharedPreferences。
 */
class AutoPausePickerActivity : Activity() {
    private data class AppItem(val pkg: String, val label: String, val icon: Drawable?)

    private lateinit var countLabel: TextView
    private lateinit var listCard: LinearLayout
    private var allApps: List<AppItem> = emptyList()
    private var query: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val col = Ui.page(c, "自動暫停名單", subtitle = "開啟勾選的 App 時自動暫停總開關")

        // 搜尋列
        val gSearch = Ui.group(
            c, col, "搜尋 App",
            info = "• 名單僅存於你的手機本機。\n" +
                "• 勾選會在開啟時要求關閉協助工具的金融／支付 App。\n" +
                "• 已勾選的 App 會自動排在最上方。",
        )
        val searchField: EditText = Ui.field(c, "輸入 App 名稱篩選").apply {
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s?.toString()?.trim().orEmpty()
                    renderList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        gSearch.add(searchField, inset = 0)

        countLabel = Ui.text(c, "", 13f, Ui.label2(c)).apply {
            setPadding(Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 4))
        }
        col.addView(countLabel)

        val gList = Ui.group(c, col, null)
        listCard = gList.card

        allApps = loadLaunchableApps()
        renderList()
    }

    private fun loadLaunchableApps(): List<AppItem> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val byPkg = LinkedHashMap<String, AppItem>()
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == packageName || byPkg.containsKey(pkg)) continue
            val label = try { ri.loadLabel(pm)?.toString()?.trim().orEmpty() } catch (_: Exception) { "" }
            val icon = try { ri.loadIcon(pm) } catch (_: Exception) { null }
            byPkg[pkg] = AppItem(pkg, label.ifEmpty { pkg }, icon)
        }
        return byPkg.values.sortedBy { it.label.lowercase() }
    }

    private fun renderList() {
        val c = this
        val selected = BankMode.autoPausePackages(c)
        countLabel.text = if (selected.isEmpty()) "尚未選擇 App" else "已選 ${selected.size} 個 App"

        val q = query.lowercase()
        val filtered = allApps
            .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
            .sortedWith(compareByDescending<AppItem> { it.pkg in selected }.thenBy { it.label.lowercase() })

        listCard.removeAllViews()
        if (filtered.isEmpty()) {
            val empty = Ui.text(c, if (allApps.isEmpty()) "找不到可啟動的 App" else "找不到符合「$query」的 App", 15f, Ui.label2(c)).apply {
                gravity = Gravity.CENTER
                setPadding(Ui.dp(c, 16), Ui.dp(c, 28), Ui.dp(c, 16), Ui.dp(c, 28))
            }
            listCard.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }

        filtered.forEachIndexed { idx, item ->
            if (idx > 0) listCard.addView(Ui.divider(c, Ui.dp(c, 58)))
            val isSel = item.pkg in selected
            val sw: Switch = Ui.switch(c) { on ->
                BankMode.toggleAutoPausePackage(c, item.pkg, on)
                val nowCount = BankMode.autoPausePackages(c).size
                countLabel.text = if (nowCount == 0) "尚未選擇 App" else "已選 $nowCount 個 App"
            }
            Ui.setChecked(sw, isSel)

            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.dp(c, 54)
                setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8))
                background = Ui.pressable(c, null)
                setOnClickListener { sw.toggle() }
            }
            val iconView = ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                if (item.icon != null) setImageDrawable(item.icon)
            }
            row.addView(iconView, LinearLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)).apply { marginEnd = Ui.dp(c, 12) })

            val titleTv = Ui.text(c, item.label, 16f, Ui.label(c)).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(c, 10) })
            row.addView(sw)
            listCard.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}
