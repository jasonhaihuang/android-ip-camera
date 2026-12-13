# 交接与进度

本仓库是 DigitallyRefined/android-ip-camera 的个人 fork，做一个替代 IP Webcam 的自用版（荣耀 V30 PRO，HA 用）。
`upstream` 远端已禁推，不给上游提 PR；发 release、上架 F-Droid 前先问用户。设计见 [DESIGN.md](DESIGN.md)。

## 当前状态（2026-12-13）

- 已完成：读上游源码，写 `docs/DESIGN.md`（只有文档，没改代码）。
- 关键发现：
  - 手机实际是 **Android 12**（MagicOS 4.2），不是 10。开机能否直接用相机要实测。
  - 上游已经有前台服务、开机自启（13 及以下直接起服务）、HTTP Basic 认证、MJPEG/快照、相机看门狗，所以只做小改。
  - 缺 `/status`（充电状态、运行时长），默认端口 4444、开机自启默认关。
  - 本机没装 Rust（cargo），OpenTunnel 原生库建不了，计划加 `-PskipOpenTunnel` 跳过。
- 等用户确认：DESIGN.md 第 8 节的三个问题（先实测方案 A、测试期用 8081、改 applicationId 并跳过 OpenTunnel）。

## 下一步（确认后）

1. 加 `-PskipOpenTunnel`、改 applicationId 和默认值，能构建出 debug APK。
2. 装到手机，实测开机自启（方案 A）；不行再做方案 B（全屏通知 + 锁屏上方透明 Activity）。
3. 加 `/status` 和单元测试。
4. 加进程级看门狗（AlarmManager）。
5. 按 DESIGN.md 第 7 节验收；HA 侧接入交给 home-assistant 仓库。

## 注意

- 重启手机后 USB 默认「仅充电」，adb 会断，要请用户在手机上选「传输文件」。
- 密码只在手机上设，不进仓库。
