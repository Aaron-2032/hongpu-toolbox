package com.hongpu.autosilent.core

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** 共用的簡單 UI 工具，讓每個功能畫面長得一致。 */
object Ui {
    val GREEN = Color.rgb(46, 125, 50)
    val RED = Color.rgb(198, 40, 40)
    val ORANGE = Color.rgb(230, 120, 0)

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun column(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 20), dp(c, 16), dp(c, 20), dp(c, 32))
    }

    fun header(c: Context, t: String) = TextView(c).apply {
        text = t; textSize = 26f; setTypeface(typeface, Typeface.BOLD)
    }

    fun hint(c: Context, t: String) = TextView(c).apply {
        text = t; textSize = 14f; setTextColor(Color.GRAY); setPadding(0, dp(c, 4), 0, 0)
    }

    fun section(c: Context, t: String) = TextView(c).apply {
        text = t; textSize = 18f; setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(c, 20), 0, dp(c, 6))
    }

    fun body(c: Context, t: String = "") = TextView(c).apply {
        text = t; textSize = 16f; setPadding(0, dp(c, 2), 0, dp(c, 4))
    }

    fun button(c: Context, t: String, onClick: () -> Unit) = Button(c).apply {
        text = t; textSize = 16f; isAllCaps = false; setOnClickListener { onClick() }
    }

    fun card(c: Context, bg: Int = Color.rgb(242, 244, 250)) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        background = GradientDrawable().apply { cornerRadius = dp(c, 14).toFloat(); setColor(bg) }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(c, 12) }
    }

    fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_LONG).show()
}
