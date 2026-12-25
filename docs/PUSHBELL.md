# Pushbell 机制与维护说明

Pushbell = Element X Android + 内置推送订阅 + 30 分钟后台同步兜底 + 少量白牌定制。
参数唯一源头是仓库根目录 `pushbell.properties`，本文只讲机制、触点、跟版与验收。

## 为什么需要兜底

无 Google 服务/FCM 不可达时，Element X 靠 UnifiedPush 外部推送 App（如 ntfy）长连接唤醒。
外部 App 被厂商省电杀掉后长连接不重连，通知静默丢失，服务端一切正常也救不了。
Pushbell 把订阅内置进 App 本体（前台服务长连接），再加一层与长连接无关的周期兜底：
WorkManager 每 30 分钟醒一次直接查 homeserver 未读。周期任务没有常驻进程可杀，
实测在默认电池设置下间隔中位约 31 分钟、最大 37 分钟、耗电可忽略。
强行停止 App 仍会停一切周期任务，这是 Android 的硬限制。

## 机制

### 内置推送订阅（PushbellPushService）

- 前台服务（specialUse）维持 OkHttp WebSocket 订阅自家 ntfy 主题，
  主题为 `up` + 24 位随机字符，持久化在本机，不进界面/日志。
- homeserver 域名命中 `push.builtinDomains` 才启用；其余服务器只有兜底。
- pusher 注册走 SDK（自动刷新 MAS 令牌），`url` 必须是 ntfy 的 Matrix 网关路径
  `<ntfy.httpBase>/_matrix/push/v1/notify`，`pushkey` 必须是完整主题 URL
  `<ntfy.httpBase>/<topic>?up=1`——裸主题会被网关 rejected，Synapse 随即删 pusher。
- 注册后回读 `/pushers` 验证，并清理本设备残留的上游 pusher（防双推）。
- 注册节流 6 小时一次（defaultPayload 带 cs 后节流键换 v2，升级强制重注册一次）；
  心跳 ping 4 分钟；断线指数退避重连（5 秒→300 秒）。
- 收到推送先触发上游 PushHandler 原生拉取解密发具体通知（加密房也在内，见下节），
  汇总只做超时兜底：推送路径等具体通知 20 秒，等满未到才发汇总/未加密正文，
  具体晚到由 15/45 秒延迟复查自动撤汇总，不双挂。
- 开机与覆盖安装（BOOT_COMPLETED / MY_PACKAGE_REPLACED）自动拉起；
  30 分钟兜底 worker 也会顺手拉活。
- 常驻通知「消息推送连接中」在部分机型降不下去，用户可长按隐藏该类通知，不影响推送。
- 内置域名会话整条关闭上游 UnifiedPush 分发器探测与注册
  （`DefaultPushService.ensurePusherIsRegistered`/`registerWith` 直接成功返回）：
  只跳 pusher 注册不够，探测不存在的分发器会 30 秒超时弹通知错误。
  设置 → 通知页对应入口置灰为「推送已内置，无需配置」，不留假入口；
  非内置域名行为不变。
- 通知小图标是透明底矢量剪影（`ic_notification.xml`）：该位置只用 alpha 通道，
  彩色/灰度整图会被系统染成纯色块；兜底与常驻通知共用同一图标。

### 30 分钟兜底（PushbellFallback）

- WorkManager 周期任务 30 分钟；前台时跳过；40 分钟内收到过推送跳过；15 秒内重复检查去重。
- 不开加密数据库、不走 sliding sync、不解密加密房：用 SessionStore 的会话调
  `GET /_matrix/client/v3/notifications?limit=50`（服务端已按推送规则过滤）。
- 401 时经 SDK 发轻量请求（getProfile）触发 refresh token 换新令牌，轮询 SessionStore
  等新令牌后重试一次。仅 getOrRestore 不会刷新令牌（实测连串 401）。
- 汇总通知文案「未读消息 N 条」；每次撤旧发新、高优先级带默认声音（同 ID 静默更新在部分机型不重响）。
- 通知栏已有具体消息通知时抑制汇总；发出前等 5 秒，发出后再延迟复查两次
  （15 秒、再过 45 秒），具体通知晚到自动撤汇总，防双挂。
- 全部已读撤汇总并清去重标记。日志有界管理：文件上限 64KB、保留最新 500 条，
  超限按整行自动轮转淘汰最旧记录（不切半行），状态页只读尾部；事件驱动写入、
  keepalive 不写日志，不会随时间无限增长。长按图标「兜底状态」可看/分享，
  日志不含 ntfy 地址、账号、主题。

### 提示音

默认消息提示音为系统默认：Element 内置音在部分机型放不出来（只震不响），
且汇总通知的系统铃声会把这个问题盖住——去重类改动验收必须含铃声实测。
存量 Element 默认选择升级时一次性自动转系统默认（marker 防反复改）。

## 参数注入路径

`pushbell.properties`（可被同目录 gitignored 的 `pushbell.properties.local` 按键覆盖，
真实密码只放 `.local` 不入仓）→ `plugins/.../BuildTimeConfig.kt` 的 `PushbellProperties`
（构建配置期读文件）→ `appconfig/build.gradle.kts` 注入 BuildConfig →
运行时 `io.element.android.appconfig.PushbellConfig`。
包名/App 名经 BuildTimeConfig 进入各模块；OAuth client URI 经 matrix api 的 BuildConfig。
不要在代码里写死域名、账号、密码。

## 上游触点清单（合并冲突时逐项核对）

1. `app/.../fallback/` 全部新文件（PushbellFallback / PushbellPushService / 状态页 / 测试）。
2. `app/.../di/AppBindings.kt`：暴露 SessionStore、AppForegroundStateService、MatrixClientProvider、
   PushHandler、PushClientSecret、FetchPushForegroundServiceManager。
3. `app/.../ElementXApplication.kt`：onCreate 调 PushbellFallback.schedule + PushbellPushService.start。
4. `app/src/main/AndroidManifest.xml`：兜底状态 Activity、推送 Service、BootReceiver 与权限。
5. `app/src/main/shortcuts.xml.template` + `values/pushbell_strings.xml`：长按快捷方式。
   `shortcuts.xml` 由构建任务 `GenerateShortcutsTask` 按参数包名+构建后缀生成字面量
   targetPackage（debug/release/nightly 各自正确）；静态快捷方式解析器不解析
   targetPackage 的字符串资源引用，写 `@string/...` 会提示应用未安装，绝不能手写。
6. `libraries/pushproviders/unifiedpush/.../VectorUnifiedPushMessagingReceiver.kt`：
   onMessage 写 `pushbell_fallback` prefs 的 `last_push_at`（与 PushbellFallback 常量保持一致）。
7. `libraries/push/impl/.../DefaultPusherSubscriber.kt`：内置推送域名跳过上游注册；
   `DefaultPushService`：内置域名整条关闭上游分发器探测/注册（防 30 秒超时弹窗）；
   `features/preferences/.../NotificationSettingsView.kt`：内置会话通知页入口置灰
   「推送已内置」。
8. `libraries/push/impl/.../notifications/channels/NotificationChannels.kt`：默认提示音系统默认迁移。
9. `features/enterprise/impl-foss/.../DefaultEnterpriseService.kt`：allowlist 用 PushbellConfig。
10. `features/login/impl/.../OnBoardingView.kt` + `res/values/pushbell.xml`：MAS 登录入口。
11. `libraries/matrix/api/.../OAuthConfig.kt`：CLIENT_URI 来自配置。
12. `appconfig/`：PushbellConfig、ApplicationConfig 名称、OnBoardingConfig 注册开关。
13. `plugins/.../BuildTimeConfig.kt`：PushbellProperties 与包名/App 名来源。
14. 删消息不留痕：`features/messages/impl/.../PushbellTimelineFilter.kt` + TimelineItemsFactory 触点。
15. 恢复密钥预校验：`features/securebackup/impl/.../enter/` 与
    `libraries/matrix/impl/.../SecretStorageKeyValidation.kt` 及 EncryptionService 接口触点。
16. 品牌：图标 `pushbell_*`、PushbellLogoAtom、PushbellColors、登录页文案。
17. `app/build.gradle.kts`：版本后缀/偏移读配置、ARM 双包 splits、workmanager 依赖。

## 跟版流程

1. `git fetch upstream --tags`，新分支 merge 最新稳定 tag。
2. 冲突按触点清单保留 Pushbell 行为、吸收上游新签名。
3. 递增 `pushbell.properties` 的 versionSuffix/versionCodeOffset。
4. 构建（JDK 21；低内存限堆 `-Xmx2500m --max-workers=2`；禁用 `--no-configuration-cache`）。
5. 跑兜底决策单测与相关回归测试。
6. 真机验收（见 README 清单）：覆盖不打开、令牌过期、铃声、不双挂、兜底、耗电、过夜。
7. 发布前换自己的签名钥匙（见 README 签名警告）。

## 已知边界

- 兜底是「约半小时内知道」，不是即时；即时靠内置长连接。
- 强行停止 App 后一切提醒停摆，直到用户重新打开。
- ntfy 公用账号密码在 APK 内可提取，只能用低权限专用账号（见 README 警告）。
- 共用 ntfy 服务器 keepalive 不要改大：官方 ntfy App 读超时 77 秒，改大会让它重连风暴；
  服务器 45 秒 keepalive 是后台唤醒主因，耗电占比实测与同类聊天软件相当，
  部分厂商可能仍按唤醒频率标红，那是厂商判定、非实际耗电。
- debug/release/nightly 包名后缀不同，快捷方式 targetPackage 由构建任务按变体生成，
  无需手改；改包名只改参数文件。

## 加密房具体通知（2026-12-25）

- 背景：用 `/notifications` 正文只能显示未加密房内容，加密房该接口无正文、只剩汇总。
  加密房具体通知只能走上游原生链路：推送到达后本地拉取事件解密。
- 触发路径：内置 WS `onMessage` 解析信封 `message` 字段里的 Matrix notification
  （`event_id`/`room_id`/`counts.unread`；2026-12-25 用一次性测试主题实测 ntfy Matrix
  网关原样转发整个 notification，含 `devices[].data`）→ 构造 `PushData` 调上游
  `PushHandler.handle`（经 AppBindings 暴露 PushHandler/PushClientSecret/
  FetchPushForegroundServiceManager）→ DefaultPushHandler 按 clientSecret 定会话、
  排 WorkManager（SyncPendingNotifications）拉取解密发具体通知，与 UnifiedPush 接收器同链。
  触发前先拉起 fetch 前台服务保唤醒（与上游接收器一致），handler 没排上或抛错立即停。
- clientSecret：主题本身按会话生成，收到即知会话，本地 `getSecretForUser` 现建/复用
  并落 DataStore，handler 反查必中，不依赖网关回传；注册 `defaultPayload` 仍带
  `{"format":"event_id_only","cs":secret}` 与上游 DefaultPusherSubscriber 同形
  （format 保留，正文不进推送主题）。
- 耗电：只在推送到达时触发一次原生拉取，不常驻同步；长连接心跳/注册节流不变。
- 验收：覆盖安装不打开，加密房发消息应收到带发送者+正文的具体通知且无汇总双挂、
  有铃声；状态页日志有 `native push triggered handled=true` 与
  `summary suppressed`/`native arrived`；未加密房同样具体通知；连发多条逐条响。
