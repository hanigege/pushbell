/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x.fallback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PushbellFallbackDecisionTest {
    @Test
    fun `no unread - no notify`() {
        assertThat(PushbellFallbackDecision.shouldNotify(0, null, null)).isFalse()
        assertThat(PushbellFallbackDecision.shouldNotify(0, "\$a", null)).isFalse()
    }

    @Test
    fun `new unread event - notify`() {
        assertThat(PushbellFallbackDecision.shouldNotify(1, "\$a", null)).isTrue()
        assertThat(PushbellFallbackDecision.shouldNotify(3, "\$b", "\$a")).isTrue()
    }

    @Test
    fun `same newest event already notified - no repeat`() {
        assertThat(PushbellFallbackDecision.shouldNotify(2, "\$a", "\$a")).isFalse()
    }

    @Test
    fun `missing event id - no notify`() {
        assertThat(PushbellFallbackDecision.shouldNotify(1, null, null)).isFalse()
        assertThat(PushbellFallbackDecision.shouldNotify(1, "", null)).isFalse()
    }
}
