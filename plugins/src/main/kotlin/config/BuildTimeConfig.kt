/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package config

object BuildTimeConfig {
    val APPLICATION_ID: String get() = PushbellProperties.get("app.applicationId", "org.example.pushbell")
    val APPLICATION_NAME: String get() = PushbellProperties.get("app.name", "Pushbell")
    val METADATA_HOST_REVERSED: String? get() = APPLICATION_ID
    val OAUTH_CLIENT_URL_PATH: String? = "apps/android"
    val URL_WEBSITE: String? get() = PushbellProperties.get("oauth.clientUri", "https://pushbell.example.org/")
    val URL_LOGO: String? = null
    val URL_COPYRIGHT: String? = null
    val URL_ACCEPTABLE_USE: String? = null
    val URL_PRIVACY: String? = null
    val URL_POLICY: String? = null
    val SERVICES_MAPTILER_BASE_URL: String? = null
    val SERVICES_MAPTILER_APIKEY: String? = null
    val SERVICES_MAPTILER_LIGHT_MAPID: String? = null
    val SERVICES_MAPTILER_DARK_MAPID: String? = null
    val SERVICES_POSTHOG_HOST: String? = null
    val SERVICES_POSTHOG_APIKEY: String? = null
    val SERVICES_SENTRY_DSN: String? = null
    val SERVICES_SENTRY_DSN_RUST: String? = null
    val BUG_REPORT_URL: String? = null
    val BUG_REPORT_APP_NAME: String? = null
    const val PUSH_CONFIG_INCLUDE_FIREBASE: Boolean = true
    const val PUSH_CONFIG_INCLUDE_UNIFIED_PUSH: Boolean = true
    val PUSHER_APP_ID_RELEASE: String? = null
    val PUSHER_APP_ID_DEBUG: String? = null
    val PUSHER_APP_ID_NIGHTLY: String? = null
    const val ELEMENT_LINKS_ENABLED: Boolean = true
    const val ELEMENT_MOBILE_LINK_PATH: String = "/element/"
    const val MATRIX_SCHEME_LINKS_ENABLED: Boolean = false
}

/**
 * Pushbell: single source of truth is `pushbell.properties` in the repo root.
 * Read at build-configuration time; edit that file, not this one.
 */
object PushbellProperties {
    // No caching: this class lives in the Gradle daemon, and the same daemon
    // may configure several checkouts (e.g. a private variant and the public
    // sample) back to back. Reading the files on every get() and locating
    // them from the current working directory each time guarantees each
    // checkout gets its own parameters (package id, version, ntfy account).
    private fun load(): Map<String, String> {
        // settings.gradle.kts records this checkout's root in a system
        // property on every build; the daemon's user.dir does not change
        // between builds, so it is only a fallback.
        val root = System.getProperty("pushbell.properties.dir")
        var dir: java.io.File? = java.io.File(root ?: System.getProperty("user.dir")).absoluteFile
        var file: java.io.File? = null
        while (dir != null && file == null) {
            val candidate = java.io.File(dir, "pushbell.properties")
            if (candidate.isFile) file = candidate else dir = dir.parentFile
        }
        val props = java.util.Properties()
        file?.inputStream()?.use { props.load(it) }
        // Local overrides (e.g. real ntfy password) live in the gitignored
        // pushbell.properties.local next to pushbell.properties.
        file?.parentFile?.resolve("pushbell.properties.local")
            ?.takeIf { it.isFile }
            ?.inputStream()?.use { props.load(it) }
        return props.stringPropertyNames().associateWith { props.getProperty(it).trim() }
    }

    fun get(key: String, default: String): String = load()[key]?.takeIf { it.isNotEmpty() } ?: default
}
