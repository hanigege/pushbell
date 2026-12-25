# Pushbell

Pushbell 是基于 [Element X Android](https://github.com/element-hq/element-x-android) 的白牌 Matrix 安卓客户端，给自建 Matrix 服务器的人用：**不用 Google FCM，也不用让用户再装一个推送 App**，消息提醒照样可靠。

English version: [README.md](README.md)。

## 为什么做这个

没有 Google 服务（或 FCM 不可达）的手机上，Element X 靠 UnifiedPush + 外部推送 App（如 ntfy）收提醒。那个外部 App 一旦被厂商省电策略在后台杀掉，通知就悄无声息地断了——用户根本不知道有人找他。

Pushbell 两层根治：

1. **内置推送订阅**——App 自己与你的 ntfy 服务器保持长连接订阅。homeserver、ntfy 地址和专用低权限公用账号在构建时预置，用户看不见也不用填。装完登录即可，不用装 ntfy、不用配置。推送到达时 App 触发上游原生拉取解密路径，通知直接显示发送者与正文——加密房也一样，正文不经过推送服务器；下面的汇总只是超时兜底。
2. **30 分钟后台同步兜底**——App 每 30 分钟经 WorkManager 短暂醒来，直接问 homeserver 有没有未读，有就弹一条汇总（「未读消息 N 条」）。长连接就算被杀，用户最迟约半小时知道有消息，而不是永远不知道；兜底醒来时还会把推送服务拉活。

## 与官方 Element X 的区别

- 内置 ntfy 推送订阅（预置、无感）+ 30 分钟后台兜底，如上。
- 走内置订阅的 homeserver 整条关闭上游 UnifiedPush 分发器探测与注册（同一设备在 Synapse 上只能留一条 pusher，两边会互相顶掉；探测不存在的分发器只会弹超时错误）。设置 → 通知页里分发器相关入口置灰为「推送已内置，无需配置」，不留配了不生效的假入口。
- 已有具体消息通知时抑制汇总通知，具体通知晚到也会自动撤汇总，不双挂、不双响。
- 兜底日志有界管理：上限 64KB、保留最新 500 条，超限按整行自动轮转淘汰最旧（不切半行），状态页只读尾部；事件驱动写入、keepalive 不写日志，不会随时间越积越多。
- 默认提示音为系统默认（Element 内置音在部分手机放不出来）；存量 Element 默认升级时一次性自动转系统默认。
- 删除消息不留痕：不用填原因、不留「消息已删除」占位。
- 安全备份恢复时，恢复密钥提交前先校验。
- 预置自家 homeserver 与 MAS 登录入口；可关闭注册。
- 自有 App 名、包名、图标与配色，可与官方 Element X 共存。通知小图标是透明底矢量剪影（Android 在该位置只用 alpha 通道，彩色整图会被染成纯色块）。
- 长按「兜底状态」快捷方式在构建时按你的包名生成字面量（debug/release/nightly 各自正确）——静态快捷方式解析器不解析 `targetPackage` 的字符串资源引用，绝不能手写或引用。
- ARM64 + ARMv7 双包。

其余均为上游 Element X。仓库保留上游完整历史，方便合并新版。

## 改成你自己的：只改一个文件

全部参数都在仓库根目录 **[`pushbell.properties`](pushbell.properties)**：App 名、包名、版本后缀、homeserver 域名/地址、OAuth 客户端网址、ntfy 地址、专用公用账号、走内置推送的域名名单。每项都有中英文注释。改完重新构建即可，不用动其他文件。

真实参数不想进 git，就放在同目录的 **`pushbell.properties.local`**（已 gitignore）：其中同名键覆盖 `pushbell.properties`。常见做法是仓库里提交样例值、只把真实 `ntfy.password` 放进 `.local`。

> ⚠️ **安全警告：** `ntfy.password` 会打进 APK，任何人下载后都能提取。只能用专用的低权限公用账号（在你的 ntfy 上只许 `up*` 主题收发），绝不要填管理员密码。ntfy 服务器须能被手机长连接直达；走 Cloudflare 时保持灰云直连，橙云会断长连接。ntfy 须允许匿名向 `up*` 发布（只写），否则 Matrix 推送网关送不进来。

## 构建

需要 JDK 21、Android SDK（当前基线 `platforms;android-37.1`、`build-tools;37.0.0`）。

```bash
export ANDROID_HOME=~/android-sdk
./gradlew :app:assembleFdroidDebug
```

APK 在 `app/build/outputs/apk/fdroid/debug/`（arm64 + armv7）。内存小的机器限制堆，如 `-Dorg.gradle.jvmargs="-Xmx2500m" --max-workers=2`。不要加 `--no-configuration-cache`（上游用了 Isolated Projects）。

> ⚠️ **签名警告：** debug 包用上游公开 debug 钥匙，开发期覆盖升级方便。**发给真实用户前必须换成你自己的签名钥匙**签 release 包——公开 debug 钥匙谁都能签同名包。之后再换钥匙会逼用户卸载重装，所以第一次分发前就定好。

## 跟随上游 Element X 升级

```bash
git remote add upstream https://github.com/element-hq/element-x-android.git
git fetch upstream --tags
git checkout -b upgrade/<新tag>
git merge <新tag>
```

冲突时保留 [docs/PUSHBELL.md](docs/PUSHBELL.md) 列的 Pushbell 触点，递增 `pushbell.properties` 的 `app.versionSuffix`/`app.versionCodeOffset`，重新构建，真机过下面验收清单再发布。

## 验收清单（真机）

- 覆盖安装新包后**不打开 App**，用另一账号发消息——必须收到通知（升级后推送服务自动拉起）。
- App 放着不动超过 1 小时（令牌过期），再发消息——仍须提醒（令牌刷新自愈）。
- 通知必须**有铃声**，不能只震动。
- 通知栏只应有具体消息，不能旁边再挂一条「未读消息」汇总——要在**加密房**测，不能只测未加密房。
- 没装 UnifiedPush 分发器 App（或强行停止它）时打开 App，不应弹通知超时错误；设置 → 通知页应显示置灰的「推送已内置」。
- 掐掉推送连接（强行停止或挡住 ntfy 服务器），确认 30 分钟兜底汇总能出现。
- 满电正常用一天，看耗电占比与同类聊天软件相当。
- 过夜后看兜底状态页（长按图标 → 兜底状态），无连串 401。

## 给 AI 的说明

- **参数唯一源头：** 仓库根目录 `pushbell.properties`，可被同目录 gitignored 的 `pushbell.properties.local` 按键覆盖（真实密码放那里，绝不进 git）。键：`app.name`、`app.applicationId`、`app.versionSuffix`、`app.versionCodeOffset`、`homeserver.domain`、`homeserver.url`、`oauth.clientUri`（域名反转须与包名前缀一致）、`ntfy.httpBase`、`ntfy.wsBase`、`ntfy.username`、`ntfy.password`（只能低权限公用账号）、`push.builtinDomains`（逗号分隔）。
- **注入路径：** `plugins/src/main/kotlin/config/BuildTimeConfig.kt` 的 `PushbellProperties` 在构建配置期读文件；`appconfig/build.gradle.kts` 注入 BuildConfig；运行时读 `io.element.android.appconfig.PushbellConfig`。不要在别处写死域名、账号、密码。
- **构建验证：** 设好 `ANDROID_HOME` 跑 `./gradlew :app:assembleFdroidDebug`；用 `aapt2 dump badging` 核包名/版本名。低内存加 `-Dorg.gradle.jvmargs="-Xmx2500m" --max-workers=2`；禁用 `--no-configuration-cache`。
- **验收：** 按上面真机清单验；服务端探针通过不算验收。通知类改动必须验铃声，不能只看通知栏条数。
- **禁止事项：** 把真实密码/私有域名写进仓库；把共用 ntfy 服务器 keepalive 改大到分钟级（官方 ntfy App 读超时硬编码 77 秒，会重连风暴）；给内置推送域名恢复上游 UnifiedPush 探测/注册（pusher 互顶+分发器超时弹窗）；手写 `shortcuts.xml` 或把其 `targetPackage` 指向字符串资源（构建时由 `shortcuts.xml.template` 生成）；通知小图标用彩色整图（必须 alpha 剪影）；用公开 debug 钥匙正式分发；没有真机证据就宣称修好。

## 许可证

AGPL-3.0-only OR LicenseRef-Element-Commercial，与上游一致。Pushbell 衍生自 Element Creations Ltd 及贡献者的 Element X Android，感谢上游。原上游 README 保留为 [README.upstream.md](README.upstream.md)。本项目与 Element 无隶属或背书关系。
