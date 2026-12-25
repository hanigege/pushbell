/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x.oidc

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.auth.OAuthConfig
import io.element.android.services.toolbox.test.strings.FakeStringProvider
import io.element.android.x.BuildConfig
import io.element.android.x.R
import org.junit.Test
import java.net.URI

class DefaultOAuthRedirectUrlProviderTest {
    @Test
    fun `Pushbell回调满足 MAS 的反向域名约束`() {
        val scheme = BuildConfig.APPLICATION_ID
        val provider = DefaultOAuthRedirectUrlProvider(FakeStringProvider(defaultResult = scheme))
        val redirect = URI(provider.provide())
        val client = URI(OAuthConfig.CLIENT_URI)
        val reverseHost = client.host.split('.').reversed().joinToString(".")
        assertThat(client.scheme).isEqualTo("https")
        assertThat(client.host).isEqualTo("pushbell.example.org")
        assertThat(redirect.scheme == reverseHost || redirect.scheme.startsWith(reverseHost + ".")).isTrue()
        assertThat(redirect.rawAuthority).isNull()
        assertThat(redirect.rawFragment).isNull()
        assertThat(redirect.path).isEqualTo("/")
    }

    @Test
    fun `test provide`() {
        val stringProvider = FakeStringProvider(
            defaultResult = "str"
        )
        val sut = DefaultOAuthRedirectUrlProvider(
            stringProvider = stringProvider,
        )
        val result = sut.provide()
        assertThat(result).isEqualTo("str:/")
        assertThat(stringProvider.lastResIdParam).isEqualTo(R.string.login_redirect_scheme)
    }
}
