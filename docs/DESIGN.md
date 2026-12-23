# 自用版设计：上游核实与需求差距

状态：范围已定（2026-12-13）。只做下面的 P0 和一项 P1，其余一律不做。

## 0. 范围

**P0：在 V30 上配好上游 App，替换 IP Webcam**

- 实测开机自启、锁屏下能否恢复；实测画质、麦克风、对讲（手机扬声器）。
- HA 改用 **ONVIF 集成**接入（App 里打开 ONVIF，端口 8000；RTSP 按需打开）。
- 掉线提醒 `honor_v30_offline_alert` 改用新集成的实体。HA 端改动在 home-assistant 仓库做，按那里 CLAUDE.md 的规矩来：先备份 bak，跑 `backup-config.sh`，更新 docs。
- 删除 IP Webcam 集成、卸载 IP Webcam 之前，先问用户。

**P1：状态接口加「是否在充电」**

- 让 HA 能读到电量、充电、温度、Wi-Fi。
- 方案：`/info.json` 已有 `batteryPercent`、`temperatureC`、`wifiStrength`，只补一个 `charging`（布尔），复用现有的 `DeviceStatus.isCharging()`，再加单元测试。HA 用 REST 传感器读 `/info.json`。
- 不新增 `/status`，不改其他字段，方便以后合并上游。

**不做**

- HA 推语音或 TTS 给手机播放。
- 充电保护（以后由 HA 配智能插座做，不放在 App 里）。
- MQTT、呼叫按钮、桌面模式、自动更新（2026-12-23 用户改为要「提示升级、点了才装」，见 HANDOFF 第 8 条）。
- 进程级看门狗、改包名、改默认端口：P0 不需要。开机自启实测失败时，再单独提方案给用户定。

构建：本机没装 Rust，用 `./gradlew :app:assembleDebug -x buildOpenTunnelNative` 跳过 OpenTunnel 原生库，App 会自动隐藏远程访问功能。

## 1. 目标设备

- 荣耀 V30 PRO（OXF-AN10），用 adb 实测：**Android 12（API 31）**，系统 `4.2.0.125`（`ro.build.version.emui = EmotionUI_14.2.0`，MagicOS）。
- **不是 Android 10。** 之前说「开机全自动只保证 Android 10」的前提不成立，见第 3 节。
- 锁屏：滑动锁屏，没有密码。

## 2. 上游已有功能（v0.24.0，minSdk 24 / targetSdk 36）

| 方面 | 上游现状 |
| --- | --- |
| 视频 | `/video/mjpeg`、`/video/h264`、`/video/snapshot`；清晰度、码率、帧率可调；RTSP `/live`（默认关）；ONVIF（8000 端口，默认关，HA 用 ONVIF 集成接入） |
| 音频 | `/audio` 麦克风流；网页按住说话；`/audio/upload` 让手机扬声器播放 |
| 控制接口 | `/control/start`、`/control/stop`、`/control/status`，`/?key=value` 改设置，警笛、手电等 |
| 设备信息 | `/info.json`：`batteryPercent`、`temperatureC`、`wifiStrength` 和全部相机设置 |
| 认证 | HTTP Basic，默认开；用户名密码在手机设置里填，加密存在 Android Keystore；可选只读账号；未认证请求限速、封 IP；可选 TLS |
| 服务 | `StreamingService` 前台服务（`camera\|microphone\|location\|connectedDevice`），`START_STICKY`，被杀后重建会重开 HTTP |
| 开机自启 | `start_on_boot`，默认关。Android 13 及以下：开机广播直接 `startForegroundService(ACTION_START_SERVER)`，不打开界面。14 及以上：发通知，点了才启动 |
| 后台降级 | 在后台申请 camera 类型被拒（`SecurityException`）时，降级成无类型前台服务：HTTP 在，相机要等界面回到前台由 `ensureForegroundTypes()` 补上 |
| 看门狗 | 服务内 `startCameraWatchdog()`：5 秒无帧或无编码输出就重启相机，冷却 20 秒；Camera1 出错限流重启 |
| 其他 | 过热暂停（默认电池 45 °C）；黑屏常驻模式（界面常驻前台，防止厂商杀后台）；升级后自动重启（全屏通知）；中文界面 `values-zh` |
| 联网 | 没有广告和统计 SDK。会联网的只有：OpenTunnel 远程访问（要手动注册才会连）、开 AI 检测时从 Google 下载模型、赞助链接 |

`opentunnel-*` 目录：`opentunnel-native/` 是 Rust 写的 OpenTunnel 客户端，通过 JNI 打进 APK，用来不开端口映射也能从外网访问；`opentunnel-server/` 是自建隧道服务器的 docker-compose。只在家里内网用的话不需要。本机没装 Rust，构建时用 `-x buildOpenTunnelNative` 跳过即可，库不存在时 App 会自动隐藏这项功能。

## 3. 核实：V30（Android 12）开机自启和锁屏

**理论分析**

- 上游在 Android 12 上走的是「开机广播直接起前台服务」这条路。
- Android 11 起，后台启动的前台服务默认不能用相机（while-in-use 限制）。开机广播算不算例外，官方文档没写清楚。Android 15 文档说「禁止从 BOOT_COMPLETED 启动 camera 类型前台服务」是新增限制，暗示 14 及以下可能允许，但 MagicOS 可能另有规定。
- 万一被拒，上游会降级：HTTP 端口能起来，但相机打不开，要有人打开界面才恢复。这和 IP Webcam 的问题本质一样，只是端口还在。
- MagicOS 的「应用启动管理」不放行时，App 连开机广播都收不到。

**实测**（见第 5 节记录）

## 4. 和需求的差距（只列范围内的）

| 需求 | 上游 | 处理 |
| --- | --- | --- |
| 开机无人值守恢复 | 有，Android 12 上相机能否用待实测 | 实测；失败再提方案（例如全屏通知 + 锁屏上方透明界面） |
| 画质、麦克风、对讲 | 都有（对讲走网页按住说话 / `/audio/upload`） | 实测 |
| HA ONVIF 接入 | 有（默认关） | 在 App 里打开 |
| 状态：电量、温度、Wi-Fi | `/info.json` 有 | — |
| 状态：是否充电 | 没有 | P1：`/info.json` 加 `charging` |
| 无广告、不上报 | 满足 | 不打 OpenTunnel |

## 5. 实测记录

（进行中，详表见 HANDOFF.md）

- 亮屏前台：快照、MJPEG、音频、对讲、认证、`charging` 字段都正常。
- 开机自启（2026-12-13 12:54，不碰屏幕）：网页服务 46 秒恢复，但相机打不开（快照 503 `no frame`，`cameraActive` false），与第 3 节的分析一致，已用 logcat 确认（CameraService `Access ... has been restricted`，`allowWhileInUsePermissionInFgs=false`）。另外发现上游的全屏通知兜底只靠 Android 14 的 `SecurityException` 触发，Android 12 上不会触发，详见 HANDOFF.md。用户决定不改代码：重启后手动打开一次 App，HA 提醒按画面判断。
- 锁屏（2026-12-13 20:44，打开过 App 后锁屏 10 分钟）：快照和 MJPEG 一直正常。
