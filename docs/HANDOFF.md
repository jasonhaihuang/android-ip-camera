# 交接与进度

本仓库是 DigitallyRefined/android-ip-camera 的个人 fork，自用版用来在荣耀 V30 PRO 上替代 IP Webcam，给 HA 当摄像头。
`upstream` 远端已禁推，不给上游提 PR；发 release、上架 F-Droid 之前先问用户。范围和设计见 [DESIGN.md](DESIGN.md)。

## 范围（2026-12-13 已定）

- P0：在 V30 上配好上游 App 替换 IP Webcam；实测开机自启、锁屏、画质、麦克风、对讲；HA 改用 ONVIF 集成；掉线提醒 `honor_v30_offline_alert` 改用新实体（HA 端改动在 home-assistant 仓库里做）。
- P1：`/info.json` 加 `charging`。**已完成**（提交 78adbe7，单元测试 `DeviceStatusTest` 通过，手机上已验证）。
- 不做：HA 推语音、充电保护、MQTT、呼叫按钮、桌面模式、自动更新。

## 当前状态（2026-12-14）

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
| 开机自启 | **部分失败**（12:54 重启，不碰屏幕）：46 秒后 4444 恢复，认证和 `/control/status` 正常；但相机一直打不开，`/video/snapshot` 等 25 秒后返回 503 `no frame`，到 20:38 复查仍一样。**原因已用 adb 确认**（见下面「开机相机打不开的原因」）|
| 锁屏 | **通过**（20:44 打开 App 后用电源键锁屏，屏幕关、不碰手机）：10 分钟内每分钟取一次快照，11 次全部 200，2448×3264 JPEG 约 1.4 MB，每次约 4.3 秒（按需模式，每次临时开相机，所以两次之间 `cameraActive` 是 false）；第 10 分钟 MJPEG 5 秒约 2.9 MB。画面正常不黑。更长时间（几小时、过夜）还没测 |

## 开机相机打不开的原因（2026-12-13 20:39 adb 确认）

- `dumpsys activity services`：StreamingService 是前台服务，但 `allowWhileInUsePermissionInFgs=false`。
- `appops get ... CAMERA` 是 `foreground` 模式；logcat 里 CameraService 每次都打 `Access for "...androidipcamera" has been restricted`，App 报 `startCamera failed: Fail to connect to camera service`。
- 结论：开机广播在后台启动的前台服务，按 Android 11+ 规则拿不到相机（while-in-use）。
- **上游的兜底在 Android 11–13 上不触发**：`StreamingService.startCamera()` 只有在 `whileInUseForegroundAllowed == false` 时才发全屏通知（`RelaunchReceiver.postRelaunchNotification`）把界面拉起来。这个标志靠 `startForeground` 抛 `SecurityException` 设置，但抛异常是 Android 14 才有的；Android 12 上 `startForeground` 照样成功，只是相机被静默拒绝。手机里连 `relaunch_after_update_channel` 这个通知渠道都没有，说明从没发过。
- 手动打开一次 App 就能恢复（重启前的测试就是这样）。

## 下一步

1. （已完成，见上）确认开机后相机打不开的原因：等用户把 USB 切到「传输文件」（**期间不要打开 App**），然后 `adb logcat -d | grep -iE "StreamingService|foreground service not allowed|SecurityException"`，再看 `dumpsys activity services com.github.digitallyrefined.androidipcamera` 的前台服务类型。以后可在开发者选项打开「“仅充电”模式下允许 ADB 调试」免得每次重启都要切（要先问用户）。
2. **用户已选 B（2026-12-13）**：不改代码。每次重启后手动解锁、打开一次 App；HA 掉线提醒 `honor_v30_offline_alert` 要改成看画面（快照/摄像头实体是否可用），不能只看端口。方案 A（Android 11–13 也发全屏通知拉起界面）不做。
3. 问用户要不要授予位置权限，用来读 Wi-Fi 信号。
4. **HA 端已完成（2026-12-14，home-assistant 仓库提交 3fd45fb）**：ONVIF 集成（主机 `https://192.168.3.85`、端口 8000，用户本人添加）→ `camera.it_nook_v30pro_mainstream`；REST 读 `/info.json` 出电量、充电、温度、Wi-Fi、当前镜头；`select.honor_v30_lens` 切镜头（请求 `/?camera=<id>`，`/control/*` 不认参数）；`binary_sensor.honor_v30_picture` 每 5 分钟取快照，掉线提醒 `honor_v30_offline_alert` 改看它。用户要求删掉的旧 IP Webcam / mjpeg 集成和清晰度菜单都已删。详情见 home-assistant 仓库 `docs/设备清单.md`。
5. **帧率低（2026-12-14 已修，代码在 `H264HardwareEncoder.kt`）**：原来设置 30 帧，RTSP 实际只有 4–10 帧/秒。
   - 原因：V30 所有镜头的硬件等级都是 LIMITED，App 只对 FULL/LEVEL_3 开 GPU Surface 直通编码，所以 V30 一直走 CPU 喂帧（ImageAnalysis YUV → `feed()`）。`dumpsys media.camera` 显示相机每秒确实产出 30 帧，但编码器的 `drainLoop` 拿着 `codecLock` 阻塞在 `dequeueOutputBuffer(10ms)`，松开后马上又抢回去，`feed()` 很少拿到锁，帧大多被丢。
   - 修法：drain 线程不再拿 `codecLock`，改用 `ReentrantReadWriteLock`：drain 调用拿读锁，真正释放 codec（`doRealRelease`）拿写锁；喂帧那边照旧用 `codecLock` 和释放串行。
   - 实测（测试版装机，ffprobe 读 RTSP 包时间戳，每次 12 秒）：后置主摄 720p 30.0 帧，最大帧间隔 0.03 秒；1080p 30.0；前置广角 720p 26.8；子码流 29.8；熄屏 30.0。单元测试通过。
   - 发热对比（2026-12-14，720p 后置主摄，连续拉 RTSP 各 12 分钟，手机插 USB、电量 100%，室内）：
     - 15 帧：电池 31→34℃，还在缓慢上升；App CPU 57–75%（约 65%）；系统热状态第 7 分钟起为 1（轻度）。
     - 30 帧（紧接着测，起点 34℃）：电池 34→36℃；CPU 86–107%；热状态第 8 分钟起为 2（中度，可能开始降频）。
     - 结论：用户选 15 帧，已用 `/?fps=15` 设好（`settings.fps=15`）。12 分钟还没到稳态，长时间（几小时）温度没测。
     - 降 CPU（提交 37a0e05，测试版已装）：快照兜底用的 NV21 缓存改成每秒最多转一次；色度拷进 NV12 编码器输入改成整行拼好一次写入（`ChromaInterleave`，每个编码器先用写探测字节的方式确认是 NV12，否则走原来的逐像素 `copyPlane`）。simpleperf 10 秒：App 总周期 74.5 亿 → 54.2 亿（-27%）；top 约 65% → 约 50%；帧率 15.6，截帧颜色正常。
     - 优化后同条件再测 12 分钟（起点同为 31℃）：电池 31→34℃，热状态第 5 分钟起为 1，和优化前基本一样。说明 12 分钟内的发热主要不是 App 的 CPU 拷贝，而是相机/ISP、硬件编码、Wi-Fi 推流和一直在充电。电池温度只精确到 1℃，短测分不出差别。
     - 剩下的 CPU 大头：`ChromaInterleave.copyToNv12` 的逐行循环（分析线程约 38%），另外 RTSP 发送线程（TLS 加密）约 12%。
     - 一次 40 秒测量里出现过 2.9 秒卡顿（测量刚好赶上 App 启动，同时在跑 top），之后三次 15 秒测量最大间隔都是 0.07 秒，没再深查。
   - 构建：`ANDROID_HOME=/Volumes/DevTools/Android/sdk ./gradlew assembleDebug -x buildOpenTunnelNative`（本机没装 NDK 27.2，OpenTunnel 本来就关着）。
6. 剩下：Wi-Fi 信号要位置权限（等用户定）；后置镜头画面倒 180°（App 里按镜头设旋转）；锁屏几小时/过夜没测。
7. **旋转后快照慢（2026-12-23 代码已改并装到 Mate 20 Pro，耗时还没测到）**：第二台手机华为 Mate 20 Pro（Android 10，192.168.3.100，设 `rotate=270`、720p、`snapshot_res=stream`）取一张 `/video/snapshot` 要 9.4–10.1 秒，没设旋转时约 2 秒；HA 快照代理 10 秒超时。
   - 原因（看代码推断）：`transformSnapshot` 把 4000 万像素整图解码、旋转后才缩到视频尺寸。
   - 改法：`helpers/StillSampling.kt` 按目标尺寸和角度选 `inSampleSize`，解码时先缩小（7296×5472 → 720×1280 缩到 1/4），再旋转、裁剪、缩放。解码后的图不会小于目标，`max` 模式和夜间模式不变。全部 357 个单元测试通过（新增 `StillSamplingTest`），arm64 测试版已编译。
   - 下一步：接 USB 装到 Mate 20 Pro（装完要解锁打开一次 App），量 `/video/snapshot` 耗时，并看旋转方向、尺寸 720×1280 是否正确；V30 可一起升级。
   - 顺带注意（没改）：没设裁剪时，4:3 静态图直接缩放到 16:9 视频尺寸，看代码快照会被拉伸变形，待用实图确认。
   - 12-23 14:00 已把 0.24.1 测试版覆盖装到 Mate 20 Pro。装完手机处于锁屏，相机不可用（快照 503 / 超时），要解锁打开一次 App 后再量耗时。日志原因：锁屏时启动 App，CameraX 绑定后 8 秒没有画面，再退回 Camera1，一次快照要 11 秒以上或超时；和旋转改动无关。
   - 13:39 的一次断线已查清：日志显示有人在手机上退出了 App（`finish-activity`），2 秒后又打开，不是故障。
8. **App 内提示升级 + 下载页（用户 2026-12-23 要求，进行中）**：参考狼人杀（`/Volumes/DevTools/AI Projects/langren` 的 `site/`，部署在 https://app.lumenwork.dev ），新页面定为 `https://app.lumenwork.dev/ip-camera/`，放说明和安装包（Cloudflare 单文件上限 25 MB，现在约 19 MB）。
   - 已完成（版本 0.24.1 / versionCode 241）：`update/` 包。打开 App 时每天最多查一次 `https://app.lumenwork.dev/ip-camera/update.json`；有新版弹窗显示版本号和新增功能，用户点了才下载，核对大小和 SHA-256 后交给系统安装。设置里新增「关于 → 版本」，点一下手动检查。自动更新不做。单元测试 363 个通过、lint 通过；**界面和真实下载安装还没试**。
   - `update.json` 格式：`{"versionCode":241,"version":"0.24.1","apk":"https://app.lumenwork.dev/ip-camera/….apk","sha256":"…","size":字节数,"notes":{"zh":["…"],"en":["…"]}}`；安装包网址必须在同一域名、https。
   - 签名（2026-12-23 核对）：手机上现装的测试签名（证书 `cd3da94c…57d2bd`）与 Family Circle 固定使用的 `familycircle.keystore` 是同一个文件（校验值相同）。**建议照 Family Circle 沿用它**，手机不用卸载重装；代价是两个 App 共用一把钥匙，且上不了 Google Play。**等用户确认**，并提醒用户把签名文件另外备份一份（现在两份都在这台 Mac 上，git 不收）。
   - 0.24.2（242）：安装改为和 Family Circle 一样，用 FileProvider 打开系统安装界面（照顾华为、荣耀、OPPO 的系统），去掉了 PackageInstaller 那套。Mate 20 Pro 上装的还是 0.24.1，正好拿来试第一次升级。
   - 第三台手机（OPPO Reno2 PCKM00，Android 11，adb `aa8ddf18`，IP 192.168.3.101 未固定）等签名确认后再装。
   - 下载页已做好、**没推送没发布**：langren 仓库本地分支 `ip-camera-page`（`site/apps/ip-camera/`、`site/build.py` 生成 `update.json`、`site.yml` 从 langren 仓库的 `ipcam-v*` Release 取安装包；没有时跳过这个 App）。用测试安装包在本机生成过网站，校验值一致，手机宽度和首页都看过。`site.yml` 的新步骤还没在 GitHub 上跑过。
   - 本仓库根目录 `release.json` 写每一版的更新说明，发版时和安装包一起上传；`versionCode` 必须和 `app/build.gradle` 一致，`ReleaseNotesTest` 会检查。
   - **用户要求安装包只放 Cloudflare**（`app.lumenwork.dev`，静态文件，单个上限 25 MB，现在约 20 MB；不用 Railway，也不在本公开仓库发 Release）。部署用的那份传到私有的 langren 仓库：`gh release create ipcam-vX.Y.Z <universal 安装包> release.json --latest=false -R jasonhaihuang/langren`（`--latest=false` 不能漏，否则顶掉狼人杀的最新版），再手动运行 langren 的 `site.yml`。发版和部署前都要用户明确同意。
   - 发布前要定用哪种构建：debug 构建能直接用但可被调试；用同一个签名打 release 构建更合适，需要本机 `signing.properties`（不提交）。
   - 改 langren 仓库时用单独的工作树，那边有别的会话在用。

