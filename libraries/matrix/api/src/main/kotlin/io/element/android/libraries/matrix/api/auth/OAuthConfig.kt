/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.auth

object OAuthConfig {
    // MAS 要求客户端网址的反向域名与包名回调 scheme 匹配；值来自 pushbell.properties 的 oauth.clientUri。
    val CLIENT_URI: String = io.element.android.libraries.matrix.api.BuildConfig.CLIENT_URI

    // 未发布Pushbell的公开图片或条款页面时，不提交 Element 域名的品牌元数据。
    val LOGO_URI: String? = null
    val TOS_URI: String? = null
    val POLICY_URI: String? = null

    // Some homeservers/auth issuers don't support dynamic client registration, and have to be registered manually
    val STATIC_REGISTRATIONS = mapOf(
        "https://id.thirdroom.io/realms/thirdroom" to "elementx",
    )
}
