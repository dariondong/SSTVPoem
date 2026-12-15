# SSTVPoem

**慢扫描电视，装进手机。接收，也编码。**

SSTVPoem 是一台给业余无线电玩家的 Android 慢扫描电视（SSTV）终端：从电台的音频里一行一行地还原图像，也把相册里的照片编码成标准 SSTV 音频，交给电台发出去。

界面是白底、黑字、一个信号红的瑞士国际主义版式；标题、标签、数字、图表和图标用像素语言重画。没有暗色仪表盘、没有渐变玻璃、没有“AI 味”。

[![Android CI](https://github.com/dariondong/SSTVPoem/actions/workflows/android.yml/badge.svg)](https://github.com/dariondong/SSTVPoem/actions/workflows/android.yml)
[![Latest release](https://img.shields.io/github/v/release/dariondong/SSTVPoem?label=release)](https://github.com/dariondong/SSTVPoem/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL--3.0--or--later-111111.svg)](LICENSE)

---

## 它是什么

| | |
|---|---|
| **接收 / Receive** | 麦克风或音频线接入电台，本机实时解码；VIS 自动识别；18 种模式；逐行预览；实时瀑布与波形；信号电平/信噪比读数；完成后写入本机档案。 |
| **编码 / Encode** | 相册或内置测试卡 → 标准 SSTV 音频；18 种模式；留边/裁切构图；实时播放；导出 WAV。音频输出接到电台 MIC，由电台完成发射。 |
| **档案 / Archive** | 收到的图像与元数据；收藏；呼号、频率、备注；保存到相册；系统分享；删除。 |
| **设计 / Design** | 白底瑞士网格 + 像素排版；Instrument Sans（正文）+ Silkscreen / Fusion Pixel（展示与标签）；所有控件和图标为自绘。 |

**应用不发射射频。** 编码功能只产生标准 SSTV 音频，必须连接到电台的音频输入（或使用 WAV）才能上 air；接收时请把电台的扬声器/耳机输出接到手机麦克风输入。

## 截图

实际运行在 Android 15 模拟器上的截图（由仓库里的 `Emulator smoke` 工作流生成）：

| 接收 · 待机 | 接收 · 解码 | 接收 · 完成 |
|---|---|---|
| ![Receive idle](docs/screenshots/receive.png) | ![Receive decoding](docs/screenshots/receive-live.png) | ![Receive complete](docs/screenshots/receive-complete.png) |

| 编码 | 编码 · 播放 | 档案 |
|---|---|---|
| ![Encode](docs/screenshots/encode.png) | ![Encode playing](docs/screenshots/encode-playing.png) | ![Archive](docs/screenshots/archive.png) |

| 档案详情 | 设置 | 模式选择 |
|---|---|---|
| ![Archive detail](docs/screenshots/detail.png) | ![Settings](docs/screenshots/settings.png) | ![Mode sheet](docs/screenshots/mode-sheet.png) |

> 截图由 CI 安装真实 APK 后通过 `adb` 截取，没有经过后期排版或 UI 美化；系统状态栏与分享面板属于模拟器。更多流程截图（页脚与演示入口、麦克风守听、WAV 分享、设置下半部等）在 [`docs/screenshots`](docs/screenshots)。

<p align="center">
  <img src="assets/test_card@3x.png" alt="SSTVPoem 内置测试卡：白底像素海报 POEM. / CQ CQ DE SSTVPOEM" width="440">
  <br>
  <sub>内置测试卡 <code>assets/test_card.png</code>（320×240；截图是 3× 最近邻放大）</sub>
</p>

## 功能

### 01 接收

- 18 种标准模拟 SSTV 模式：Scottie S1 / S2 / DX、Martin M1 / M2、Robot 36 / 72、Wrasse SC2-180、Pasokon P3 / P5 / P7、PD-50 / 90 / 120 / 160 / 180 / 240 / 290。
- **VIS 自动识别**（Even parity 校验）；也可手动锁定某个模式，用于校准头被噪声淹没或中途切入的情况。
- **实时图像**：每解码完一行就显示；竖线标记当前扫描位置；完成后保留在图像台；丢信号时按不完整图像处理。
- **实时音频示波**：未收到图像时显示真实输入波形；20 Hz 更新，量化到像素点阵。
- **纸上瀑布**：600–2800 Hz，128 个频点；墨色印刷式色阶；1.2 / 1.5 / 1.9 / 2.3 kHz 刻度，1.9 kHz 用红色标记。
- **遥测**：输入电平（dBFS）、信噪比（dB）、解码进度、已用时间；全部来自 Rust 核心的实际音频分析，不是装饰读数。
- **演示信号**：内置 Robot 36 测试卡 WAV，以 2× 速度走同一条解码链路；没有电台、没有麦克风权限也能看到完整接收流程。
- **后台守听**：麦克风采集运行在前台服务里；息屏/切到后台继续接收，通知栏可停止。可设置保持屏幕常亮。
- **输入选择**：系统默认，或 Android 枚举到的内置麦克风、耳机麦克风、USB 声卡等；可优先使用未处理音频源，避免系统降噪/AGC 破坏 SSTV 信号。
- 麦克风权限仅在第一次开始守听时请求；拒绝时给出明确说明与系统设置入口。

### 02 编码

- 从系统相册（Photo Picker，无需存储权限）选择图像，或使用内置测试卡。
- 按模式的原生分辨率生成预览；`留边` 保留整张图（黑边），`裁切` 中心裁切填满。
- 支持全部 18 种模式，显示真实总时长（含 VIS/引导头）与 VIS 码。
- **实时播放**：48 kHz 单声道 16-bit，AudioTrack 流式播放；逐块进度显示；可停止；播放结束时给出完整时长。
- **导出 WAV**：48 kHz / 16-bit / 单声道 RIFF WAVE，经系统分享面板保存或发送（模拟器实测生成 `SSTVPoem_Robot-36_<时间>.wav` 并调起分享面板）。
- 音频输出设备选择（系统默认 / 耳机 / USB 声卡等）；播放前会先彻底停止守听和演示，避免边录边放。
- 明确的硬件提示：将手机音频输出接到电台 MIC 输入，由电台完成发射；应用本身不产生射频。

### 03 档案

- 解码完成自动存档（可关闭自动保存，接收页会出现“保存这张”）；文件名带时间戳与模式 ID。
- 两列 contact sheet 档案视图；`全部 / 收藏` 筛选；保存 PNG 到 `Pictures/SSTVPoem`；系统分享；删除。
- 详情页：大图、模式/VIS/尺寸/时长/信噪比/来源/完整状态；可编辑呼号、频率（MHz）、备注；收藏。
- 备注自动保存：点击“保存修改”或离开页面（系统返回）都会落盘；状态会在下一次解码完成时自动整理。
- 未完成的接收（信号衰落导致）同样可以保存并标记“未完成”。

### 04 设置

- 接收设备、音频输出设备（实时枚举，插拔后重新打开列表刷新）。
- 优先未处理音频、保持屏幕常亮、触感反馈、自动保存收到的图像。
- 清空档案（二次确认）、存储占用、版本号、源码地址、本地处理与不发射射频的说明。
- 设备选择通过自绘底部弹层完成，方形边角、白底、1dp 墨线；没有 Material 默认的圆角卡片。

## 接收与发射怎么接线

**接收**

1. 电台的扬声器/耳机输出（或线路输出）→ 手机麦克风输入。推荐用带屏蔽的音频线；避免同时用手机扬声器外放。
2. 应用内点 `开始守听`，允许麦克风权限。电台音量调到能听清、但不过载的位置；应用内 `输入` 读数可作为参考。
3. 等对方发送：先看到 `VIS` 校准头，然后图像一行一行出现；完成后进入档案。
4. 如果手机误触发降噪/AGC，打开 `设置 → 优先使用未处理音频`；如果使用了外接声卡，`设置 → 接收设备` 里选择它。

**编码 / 发射**

1. 选择图像与模式（Robot 36 适合测试，PD-120 / PD-180 常用于 ISS 活动，Martin M1 / Scottie S1 是 HF 上的常见模式）。
2. 把手机音频输出（耳机口或 USB 声卡）接到电台的 MIC 输入。推荐先调低电台 MIC 增益，再用示波/另一台接收机确认不过载。
3. 点 `播放编码音频`，电台开 VOX 或手动 PTT。发射结束后停止播放。
4. 也可以 `导出 WAV`，用其他设备或软件播放；WAV 的音量需要匹配电台输入电平。
5. 应用不控制 PTT，也不发射射频；没有连接电台时它只是一个音频发生器。

## 支持的模式

时长是 48 kHz 下编码器的**真实总时长**（含 VIS 校准头与引导，不是单纯图像扫描时间）。

| # | 模式 | VIS | 分辨率 | 总时长 | | # | 模式 | VIS | 分辨率 | 总时长 |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Scottie S1 | 60 | 320×256 | 111 s | | 10 | Pasokon P5 | 114 | 640×496 | 306 s |
| 2 | Scottie S2 | 56 | 320×256 | 73 s | | 11 | Pasokon P7 | 115 | 640×496 | 408 s |
| 3 | Scottie DX | 76 | 320×256 | 271 s | | 12 | PD-50 | 93 | 320×256 | 51 s |
| 4 | Martin M1 | 44 | 320×256 | 116 s | | 13 | PD-90 | 99 | 320×256 | 92 s |
| 5 | Martin M2 | 40 | 320×256 | 60 s | | 14 | PD-120 | 95 | 640×496 | 128 s |
| 6 | Robot 36 | 8 | 320×240 | 38 s | | 15 | PD-160 | 98 | 512×400 | 163 s |
| 7 | Robot 72 | 12 | 320×240 | 74 s | | 16 | PD-180 | 96 | 640×496 | 189 s |
| 8 | Wrasse SC2-180 | 55 | 320×256 | 184 s | | 17 | PD-240 | 97 | 640×496 | 250 s |
| 9 | Pasokon P3 | 113 | 640×496 | 205 s | | 18 | PD-290 | 94 | 800×616 | 290 s |

解码与编码的时序、VIS 与同步由 MIT 许可的 [`sstv`](https://github.com/unexcellent/sstv) crate 实现（Dayton/N7CXI 规格；其测试覆盖真实 ISS 录音）。SSTVPoem 在其上实现了流式接收引擎、JNI、频谱/波形/电平等实时遥测、编码器流式读取与线程安全句柄。

## 下载与安装

- 从 [Releases](https://github.com/dariondong/SSTVPoem/releases/latest) 下载最新的 `SSTVPoem-vX.Y.Z.apk`。
- 最低 Android 10（API 29）；包含 `arm64-v8a`、`armeabi-v7a`、`x86_64` 三个 ABI。
- APK 由仓库的 GitHub Actions 构建，并用发布密钥签名（APK Signature Scheme v2）。后续版本保持同一签名，可直接覆盖安装。
- 发布证书 SHA-256：`09:89:42:E3:CF:40:8C:A9:92:E3:39:99:72:89:86:F3:02:C8:BF:A0:D8:05:B2:D9:5E:05:DB:B6:FD:BC:BA:7C`（可用 `apksigner verify --print-certs` 核对；签名说明见 [`docs/RELEASE.md`](docs/RELEASE.md)）。
- 安装后首次开始守听时请求麦克风权限；Android 13+ 会同时请求通知权限（只影响后台守听通知能否显示）。

## 从源码构建

### 依赖

- Rust 1.88+（开发时使用 1.100）；Android targets：`aarch64-linux-android`、`armv7-linux-androideabi`、`x86_64-linux-android`。
- Android SDK：platform 35、build-tools 35.0.0、NDK 27.2.12479018。
- JDK 17、Gradle 8.11.1（仓库不提交 gradle-wrapper.jar；CI 用 `gradle/actions/setup-gradle` 安装；本地可直接用同版本 `gradle`）。
- `cargo-ndk`（CI 使用 `cargo install cargo-ndk --locked`）。

### 本机验证核心

```sh
cd rust
cargo fmt --check
cargo clippy --all-targets -- -D warnings
cargo test --release
cargo run --release --example mode_durations   # 各模式的真实编码时长
```

### 构建 APK

```sh
# 1. 原生库
cd rust
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 \
  -o ../android/app/src/main/jniLibs build --release

# 2. Android（需要已安装 SDK/NDK 与 JDK 17）
cd ../android
gradle --no-daemon :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

签名：`android/key.properties`（不入库）指定 `storeFile / storePassword / keyAlias / keyPassword`；如果没有该文件，release 会回退到 debug 签名，便于 fork 构建。CI 从四个仓库 Secret 材料化签名：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

发布密钥与本地备份不进入仓库；当前发布证书的 SHA-256 指纹见 release 说明。更新时务必沿用同一把 key，否则 Android 会拒绝覆盖安装。

### 演示资源

```sh
python3 tools/make_test_card.py assets/test_card.png
tools/make_demo_wav.sh assets/test_card.png \
  android/app/src/main/assets/demo_robot36.wav robot36 48000
```

测试卡是 320×240 的瑞士/像素海报（同样由本仓库字体与脚本生成），演示 WAV 由应用自己的 Rust 编码器生成。

## 架构

```
麦克风 / 内置演示 WAV
        │  AudioRecord · 48 kHz mono PCM16 · 20 ms chunks
        ▼
Kotlin ReceiverController ──JNI──▶ Rust Receiver
  (foreground service, polling)       ├─ bounded sample queue + decoder thread
  status JSON / ARGB / telemetry      ├─ sstv::Decoder (VIS + streaming rows)
        │                              ├─ image assembly (white ARGB canvas)
        ▼                              ├─ FFT spectrum / waveform / level / SNR
Compose UI (white Swiss + pixel)       └─ status JSON + image buffer
```

```
相册 / 测试卡
   │  ImageDecoder → 模式尺寸 Bitmap（留边/裁切）→ ARGB
   ▼
Kotlin TransmitController ──JNI──▶ Rust Encoder (sstv::Encoder + Synthesizer)
   │                                  └─ streaming PCM chunks / exact totalSamples
   ▼
AudioTrack (48 kHz)  /  WAV export (RIFF PCM16 mono)
```

- **Rust `sstvpoem-core`**（`rust/`）：接收引擎、流式编码器、频谱/波形遥测、JNI 桥。解码线程与采集线程通过有界队列解耦；模式切换用 generation 丢弃旧音频并重启解码；编码器每个句柄独占一个合成线程，因此 `create/read/destroy` 可跨线程安全调用；所有 JNI 入口都有 `catch_unwind` 与句柄注册表，避免 use-after-free 与 panic 穿越 FFI。
- **Kotlin 基础设施**（`android/.../core/`）：`SstvNative`、`ModeCatalog`、`ReceiverController`、`ReceiverService`（麦克风前台服务）、`TransmitController`、`ArchiveStore`（PNG + `index.json` 原子写入）、`SettingsStore`、`AudioDevices`、`ExportUtils`（MediaStore / FileProvider）、`WavIo`。
- **Compose UI**（`android/.../ui/`）：`Theme` 设计令牌、像素字形、组件、接收/编码/档案/详情/设置/弹层；`Root` 负责四个索引页、顶栏与底栏、常亮和返回行为。
- **共享协议**：[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)（JNI 签名、状态 JSON、控制器 API、行为约定）；[`docs/DESIGN.md`](docs/DESIGN.md)（瑞士网格 + 像素语言的完整设计规范）。

### 验证

- Rust：`cargo fmt --check`、`cargo clippy --all-targets -- -D warnings`、`cargo test --release`。当前包含 15 个单元测试、7 个编码→接收端到端测试（Robot 36 与 PD-120 Auto、两图连续、手动模式、模式切换、丢信号恢复、遥测）与 6 个编码器/互操作测试。
- Android：GitHub Actions 严格依赖 Rust job，构建三个 ABI 的 `.so`、release APK、校验签名、上传 artifact，打 `v*` tag 时创建 GitHub Release。
- 运行时：`Emulator smoke` 工作流在 Android 15 模拟器上安装最新 CI APK，实际启动并完成“演示解码完成 → 档案 → 详情 → 编码播放/停止 → 导出 WAV（系统分享面板） → 设置 → 麦克风守听启停（前台服务 + 通知） → 模式弹层”的冒烟流程；截图与 logcat 保存在 Actions artifact。已确认：演示在 2× 下解码并自动存档；TX 播放进度递增且可停止；WAV 以 `SSTVPoem_Robot-36_<时间>.wav` 出现于系统分享面板；接收前台服务 `isForeground=true` 且通知含“正在守听 SSTV / 停止”动作；全程无崩溃。模拟器没有真实射频信号，因此逐模式 VIS 接收由 Rust 端到端测试覆盖；相册选图、设备选择、备注编辑、保存到相册等细节路径由代码/构建覆盖，未逐一自动化点击。
- 设计 QA：像素字体覆盖检查（拉丁/中文由 Fusion Pixel 覆盖，未支持的 ≈ 不用在像素字层）；真机/模拟器截图逐轮对照 `docs/DESIGN.md`。

## 已知限制

- 不发射射频，不控制 PTT，不连接电台 CAT；只处理音频。
- 只能解码麦克风输入与内置演示信号；暂时没有“从 WAV / 文件导入解码”。编码可以导出 WAV。
- 模拟 SSTV 的 18 种模式已覆盖；不包含 FAX480、AVT 等非标准或极少使用格式。
- 编码播放没有前台服务；请保持应用在前台/屏幕常亮完成发射。接收有前台服务，可以息屏守听。
- 接收完成后的图像与原图存在模拟传输的固有误差；噪声/衰落中的图像可能需要重新接收，不会做“AI 修复”。
- 档案保存在应用私有目录；卸载会删除档案（保存到相册/分享出去的副本不受影响）。没有云同步或账号。
- 信号处理是标准的频率解调；极弱的信号、严重频偏或强干扰不在保证范围内。`手动模式` 用于校准头缺失的情况，但需要从正确的时间点开始解码。

## 许可与致谢

- 应用代码：**GPL-3.0-or-later**，见 [`LICENSE`](LICENSE)。
- 感谢 [`sstv`](https://github.com/unexcellent/sstv)（MIT）提供经过真实 ISS 录音验证的 SSTV 解码/编码基础；感谢所有依赖与字体作者。完整清单见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
- 字体：Instrument Sans、Silkscreen、Fusion Pixel 12px Proportional SC（均为 SIL Open Font License 1.1）。
- 测试卡、图标、界面与文案为项目原创。

---

## English

**SSTVPoem** is an Android receiver **and encoder** for analog slow-scan television, with a Rust DSP core and a native Jetpack Compose UI. It follows a white Swiss-International layout with a pixel-type surface: black ink, one signal red, strict grid, no dark dashboards, no gradients, no glass.

- **RX:** mic/line input → live VIS detection and row-by-row image, ink waterfall, waveform, level/SNR/progress, 18 modes, foreground listening with a stop notification, demo signal, auto-archive.
- **TX:** Photo Picker or bundled test card → mode-sized image with fit/crop → standard SSTV audio over AudioTrack, WAV export; stops RX before transmitting. The app never emits RF; connect audio to a radio's MIC input.
- **Core:** MIT `sstv` crate for VIS/timing/streaming; our Rust engine adds the receiver, JNI bridge, live telemetry, encoder streaming/threading safety; 28 host tests.
- **Build:** `cargo ndk` for arm64-v8a / armeabi-v7a / x86_64 + Gradle 8.11.1; CI builds, signs (v2), uploads, and creates a GitHub Release on `v*` tags. See `.github/workflows/android.yml`.
- **License:** GPL-3.0-or-later; third-party notices in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

> A picture arrives one line at a time. SSTVPoem tries to make that wait worth it.
