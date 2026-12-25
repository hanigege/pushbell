package io.element.android.x.fallback

import android.app.Application
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class PushbellPushPayloadTest {
    @Test
    fun `gateway notification shape parses`() {
        // ntfy Matrix 网关实测转发形态：notification 包 event_id/room_id/counts，
        // devices[].data 带 format 与 cs（解析不依赖 devices）。
        val payload = PushbellPushPayload.parse(
            """{"notification": {"event_id": "${'$'}abc", "room_id": "!room:example.org",
                "counts": {"unread": 3}, "prio": "high",
                "devices": [{"app_id": "x.push", "pushkey": "https://example.org/up1?up=1",
                             "data": {"format": "event_id_only", "cs": "secret"}}]}}""",
        )
        assertThat(payload).isEqualTo(PushbellPushPayload("${'$'}abc", "!room:example.org", 3))
    }

    @Test
    fun `missing counts gives null unread`() {
        val payload = PushbellPushPayload.parse(
            """{"notification": {"event_id": "${'$'}abc", "room_id": "!room:example.org"}}""",
        )
        assertThat(payload?.unread).isNull()
    }

    @Test
    fun `invalid payloads give null`() {
        assertThat(PushbellPushPayload.parse(null)).isNull()
        assertThat(PushbellPushPayload.parse("")).isNull()
        assertThat(PushbellPushPayload.parse("not json")).isNull()
        assertThat(PushbellPushPayload.parse("""{"notification": {"room_id": "!r:e.org"}}""")).isNull()
        assertThat(PushbellPushPayload.parse("""{"notification": {"event_id": "${'$'}a"}}""")).isNull()
    }
}
