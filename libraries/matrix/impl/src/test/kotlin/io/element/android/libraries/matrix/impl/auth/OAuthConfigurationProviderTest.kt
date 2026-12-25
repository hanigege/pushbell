/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.auth

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.auth.FAKE_REDIRECT_URL
import io.element.android.libraries.matrix.test.auth.FakeOAuthRedirectUrlProvider
import io.element.android.libraries.matrix.test.core.aBuildMeta
import org.junit.Test

class OAuthConfigurationProviderTest {
    @Test
    fun `Pushbell客户端元数据不包含其他域名的图片或条款`() {
        val result = OAuthConfigurationProvider(
            buildMeta = aBuildMeta(applicationName = "Pushbell"),
            oAuthRedirectUrlProvider = FakeOAuthRedirectUrlProvider(provideResult = "org.example.pushbell.debug:/"),
        ).get()
        assertThat(result.clientUri).isEqualTo("https://pushbell.example.org/")
        assertThat(result.redirectUri).isEqualTo("org.example.pushbell.debug:/")
        assertThat(result.logoUri).isNull()
        assertThat(result.tosUri).isNull()
        assertThat(result.policyUri).isNull()
    }

    @Test
    fun get() {
        val result = OAuthConfigurationProvider(
            buildMeta = aBuildMeta(
                applicationName = "myName",
            ),
            oAuthRedirectUrlProvider = FakeOAuthRedirectUrlProvider(),
        ).get()
        assertThat(result.clientName).isEqualTo("myName")
        assertThat(result.redirectUri).isEqualTo(FAKE_REDIRECT_URL)
    }
}
