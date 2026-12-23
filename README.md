# 直播

原 WebView 套壳 App 的完整原生重写：**Rust 内核 + 原生 Android 壳（Java + ExoPlayer），全程不使用 WebView**。

## 两个版本

| 版本 | 包名 | 入口 | 说明 |
| --- | --- | --- | --- |
| TV / 投影仪 | `com.tyzb.player` | 横屏，`LEANBACK_LAUNCHER` | 遥控器 D-pad 优先，首屏自动聚焦第一张比赛卡 |
| 手机 | `com.tyzb.player.phone` | 竖屏 / 横屏自适应 | 触摸优先，点按播放；播放器自动转横屏 |

两者可同时安装。

## 产品行为

- **纯净流**：只请求直播/录像接口，不加载任何广告、弹窗、客服气泡、下载横幅。
- **无聊天**：没有任何聊天框、弹幕、发送栏，播放页只有视频 + 线路浮层。
- **无蓝光**：Rust 侧按标签（`蓝光/藍光/BluRay/Blu-ray` 等）过滤线路与回放标题，并清理残留标签文字。
- **筛选**：`全部 / 热门 / 足球 / 篮球 / 直播中`，对应 `/api/v1/archor?type=...`；「直播中」在本地按状态过滤。
- **直播 + 录像**：录像详情走 `/api/v1/match/{id}/recordings`，同样过滤蓝光回放。
- **失败处理**：404/403/410 视为线路失效，先尝试其余线路；全部失效后自动重新请求详情接口拉取新线路，重拉失败可按 OK 再次重试。
- **线路兼容**：媒体请求携带 `Referer`、`Accept`、`Accept-Language: zh-CN` 等浏览器请求头；站点 CDN 会按请求头返回 404，缺失时表现为「某条线路无法播放」。
- **线路记忆**：播放页 `OK` 呼出线路浮层，选中后按比赛记住该线路，下次进入同一场直接使用。
- **自动隐藏**：播放页左上角的比赛/线路信息 4.5 秒后淡出，选完线路后 1.2 秒淡出，不再常驻遮挡画面。
- **下拉刷新**：手机与 TV/投影仪版都支持从首页任意位置整页下拉，松手立即刷新当前筛选；标题栏显示「刷新中 / 已更新」，TV 遥控器仍可用 `MENU` 刷新。
- **播放锁定**：播放页浮层顶部有「锁定屏幕（防误触）」，也可按 `MENU` 直接锁定；锁定后仅音量/电源键生效，按 `OK` 或点击左上角「锁定中」解锁。
- **4K 流畅优先**：4K 频道自动优先硬件 MediaCodec，并绕过 GL 画质增强、扩大 ExoPlayer 缓冲；硬件解码不可用时自动回退软件解码。

## 首页速度

旧版慢的三个原因都消失了：

1. 不再启动 WebView、不再执行站点 JS（原来还要 `clearCache(true)` + `LOAD_NO_CACHE`）。
2. Rust 只发 **1 个** HTTPS 请求并直接反序列化，实测首屏数据 ~1.4s（`tyzb-probe home`）。
3. 首次成功后把按筛选维度的快照写入 `files/home_{kind}.json`，二次启动**先渲染缓存再后台刷新**，秒开。

## 架构

```
tyzb/
├─ core/        tyzb-core：API 客户端、模型、分组、蓝光过滤、缓存（可独立在 PC 上跑）
├─ probe/       tyzb-probe：命令行验证工具（home / recordings / replays）
├─ android/     tyzb-android：JNI cdylib → libtyzb.so
└─ app/         Android 工程（Java + RecyclerView + Media3/ExoPlayer，无 WebView）
```

JNI 接口（`com.tyzb.player.NativeCore`）：

```java
init(cacheDir, baseUrl)
home(maxAgeSecs, allowCache, kind)   // kind = all|hot|1|2|live
recordings(page, size, kind)
replays(matchId)
```

返回值统一为 `{"ok":true,"data":...}` / `{"ok":false,"error":"..."}`。

## 站点接口

| 用途 | 接口 |
| --- | --- |
| 直播列表 | `GET /api/v1/archor`、`?type=hot\|1\|2` |
| 录像列表 | `GET /api/v1/recordings?page=&size=&type=` |
| 录像线路 | `GET /api/v1/match/{match_id}/recordings` |
| 比分推送 | `wss://.../api/v1/ws/live`（当前版本未接入，分数随列表刷新） |

线路/回放标题里的蓝光标记在客户端剔除；同场比赛的多条线路按 `match_id` 聚合，播放页内可切换。

## 构建

前置：JDK 17+、Android SDK（platform 35 / build-tools 35）、NDK 27.2、Rust + `cargo-ndk`。

```powershell
# 1) Rust 动态库（arm64-v8a / armeabi-v7a / x86_64）
cd tyzb
$env:ANDROID_NDK_HOME = "D:\Tools\android-sdk\ndk\27.2.12479018"
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 `
    -o app\app\src\main\jniLibs build -p tyzb-android --release --target-dir target-android

# 2) 两个 APK
cd app
gradle assembleTvRelease assemblePhoneRelease
```

产物：

```
app/app/build/outputs/apk/tv/release/app-tv-release.apk
app/app/build/outputs/apk/phone/release/app-phone-release.apk
```

签名参数不入库：在 `app/local.properties`（已在 `.gitignore`）或环境变量中提供
`TYZB_STORE_FILE`、`TYZB_STORE_PASSWORD`、`TYZB_KEY_ALIAS`、`TYZB_KEY_PASSWORD`。

## GitHub Actions 自动构建

`.github/workflows/android-autobuild.yml` 会在推送到 `main` 后自动：

1. 编译三种 ABI 的 Rust 内核；
2. 构建并签名 TV / 手机 APK；
3. 校验包名、版本号和原证书指纹；
4. 上传 Actions Artifact；
5. 创建 `v<versionCode>` Release，并上传 `tyzb-tv-*.apk`、`tyzb-phone-*.apk`。

在 GitHub 仓库的 `Settings -> Secrets and variables -> Actions` 添加：

- `TYZB_KEYSTORE_BASE64`：keystore 的 Base64；
- `TYZB_STORE_PASSWORD`：keystore 密码；
- `TYZB_KEY_PASSWORD`：key 密码（通常与 keystore 密码相同）。

本地生成 Base64：

```powershell
[Convert]::ToBase64String(
  [IO.File]::ReadAllBytes('D:\Documents\ChatGPT\work\tyzb.keystore')
) | Set-Clipboard
```

CI 的 `versionCode` 从 `2050200001` 起随 Actions 运行号递增，`versionName` 仍只显示基础版本
（当前 `2.8.6`）。手动运行 workflow 时可勾选「创建 GitHub Release」。

## 关于与在线更新

主页右上角「关于」显示版本、包名、内核和更新源；应用启动后每 6 小时静默检查一次
GitHub Releases，也可以手动点「检查更新」。

发布新版本：

1. 修改 `versionCode`（递增的大整数）与 `versionName`；
2. 构建 TV / 手机 APK；
3. 在 `nmyth/tyzb` 创建 Release，tag 使用 `v<versionCode>`；
4. 上传资产 `tyzb-tv-<versionCode>.apk` 和 `tyzb-phone-<versionCode>.apk`。

应用读取 `releases/latest`，按 TV / 手机选择对应 APK 下载，然后调起系统安装器。
下载支持 5 次自动重试和断点续传，读取超时为 90 秒；安装前校验包名与版本号。

PC 上验证接口与过滤逻辑：

```powershell
cd tyzb
cargo run -p tyzb-probe -- home all
cargo run -p tyzb-probe -- home 1
cargo run -p tyzb-probe -- recordings
cargo run -p tyzb-probe -- replays 47665
cargo test -p tyzb-core
```

## 已验证

- 直播首屏（TV 横屏 3 列 / 手机竖屏 2 列）、筛选条切换、D-pad 选卡与滚动。
- TV 遥控器：`↑` 从首行回到当前筛选条、`OK` 播放、`OK` 呼出线路浮层、`←`/`BACK` 收起。
- 手机：点按卡片进入播放器并自动横屏，播放/切线路正常。
- 手机 / TV：从标题区或卡片区下拉都能触发刷新，松手立即请求；至少显示 0.55 秒转圈，结束后恢复「已更新」。
- 手机 / TV：`MENU` 锁定后播放继续、顶部信息隐藏；`OK` 解锁恢复，浮层锁定按钮均可点击。
- 录像列表与回放线路加载、失效线路自动切换提示。
- Rust 单测：蓝光线路剔除、重复 URL 去重、按 `match_id` 聚合排序。

## 已知限制

- 站点 CDN 对请求头敏感：不带 `Accept-Language: zh-CN` 时 `hello.ooo0ooo.top` 等线路会返回 404；当前版本已补齐请求头，热门第 2 条「直播」线路可正常起播。回放地址带签名，过期后仍由站点决定。
- 比分依赖列表接口的刷新节奏（`MENU`/再次进入即刷新），尚未接入站点 WebSocket。
