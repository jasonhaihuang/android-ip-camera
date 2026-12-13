# 交接与进度

本仓库是 DigitallyRefined/android-ip-camera 的个人 fork，自用版用来在荣耀 V30 PRO 上替代 IP Webcam，给 HA 当摄像头。
`upstream` 远端已禁推，不给上游提 PR；发 release、上架 F-Droid 之前先问用户。范围和设计见 [DESIGN.md](DESIGN.md)。

## 范围（2026-12-13 已定）

- P0：在 V30 上配好上游 App 替换 IP Webcam；实测开机自启、锁屏、画质、麦克风、对讲；HA 改用 ONVIF 集成；掉线提醒 `honor_v30_offline_alert` 改用新实体（HA 端改动在 home-assistant 仓库里做）。
- P1：`/info.json` 加 `charging`。**已完成**（提交 78adbe7，单元测试 `DeviceStatusTest` 通过，手机上还没验）。
- 不做：HA 推语音、充电保护、MQTT、呼叫按钮、桌面模式、自动更新。

## 当前状态

- 手机实际是 Android 12（API 31，MagicOS 4.2），不是 10。滑动锁屏，没有密码。
- 构建：`ANDROID_HOME=/Volumes/DevTools/Android/sdk ./gradlew :app:assembleDebug -x buildOpenTunnelNative -PenableAbiSplits=false`。本机没装 Rust，所以跳过 OpenTunnel 原生库。
- 测试版正在通过 adb 安装：荣耀会弹「风险提示」确认框，要用户在手机上点「继续安装」，agent 不替用户点。
- IP Webcam（`com.pas.webcam`）还在手机上，占着 8080。12:19 的截图里有一条「IP Webcam 无法使用摄像头」提示。

## 下一步

1. 装好后：授予相机/麦克风权限，在 App 里设用户名和密码（用户在手机上设），打开 Start on Boot 和 ONVIF，端口先用默认 4444，避开 IP Webcam。
2. 测 `curl -u` 访问 `/video/snapshot`、`/info.json`（看有没有 `charging`）、`/audio`，再用网页按住说话测对讲。
3. 实测开机自启：要重启手机。重启前先问用户，因为重启会让 HA 摄像头断一阵，IP Webcam 也不会自启。重启后 USB 默认是「仅充电」，要请用户在手机上选「传输文件」。还要先在 MagicOS 的「应用启动管理」里允许本 App 自启动。
4. 如果在 Android 12 上开机后相机被拒（logcat 里有 `Camera/microphone foreground service not allowed`），把补救方案提给用户定。
5. HA 端：ONVIF 集成接入、改掉线提醒，交给 home-assistant 仓库的会话做。删 IP Webcam 集成、卸载 IP Webcam 之前先问用户。
