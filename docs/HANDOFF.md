# 交接与进度

本仓库是 DigitallyRefined/android-ip-camera 的个人 fork，自用版用来在荣耀 V30 PRO 上替代 IP Webcam，给 HA 当摄像头。
`upstream` 远端已禁推，不给上游提 PR；发 release、上架 F-Droid 之前先问用户。范围和设计见 [DESIGN.md](DESIGN.md)。

## 范围（2026-12-13 已定）

- P0：在 V30 上配好上游 App 替换 IP Webcam；实测开机自启、锁屏、画质、麦克风、对讲；HA 改用 ONVIF 集成；掉线提醒 `honor_v30_offline_alert` 改用新实体（HA 端改动在 home-assistant 仓库里做）。
- P1：`/info.json` 加 `charging`。**已完成**（提交 78adbe7，单元测试 `DeviceStatusTest` 通过，手机上还没验）。
- 不做：HA 推语音、充电保护、MQTT、呼叫按钮、桌面模式、自动更新。

## 当前状态（2026-12-13 12:55）

- 手机实际是 Android 12（API 31，MagicOS 4.2），滑动锁屏，没有密码。
- 测试版（上游 0.24.0 + `charging` 字段，提交 78adbe7）已装到 V30，包名还是上游的 `com.github.digitallyrefined.androidipcamera`。
- **IP Webcam 已按用户要求卸载**（`com.pas.webcam`）。HA 里的 IP Webcam 集成还在，现在连不上，掉线提醒可能会响；删除这个集成要先问用户。
- App 配置：用户名和密码由用户在手机上设置；OpenTunnel 关；开机自启开；RTSP 开（8554）；ONVIF 开（8000）；网页端口 4444；TLS 开（自签名证书）。
- 系统设置：相机、麦克风、通知权限已授予；已加入电池优化白名单（`dumpsys deviceidle whitelist`）；「设置 > 应用和服务 > 应用启动管理」里改成手动管理，三项都允许。媒体音量从 0 调到了 9（满档 15）。
- 本机测试用的登录信息存在 `~/.config/ipcam/netrc`（用户自己写的，权限 600，不在仓库里），用 `curl -sk --netrc-file ~/.config/ipcam/netrc https://192.168.3.85:4444/...` 访问。

## 实测结果（手机亮屏、App 在前台或刚退到后台）

| 项目 | 结果 |
| --- | --- |
| 认证 | 不带密码返回 401 |
| `/info.json` | `batteryPercent` 100，`charging` true，`temperatureC` 29；`wifiStrength` 是 -1，因为没有位置权限（Android 12 读 Wi-Fi 信号需要位置权限，要先问用户） |
| `/video/snapshot` | 200，480×640 JPEG，耗时约 4 秒（按需模式要先开相机）。分辨率可以在网页控制台调 |
| `/video/mjpeg` | 正常，4 秒约 1.7 MB |
| `/audio` | 正常，44.1 kHz WAV |
| `/audio/upload` 对讲 | 用户确认手机扬声器能听到。**坑：** 必须带 `Content-Type: application/octet-stream`；不带的话（curl 默认是 form-urlencoded），服务器直接断开，返回空响应。走媒体音量，音量为 0 时听不到 |
| 开机自启、锁屏恢复 | **还没测**，要重启手机 |

## 下一步

1. 测开机自启：重启前先问用户（HA 摄像头会断几分钟）。重启后 USB 默认是「仅充电」，adb 会断开，要请用户在手机上选「传输文件」；或者在开发者选项里打开「“仅充电”模式下允许 ADB 调试」（这项要先问用户）。重启后不碰屏幕，检查 4444 能否恢复、快照是否有画面；logcat 里查 `Camera/microphone foreground service not allowed`。
2. 如果 Android 12 开机后相机被拒：把补救方案提给用户定，比如全屏通知 + 锁屏上方透明界面，或者黑屏常驻模式。
3. 问用户要不要授予位置权限，用来读 Wi-Fi 信号。
4. HA 端：接入 ONVIF 集成（主机 `https://192.168.3.85`，端口 8000，可能要关证书校验或者改用 http）；用 REST 传感器读 `/info.json`；改掉线提醒 `honor_v30_offline_alert`。这些交给 home-assistant 仓库的会话做，删 IP Webcam 集成前先问用户。
