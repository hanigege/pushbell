/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x.fallback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.x.R
import io.element.android.x.di.AppBindings
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Pushbell后台同步兜底（正式版，取代探针）。
 *
 * 背景：墙内无 FCM，推送靠 ntfy 长连接（UnifiedPush），国产 ROM 会静默杀掉它，
 * 用户无从得知。本兜底每 30 分钟由系统叫醒一次（WorkManager 周期任务，
 * 已在默认电池设置下真机验证执行率），直连 homeserver 查未读通知，
 * 有新未读且近期没收到过推送时，弹一条汇总通知。
 *
 * 设计原则（方便跟官方升级）：
 * - 全部逻辑在本包内，上游文件只留最小触点，清单见 docs/PUSHBELL.md。
 * - 本兜底不打开 Rust SDK 加密库、不走 sliding sync，只用标准 Matrix CS API
 *   `GET /_matrix/client/v3/notifications`（自带 push rules 过滤）+ 现有 SessionStore。
 * - 具体通知走另一条路：内置推送到达时触发上游 PushHandler 拉取解密
 *   （见 PushbellPushService.triggerNativeNotification，加密房正文由此而来）；
 *   本兜底只在具体通知超时未到时发汇总（未加密房带正文），具体一到就撤，不双挂。
 */
object PushbellFallback {
    private const val WORK_NAME = "pushbell-background-fallback"
    private const val PROBE_WORK_NAME = "pushbell-background-probe"
    private const val LOG_FILE = "pushbell-fallback-log.txt"
    /** 单条事件限长（字符）：一条就是一行，防异常长消息撑爆日志。 */
    private const val MAX_LOG_LINE_CHARS = 2000

    /** 日志读写锁：兜底 worker、推送服务、延迟复查线程都会写，防并发截断互相覆盖。 */
    private val logLock = Any()

    /** 与 UnifiedPush 接收器共用的 prefs 名/键（接收器侧为两行内联代码，改名须同步）。 */
    const val PREFS_NAME = "pushbell_fallback"
    const val KEY_LAST_PUSH_AT = "last_push_at"

    private const val KEY_LAST_NOTIFIED_EVENT = "last_notified_event"
    private const val KEY_LAST_UNREAD_COUNT = "last_unread_count"

    /** 近期收到过推送则跳过：推送链路健康时不重复打扰，也省电。 */
    private const val PUSH_RECENT_MS = 40 * 60 * 1000L

    private const val CHANNEL_ID = "pushbell_fallback"
    private const val NOTIFICATION_ID = 0x4d54 // "MT"

    fun schedule(context: Context) {
        val workManager = WorkManager.getInstance(context)
        // 探针版遗留的周期任务一并取消，避免双跑。
        workManager.cancelUniqueWork(PROBE_WORK_NAME)
        val request = PeriodicWorkRequestBuilder<PushbellFallbackWorker>(30, TimeUnit.MINUTES).build()
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /** 一轮检查。返回结果摘要（同时写日志，供状态页查看）。 */
    @Volatile private var lastCheckAt = 0L

    fun checkOnce(context: Context, force: Boolean = false, nativeWaitMs: Long = 5_000L): String {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastCheckAt < 15_000L) return "skip: checked just now"
        lastCheckAt = nowMs
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()

        val bindings = context.bindings<AppBindings>()
        if (bindings.appForegroundStateService().isInForeground.value) {
            return log(context, "skip: app in foreground")
        }
        val lastPushAt = prefs.getLong(KEY_LAST_PUSH_AT, 0L)
        if (!force && lastPushAt > 0 && now - lastPushAt < PUSH_RECENT_MS) {
            return log(context, "skip: push received ${((now - lastPushAt) / 60000)}m ago")
        }

        val sessions = runBlocking { bindings.sessionStore().getAllSessions() }
            .filter { it.isTokenValid }
        if (sessions.isEmpty()) {
            return log(context, "skip: no valid session")
        }

        var totalUnread = 0
        var newestEventId: String? = null
        var newestTs = 0L
        val unreadItems = mutableListOf<UnreadItem>()
        val errors = mutableListOf<String>()
        for (session in sessions) {
            runCatching {
                val result = try {
                    fetchUnread(session.homeserverUrl, session.accessToken)
                } catch (e: IllegalStateException) {
                    if (e.message != "HTTP 401") throw e
                    // 存量 access token 过期：仅 getOrRestore 不会刷新（2026-12-20 实测连串 401），
                    // 必须让 SDK 真发请求遇 401 自动用 refresh token 换新令牌并写回 SessionStore。
                    // pushbell.16 起用轻量 getProfile 触发，不再 startSync 整套 sliding sync 突发（耗电）。
                    val client = runBlocking {
                        bindings.matrixClientProvider().getOrRestore(UserId(session.userId)).getOrThrow()
                    }
                    runBlocking { client.getProfile(UserId(session.userId)) }
                    var fresh = session
                    repeat(25) {
                        if (fresh.accessToken != session.accessToken) return@repeat
                        Thread.sleep(1000)
                        fresh = runBlocking { bindings.sessionStore().getAllSessions() }
                            .firstOrNull { it.userId == session.userId } ?: session
                    }
                    if (fresh.accessToken == session.accessToken) {
                        log(context, "token refresh: no new token after profile")
                    }
                    fetchUnread(fresh.homeserverUrl, fresh.accessToken)
                }
                totalUnread += result.unreadCount
                unreadItems += result.items
                if (result.newestTs > newestTs) {
                    newestTs = result.newestTs
                    newestEventId = result.newestEventId
                }
            }.onFailure { errors += "${session.userId}: ${it.message}" }
        }
        if (errors.isNotEmpty() && totalUnread == 0 && newestEventId == null) {
            // 常见原因：access token 过期（MAS 刷新需 App 前台运行）。不弹通知，等下轮。
            return log(context, "error: ${errors.joinToString("; ")}")
        }

        val lastNotified = prefs.getString(KEY_LAST_NOTIFIED_EVENT, null)
        val shouldNotify = PushbellFallbackDecision.shouldNotify(
            unreadCount = totalUnread,
            newestEventId = newestEventId,
            lastNotifiedEventId = lastNotified,
        )
        prefs.edit()
            .putInt(KEY_LAST_UNREAD_COUNT, totalUnread)
            .apply {
                if (shouldNotify && newestEventId != null) {
                    putString(KEY_LAST_NOTIFIED_EVENT, newestEventId)
                }
                if (totalUnread == 0) {
                    // 全部已读后清掉标记，之后的新消息重新提醒。
                    remove(KEY_LAST_NOTIFIED_EVENT)
                }
            }
            .apply()

        // 具体消息通知已在通知栏时汇总冗余（双占双响）：撤掉汇总不发。
        // 推送触发时具体通知可能晚到，下面按 nativeWaitMs 等待再决定；兜底查到未读
        // 且无具体通知时才发汇总。全部已读也撤汇总。
        if (totalUnread == 0 || hasNativeMessageNotification(context)) {
            cancelSummary(context)
            return log(context, "ok: unread=$totalUnread newest=$newestEventId (summary suppressed)")
        }
        return if (shouldNotify) {
            // 推送触发时原生拉取解密需要时间（nativeWaitMs 由调用方给，推送路径 20 秒）：
            // 等满还没具体通知才发汇总，避免汇总先响、具体后到双挂。
            val deadline = System.currentTimeMillis() + nativeWaitMs
            while (System.currentTimeMillis() < deadline) {
                if (hasNativeMessageNotification(context)) {
                    cancelSummary(context)
                    return log(context, "ok: unread=$totalUnread newest=$newestEventId (native arrived)")
                }
                Thread.sleep(1000)
            }
            notifySummary(context, totalUnread, unreadItems.sortedByDescending { it.ts })
            // 具体通知可能晚于 5 秒等待才到（同步慢时实测约 1 分钟，2026-12-24）：
            // 汇总发出后再延迟复查两次，具体通知一到就撤汇总，防双挂。
            Thread {
                for (delayMs in longArrayOf(15_000L, 45_000L)) {
                    Thread.sleep(delayMs)
                    if (hasNativeMessageNotification(context)) {
                        cancelSummary(context)
                        log(context, "summary cancelled: native arrived late")
                        break
                    }
                }
            }.start()
            log(context, "notified: unread=$totalUnread newest=$newestEventId")
        } else {
            log(context, "ok: unread=$totalUnread newest=$newestEventId (no new)")
        }
    }

    private data class UnreadItem(
        val sender: String,
        val roomId: String,
        val body: String?,
        val ts: Long,
        val homeserverUrl: String,
        val accessToken: String,
    )

    private data class UnreadResult(
        val unreadCount: Int,
        val newestEventId: String?,
        val newestTs: Long,
        val items: List<UnreadItem> = emptyList(),
    )

    private fun fetchUnread(homeserverUrl: String, accessToken: String): UnreadResult {
        val base = homeserverUrl.trimEnd('/')
        val url = URL("$base/_matrix/client/v3/notifications?limit=50")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP $code")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val notifications = JSONObject(body).optJSONArray("notifications")
                ?: return UnreadResult(0, null, 0)
            var unread = 0
            var newestId: String? = null
            var newestTs = 0L
            val items = mutableListOf<UnreadItem>()
            for (i in 0 until notifications.length()) {
                val item = notifications.optJSONObject(i) ?: continue
                if (item.optBoolean("read", true)) continue
                unread++
                val ts = item.optLong("ts", 0L)
                val event = item.optJSONObject("event")
                if (ts >= newestTs) {
                    newestTs = ts
                    newestId = event?.optString("event_id")
                }
                // 内容通知：未加密房 event.content.body 直接可读；加密房无 body 回退汇总。
                val content = event?.optJSONObject("content")
                val body = when {
                    event?.optString("type") != "m.room.message" -> null
                    content == null -> null
                    else -> when (content.optString("msgtype")) {
                        "m.image" -> "[图片]"
                        "m.video" -> "[视频]"
                        "m.audio" -> "[语音]"
                        "m.file" -> "[文件] " + content.optString("body")
                        else -> content.optString("body").takeIf { it.isNotBlank() }
                    }
                }
                items += UnreadItem(
                    sender = event?.optString("sender").orEmpty(),
                    roomId = item.optString("room_id"),
                    body = body,
                    ts = ts,
                    homeserverUrl = homeserverUrl,
                    accessToken = accessToken,
                )
            }
            return UnreadResult(unread, newestId, newestTs, items)
        } finally {
            connection.disconnect()
        }
    }

    /** 通知栏里是否已有上游具体消息通知（排除汇总/常驻推送/诊断类）。 */
    private fun hasNativeMessageNotification(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching {
            manager.activeNotifications.any {
                it.id != NOTIFICATION_ID && it.id != 0x4d55 && it.id != 1001 &&
                    it.id != 888 && it.id != 889 &&
                    it.notification.channelId != CHANNEL_ID
            }
        }.getOrDefault(false)
    }

    private fun cancelSummary(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }

    private val APP_TITLE: String get() = io.element.android.appconfig.PushbellConfig.APP_NAME

    /** 房间名（一次请求，失败回退发送者名）。 */
    private fun fetchRoomName(item: UnreadItem): String? = runCatching {
        val base = item.homeserverUrl.trimEnd('/')
        val room = java.net.URLEncoder.encode(item.roomId, "UTF-8")
        val connection = (URL("$base/_matrix/client/v3/rooms/$room/state/m.room.name/")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Authorization", "Bearer ${item.accessToken}")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                .optString("name").takeIf { it.isNotBlank() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun notifySummary(context: Context, unreadCount: Int, items: List<UnreadItem> = emptyList()) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "消息提醒（兜底）", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "推送通道断开时定时检查到的新消息提醒"
                },
            )
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 有内容（未加密房）直接显示最新一条，标题房间名/发送者；无内容回退汇总。
        val newest = items.firstOrNull { it.body != null }
        val senderName = newest?.sender
            ?.removePrefix("@")?.substringBefore(":")?.takeIf { it.isNotBlank() }
        val title: String
        val text: String
        if (newest != null) {
            title = fetchRoomName(newest) ?: senderName ?: APP_TITLE
            text = if (unreadCount > 1 && senderName != null) {
                "$senderName: ${newest.body}（共 $unreadCount 条未读）"
            } else {
                newest.body.orEmpty()
            }
        } else {
            title = APP_TITLE
            text = "未读消息 $unreadCount 条"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setOnlyAlertOnce(false)
        if (newest != null && items.size > 1) {
            val lines = items.take(5).reversed().mapNotNull { item ->
                val body = item.body ?: return@mapNotNull null
                val name = item.sender.removePrefix("@").substringBefore(":")
                if (name.isBlank()) body else "$name: $body"
            }
            if (lines.isNotEmpty()) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            }
        }
        val notification = builder.build()
        manager.cancel(NOTIFICATION_ID)
        manager.notify(NOTIFICATION_ID, notification)
    }

    /**
     * 写一条事件日志（事件驱动，keepalive 不写，写入频率不变）。有界管理：
     * 文件上限 64KB、保留最新 500 条，超限按整行淘汰最旧记录（自动轮转，
     * 不切半行），不会随时间无限增长。单条事件压成一行并限长。
     */
    fun log(context: Context, event: String): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "$time ${event.replace('\n', ' ').replace('\r', ' ')}".take(MAX_LOG_LINE_CHARS)
        synchronized(logLock) {
            runCatching {
                val file = File(context.filesDir, LOG_FILE)
                file.appendText("$line\n")
                trimLogFile(file)
            }
        }
        return line
    }

    /** 状态页/分享只读尾部（最新 500 条、至多 64KB），不整文件读入。 */
    fun readLog(context: Context): String = synchronized(logLock) {
        val file = File(context.filesDir, LOG_FILE)
        val lines = if (file.exists()) PushbellFallbackLogPolicy.trim(readLogTailLines(file)) else emptyList()
        if (lines.isEmpty()) "(暂无记录)" else lines.joinToString("\n")
    }

    private fun trimLogFile(file: File) {
        if (!file.exists()) return
        val lines = readLogTailLines(file)
        val kept = PushbellFallbackLogPolicy.trim(lines)
        if (kept.size == lines.size && file.length() <= PushbellFallbackLogPolicy.MAX_BYTES) return
        file.writeText(if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n"))
    }

    /**
     * 只读文件尾部至多 MAX_BYTES 字节并拆成整行：从文件中间起读时丢弃
     * 开头可能被切开的半行（起读点正好在行首则不丢）。
     */
    private fun readLogTailLines(file: File): List<String> {
        val length = file.length()
        if (length == 0L) return emptyList()
        val toRead = minOf(length, PushbellFallbackLogPolicy.MAX_BYTES.toLong())
        val start = length - toRead
        val bytes = ByteArray(toRead.toInt())
        java.io.RandomAccessFile(file, "r").use { raf ->
            val startsAtLineStart = if (start == 0L) {
                true
            } else {
                raf.seek(start - 1)
                raf.read() == '\n'.code
            }
            raf.seek(start)
            raf.readFully(bytes)
            var text = String(bytes, Charsets.UTF_8)
            if (!startsAtLineStart) {
                // 丢弃被切开的半行；无换行说明整段是同一行的一部分，不留残行。
                text = text.substringAfter('\n', "")
            }
            return text.split('\n').filter { it.isNotEmpty() }
        }
    }
}

/** 纯决策逻辑，单独抽出便于单元测试与跟版时核对语义。 */
object PushbellFallbackDecision {
    fun shouldNotify(unreadCount: Int, newestEventId: String?, lastNotifiedEventId: String?): Boolean {
        if (unreadCount <= 0 || newestEventId.isNullOrEmpty()) return false
        return newestEventId != lastNotifiedEventId
    }
}

/**
 * 日志有界策略（纯逻辑，便于单测）：双上限——文件至多 64KB、至多保留
 * 最新 500 条；超限从最旧开始按整行淘汰，绝不切半行。最新一条永远保留
 * （写入侧已限单行长度，正常不会单条超上限）。
 */
object PushbellFallbackLogPolicy {
    const val MAX_BYTES = 64 * 1024
    const val MAX_LINES = 500

    fun trim(lines: List<String>, maxBytes: Int = MAX_BYTES, maxLines: Int = MAX_LINES): List<String> {
        val kept = lines.filter { it.isNotEmpty() }.takeLast(maxLines)
        var totalBytes = kept.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
        var drop = 0
        while (kept.size - drop > 1 && totalBytes > maxBytes) {
            totalBytes -= kept[drop].toByteArray(Charsets.UTF_8).size + 1
            drop++
        }
        return kept.drop(drop)
    }
}

class PushbellFallbackWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {
    override fun doWork(): Result {
        // 顺带把内置推送服务拉起来（被系统杀掉时靠周期检查复活）。
        PushbellPushService.start(applicationContext)
        return runCatching {
            PushbellFallback.checkOnce(applicationContext)
            Result.success()
        }.getOrElse {
            PushbellFallback.log(applicationContext, "worker error: ${it.message}")
            // 不重试：下一周期自然再查，避免异常时高频唤醒耗电。
            Result.success()
        }
    }
}
