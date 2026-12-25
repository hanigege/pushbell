# Pushbell

Pushbell is a white-label Android Matrix client based on [Element X Android](https://github.com/element-hq/element-x-android), built for people who run their own Matrix homeserver and want reliable push notifications **without Google FCM and without asking users to install a separate push app**.

中文说明见 [README.zh-CN.md](README.zh-CN.md)。

## Why

On phones without Google services (or where FCM is unreachable), Element X relies on UnifiedPush with an external distributor app such as ntfy. If that distributor is killed by aggressive OEM battery management, notifications silently stop — users simply never hear about new messages.

Pushbell fixes this in two layers:

1. **Built-in push subscription** — the app itself keeps a long-lived WebSocket subscription to your ntfy server. Your homeserver, ntfy address and a dedicated low-privilege public account are preset at build time and invisible to users. Install, log in, done — no ntfy app, no configuration.
2. **30-minute background-sync fallback** — every 30 minutes the app wakes briefly via WorkManager, asks the homeserver for unread notifications, and posts a summary ("Unread messages: N") if there is anything new. Even if the long connection is killed, users learn about messages within about half an hour instead of never. The fallback also revives the push service.

## Differences from official Element X

- Built-in ntfy push subscription (preset, invisible) + 30-minute background fallback, as above.
- For homeservers served by the built-in subscription, upstream UnifiedPush registration is skipped (one device keeps only one pusher on Synapse; the two would evict each other).
- Summary notifications are suppressed when a concrete message notification is already showing, including when it arrives late — no double notifications.
- Default message sound is the system default (the bundled Element tone does not play on some Huawei devices); existing Element-default choices are converted once on upgrade.
- Deleted messages leave no trace: no reason required, no "message deleted" placeholder.
- Recovery key is validated before submission in secure-backup restore.
- Default homeserver preset and MAS login entry for your own server; account creation can be disabled.
- Own app name, package name, icon and colours — coexists with official Element X.
- ARM64 + ARMv7 APK splits.

Everything else is upstream Element X. Upstream history is preserved in this repo so new Element X releases can be merged.

## Make it yours: one config file

All parameters live in **[`pushbell.properties`](pushbell.properties)** in the repo root — app name, package name, version suffix, homeserver domain/URL, OAuth client URI, ntfy addresses, the dedicated public account, and the list of domains served by built-in push. Each entry is commented in English and Chinese. Edit that file, rebuild, done. No other file needs changing.

> ⚠️ **Security warning:** `ntfy.password` is embedded in the APK and anyone who downloads it can extract it. Use a dedicated, low-privilege public account that can only publish/subscribe to `up*` topics on your ntfy server. Never put an admin password there. Your ntfy server must be reachable by phones over a long-lived WebSocket; behind Cloudflare keep it grey-cloud (direct), orange-cloud breaks long connections. Anonymous publish to `up*` must be allowed (write-only) or the Matrix push gateway cannot deliver.

## Build

Requirements: JDK 21, Android SDK (`platforms;android-37.1`, `build-tools;37.0.0` for the current baseline).

```bash
export ANDROID_HOME=~/android-sdk
./gradlew :app:assembleFdroidDebug
```

APKs land in `app/build/outputs/apk/fdroid/debug/` (arm64 + armv7). On low-memory machines limit the heap, e.g. `-Dorg.gradle.jvmargs="-Xmx2500m" --max-workers=2`. Do **not** pass `--no-configuration-cache` (upstream uses Isolated Projects).

> ⚠️ **Signing warning:** debug builds use the upstream public debug key so overwrite upgrades keep working during development. **Before distributing to real users, generate your own signing key** and sign release builds with it. Anyone can sign a same-package APK with the public debug key. Changing keys later forces users to reinstall, so decide before first distribution.

## Following upstream Element X

```bash
git remote add upstream https://github.com/element-hq/element-x-android.git
git fetch upstream --tags
git checkout -b upgrade/<new-tag>
git merge <new-tag>
```

Resolve conflicts keeping the Pushbell touchpoints listed in [docs/PUSHBELL.md](docs/PUSHBELL.md), bump `app.versionSuffix`/`app.versionCodeOffset` in `pushbell.properties`, rebuild, and run the acceptance checklist below on a real device before publishing.

## Acceptance checklist (real device)

- Overwrite-install the new APK **without opening the app**; send a message from another account — notification must arrive (push service auto-restarts after upgrade).
- Leave the app untouched for over an hour (access-token expiry), then send a message — it must still notify (token refresh self-heals).
- Notification must **ring**, not only vibrate.
- Notification shade must show the concrete message only, no hanging "Unread messages" summary next to it.
- Kill the push connection (force-stop, or block the ntfy server) and confirm the 30-minute fallback summary appears.
- Full-charge normal-use day: check battery share is in line with other chat apps.
- Overnight: check the fallback status page (long-press launcher icon → Fallback status) for repeated 401s.

## For AI assistants

- **Single parameter source:** `pushbell.properties` (repo root). Keys: `app.name`, `app.applicationId`, `app.versionSuffix`, `app.versionCodeOffset`, `homeserver.domain`, `homeserver.url`, `oauth.clientUri` (host reversed must match the applicationId prefix), `ntfy.httpBase`, `ntfy.wsBase`, `ntfy.username`, `ntfy.password` (low-privilege public account only), `push.builtinDomains` (comma-separated).
- **How it flows:** `plugins/src/main/kotlin/config/BuildTimeConfig.kt` (`PushbellProperties`) reads the file at build-configuration time; `appconfig/build.gradle.kts` injects values as BuildConfig fields; runtime code reads `io.element.android.appconfig.PushbellConfig`. Do not hardcode domains, accounts or passwords anywhere else.
- **Build & verify:** `./gradlew :app:assembleFdroidDebug` with `ANDROID_HOME` set; verify APKs with `aapt2 dump badging` (package name, version name). On low-memory hosts add `-Dorg.gradle.jvmargs="-Xmx2500m" --max-workers=2`; never use `--no-configuration-cache`.
- **Acceptance:** run the real-device checklist above; server-side probes alone are not acceptance. Notification changes must be verified for sound, not just shade contents.
- **Do not:** put real passwords or private domains in this repo; raise the shared ntfy server keepalive to minutes (the official ntfy app has a 77-second read timeout and would reconnect-storm); re-enable upstream UnifiedPush registration for built-in-push domains (pusher eviction); ship with the public debug signing key; claim a fix works without real-device evidence.

## License

AGPL-3.0-only OR LicenseRef-Element-Commercial, same as upstream. Pushbell is a derivative of Element X Android by Element Creations Ltd and contributors — thank you. The original upstream README is preserved as [README.upstream.md](README.upstream.md). This project is not affiliated with or endorsed by Element.
