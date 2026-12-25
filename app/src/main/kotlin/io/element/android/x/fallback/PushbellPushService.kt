/*
 * Copyright 2026 Pushbell contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */

package io.element.android.x.fallback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.pusher.SetHttpPusherData
import io.element.android.x.di.AppBindings
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Pushbell内置推送订阅：把 ntfy App 的活做进Pushbell，用户无感。
 *
 * - 服务器地址与公用账号预置封装，不出现在任何界面/日志里。
 * - 登录自家 homeserver 后自动生成专属主题、自动向 homeserver 注册 pusher
 *   （data.url 直达主题，不经外部 UnifiedPush 网关）、自动长连接订阅。
 * - 收到推送即触发一次未读检查并弹汇总通知；长连接被系统杀掉时，
 *   PushbellFallback 的 30 分钟周期检查兜底，并顺带把本服务拉起来。
 * - 非自家 homeserver 不启用本服务，只有周期兜底。
 */
class PushbellPushService : Service() {
    @Volatile private var running = false
    private val client = OkHttpClient.Builder()
        .pingInterval(4, TimeUnit.MINUTES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val sockets = mutableListOf<WebSocket>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (!running) {
            running = true
            thread(name = "pushbell-push") { runLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        sockets.forEach { runCatching { it.cancel() } }
        sockets.clear()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "消息推送", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "保持消息推送连接"
                    setShowBadge(false)
                },
            )
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        val pendingIntent = PendingIntent.getActivity(
            this, 0, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(io.element.android.appconfig.PushbellConfig.APP_NAME)
            .setContentText("消息推送连接中")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            PushbellFallback.log(this, "push service foreground failed: ${it.message}")
        }
    }

    private fun runLoop() {
        // 服务一拉起就并行查一次未读，不等注册/连长连接（那两步慢，第一条会迟到约一分钟）。
        Thread { runCatching { PushbellFallback.checkOnce(this, force = true) } }.start()
        var backoffMs = 5_000L
        while (running) {
            val sessions = runCatching {
                runBlocking { bindings<AppBindings>().sessionStore().getAllSessions() }
                    .filter { it.isTokenValid }
                    .mapNotNull { session ->
                        PushbellPushConfig.forHomeserver(session.homeserverUrl)?.let { session to it }
                    }
            }.getOrElse {
                PushbellFallback.log(this, "push service session error: ${it.message}")
                emptyList()
            }
            if (sessions.isEmpty()) {
                // 未登录或非自家服务器：睡一会再看（登录后 Application/周期检查也会再拉起）。
                sleepQuietly(60_000)
                continue
            }
            val latch = java.util.concurrent.CountDownLatch(1)
            var anyOpen = false
            for ((session, config) in sessions) {
                runCatching {
                    val topic = topicFor(session.userId)
                    val regPrefs = getSharedPreferences(PushbellFallback.PREFS_NAME, Context.MODE_PRIVATE)
                    val regKey = "pusher_registered_at_" + session.userId.hashCode()
                    if (System.currentTimeMillis() - regPrefs.getLong(regKey, 0L) > 6 * 60 * 60 * 1000L) {
                        runCatching { registerPusher(session.userId, config, topic) }
                            .onSuccess { regPrefs.edit().putLong(regKey, System.currentTimeMillis()).apply() }
                            .onFailure { PushbellFallback.log(this, "pusher register failed: " + it.message) }
                    }
                    val request = Request.Builder()
                        .url("${config.wsBase}/$topic/ws?since=10m")
                        .header("Authorization", Credentials.basic(config.username, config.password))
                        .build()
                    val socket = client.newWebSocket(request, object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            anyOpen = true
                            backoffMs = 5_000L
                            PushbellFallback.log(this@PushbellPushService, "push connected")
                            // 连上后主动查一次未读：补上服务拉起/重连期间错过的第一条。
                            Thread { runCatching { PushbellFallback.checkOnce(this@PushbellPushService, force = true) } }.start()
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            // 服务端 keepalive 约 45 秒一条，快速跳过不做 JSON 解析（耗电）。
                            if (text.contains("\"event\":\"keepalive\"")) return
                            val event = runCatching { JSONObject(text).optString("event") }.getOrNull()
                            if (event == "message") {
                                getSharedPreferences(PushbellFallback.PREFS_NAME, MODE_PRIVATE)
                                    .edit()
                                    .putLong(PushbellFallback.KEY_LAST_PUSH_AT, System.currentTimeMillis())
                                    .apply()
                                thread(name = "pushbell-push-check") {
                                    runCatching { PushbellFallback.checkOnce(this@PushbellPushService, force = true) }
                                }
                            }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            PushbellFallback.log(this@PushbellPushService, "push disconnected: ${t.message}")
                            latch.countDown()
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            latch.countDown()
                        }
                    })
                    synchronized(sockets) { sockets += socket }
                }.onFailure {
                    PushbellFallback.log(this, "push setup error: ${it.message}")
                    latch.countDown()
                }
            }
            // 任一连接断开就整轮重连（账号数少，简单可靠）。
            latch.await()
            synchronized(sockets) {
                sockets.forEach { runCatching { it.cancel() } }
                sockets.clear()
            }
            if (running) {
                sleepQuietly(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(300_000L)
            }
        }
    }

    private fun sleepQuietly(ms: Long) {
        runCatching { Thread.sleep(ms) }
    }

    private fun topicFor(userId: String): String {
        val prefs = getSharedPreferences(PushbellFallback.PREFS_NAME, MODE_PRIVATE)
        val key = "topic_" + userId.hashCode().toUInt().toString(16)
        prefs.getString(key, null)?.let { return it }
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = SecureRandom()
        val topic = "up" + (1..24).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        prefs.edit().putString(key, topic).apply()
        return topic
    }

    /** 向 homeserver 注册 pusher：推送直达主题发布地址，不经外部网关。
     * 走 SDK 注册，MAS access token 过期时由 SDK 自动刷新（直连 CS API 会 401）。 */
    private fun registerPusher(userId: String, config: PushbellPushConfig, topic: String) {
        // ntfy 自带 Matrix 推送网关：url 必须是 /_matrix/push/v1/notify，
        // pushkey 必须是完整主题 URL（baseUrl/主题?up=1），只给主题名会被网关 rejected，
        // Synapse 收到 rejected 会直接删掉这条 pusher。
        val endpoint = config.httpBase + "/_matrix/push/v1/notify"
        val result = runBlocking {
            val client = bindings<AppBindings>().matrixClientProvider()
                .getOrRestore(UserId(userId)).getOrThrow()
            client.pushersService.setHttpPusher(
                SetHttpPusherData(
                    pushKey = config.httpBase + "/" + topic + "?up=1",
                    appId = packageName.removeSuffix(".debug") + ".push",
                    url = endpoint,
                    appDisplayName = io.element.android.appconfig.PushbellConfig.APP_NAME,
                    deviceDisplayName = "MyDevice",
                    profileTag = null,
                    lang = "en",
                    defaultPayload = "{\"format\":\"event_id_only\"}",
                    append = false,
                ),
            )
        }
        result.getOrThrow()
        // 回读验证：注册成功不等于服务器留下了这条 pusher（曾出现注册后查不到）。
        val appIds = runCatching {
            val session = runBlocking {
                bindings<AppBindings>().sessionStore().getAllSessions()
            }.first { it.userId == userId }
            val conn = (URL(session.homeserverUrl.trimEnd('/') + "/_matrix/client/v3/pushers")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer " + session.accessToken)
            }
            try {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val pushers = JSONObject(body).optJSONArray("pushers")
                // 清掉本设备残留的上游 UnifiedPush pusher（pushbell.7 跳过注册只阻止新注册，
                // 旧行还在，服务器每条消息双通道推、Pushbell被唤醒两次）。只删 device_id 与
                // 本会话一致的那条，不碰官方 Element X 等其他设备的 pusher。
                for (i in 0 until (pushers?.length() ?: 0)) {
                    val pusher = pushers?.optJSONObject(i) ?: continue
                    if (pusher.optString("app_id") == "im.vector.app.android" &&
                        pusher.optString("device_id") == session.deviceId
                    ) {
                        runCatching {
                            val del = (URL(session.homeserverUrl.trimEnd('/') + "/_matrix/client/v3/pushers/set")
                                .openConnection() as HttpURLConnection).apply {
                                requestMethod = "POST"
                                connectTimeout = 15_000
                                readTimeout = 15_000
                                doOutput = true
                                setRequestProperty("Authorization", "Bearer " + session.accessToken)
                                setRequestProperty("Content-Type", "application/json")
                            }
                            try {
                                val payload = JSONObject()
                                    .put("app_id", "im.vector.app.android")
                                    .put("pushkey", pusher.optString("pushkey"))
                                    .put("kind", JSONObject.NULL)
                                    .toString()
                                del.outputStream.use { it.write(payload.toByteArray()) }
                                if (del.responseCode in 200..299) {
                                    PushbellFallback.log(this, "stale upstream pusher removed")
                                }
                            } finally {
                                del.disconnect()
                            }
                        }
                    }
                }
                (0 until (pushers?.length() ?: 0)).mapNotNull {
                    pushers?.optJSONObject(it)?.optString("app_id")
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { listOf("verify-error:" + it.message) }
        if (packageName.removeSuffix(".debug") + ".push" in appIds) {
            PushbellFallback.log(this, "pusher registered (verified)")
        } else {
            PushbellFallback.log(this, "pusher missing after register, server has: $appIds")
        }
    }

    companion object {
        private const val CHANNEL_ID = "pushbell_push"
        private const val NOTIFICATION_ID = 0x4d55

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, PushbellPushService::class.java),
                )
            }.onFailure {
                PushbellFallback.log(context, "push service start failed: ${it.message}")
            }
        }
    }
}

/** 预置映射：自家 homeserver -> 内置推送服务器。参数源头 pushbell.properties，地址与账号不进界面/日志。 */
internal class PushbellPushConfig(
    val httpBase: String,
    val wsBase: String,
    val username: String,
    val password: String,
) {
    companion object {
        fun forHomeserver(homeserverUrl: String): PushbellPushConfig? =
            if (io.element.android.appconfig.PushbellConfig.BUILTIN_PUSH_DOMAINS.any { it in homeserverUrl }) {
                PushbellPushConfig(
                    httpBase = io.element.android.appconfig.PushbellConfig.NTFY_HTTP_BASE,
                    wsBase = io.element.android.appconfig.PushbellConfig.NTFY_WS_BASE,
                    username = io.element.android.appconfig.PushbellConfig.NTFY_USERNAME,
                    password = io.element.android.appconfig.PushbellConfig.NTFY_PASSWORD,
                )
            } else {
                null
            }
    }
}

class PushbellBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            PushbellFallback.schedule(context)
            PushbellPushService.start(context)
        }
    }
}
