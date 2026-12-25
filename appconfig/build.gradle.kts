import config.BuildTimeConfig
import extension.buildConfigFieldStr

/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2022-2024 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
plugins {
    id("io.element.android-library")
}

android {
    namespace = "io.element.android.appconfig"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        // Pushbell parameters, sourced from pushbell.properties via BuildTimeConfig.
        buildConfigFieldStr(name = "PUSHBELL_APP_NAME", value = config.PushbellProperties.get("app.name", "Pushbell"))
        buildConfigFieldStr(name = "PUSHBELL_HOMESERVER_DOMAIN", value = config.PushbellProperties.get("homeserver.domain", "example.com"))
        buildConfigFieldStr(name = "PUSHBELL_HOMESERVER_URL", value = config.PushbellProperties.get("homeserver.url", "https://matrix.example.com"))
        buildConfigFieldStr(name = "PUSHBELL_NTFY_HTTP_BASE", value = config.PushbellProperties.get("ntfy.httpBase", "https://ntfy.example.com"))
        buildConfigFieldStr(name = "PUSHBELL_NTFY_WS_BASE", value = config.PushbellProperties.get("ntfy.wsBase", "wss://ntfy.example.com"))
        buildConfigFieldStr(name = "PUSHBELL_NTFY_USERNAME", value = config.PushbellProperties.get("ntfy.username", "pushbell"))
        buildConfigFieldStr(name = "PUSHBELL_NTFY_PASSWORD", value = config.PushbellProperties.get("ntfy.password", "CHANGE_ME_PLACEHOLDER_PASSWORD"))
        buildConfigFieldStr(name = "PUSHBELL_BUILTIN_DOMAINS", value = config.PushbellProperties.get("push.builtinDomains", "example.com"))
        buildConfigFieldStr(
            name = "URL_POLICY",
            value = if (isEnterpriseBuild) {
                BuildTimeConfig.URL_POLICY ?: ""
            } else {
                "https://element.io/cookie-policy"
            },
        )
        buildConfigFieldStr(
            name = "BUG_REPORT_URL",
            value = if (isEnterpriseBuild) {
                BuildTimeConfig.BUG_REPORT_URL ?: ""
            } else {
                "https://rageshakes.element.io/api/submit"
            },
        )
        buildConfigFieldStr(
            name = "BUG_REPORT_APP_NAME",
            value = if (isEnterpriseBuild) {
                BuildTimeConfig.BUG_REPORT_APP_NAME ?: ""
            } else {
                "element-x-android"
            },
        )
    }
}

dependencies {
    implementation(libs.androidx.annotationjvm)
    implementation(libs.androidx.corektx)
    implementation(projects.libraries.matrix.api)
}
