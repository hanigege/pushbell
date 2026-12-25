/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.appconfig

/**
 * Pushbell runtime parameters. Values come from `pushbell.properties` in the
 * repo root, injected at build time via BuildConfig. Edit that file only.
 * Pushbell 运行参数，源头是仓库根目录 pushbell.properties，构建期注入。
 */
object PushbellConfig {
    val APP_NAME: String = BuildConfig.PUSHBELL_APP_NAME
    val HOMESERVER_DOMAIN: String = BuildConfig.PUSHBELL_HOMESERVER_DOMAIN
    val HOMESERVER_URL: String = BuildConfig.PUSHBELL_HOMESERVER_URL
    val NTFY_HTTP_BASE: String = BuildConfig.PUSHBELL_NTFY_HTTP_BASE
    val NTFY_WS_BASE: String = BuildConfig.PUSHBELL_NTFY_WS_BASE
    val NTFY_USERNAME: String = BuildConfig.PUSHBELL_NTFY_USERNAME
    val NTFY_PASSWORD: String = BuildConfig.PUSHBELL_NTFY_PASSWORD
    val BUILTIN_PUSH_DOMAINS: List<String> =
        BuildConfig.PUSHBELL_BUILTIN_DOMAINS.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}
