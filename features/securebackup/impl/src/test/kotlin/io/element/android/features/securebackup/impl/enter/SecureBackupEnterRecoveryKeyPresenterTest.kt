/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.securebackup.impl.enter

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyUserStory
import io.element.android.features.securebackup.impl.setup.views.RecoveryKeyViewState
import io.element.android.features.securebackup.impl.tools.RecoveryKeyTools
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.matrix.api.encryption.EncryptionService
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.encryption.FakeEncryptionService
import io.element.android.tests.testutils.WarmUpRule
import io.element.android.tests.testutils.awaitLastSequentialItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class SecureBackupEnterRecoveryKeyPresenterTest {
    @get:Rule
    val warmUpRule = WarmUpRule()

    @Test
    fun `present - initial state`() = runTest {
        val presenter = createPresenter()
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            assertThat(initialState.isSubmitEnabled).isFalse()
            assertThat(initialState.recoveryKey.text.toString()).isEmpty()
            assertThat(initialState.submitAction).isEqualTo(AsyncAction.Uninitialized)
            assertThat(initialState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                    formattedRecoveryKey = "",
                    displayTextFieldContents = false,
                    inProgress = false,
                )
            )
        }
    }

    @Test
    fun `present - enter recovery key`() = runTest {
        val encryptionService = FakeEncryptionService(checkRecoveryKeyLambda = { Result.success(true) })
        val presenter = createPresenter(encryptionService)
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.recoveryKey.setTextAndPlaceCursorAtEnd("a valid recovery passphrase")
            val checkingState = awaitItem()
            assertThat(checkingState.isSubmitEnabled).isFalse()
            assertThat(checkingState.validationAction).isEqualTo(AsyncAction.Loading)
            val withRecoveryKeyState = awaitItem()
            assertThat(withRecoveryKeyState.isSubmitEnabled).isTrue()
            assertThat(withRecoveryKeyState.recoveryKeyViewState).isEqualTo(
                RecoveryKeyViewState(
                    recoveryKeyUserStory = RecoveryKeyUserStory.Enter,
                    formattedRecoveryKey = "a valid recovery passphrase",
                    displayTextFieldContents = false,
                    inProgress = false,
                )
            )
            encryptionService.givenRecoverFailure(AN_EXCEPTION)
            withRecoveryKeyState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            val loadingState = awaitItem()
            assertThat(loadingState.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(loadingState.isSubmitEnabled).isFalse()
            val errorState = awaitItem()
            assertThat(errorState.submitAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
            assertThat(errorState.isSubmitEnabled).isFalse()
            errorState.eventSink(SecureBackupEnterRecoveryKeyEvent.ClearDialog)
            val clearedState = awaitItem()
            assertThat(clearedState.submitAction).isEqualTo(AsyncAction.Uninitialized)
            assertThat(clearedState.isSubmitEnabled).isTrue()
            encryptionService.givenRecoverFailure(null)
            clearedState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            val loadingState2 = awaitItem()
            assertThat(loadingState2.submitAction).isEqualTo(AsyncAction.Loading)
            assertThat(loadingState2.isSubmitEnabled).isFalse()
            val finalState = awaitItem()
            assertThat(finalState.submitAction).isEqualTo(AsyncAction.Success(Unit))
            assertThat(finalState.isSubmitEnabled).isFalse()
        }
    }

    @Test
    fun `密钥不匹配时按钮禁用且键盘提交也不触发恢复`() = runTest {
        val presenter = createPresenter(FakeEncryptionService(checkRecoveryKeyLambda = { Result.success(false) }))
        moleculeFlow(RecompositionMode.Immediate) { presenter.present() }.test {
            awaitItem().recoveryKey.setTextAndPlaceCursorAtEnd("1234")
            assertThat(awaitItem().isSubmitEnabled).isFalse()
            val invalidState = awaitItem()
            assertThat(invalidState.validationAction).isEqualTo(AsyncAction.Success(false))
            assertThat(invalidState.isSubmitEnabled).isFalse()
            invalidState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            expectNoEvents()
        }
    }

    @Test
    fun `已通过的密钥一经修改立即禁用按钮并取消过期检查`() = runTest {
        val presenter = createPresenter(FakeEncryptionService(checkRecoveryKeyLambda = {
            delay(500)
            Result.success(it == "correct")
        }))
        moleculeFlow(RecompositionMode.Immediate) { presenter.present() }.test {
            awaitItem().recoveryKey.setTextAndPlaceCursorAtEnd("correct")
            val checkingState = awaitItem()
            checkingState.eventSink(SecureBackupEnterRecoveryKeyEvent.Submit)
            val validState = awaitItem()
            assertThat(validState.isSubmitEnabled).isTrue()
            validState.recoveryKey.setTextAndPlaceCursorAtEnd("wrong")
            val editingState = awaitItem()
            assertThat(editingState.isSubmitEnabled).isFalse()
            editingState.recoveryKey.setTextAndPlaceCursorAtEnd("")
            val emptyState = awaitItem()
            assertThat(emptyState.isSubmitEnabled).isFalse()
            assertThat(emptyState.validationAction).isEqualTo(AsyncAction.Uninitialized)
            expectNoEvents()
        }
    }

    @Test
    fun `检查失败时禁用按钮且重试成功后启用`() = runTest {
        var result = Result.failure<Boolean>(AN_EXCEPTION)
        val presenter = createPresenter(FakeEncryptionService(checkRecoveryKeyLambda = { result }))
        moleculeFlow(RecompositionMode.Immediate) { presenter.present() }.test {
            awaitItem().recoveryKey.setTextAndPlaceCursorAtEnd("correct")
            awaitItem()
            val failedState = awaitItem()
            assertThat(failedState.validationAction).isEqualTo(AsyncAction.Failure(AN_EXCEPTION))
            assertThat(failedState.isSubmitEnabled).isFalse()
            result = Result.success(true)
            failedState.eventSink(SecureBackupEnterRecoveryKeyEvent.RetryValidation)
            assertThat(awaitItem().isSubmitEnabled).isFalse()
            assertThat(awaitItem().isSubmitEnabled).isTrue()
        }
    }

    @Test
    fun `present - a pasted recovery key loses its spaces, but typing a key keeps them`() = runTest {
        val presenter = createPresenter(FakeEncryptionService(checkRecoveryKeyLambda = { Result.success(true) }))
        moleculeFlow(RecompositionMode.Immediate) {
            presenter.present()
        }.test {
            val initialState = awaitItem()
            initialState.enterRecoveryKey(A_FORMATTED_RECOVERY_KEY)
            val pastedState = awaitLastSequentialItem()
            assertThat(pastedState.recoveryKey.text.toString()).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
            assertThat(pastedState.recoveryKeyViewState.formattedRecoveryKey).isEqualTo(A_FORMATTED_RECOVERY_KEY.replace(" ", ""))
            pastedState.enterRecoveryKey("1234 5678")
            assertThat(awaitLastSequentialItem().recoveryKey.text.toString()).isEqualTo("1234 5678")
        }
    }

    private companion object {
        const val A_FORMATTED_RECOVERY_KEY = "EsTM njec uHYA yHmh dQdW Nj4o bNRU 9jMN XGMc KUNM UFr5 R8GY"
    }

    /**
     * Replaces the text of the recovery key field the way the text field does it, i.e. applying the input transformation.
     */
    private fun SecureBackupEnterRecoveryKeyState.enterRecoveryKey(text: String) {
        recoveryKey.edit {
            replace(0, length, text)
            with(recoveryKeyInputTransformation) { transformInput() }
        }
    }

    private fun createPresenter(
        encryptionService: EncryptionService = FakeEncryptionService(),
    ) = SecureBackupEnterRecoveryKeyPresenter(
        encryptionService = encryptionService,
        recoveryKeyTools = RecoveryKeyTools(),
    )
}
