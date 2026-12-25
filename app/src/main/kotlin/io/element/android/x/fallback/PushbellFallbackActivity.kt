/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x.fallback

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * 兜底状态页：长按桌面图标「兜底状态」进入。
 * 显示最近检查记录，并可手动立即检查一次（验收/排障用）。
 */
class PushbellFallbackActivity : Activity() {
    private lateinit var textView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        textView = TextView(this).apply {
            textSize = 13f
            setPadding(32, 32, 32, 32)
        }
        val checkButton = Button(this).apply {
            text = "立即检查一次"
            setOnClickListener {
                text = "检查中…"
                thread {
                    val result = runCatching { PushbellFallback.checkOnce(this@PushbellFallbackActivity) }
                        .getOrElse { "error: ${it.message}" }
                    runOnUiThread {
                        text = "立即检查一次"
                        refresh("手动检查结果：$result\n\n")
                    }
                }
            }
        }
        val shareButton = Button(this).apply {
            text = "分享记录"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Pushbell兜底记录\n" + PushbellFallback.readLog(this@PushbellFallbackActivity))
                }
                startActivity(Intent.createChooser(intent, "分享记录"))
            }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(checkButton)
            addView(shareButton)
            addView(ScrollView(this@PushbellFallbackActivity).apply { addView(textView) })
        }
        setContentView(layout)
        refresh()
    }

    private fun refresh(prefix: String = "") {
        textView.text = prefix + "Pushbell后台同步兜底（周期 30 分钟）\n\n" + PushbellFallback.readLog(this)
    }
}
