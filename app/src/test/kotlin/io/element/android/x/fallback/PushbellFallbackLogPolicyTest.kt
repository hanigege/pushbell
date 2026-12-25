/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x.fallback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PushbellFallbackLogPolicyTest {
    @Test
    fun `under both caps - unchanged`() {
        val lines = listOf("a", "b", "c")
        assertThat(PushbellFallbackLogPolicy.trim(lines)).containsExactlyElementsIn(lines).inOrder()
    }

    @Test
    fun `over line cap - keeps newest 500 whole lines`() {
        val lines = (1..800).map { "line-$it" }
        val kept = PushbellFallbackLogPolicy.trim(lines)
        assertThat(kept).hasSize(500)
        assertThat(kept.first()).isEqualTo("line-301")
        assertThat(kept.last()).isEqualTo("line-800")
    }

    @Test
    fun `over byte cap - drops oldest whole lines, never cuts a line`() {
        val lines = (1..100).map { "x".repeat(1000) + it }
        val kept = PushbellFallbackLogPolicy.trim(lines)
        val totalBytes = kept.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
        assertThat(totalBytes).isAtMost(PushbellFallbackLogPolicy.MAX_BYTES)
        // 每条保留下来的都是原文整行，且是最新的连续一段。
        assertThat(kept).containsExactlyElementsIn(lines.takeLast(kept.size)).inOrder()
    }

    @Test
    fun `byte cap counts utf8 bytes not chars`() {
        // 每行 300 个汉字 = 900 字节 + 换行；64KB 内至多 72 行。
        val lines = (1..200).map { "汉".repeat(300) }
        val kept = PushbellFallbackLogPolicy.trim(lines)
        assertThat(kept.size).isAtMost(72)
        assertThat(kept.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 })
            .isAtMost(PushbellFallbackLogPolicy.MAX_BYTES)
    }

    @Test
    fun `blank lines dropped and newest line always kept`() {
        assertThat(PushbellFallbackLogPolicy.trim(listOf("", "a", "")))
            .containsExactly("a")
        val huge = "y".repeat(PushbellFallbackLogPolicy.MAX_BYTES * 2)
        assertThat(PushbellFallbackLogPolicy.trim(listOf("old", huge)))
            .containsExactly(huge)
    }
}
