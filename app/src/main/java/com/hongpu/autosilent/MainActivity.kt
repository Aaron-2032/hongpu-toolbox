package com.hongpu.autosilent

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hongpu.autosilent.core.Features
import com.hongpu.autosilent.core.Ui
import com.hongpu.autosilent.update.UpdateCard

/** 首頁：所有功能的入口（中樞）。 */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var updateCard: UpdateCard

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Ui.column(this)
        col.addView(Ui.header(this, "🧰 小工具箱"))
        col.addView(Ui.hint(this, "個人工具中樞，功能會陸續增加。"))

        updateCard = UpdateCard(this)
        col.addView(updateCard.view)

        col.addView(Ui.section(this, "功能"))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)

        col.addView(Ui.card(this, Color.rgb(248, 248, 248)).apply {
            addView(TextView(context).apply {
                text = "➕ 更多功能即將加入"; textSize = 15f; setTextColor(Color.GRAY)
                gravity = Gravity.CENTER
            })
        })

        setContentView(ScrollView(this).apply { addView(col) })
        updateCard.check(silent = true) // 打開 App 時自動檢查更新
    }

    override fun onResume() {
        super.onResume()
        renderFeatures()
        updateCard.onResume()
    }

    private fun renderFeatures() {
        list.removeAllViews()
        for (f in Features.all) {
            val card = Ui.card(this)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = f.emoji; textSize = 34f; setPadding(0, 0, Ui.dp(context, 14), 0)
            })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = f.title; textSize = 19f; setTypeface(typeface, Typeface.BOLD)
            })
            texts.addView(TextView(this).apply { text = f.description; textSize = 14f; setTextColor(Color.DKGRAY) })
            f.status(this)?.let { s ->
                texts.addView(TextView(this).apply { text = s; textSize = 14f; setTextColor(Ui.GREEN) })
            }
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply { text = "›"; textSize = 28f; setTextColor(Color.GRAY) })
            card.addView(row)
            card.isClickable = true
            card.setOnClickListener { startActivity(Intent(this, f.screen)) }
            list.addView(card)
        }
    }
}
