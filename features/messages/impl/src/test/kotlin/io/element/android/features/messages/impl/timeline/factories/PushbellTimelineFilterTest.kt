package io.element.android.features.messages.impl.timeline.factories

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.element.android.features.messages.impl.fixtures.aTimelineItemsFactory
import io.element.android.libraries.matrix.api.core.UniqueId
import io.element.android.libraries.matrix.api.timeline.MatrixTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.event.InReplyTo
import io.element.android.libraries.matrix.api.timeline.item.event.ProfileDetails
import io.element.android.libraries.matrix.api.timeline.item.virtual.VirtualTimelineItem
import io.element.android.libraries.matrix.test.AN_EVENT_ID
import io.element.android.libraries.matrix.test.A_USER_ID
import io.element.android.libraries.matrix.test.timeline.aMessageContent
import io.element.android.libraries.matrix.test.timeline.aRedactedContent
import io.element.android.libraries.matrix.test.timeline.anEventTimelineItem
import kotlinx.coroutines.test.runTest
import org.junit.Test

class PushbellTimelineFilterTest {
    @Test
    fun `删除后从已渲染时间线移除`() = runTest {
        val factory = aTimelineItemsFactory(
            config = TimelineItemsFactoryConfig(computeReadReceipts = false, computeReactions = false),
        )
        val message = MatrixTimelineItem.Event(UniqueId("message"), anEventTimelineItem(content = aMessageContent()))
        factory.timelineItems.test {
            factory.replaceWith(listOf(message), emptyList(), renderReadReceipts = false)
            assertThat(awaitItem()).hasSize(1)
            val deleted = message.copy(event = message.event.copy(content = aRedactedContent()))
            factory.replaceWith(listOf(deleted), emptyList(), renderReadReceipts = false)
            assertThat(awaitItem()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `普通删除消息和空日期分隔线均不可见`() {
        val divider = MatrixTimelineItem.Virtual(UniqueId("day"), VirtualTimelineItem.DayDivider(0))
        val deleted = MatrixTimelineItem.Event(UniqueId("deleted"), anEventTimelineItem(content = aRedactedContent()))
        assertThat(hideDeletedMessages(listOf(divider, deleted))).isEmpty()
    }

    @Test
    fun `引用中的删除消息仍由官方引用逻辑处理`() {
        val quote = InReplyTo.Ready(AN_EVENT_ID, aRedactedContent(), A_USER_ID, ProfileDetails.Unavailable)
        val reply = MatrixTimelineItem.Event(UniqueId("reply"), anEventTimelineItem(content = aMessageContent(inReplyTo = quote)))
        assertThat(hideDeletedMessages(listOf(reply))).containsExactly(reply)
        assertThat(reply.event.inReplyTo()).isSameInstanceAs(quote)
    }

    @Test
    fun `正常消息和对应日期仍然保留`() {
        val divider = MatrixTimelineItem.Virtual(UniqueId("day"), VirtualTimelineItem.DayDivider(0))
        val message = MatrixTimelineItem.Event(UniqueId("message"), anEventTimelineItem(content = aMessageContent()))
        assertThat(hideDeletedMessages(listOf(divider, message))).containsExactly(divider, message).inOrder()
    }
}
