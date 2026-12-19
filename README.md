# SITV Poem

**SLOW IMAGE.**

SITV Poem 是一台给业余无线电玩家的 Android 慢图像终端：从电台的音频里一行一行地还原模拟 SSTV 图像，也接收 ASRTU-1 的 SSDV 数字图像；还可以把相册里的照片编码成标准 SSTV 音频，或编码成标准 256 字节 SSDV 图像包 / JPEG。

界面是白底、黑字、一个信号红的瑞士国际主义版式；标题、标签、数字、图表和图标用像素语言重画。没有暗色仪表盘、没有渐变玻璃、没有“AI 味”。

[![Android CI](https://github.com/dariondong/SSTVPoem/actions/workflows/android.yml/badge.svg)](https://github.com/dariondong/SSTVPoem/actions/workflows/android.yml)
[![Latest release](https://img.shields.io/github/v/release/dariondong/SSTVPoem?label=release)](https://github.com/dariondong/SSTVPoem/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL--3.0--or--later-111111.svg)](LICENSE)

---

## 它是什么

| | |
|---|---|
| **接收 / Receive** | 麦克风或音频线接入电台，本机实时解码；20 种模拟 SSTV 模式 + **SSDV 数字模式（ASRTU-1，9k6 BPSK/CCSDS，仅接收）**；VIS 自动识别；逐行预览；模拟模式有实时瀑布/波形与电平/信噪比，SSDV 显示 9K6 数字状态；途中可“保存当前”，完成后可保存图像（也可自动存档），本轮接收过的图可在“本次接收”里回看补存；默认自动录音，可在档案里回放或快速解码；也支持导入本机 WAV 全速解码；弱信号/无 VIS 时可固定模式按行同步解码。 |
| **编码 / Encode** | 相册或内置测试卡 → 标准 SSTV 音频；20 种模式；留边/裁切构图；统一画布编辑器（标注、橡皮、裁剪、旋转）；多套可命名编码预设；实时播放；保存 / 分享 WAV。**SSDV 图像/包编码**：当前图像 → 标准 256 字节 SSDV 包（含 Reed-Solomon）+ 内嵌 JPEG，可设呼号/图像编号/质量/320×240·640×480，保存到 Download/SITVPoem 或分享；不含数字音频调制。 |
| **档案 / Archive** | 图像与录音两类：图像带元数据、收藏、呼号、频率、备注、保存到相册、分享，可自由标注另存新档案；录音可导出 / 分享 WAV、按自动或固定模式选段解码 / 快速解码 / 2× 回放，也可导入本机 WAV。 |
| **更新 / Update** | 应用内检查 GitHub Release，按本机 ABI 选择 APK，校验 SHA-256 后交给系统安装器。 |
| **设计 / Design** | 白底瑞士网格 + 像素排版；Instrument Sans（正文）+ Silkscreen / Fusion Pixel（展示与标签）；所有控件和图标为自绘。 |

**应用不发射射频。** 编码功能产生标准 SSTV 音频（以及 SSDV 图像包/JPEG；数字音频调制尚未实现），SSTV 音频必须连接到电台的音频输入（或使用 WAV）才能上 air；接收时请把电台的扬声器/耳机输出接到手机麦克风输入。

## 截图

实际运行在 Android 15 模拟器上的截图（由仓库里的 `Emulator smoke` 工作流生成）：

| 接收 · 待机 | 接收 · 解码 | 接收 · 完成（底部保存条） |
|---|---|---|
| ![Receive idle](docs/screenshots/receive.png) | ![Receive decoding](docs/screenshots/receive-live.png) | ![Receive complete](docs/screenshots/receive-complete.png) |

| SSDV · 模式选择（数字） | SSDV · 接收中（ASRTU-1） | SSDV · PARTIAL 结果 |
|---|---|---|
| ![SSDV mode](docs/screenshots/ssdv-mode.png) | ![SSDV live](docs/screenshots/ssdv-live.png) | ![SSDV complete](docs/screenshots/ssdv-complete.png) |

| SSDV · 图像/包编码 | SSDV · 已保存（.ssdv + JPEG） |
| --- | --- |
| ![SSDV encode](docs/screenshots/ssdv-encode.png) | ![SSDV encode saved](docs/screenshots/ssdv-encode-saved.png) |

| 编码 | 编码 · 播放 | 档案（完整 + 途中保存） |
|---|---|---|
| ![Encode](docs/screenshots/encode.png) | ![Encode playing](docs/screenshots/encode-playing.png) | ![Archive](docs/screenshots/archive.png) |

| 档案详情 | 档案 · 录音 | 录音导出到下载目录 |
|---|---|---|
| ![Archive detail](docs/screenshots/detail.png) | ![Recordings](docs/screenshots/recordings.png) | ![Recording export](docs/screenshots/recording-exported.png) |

| 选段解码 · 更换模式 | 录音 · 系统分享面板 | 选段解码 · 模式与双柄 |
|---|---|---|
| ![Clip mode](docs/screenshots/clip-mode.png) | ![Recording share](docs/screenshots/recording-share.png) | ![Clip range](docs/screenshots/clip-sheet.png) |

| 选区解码完成 | 本次接收 · 保留已收图像 | 音频快速解码 |
|---|---|---|
| ![Clip decode](docs/screenshots/clip-complete.png) | ![Session gallery](docs/screenshots/session-gallery.png) | ![Fast decode](docs/screenshots/fast-decode.png) |

| 统一画布 · 八工具轨与选中控制框 | 文字旋转手柄 | 裁剪 · 1:1 比例 |
|---|---|---|
| ![Canvas selection](docs/screenshots/editor.png) | ![Rotate text](docs/screenshots/editor-text-rotated.png) | ![Crop](docs/screenshots/editor-crop.png) |

| 90° 旋转（标注压平） | 橡皮 · 擦除箭头 | 底图缩放 125% |
|---|---|---|
| ![Rotate canvas](docs/screenshots/editor-rotated.png) | ![Eraser](docs/screenshots/editor-erased.png) | ![Canvas zoom](docs/screenshots/editor-zoom.png) |

| 画布 · 原地输入文字 | 编码编辑记录 |
|---|---|
| ![Inline text input](docs/screenshots/editor-text-input.png) | ![Edit records](docs/screenshots/edit-records.png) |

| 设置 | 关于 · 应用内更新 |
|---|---|
| ![Settings](docs/screenshots/settings.png) | ![About and update](docs/screenshots/about.png) |

| 编码预设 | 保存 WAV 到下载目录 | 冷启动后仍记住 |
|---|---|---|
| ![Encoder presets](docs/screenshots/presets.png) | ![WAV saved](docs/screenshots/wav-saved.png) | ![Relaunch](docs/screenshots/relaunch-encode.png) |

> 截图由 CI 安装真实 APK 后通过 `adb` 截取，没有经过后期排版或 UI 美化；系统状态栏与分享面板属于模拟器。`关于 · 应用内更新` 来自 v0.2.0 → v0.2.1 的自更新验证；`档案 · 录音` 显示守听后新增的 `守听` WAV 与演示录音。`系统分享面板`、`本次接收` 来自 v0.8.0；`选段解码 · 更换模式` 来自 v0.9.0；统一画布（文字旋转/裁剪/旋转/橡皮）、原地输入与 SITV Poem / SLOW IMAGE 品牌来自 v0.10.0；SSDV 模式与内置 ASRTU-1 演示来自 v0.11.0；SSDV 图像/包编码来自 v0.12.0。更多流程截图（接收途中保存、2× 回放、麦克风守听、WAV 分享、设置下半部、模式选择等）在 [`docs/screenshots`](docs/screenshots)。

<p align="center">
  <img src="assets/test_card@3x.png" alt="SITV Poem 内置测试卡：白底像素海报 POEM. / CQ CQ DE SITVPOEM" width="440">
  <br>
  <sub>内置测试卡 <code>assets/test_card.png</code>（320×240；截图是 3× 最近邻放大）</sub>
</p>

## 功能

### 01 接收

- 20 种模拟 SSTV 模式：Dayton 标准 18 种（Scottie S1 / S2 / DX、Martin M1 / M2、Robot 36 / 72、Wrasse SC2-180、Pasokon P3 / P5 / P7、PD-50 / 90 / 120 / 160 / 180 / 240 / 290）+ Martin M3（VIS 36）与 Martin M4（VIS 32）两种扩展模式。
- **SSDV · ASRTU-1（仅接收）**：在接收模式弹层 `数字` 区选择 `SSDV · ASRTU-1`，接入 **48 kHz、9k6 BPSK 位于 12 kHz IF** 的音频（SDR/电台的 12 kHz IF 输出，或 48 kHz PCM16 WAV）。Rust 内的 C 核心做 BPSK 解调、差分 Viterbi、CCSDS/RS(255,223) 解帧，再按 218 字节 DSLWP 包重组 SSDV 基线 JPEG；图像实时显示，缺包处为灰块。收到 EOI 标 `DONE`，文件/录音结束仍缺 EOI 则以 `PARTIAL` 收尾并保留图像；本地录音、回放 2×、选段解码、快速解码同样支持 mode 21。内置 100 秒 ASRTU-1 演示：选择该模式后点 `播放演示信号`（2× 速度）即可，无需电台。编码模式表不包含 SSDV；SSDV 图像/包编码在编码页底部单独入口，发射音频仍只支持模拟 SSTV。
- **VIS 自动识别**（Even parity 校验）；也可手动锁定某个模式，用于校准头被噪声淹没或中途切入的情况。
- **实时图像**：每解码完一行就显示；竖线标记当前扫描位置；完成后保留在图像台；丢信号时按不完整图像处理。
- **连续图／中途切入切帧**：接收端在每行解码前检查下一张的 VIS 前导；如果下一张 VIS 在本张预计结束之前出现，就把当前图切成 `incomplete` 并从该 VIS 精确起下一张，不再把下一张的 VOX/VIS 当作上一张的行数据。自动模式中途切入时没有第一张 VIS，会等下一张完整图（不会乱拼）；手动模式中途切入可保留残缺第一张，并在下一张 VIS 处切开。**弱卫星信号时 VIS 码位可能失效**：手动（已知模式）模式下还会检测 VOX/leader/break/leader/起始位前导，即使 VIS 码/校验位读不出，也能在前导处切帧；随后按行同步锁定下一张。自动模式因为必须读 VIS 才能确定模式，仍要求有效 VIS；弱信号请手动选模式。解码库为此使用仓库内补丁版 `sstv`（见 `rust/vendor/sstv/README-SITVPOEM.md`）。
- **弱信号 / 录音模式继承**：模式在 `接收` 页选择，实时守听直接使用。每段自动录音在收尾时记住这次接收会话的模式（自动 VIS 或固定 1–20）；档案里 `快速解码`、`回放 2×` 直接用这段录音自己的模式，不再在录音列表顶部放一个全局解码模式选择器。弱 VIS 时用固定模式录下的卫星过境，回放时会自动按同一模式走行同步。`选段解码` 弹层会显示这段录音的模式，并可临时 `更换`（选段解码使用新模式；同时写回这段录音，后续快速/回放沿用）。`选择 WAV` 导入没有录音元数据，跟随当前手动 RX 模式，否则自动。固定模式从行同步锁定，不要求 VIS。
- **实时音频示波**：未收到图像时显示真实输入波形；20 Hz 更新，量化到像素点阵。
- **纸上瀑布**：600–2800 Hz，128 个频点；墨色印刷式色阶；1.2 / 1.5 / 1.9 / 2.3 kHz 刻度，1.9 kHz 用红色标记。
- **遥测**：输入电平（dBFS）、信噪比（dB）、解码进度、已用时间；全部来自 Rust 核心的实际音频分析，不是装饰读数。
- **演示信号**：内置 Robot 36 测试卡 WAV，以 2× 速度走同一条解码链路；没有电台、没有麦克风权限也能看到完整接收流程。
- **后台守听**：麦克风采集运行在前台服务里；息屏/切到后台继续接收，通知栏可停止。可设置保持屏幕常亮。
- **输入选择**：系统默认，或 Android 枚举到的内置麦克风、耳机麦克风、USB 声卡等；可优先使用未处理音频源，避免系统降噪/AGC 破坏 SSTV 信号。
- **手动保存**：接收页底部固定出现保存条；图像还在接收中就可点“保存当前”保存半程画面，继续接收不打断。完成后显示“保存图像”；默认不自动存档，即使开启自动存档也可点“再存一份”。
- **本次接收**：本轮守听/回放/快速解码里每一张已结束的图（完整或残缺）都会保留在“本次接收”图库，新图开始不会把旧图冲掉；可逐张补存到档案，下次接收开始才清空。自动模式中途切入仍会跳过没有 VIS 的第一张（见“已知限制”）；手动模式可保留它。
- **自动录音**：默认开启。守听音频一律写入本机 WAV，即使没有解出图像也会保留（方便回听、换模式或重新解码）；演示只在解出图像时保留。可在 `档案 → 录音` 快速解码或以 2× 回放；回放/快速解码本身不会再次录音。
- **回放来源**：2× 回放以 `REPLAY` 标记图像来源；快速解码以 `FILE` 标记来源；完成后同样可以手动保存，或通过设置开启自动存档。
- **音频快速解码**：`接收` 页的“快速解码音频”或 `档案 → 录音` 的“选择 WAV”可以导入本机 PCM WAV，全速解码，不播放声音；录音列表每段还提供 `快速解码`（全速）、`回放 2×`（2 倍速回放）与 `选段解码`（波形双柄选区后全速解码）。全速路径不做 2× 节拍等待，解码速度由原生背压决定，结果仍走同一套遥测、进度与保存条。选区由临时 WAV 承载，原录音不改；自动模式从选区里下一个 VIS 头开始出图，固定模式按行同步/软前导切帧，不依赖选区里的 VIS。
- 麦克风权限仅在第一次开始守听时请求；拒绝时给出明确说明与系统设置入口。

### 02 编码

- 从系统相册（Photo Picker，无需存储权限）选择图像，或使用内置测试卡。
- **统一画布编辑器**：`编辑图像` 打开全屏画布，一套操作覆盖底图与标注。顶部：关闭、撤销、重做、完成；底部图标轨：`选择 / 涂鸦 / 文字 / 箭头 / 方框 / 橡皮 / 裁剪 / 旋转`，八个工具等宽排列。绘制工具会保持激活，连续画多个元素；再点一次当前工具返回 `选择`。画前就能在选项区调颜色与线宽。文字仍然原地输入、实时预览，完成后出现控制框：四角缩放、顶部圆形手柄旋转（自由 0–360°）、拖动移动。双指缩放/平移；第二根手指在单指拖动中途落下也会立即接管为双指缩放。裁剪为全屏自由裁剪（四角手柄、框内拖动、`1:1 / 4:3 / 3:4` 比例预设、重置），旋转支持左/右 90°。**裁剪与旋转会把当前标注压平进新底图**，之后仍可继续标注；按 `撤销` 可恢复原底图与原图层。撤销/重做保存“底图 + 图层列表”完整快照（最多 20 步），覆盖标注、样式、裁剪和旋转。
- **编码编辑记录**：编码页 `编辑图像` 后应用的结果保存为可编辑文档（底图 PNG + 文字/图形层 JSON，含文字旋转角度）；再次点 `编辑图像` 会在原底图和原图层上继续改。裁剪/旋转后的新底图会成为记录底图。`编辑记录` 列出已保存文档（名称、来源、时间、层数），可再次 `打开` 或 `删除`；最多保留 12 条，应用重启后仍在。
- 按模式的原生分辨率生成预览；`留边` 保留整张图（黑边），`裁切` 中心裁切填满；自定义裁剪统一在编辑器里完成，不再有第二套编码取景界面。
- 支持全部 20 种模式，显示真实总时长（含 VIS/引导头）与 VIS 码。
- **SSDV 图像/包编码**：编码页底部 `SSDV 包 / JPEG` 打开弹层；可填呼号（最多 6 位字母数字）、图像编号（0–255）、质量 0–7，选 `320 × 240` 或 `640 × 480`。当前编码源图按留边方式适配到目标尺寸，由随仓库编译的 SSDV C 库重新压缩成标准 JPEG 并打成 256 字节 SSDV 包（含 RS(255,223) 校验）；`保存 .ssdv` 把 `.ssdv` 与内嵌 JPEG 一起写入 `Download/SITVPoem/`，`分享 .ssdv` 调起系统分享。当前这一版只做图像/包编码，**没有 2-FSK/GFSK/RTTY 或 BPSK 数字音频调制**。
- **编码预设**：把当前“模式 + 留边/裁切 + 音频输出”存为命名预设，最多 20 套；编码页顶部预设条一键载入，`管理预设` 弹层可保存 / 载入 / 删除。`模式`与`构图`的选择会自动记住（重启后仍保留），输出设备沿用原设置；保存的第二套预设会以 `预设 2` 命名，方便区分不同电台/模式组合。
- **实时播放**：48 kHz 单声道 16-bit，AudioTrack 流式播放；逐块进度显示；可停止；播放结束时给出完整时长。
- **保存 / 分享 WAV**：48 kHz / 16-bit / 单声道 RIFF WAVE。`保存 WAV` 直接写入公共目录 `Download/SITVPoem/`（MediaStore，无需存储权限），界面会显示保存路径；`分享 WAV` 经系统分享面板发送。模拟器实测生成 `SITVPoem_Robot-36_<时间>.wav` 并写入下载目录/调起分享面板。
- 音频输出设备选择（系统默认 / 耳机 / USB 声卡等）；播放前会先彻底停止守听和演示，避免边录边放。
- 明确的硬件提示：将手机音频输出接到电台 MIC 输入，由电台完成发射；应用本身不产生射频。

### 03 档案

- 顶部 `图像 / 录音` 分类。图像接收完成后由接收页底部的“保存图像”手动存档（默认）；设置中可开启“自动保存收到的图像”。接收途中也可“保存当前”半程画面，存为未完成档案，原接收不中断。文件名带时间戳与模式 ID。
- 图像视图：两列 contact sheet；`全部 / 收藏` 筛选；保存 PNG 到 `Pictures/SITVPoem`；系统分享；删除。
- 录音视图：不再有全局 `解码模式` 选择行。每段录音的元信息里带接收模式（`自动 VIS` 或具体模式）；`快速解码`（全速）、`回放 2×`（2 倍速）直接使用录音自己的模式。`选段解码` 打开波形双柄选区，弹层显示本段模式并可 `更换`（更换会写回录音）；`导出`（写入 `Download/SITVPoem/`）、`分享`（系统分享面板，FileProvider 已放行 `files/recordings`）；`本地音频` 可导入本机 WAV 全速解码（跟随当前手动 RX 模式，否则自动）；单段删除；也可在设置中清空全部录音。导出的文件是原始录音 WAV。
- 详情页：大图、模式/VIS/尺寸/时长/信噪比/来源/完整状态；可编辑呼号、频率（MHz）、备注；收藏。
- **标准画布编辑**：详情页 `编辑图像` 进入标准画布，可叠加多段可缩放/拖动/旋转文字、箭头、方框与涂鸦，使用橡皮、裁剪与 90° 旋转；文字原地输入并实时预览；保存时另存为新档案（原图不动），保留模式、呼号、频率、备注与收藏状态；来源标记为“图像编辑”。
- 备注自动保存：点击“保存修改”或离开页面（系统返回）都会落盘；状态会在下一次解码完成时自动整理。
- 未完成的接收（信号衰落导致）同样可以保存并标记“未完成”。

### 04 设置

- 接收设备、音频输出设备（实时枚举，插拔后重新打开列表刷新）。
- 优先未处理音频、保持屏幕常亮、触感反馈、自动保存收到的图像（默认关闭）、接收时自动录音（默认开启）。
- 清空档案 / 清空录音（二次确认）、存储占用、关于 SITV Poem（版本、应用内更新、隐私、许可、源码与问题反馈）。
- 设备选择通过自绘底部弹层完成，方形边角、白底、1dp 墨线；没有 Material 默认的圆角卡片。

### 05 更新与隐私

- 关于页打开时自动检查 GitHub 最新 Release；显示当前/最新版本、更新时间/APK 大小与更新说明（GitHub API 可用时信息最全；遇到匿名 API 限流时自动改走 Release 页面与 Atom 源，仍能发现、下载并校验更新）。
- 发现新版本时，按本机 ABI 自动选择 `arm64-v8a`、`armeabi-v7a` 或 `x86_64` 包，找不到时回退 `universal`；下载后与该附件同名的 `.sha256` 比对，校验失败不会安装。
- “下载并安装”需要用户点击；下载完成后交给系统包管理器，首次会要求允许“安装未知应用”。应用不会静默安装。
- **联网仅用于检查更新与下载更新包**，访问 GitHub API / Release / 校验文件；音频、图像、档案、设备信息不会上传。没有账号、统计或广告 SDK。
- 权限仅新增 `INTERNET` 与 `REQUEST_INSTALL_PACKAGES`（以及原有的麦克风、通知、前台服务）；录音、档案、设置都在应用私有目录。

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
4. 也可以 `保存 WAV`（到 `Download/SITVPoem/`）或 `分享 WAV`，用其他设备或软件播放；WAV 的音量需要匹配电台输入电平。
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

解码与编码的时序、VIS 与同步由 MIT 许可的 [`sstv`](https://github.com/unexcellent/sstv) crate 实现（Dayton/N7CXI 规格；其测试覆盖真实 ISS 录音）。SITV Poem 使用仓库内 `rust/vendor/sstv` 的 0.1.2 补丁版：增加了 VIS 边界前瞻切帧，用于截断/中途切入时不把下一张的 VOX/VIS 吃进上一张；补丁说明见 [`README-SITVPOEM.md`](rust/vendor/sstv/README-SITVPOEM.md)。SITV Poem 在其上实现了流式接收引擎、JNI、频谱/波形/电平等实时遥测、编码器流式读取与线程安全句柄。

## 下载与安装

从 [Releases](https://github.com/dariondong/SSTVPoem/releases/latest) 下载与手机架构匹配的 APK：

| 文件 | 适用 |
|---|---|
| `SSTVPoem-vX.Y.Z-arm64-v8a.apk` | 大多数现代 Android 手机（64 位 ARM，v8） |
| `SSTVPoem-vX.Y.Z-armeabi-v7a.apk` | 较老的 32 位 ARM 手机（v7） |
| `SSTVPoem-vX.Y.Z-x86_64.apk` | x86_64 模拟器 / 设备 |
| `SSTVPoem-vX.Y.Z-universal.apk` | 不确定架构时的通用包 |

- 每个 APK 旁都有同名 `.sha256`，另附汇总 `SHA256SUMS`。校验示例：`sha256sum -c SSTVPoem-vX.Y.Z-arm64-v8a.apk.sha256`。
- 发布文件名与应用包名 `dev.dariondong.sstvpoem` 沿用 `SSTVPoem`，以保证已有安装能覆盖升级、旧版应用内更新能继续找到新版；安装后的应用名、界面字标、测试卡、导出目录、文档与通知均为 **SITV Poem / SLOW IMAGE**。
- 最低 Android 10（API 29）。v0.1.0 没有应用内更新；若仍在用 0.1.0，请手动安装一次 0.2.0 或更高版本，之后可在 `设置 → 关于 SITV Poem` 内更新。
- APK 由仓库的 GitHub Actions 构建，并用发布密钥签名（APK Signature Scheme v2）。后续版本保持同一签名，可直接覆盖安装。
- 发布证书 SHA-256：`09:89:42:E3:CF:40:8C:A9:92:E3:39:99:72:89:86:F3:02:C8:BF:A0:D8:05:B2:D9:5E:05:DB:B6:FD:BC:BA:7C`（可用 `apksigner verify --print-certs` 核对；签名说明见 [`docs/RELEASE.md`](docs/RELEASE.md)）。
- 安装后首次开始守听时请求麦克风权限；Android 13+ 会同时请求通知权限（只影响后台守听通知能否显示）。应用内更新首次安装前需要在系统中允许“安装未知应用”。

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
# 产物：android/app/build/outputs/apk/release/
#   app-arm64-v8a-release.apk
#   app-armeabi-v7a-release.apk
#   app-x86_64-release.apk
#   app-universal-release.apk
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
- **Kotlin 基础设施**（`android/.../core/`）：`SstvNative`、`ModeCatalog`、`ReceiverController`、`ReceiverService`（麦克风前台服务）、`TransmitController`、`ArchiveStore`（PNG + `index.json` 原子写入）、`RecordingStore`（自动录音 / WAV 会话写入 / 回放来源）、`UpdateManager`（GitHub Release 检查、ABI 选包、下载、SHA-256 校验、安装交接）、`SettingsStore`（含编码模式/构图/预设 JSON 持久化）、`AudioDevices`、`ExportUtils`（相册/下载目录 MediaStore 写入、FileProvider 分享）、`AudioClip`（流式 WAV 检查、波形、按区间裁剪）、`WavIo`。
- **Compose UI**（`android/.../ui/`）：`Theme` 设计令牌、像素字形、组件、接收/编码/档案/详情/设置/关于/弹层；`Root` 负责四个索引页、全屏关于页、顶栏与底栏、常亮和返回行为。
- **录音与回放**：`ReceiverController` 在采集线程把送入解码器的 PCM 同步写入 `filesDir/recordings/*.wav.part`，会话结束时写入正确 WAV 头并原子改名。守听麦克风会话一律保留（未解出图像也保留）；演示会话在解出图像时保留；回放/快速解码不录音。回放用同一采集/解码管线读取该 WAV（2×），来源标记为 `REPLAY`，不再次录音，也不改变已保存录音。
- **统一画布编辑器**：`ui/ImageEditor.kt` 用 `baseState` 底图 + 归一化坐标的图层列表（文字含旋转角、箭头、方框、涂鸦、橡皮擦除）工作，预览与最终渲染共用光栅器。撤销/重做是“底图 + 图层”快照；裁剪与旋转先把标注压平进底图再替换，`onApply` 同时回传渲染结果、图层与新底图。`ImageCropDialog` 提供自由裁剪；`EditProjectStore` 把编码编辑存成“底图 PNG + 图层 JSON”文档（含旋转角），最多 12 条。`ArchiveStore.saveEdited` 另存新档案并保留元数据；编码页应用后替换编码源图和编辑记录底图，沿用原有图像适配/时长计算。
- **应用内更新**：`UpdateManager` 以匿名 GitHub API 读取 `releases/latest`，按 `Build.SUPPORTED_ABIS` 偏好选择 ABI APK；必须同时存在同名 `.sha256` 才允许下载；下载流式写入 `filesDir/updates/`，校验通过后通过 FileProvider + `ACTION_VIEW` 交给系统安装器。拒绝缺失校验、非 `github.com` 地址或不匹配哈希的包。
- **共享协议**：[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)（JNI 签名、状态 JSON、控制器 API、行为约定）；[`docs/DESIGN.md`](docs/DESIGN.md)（瑞士网格 + 像素语言的完整设计规范）。

### 验证

- Rust：`cargo fmt --check`、`cargo clippy --all-targets -- -D warnings`、`cargo test --release`。当前包含 15 个单元测试、13 个编码→接收端到端测试（Robot 36 与 PD-120 Auto、Martin M3/M4 Auto、两图连续、手动模式、模式切换、丢信号恢复、遥测，以及截断图+下一张、手动中途切入切帧、自动中途切入等待下一张 VIS、接收端双图保留）、6 个编码器/互操作测试与 3 个 SSDV 测试（真实 ASRTU-1 录音 → BPSK/CCSDS/SSDV → ARGB 图像、48 kHz 校验、标准 SSDV JPEG→256B 包→JPEG 往返）。
- Android：GitHub Actions 严格依赖 Rust job，构建三个 ABI 的 `.so`、ABI 分包 APK 与 universal APK，生成每个 APK 的 `.sha256` 与 `SHA256SUMS`，校验签名、上传 artifact，打 `v*` tag 时创建 GitHub Release。
- 运行时：`Emulator smoke` 工作流在 Android 15 模拟器上安装 APK 并完成“演示解码 → 途中保存 → 完成保存 → 档案 → 详情 → 标准画布（图标工具栏、原地文字、控制框/拖动手柄、底图缩放、箭头、涂鸦、撤销/重做）→ 档案·录音（快速解码 + 2× 回放）→ 编码（编辑图像、编辑记录、预设保存/载入、播放/停止、保存 WAV 到下载目录、分享 WAV、SSDV 包/JPEG 编码导出）→ 设置 → 麦克风守听启停（前台服务 + 通知） → 守听后录音列表 → 模式弹层 → 关于页更新检查”。在 v0.6.0 候选包上已确认：演示解码到约 75% 时 `保存当前` 生成未完成档案，完成后 `保存图像` 生成完整档案（档案共 2 张）；标准画布（v0.6.0 时代）中 `编辑图像` → `文字` → 输入 `73` → `确定`，文字层被选中并显示红色控制框 + 白色角柄；拖角柄把字号从 9% 放大到 17%，拖对象移动，`+` 把底图缩放到 125%，`适应` 复位；画箭头、画笔，`撤销`/`重做` 正常；`存为新档案` 生成“图像编辑”条目，原图保留。编码页 `编辑图像` → 添加 `CQ` → `用于编码`，再次 `编辑图像` 仍显示 `CQ` 图层；`编辑记录` 出现 `编辑 1` 并可 `打开`；`am force-stop` 冷启动后再进编码页，`编辑 1` 仍在并可打开。自动录音生成 WAV；`快速解码` 全速解出 Robot 36（`DONE / 100%`，来源“音频文件”）；`回放 2×` 也解出 Robot 36（来源“录音回放”）；TX 播放进度递增且可停止；WAV 以 `SITVPoem_Robot-36_<时间>.wav` 出现于系统分享面板；接收前台服务 `isForeground=true` 且通知含“正在守听 SITV / 停止”动作；关于页在匿名 GitHub API 限流时自动回退到 Release 页面 / Atom 源并显示最新版本与更新说明；全程无崩溃。
- 守听录音修复：模拟器麦克风守听后进入 `档案 → 录音`，列表出现一段 `00:11 · 1.0 MB · 守听` 的 WAV（与 `00:37 · 演示` 并存），确认采集收尾、无图保留与列表刷新正常。根因是此前麦克风采集 `finally` 从未调用录音收尾，`.wav.part` 永远不进入列表。
- 录音导出 / 选段解码 / VIS 切帧（v0.7.0 候选包）：`档案 → 录音` 点 `导出` 后列表浮出 `已导出到 Download/SITVPoem/dm_<时间>_48000.wav`，`adb shell ls -l /sdcard/Download/SITVPoem` 列出 3.6 MB 的原始录音 WAV；`选段解码` 打开带双柄的波形（显示 `00:00 / 选区 00:37 / 00:37`），`解码选区` 按钮完整显示在手势条上方；`全选` → `解码选区` 后回到接收页，Robot 36 解出 `DONE / 100%`（来源“音频文件”）；此前 `快速解码`、`回放 2×`、守听录音、标准画布、编码预设/编辑记录/保存 WAV 与关于页更新检查保持通过；无崩溃。Rust 侧 VIS 边界测试（截断 A + B、手动中途切入、自动中途切入、接收端双图保留；v0.8.0 又加入损坏 VIS 的手动软前导切帧）与全部原测试通过。
- 编码预设与 WAV 保存（v0.6.0 同轮 QA）：保存两套预设（留边、裁切各一套）；切到裁切后点 `预设 1` 恢复留边；冷启动后 `Robot 36`、`留边` 与两套预设仍在。`保存 WAV` 后界面显示 `WAV 已保存到 Download/SITVPoem/...`，`adb shell ls -l /sdcard/Download/SITVPoem` 显示约 3.6 MB 的 WAV；`分享 WAV` 调起系统分享面板；TX 播放/停止正常。
- 弱 VIS / 手动解码 / 会话图库 / 分享 / 编辑器（v0.8.0 候选包）：`档案 → 录音` 的 `更换` 打开解码模式弹层并选中 `Robot 36`（顶部显示 `解码模式 · Robot 36`；**v0.9.0 已移除这个档案顶部选择器，改为录音继承接收模式**）；`导出` 后 `分享` 调起系统 Quick Share 面板（此前 FileProvider 未放行 `files/recordings`，分享无反应）；`选段解码` 弹层显示 `解码模式 · Robot 36`，`解码选区` 按钮完整可见；全速/选段/2× 回放均以手动模式解出 Robot 36（`DONE / 100%`，来源“音频文件/录音回放”）；快速解码后的接收页出现 `本次接收 1 张 · 查看`，图库显示 `1 / 1 · Robot 36 · 完整 · 00:36 · 音频文件` 并可 `保存`；编辑器 `文字` 改为原地输入、键盘上方输入 `73`、`完成` 后选中文字并拖动/缩放、画箭头/涂鸦、`撤销`/`重做`、`存为新档案` 全部通过；无崩溃。Rust 端新增 `manual_mode_soft_preamble_cuts_when_next_vis_is_unreadable`，损坏 VIS 码位时手动模式仍在前导处切开 A 并解出 B；12 项 e2e + 编码测试全过，`cargo fmt --check` / `clippy -D warnings` 通过。
- SSDV 图像/包编码（v0.12.0 候选包）：
  - 编码页底部 `SSDV 包 / JPEG` → `SSDV 编码` 弹层；默认 `SITVPO / 1 / 320×240 / 质量 4`；`保存 .ssdv` 后界面提示 `SSDV 已保存到 Download/SITVPoem/SITVPoem_SSDV_1_<时间>.ssdv（含 JPEG）`。
  - `Download/SITVPoem` 实际写入 13568 字节 `.ssdv` 与 11745 字节 `.jpg`；13568 / 256 = 53 个标准 SSDV 包；独立用仓库内标准 SSDV 解码器还原出 320×240 JPEG，且与界面导出的 JPEG **SHA-256 完全一致**。
  - Rust 测试 `standard_ssdv_image_encoding_round_trips`（测试卡 JPEG → 256B 包 → JPEG 320×240）通过；Android CI（含 C 库交叉编译）通过；旧 SSTV/SSDV 接收、编辑器、WAV/分享、图库、设置、关于页回归通过；无崩溃。
- SSDV · ASRTU-1（v0.11.0 候选包）：
  - 接收模式 → 数字 → `SSDV · ASRTU-1`；模式行变为 `SSDV`，底图标题为 `SSDV` / `9K6 BPSK`；没有 VIS 00；编码模式表不出现 SSDV。
  - 选择后向下滚动点 `播放演示信号`，播放内置 100 秒 ASRTU-1 真实录音（2×）。约 30 秒出现 320×240 图像（`9K6 · LIVE`），缺包处显示灰块；演示结束时 `9K6 · PARTIAL`，底部 `保存图像` 成功将图像存入档案（`已保存`，来源 `SSDV · 演示信号`）。
  - 界面使用数字信息条替代 600–2800 Hz SSTV 频谱；统计行为 输入 dBFS / 数字 9K6 / 状态 LIVE·DONE·PART / 已用时间；输入电平显示约 -41 dBFS；未出现假的 SNR/进度百分比。
  - Rust 端真实录音测试 `asrtu1_ssdv_recording_produces_an_image` 通过：66 帧、54 个有效 SSDV 包重组出 320×240 JPEG/ARGB；48 kHz 校验通过；C 库在 Android NDK 下成功交叉编译。
  - 其它回归：原有 20 种模拟模式、画布编辑器、录音继承、图库、编码预设、WAV 保存/分享、关于页更新检查通过；无崩溃。
- SITV Poem 品牌 / 统一画布 / Martin M3/M4（v0.10.0 候选包）：
  - 品牌：masthead `SITV POEM`、关于页 `SITV POEM / SLOW IMAGE · 接收与编码`、通知 `正在守听 SITV`、内置测试卡（`SITV POEM / CQ CQ CQ DE SITVPOEM / 慢图像 / SLOW IMAGE`）与演示 WAV 全部换新；测试卡解码、档案详情、录音导出目录 `Download/SITVPoem` 与 `Pictures/SITVPoem` 均正常。
  - 编辑器：`文字` 原地输入 `73` → 选中后四角缩放、拖动移动、拖动顶部圆形手柄旋转（截图见 `editor-text-rotated.png`）；`+` 到 125% 后 `适应`；箭头、涂鸦、撤销、重做；`橡皮` 点中箭头后箭头消失、涂鸦保留；`旋转` 弹层选择 `向右旋转 90°` 后标注压平进底图；`裁剪` 选 `1:1` 显示 `保留 100% × 75%`，应用后回到编辑器并可 `存为新档案`；新档案来源为 `图像编辑`，原图保留；无崩溃。
  - 模式：编码/接收模式表含 20 个模式；Rust 端 Martin M3/M4 编码→自动 VIS 接收整图测试通过（`cargo test` 15 单元 + 13 e2e + 6 编码器）；Android 侧模式 id 19/20 与 VIS 36/32 接入。
  - 回归：演示解码、本次接收图库、录音选段、快速解码、2× 回放、编码预设、编辑记录、WAV 保存/分享、关于页更新检查均通过；通知文本为 `正在守听 SITV`；无崩溃。模拟器截图与 UI 树见 Actions `emulator-screens` artifact。
- 录音模式继承 / 编码取景裁剪缩放（v0.9.0 候选包；编码取景已在 v0.10.0 移除并并入统一编辑器）：
  - `档案 → 录音` 顶部不再有全局 `解码模式` 行；每行元信息显示继承模式。初始演示录音显示 `自动 VIS`。`选段解码` 弹层内 `更换` → `Robot 36`，弹层显示 `解码模式 · Robot 36`；选区解码完成后回到列表，该录音元信息变为 `Robot 36`；随后 `快速解码` 以手动模式解出 `DONE / 100%`，`回放 2×` 正常。
  - 编码页 `构图` 出现 `裁剪/缩放`；打开全屏 `调整取景`（`目标画面 Robot 36 · 320 × 240`），`放大` 到 `缩放 125%`、拖动、`应用取景`；返回编码页显示 `已应用裁剪/缩放：框内画面填满 320×240…`，预览实际裁剪并填满；底部 `缩小 / 放大 / 重置` 与顶部关闭/确认均完整可见、可点。`留边` 可清除自定义取景；无崩溃。
  - 原有原地文字、会话图库、分享、演示接收、预设、编辑记录、WAV 保存等回归通过。Rust：15 单元 + 12 e2e + 6 编码器测试通过；fmt/clippy 通过。
- 应用内更新：以 v0.2.0 正式包运行 `Emulator smoke`（`release_tag=v0.2.0`、`update_test=true`），关于页发现 v0.2.1 → 按 x86_64 ABI 下载 → 与同名 `.sha256` 比对 → 交给系统安装器 → 安装完成后 `dumpsys package` 显示 `versionName=0.2.1`。截图见 [`about.png`](docs/screenshots/about.png) 及 Actions artifact。v0.3.0 至 v0.6.0 的更新通道复用同一实现。
- 验证边界：系统文件选择器（DocumentsUI）导入本机 WAV 的路径没有在模拟器里自动点击；它复用的快速解码管线已用录音验证，导入复制与 PCM WAV 校验由构建覆盖，建议真机手动试一次。相册选图、设备选择、备注编辑、保存到相册等细节路径同样由代码/构建覆盖。模拟器没有真实射频信号，逐模式 VIS 接收由 Rust 端到端测试覆盖。
- 设计 QA：像素字体覆盖检查（拉丁/中文由 Fusion Pixel 覆盖，未支持的 ≈ 不用在像素字层）；真机/模拟器截图逐轮对照 `docs/DESIGN.md`。

## 已知限制

- 不发射射频，不控制 PTT，不连接电台 CAT；只处理音频。
- 可解码麦克风输入、内置演示信号、录音回放、快速解码、录音选段解码，以及从本机导入的 PCM16 WAV；压缩音频（MP3/AAC 等）暂不支持直接导入。编码可以保存/分享 WAV。
- 自动模式始终依赖有效 VIS：中途切入时第一张没有 VIS，会被跳过并等待下一张完整图；若发射端完全不发 VIS，自动模式无法解析。手动模式可锁定已知模式，VIS 码位损坏但 VOX/leader/break/leader 起始位前导仍在时可软切帧；如果连前导也没有，只能按行同步连续解码，无法保证中途切入的行位置与帧边界。要让残缺第一张进入“本次接收”，请用手动模式（自动模式拿不到第一张的模式）。
- 录音继承的是**会话结束时的接收模式**；如果在一个录音会话中途切换模式，整段只会按最后选定的模式快速解码/回放。`选段解码` 可单独改模式并写回录音；旧录音没有模式侧车文件时按自动 VIS 处理。`选择 WAV` 导入跟随当前手动 RX 模式（没有则自动），没有独立的模式选择器。
- `选段解码` 的选区至少 1 秒；选区从图像中间开始时，自动模式会等选区中的下一个 VIS；固定模式则从行同步/前导锁定，起始行可能不是图像顶行（截取的是图像中段）。长录音波形与裁剪都是流式 IO，但选段临时 WAV 在缓存目录中，只保留最近一次。
- 支持 20 种模拟 SSTV 模式：Dayton 标准 18 种 + Martin M3/M4 扩展（VIS 36/32，320×128，时序来自 KB4YZ / slowrx 公开表，已加入仓库内 `sstv` 补丁版）。Scottie S3、Robot 12、FAX480、AVT 等罕见格式仍需逐模式时序表与实测验证，不在本版范围内；不能把“手动模式”当作“支持更多模式”。
- SSDV 接收目前只支持 ASRTU-1 的 9k6 BPSK/CCSDS（48 kHz 单声道、12 kHz IF），不能解原始 IQ、其他 SSDV 调制/卫星封装。SSDV 编码目前仅支持标准 256 字节包/JPEG（图像源可选 320×240 或 640×480，使用当前编码页源图按留边适配），**没有** 2-FSK/GFSK/RTTY 或 BPSK/CCSDS 数字音频编码，也没有通用 SSDV 文件导入界面。缺包处会显示灰块；没有 EOI 的文件/演示以 `PARTIAL` 结束。若设备只有 44.1 kHz 麦克风采样或电台输出不是 12 kHz IF，不能直接解 SSDV。
- 编码播放没有前台服务；请保持应用在前台/屏幕常亮完成发射。接收有前台服务，可以息屏守听。
- 接收完成后的图像与原图存在模拟传输的固有误差；噪声/衰落中的图像可能需要重新接收，不会做“AI 修复”。
- 档案、录音、编码预设与已下载的更新包保存在应用私有目录；卸载会删除它们（保存到相册/下载目录/分享出去的副本不受影响）。没有云同步或账号。
- 自动录音是整段会话 WAV（含接收前的头与空白）；守听会话即使没有图像也会保留，长时间守听会占用较多空间。列表可单段删除，设置里可清空；未设置自动保留上限。
- 画布编辑器仍不含滤镜、贴纸、图片拖入与任意角度整体旋转；裁剪/旋转会压平当前标注，压平后的标注不再是独立对象（撤销可恢复）；文字上限 90 字。画布缩放只作用于视图，不改变最终输出分辨率。
- 编辑记录保存底图与标注图层（含文字旋转角），不保存编码预设或音频输出；最多 12 条，新的会自动淘汰最旧记录。裁剪/旋转后的新底图会覆盖记录底图，原底图不再保留（撤销只作用于当前编辑会话）。
- 编码预设只记录模式、留边/裁切与音频输出，不保存源图像；最多 20 套，同名保存会更新现有预设。`保存 WAV` 固定写入 `Download/SITVPoem/`，暂不提供“另选任意目录”的系统文件选择界面；需要其他位置时用 `分享 WAV` 交给其他应用。
- 应用内更新需要设备能访问 GitHub、允许“安装未知应用”；本应用没有 Play 商店分发渠道。自动检查最近一次发布，不使用后台定时检查。
- 信号处理是标准的频率解调；极弱的信号、严重频偏或强干扰不在保证范围内。`手动模式` 用于校准头缺失的情况，但需要从正确的时间点开始解码。

## 许可与致谢

- 应用代码：**GPL-3.0-or-later**，见 [`LICENSE`](LICENSE)。
- 感谢 [`sstv`](https://github.com/unexcellent/sstv)（MIT）提供经过真实 ISS 录音验证的 SSTV 解码/编码基础；感谢所有依赖与字体作者。完整清单见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
- 字体：Instrument Sans、Silkscreen、Fusion Pixel 12px Proportional SC（均为 SIL Open Font License 1.1）。
- 测试卡、图标、界面与文案为项目原创。

---

## English

**SITV Poem** is an Android receiver **and encoder** for analog slow-scan television (SSTV), with a Rust DSP core and a native Jetpack Compose UI. It follows a white Swiss-International layout with a pixel-type surface: black ink, one signal red, strict grid, no dark dashboards, no gradients, no glass.

- **RX:** mic/line input → live VIS detection and row-by-row image, ink waterfall, waveform, level/SNR/progress, 18 modes, foreground listening with a stop notification, demo signal, manual save (auto-save optional), automatic WAV recording of sessions with an image, replay/re-decode from Archive.
- **TX:** Photo Picker or bundled test card → mode-sized image with fit/crop → standard SSTV audio over AudioTrack, WAV export; stops RX before transmitting. The app never emits RF; connect audio to a radio's MIC input.
- **Archive:** image contact sheet with favourites, editable callsign/frequency/notes, export/share; recordings tab with replay, per-item delete and clear-all.
- **Update:** in-app check of the project's GitHub Releases; downloads the APK for the device ABI, verifies the release's SHA-256, then hands off to Android's installer. Network is used only for update checks/downloads; no accounts, telemetry or ads.
- **Core:** MIT `sstv` crate for VIS/timing/streaming; our Rust engine adds the receiver, JNI bridge, live telemetry, encoder streaming/threading safety; 28 host tests.
- **Build:** `cargo ndk` for arm64-v8a / armeabi-v7a / x86_64 + Gradle 8.11.1; CI publishes per-ABI APKs, a universal APK and per-file SHA-256 files, signs (v2), uploads, and creates a GitHub Release on `v*` tags. See `.github/workflows/android.yml`.
- **License:** GPL-3.0-or-later; third-party notices in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

> A picture arrives one line at a time. SITV Poem tries to make that wait worth it.
