# 自用版设计（替代 IP Webcam）

状态：草案，等确认后再写代码（2026-12-13）

## 1. 目标

在荣耀 V30 PRO 上替代 IP Webcam 免费版，给 Home Assistant 当家用摄像头：

- 开机后不用人工操作就恢复推流，熄屏、滑动锁屏时也要能恢复。
- 提供 HTTP MJPEG 流和单帧快照，带认证；密码在手机上设置，不进仓库。
- 提供 `/status` JSON：电量、是否充电、电池温度、运行时长。
- 相机出错自动恢复。
- 没有广告，不联网上报。

## 2. 重要更正：手机实际是 Android 12

用 adb 查到：`ro.build.version.release = 12`，系统 `OXF-AN10 4.2.0.125`（MagicOS 4.2）。
**不是 Android 10。** 之前说「开机全自动只保证 Android 10」的前提不成立，见第 5 节。

## 3. 上游现状（v0.24.0，DigitallyRefined/android-ip-camera）

上游已经实现了 MVP 的大部分功能，所以本 fork 只在上游基础上做小改，不重写。

| 项目 | 上游现状 |
| --- | --- |
| SDK | minSdk 24，targetSdk / compileSdk 36，Kotlin + CameraX，老设备回退 Camera1 |
| 服务 | `StreamingService`：前台服务，类型 `camera\|microphone\|location\|connectedDevice`，`START_STICKY`。被系统杀掉后重建时会重新起 HTTP 监听 |
| 开机自启 | `BootReceiver`，设置项 `start_on_boot`，默认关。Android 13 及以下直接 `startForegroundService(ACTION_START_SERVER)`，不打开 Activity；14 及以上改为发「点我启动」通知 |
| 后台降级 | 在后台申请 camera 类型被拒（`SecurityException`）时，降级成无类型前台服务（14+ 用 `connectedDevice`），HTTP 仍在，相机要等 Activity 回到前台时由 `ensureForegroundTypes()` 补上 |
| 认证 | HTTP Basic，`enable_auth` 默认开。用户名、密码存在 `SecureStorage`（Android Keystore 加密），在手机设置里填。可选只读账号。未认证请求有限速和封 IP。可选 TLS |
| 端口 | HTTP 默认 4444（设置项 `server_port`），监听 `0.0.0.0` |
| 视频 | `/video/mjpeg`（MJPEG）、`/video/h264`（裸 H.264）、`/video/snapshot`（快照）、`/audio`。RTSP `/live`、`/live/sub` 和 ONVIF（8000 端口）可选，默认关 |
| 状态 | `/info.json` 有 `batteryPercent`、`temperatureC`、`wifiStrength` 和大量相机设置；**没有充电状态和运行时长**，也没有 `/status` |
| 看门狗 | 服务内 `startCameraWatchdog()`：5 秒没有相机帧或编码输出就重启相机，20 秒冷却；Camera1 出错限流重启（上游 #258 刚修过 Camera1 卡流）。另有过热保护 |
| 广告/上报 | 没有广告、没有统计 SDK。会联网的只有：OpenTunnel 远程访问（要手动注册才会连）、开启 AI 检测时从 Google 下载模型、关于页的赞助链接 |

`opentunnel-*` 目录：

- `opentunnel-native/`：Rust 写的 OpenTunnel 客户端，通过 JNI 打进 APK（`libopentunnel_native.so`），用于不开端口映射也能从外网访问（盲 TLS 隧道，默认服务器 `opentunnel.xyz`）。构建时 Gradle 调 `cargo`。
- `opentunnel-server/`：自建隧道服务器的 docker-compose。
- 自用只在家庭内网，用不到。本机没装 Rust，库加载失败时 App 会自动隐藏这个功能（`OpenTunnelNative.isLoaded`）。

## 4. 改动方案（尽量少改，方便以后合并上游）

1. **构建**
   - 新增 Gradle 开关 `-PskipOpenTunnel`，跳过 Rust 构建；自用版默认跳过。代码保留，不删。
   - 换 `applicationId`（暂定 `io.github.jasonhaihuang.ipcam`）和应用名，避免和上游 F-Droid 版冲突；debug 签名装到手机。
2. **默认值**（只改默认，设置里仍可改）
   - `server_port` 默认 8080，`start_on_boot` 默认开。
   - `enable_auth` 保持开。没设密码时不出画面，只返回「请在手机上设置用户名密码」（上游已有）。
3. **`/status` 接口**（新增，需要认证，只读账号也能看）

   ```json
   {
     "batteryPercent": 87,
     "charging": true,
     "temperatureC": 31.5,
     "uptimeSeconds": 3600,
     "serviceUptimeSeconds": 3500,
     "cameraActive": true,
     "streaming": true
   }
   ```

   `uptimeSeconds` 是手机开机时长（`SystemClock.elapsedRealtime`），`serviceUptimeSeconds` 是服务运行时长。在 `DeviceStatus` 里补 `isCharging`（已有）和运行时长，加单元测试。
4. **开机自启**：按第 5 节，先实测再选方案。
5. **看门狗**：服务内的相机看门狗上游已有。补一个进程级的：`AlarmManager` 每 5 分钟检查一次，服务没在跑就重新拉起。另外加 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 引导，避免被省电策略杀掉。
6. **不联网**：自用版不打 OpenTunnel；AI 检测保持默认关（不开就不下载模型）。不新增任何联网代码。

## 5. 开机自启与 Android 版本限制

| Android | 开机后能否直接用相机 | 方案 |
| --- | --- | --- |
| 10 | 能 | 开机广播直接起前台服务（上游已支持） |
| 11–13 | **不确定**。规则是后台启动的前台服务不能用相机（while-in-use 限制），但开机广播是否算例外，各版本、各厂商不一样 | 先实测（见下）。不行就用方案 B |
| 14 | 不能直接起相机类前台服务 | 方案 B |
| 15+ | 明确禁止从 `BOOT_COMPLETED` 启动 camera 类型前台服务 | 方案 B |

**方案 A（首选，先实测）**：开机广播直接起前台服务。V30（Android 12）上验证相机能不能出画面。上游在 13 及以下就是这么做的，被拒时会降级成「HTTP 在、相机不可用」。

**方案 B（降级）**：开机广播先起前台服务（HTTP 和 `/status` 立即可用），再发全屏通知（full-screen intent），拉起一个透明 Activity，设 `setShowWhenLocked` / `setTurnScreenOn`，能在熄屏和滑动锁屏上方显示。Activity 在前台时补上 camera 类型，然后自己关掉。Android 12 的全屏通知权限是自动授予的。上游 `RelaunchReceiver` 已经为升级后重启做了类似逻辑，可以复用。
限制：设了密码/图案锁时，锁屏上方能显示但可能要先解锁；IP Webcam 当初失败，就是因为普通 Activity 被熄屏和锁屏挡住了。

**方案 C（再不行）**：授予「显示在其他应用上层」权限，允许后台直接启动 Activity。

**MagicOS 必须手动设置**（写进 README）：

- 设置 → 应用启动管理 → 本 App 改为手动管理，三项都打开（自启动、关联启动、后台活动）。不开的话收不到开机广播。
- 电池优化设为「不允许」。
- 锁屏用「无」或滑动；有密码时方案 B 可能要先解锁。

## 6. 和 IP Webcam 的切换

- IP Webcam 现在占着 8080，HA 也在用。测试阶段新 App 先用 **8081** 并行跑，HA 端先加一个 mjpeg 摄像头试；验收通过后停用 IP Webcam，新 App 改回 8080。
- HA 侧的新实体、掉线提醒自动化 `honor_v30_offline_alert` 的修改，放到 home-assistant 仓库去做。

## 7. 验收

1. 测试版装到 V30。
2. 手机上设好用户名密码；`curl -u` 访问 `/video/snapshot` 拿到 JPEG，访问 `/status` 拿到 JSON；不带认证返回 401。
3. 重启手机，不碰屏幕（熄屏 + 锁屏），2 分钟内端口恢复，快照有画面。
4. HA 的 mjpeg 摄像头出画面。
5. 用 `adb shell am force-stop` 杀掉进程后，看门狗能拉起来（需要先确认 force-stop 后闹钟是否被清掉，可能要改用 `adb shell kill`）。
6. 重启后 USB 默认是「仅充电」，adb 会断开，要请用户在手机上选「传输文件」。

## 8. 待确认

1. 手机是 Android 12：同意先实测方案 A、不行再上方案 B 吗？
2. 测试阶段用 8081 并行，验收后切 8080，可以吗？
3. 换 `applicationId` 为 `io.github.jasonhaihuang.ipcam`、跳过 OpenTunnel 构建，可以吗？
