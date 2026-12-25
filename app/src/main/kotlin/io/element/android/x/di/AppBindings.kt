/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Multibinds
import io.element.android.features.callnative.api.NativeCallScreenHost
import io.element.android.features.enterprise.api.AppStartupHook
import io.element.android.features.enterprise.api.EnterpriseService
import io.element.android.features.lockscreen.api.LockScreenEntryPoint
import io.element.android.features.lockscreen.api.LockScreenService
import io.element.android.features.migration.api.MigrationEntryPoint
import io.element.android.features.rageshake.api.reporter.BugReporter
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.utils.snackbar.SnackbarDispatcher
import io.element.android.libraries.di.identifiers.SentrySdkDsn
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.matrix.api.platform.InitPlatformService
import io.element.android.libraries.matrix.api.tracing.TracingService
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import io.element.android.libraries.push.api.push.FetchPushForegroundServiceManager
import io.element.android.libraries.pushproviders.api.PushHandler
import io.element.android.libraries.pushstore.api.clientsecret.PushClientSecret
import io.element.android.libraries.matrix.api.MatrixClientProvider
import io.element.android.libraries.sessionstorage.api.SessionStore
import io.element.android.services.appnavstate.api.AppForegroundStateService
import io.element.android.services.analytics.api.AnalyticsService

@ContributesTo(AppScope::class)
interface AppBindings {
    fun snackbarDispatcher(): SnackbarDispatcher

    fun tracingService(): TracingService

    fun platformService(): InitPlatformService

    fun bugReporter(): BugReporter

    fun lockScreenService(): LockScreenService

    fun preferencesStore(): AppPreferencesStore

    /** For the Pushbell background-sync fallback. See docs/PUSHBELL.md. */
    fun sessionStore(): SessionStore

    /** For the Pushbell built-in push registration. See docs/PUSHBELL.md. */
    fun matrixClientProvider(): MatrixClientProvider

    /** For the Pushbell background-sync fallback. See docs/PUSHBELL.md. */
    fun appForegroundStateService(): AppForegroundStateService

    /** For the Pushbell built-in push: trigger upstream fetch/decrypt on push arrival. */
    fun pushHandler(): PushHandler

    /** For the Pushbell built-in push: map the push topic's session to a client secret. */
    fun pushClientSecret(): PushClientSecret

    /** For the Pushbell built-in push: keep the device awake while the fetch work runs. */
    fun fetchPushForegroundServiceManager(): FetchPushForegroundServiceManager

    fun migrationEntryPoint(): MigrationEntryPoint

    fun lockScreenEntryPoint(): LockScreenEntryPoint

    fun analyticsService(): AnalyticsService

    fun enterpriseService(): EnterpriseService

    fun featureFlagService(): FeatureFlagService

    fun buildMeta(): BuildMeta

    /** For `ElementXApplication`, which the native call screen asks for its host. */
    fun nativeCallScreenHost(): NativeCallScreenHost

    fun sentrySdkDsn(): SentrySdkDsn?

    @Multibinds(allowEmpty = true)
    fun appStartupHooks(): Set<AppStartupHook>
}
