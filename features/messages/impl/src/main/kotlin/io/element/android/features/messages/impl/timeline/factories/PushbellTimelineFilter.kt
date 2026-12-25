package io.element.android.features.messages.impl.timeline.factories

import io.element.android.libraries.matrix.api.timeline.MatrixTimelineItem
import io.element.android.libraries.matrix.api.timeline.item.EventThreadInfo
import io.element.android.libraries.matrix.api.timeline.item.event.RedactedContent
import io.element.android.libraries.matrix.api.timeline.item.virtual.VirtualTimelineItem

// 只过滤顶层时间线事件，MessageContent 内的引用预览交给官方逻辑处理。
internal fun hideDeletedMessages(items: List<MatrixTimelineItem>): List<MatrixTimelineItem> {
    // 话题根消息承载引用入口，作为引用例外保留。
    val visible = items.filterNot {
        it is MatrixTimelineItem.Event && it.event.content is RedactedContent &&
            it.event.threadInfo() !is EventThreadInfo.ThreadRoot
    }
    return visible.filterIndexed { index, item ->
        item !is MatrixTimelineItem.Virtual || item.virtual !is VirtualTimelineItem.DayDivider ||
            visible.asSequence().drop(index + 1)
                .takeWhile { it !is MatrixTimelineItem.Virtual || it.virtual !is VirtualTimelineItem.DayDivider }
                .any { it is MatrixTimelineItem.Event }
    }
}
