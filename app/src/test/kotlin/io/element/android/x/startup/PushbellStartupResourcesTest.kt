package io.element.android.x.startup

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.util.TypedValue
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.api.auth.OAuthConfig
import io.element.android.x.BuildConfig
import io.element.android.x.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [24, 28, 31, 36])
class PushbellStartupResourcesTest {
    @Test
    fun `日夜模式恢复官方默认启动窗口`() {
        val application = RuntimeEnvironment.getApplication()
        for (nightMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val configuration = Configuration(application.resources.configuration)
            configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
            val context = application.createConfigurationContext(configuration)
            val expectedColor = if (nightMode == Configuration.UI_MODE_NIGHT_YES) Color.rgb(16, 19, 23) else Color.WHITE
            for (style in listOf(R.style.Theme_ElementX_Splash, R.style.Theme_ElementX)) {
                val theme = context.resources.newTheme()
                theme.applyStyle(style, true)
                val value = TypedValue()
                assertThat(theme.resolveAttribute(android.R.attr.windowBackground, value, true)).isTrue()
                assertThat(value.data).isEqualTo(expectedColor)
            }
            val splashTheme = context.resources.newTheme()
            splashTheme.applyStyle(R.style.Theme_ElementX_Splash, true)
            val icon = TypedValue()
            assertThat(splashTheme.resolveAttribute(androidx.core.splashscreen.R.attr.windowSplashScreenAnimatedIcon, icon, true)).isTrue()
            assertThat(icon.resourceId).isEqualTo(R.drawable.transparent)
        }
    }

    @Test
    fun `真实回调资源符合 MAS 域名规则且能路由回应用`() {
        val application = RuntimeEnvironment.getApplication()
        val scheme = application.getString(R.string.login_redirect_scheme)
        val reverseHost = URI(OAuthConfig.CLIENT_URI).host.split('.').reversed().joinToString(".")
        assertThat(scheme == reverseHost || scheme.startsWith(reverseHost + ".")).isTrue()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(scheme + ":/?code=test&state=test"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addCategory(Intent.CATEGORY_DEFAULT)
        val activities = application.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        assertThat(activities.any { it.activityInfo.packageName == BuildConfig.APPLICATION_ID }).isTrue()
    }
}
