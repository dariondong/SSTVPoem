# SITV Poem — Design Direction

## One sentence

A **Swiss International Style** receiver/encoder with a **pixel language**: white paper, black ink, one signal red, strict grid; pixel display type and block-built controls sitting on top of a clean grotesque body. Nothing here should look like a generic AI app, and nothing should look like an arcade cabinet either.

The name is **SITV Poem** — the "poem" is in the pacing and the editorial voice, not in decoration. The brand line is **SLOW IMAGE.**

## Pixel language (user-chosen direction, 2026-12-15)

The structure stays Swiss; the surface is digital. "Pixel" means the typographic and instrument layer, not a dark retro skin and not 8-bit game chrome.

- **Display type is pixel.** `Silkscreen` for Latin micro-labels, numerals and the `SITV POEM` wordmark; `Fusion Pixel 12px Proportional SC` for Chinese titles, Chinese micro-labels and the footer epigraph. Page titles are large pixel Chinese (about 40sp) — a printed-poster scale, not a game HUD. Sizes that are integer multiples of 12sp look sharpest (12 / 24 / 36 / 48), but 14–18sp for labels is acceptable.
- **Body type stays human.** Subtitles, long copy, buttons, settings labels/descriptions, editable fields and dynamic user content use Instrument Sans + system CJK. This is what keeps the app readable and professional.
- **Instruments are block-built.** Scope waveform is quantized into a stepped pixel trace on a dot grid. Waterfall is rendered at low resolution with nearest-neighbour pixels in an ink/paper palette. Progress is a row of small blocks (e.g. 24 blocks, 4dp tall, 2dp gaps), never a smooth gradient bar. Live indicator is a red square, not a glowing dot.
- **Edges and marks are pixel-stepped.** Plate corner marks are stepped L-shapes built from squares. Section ticks, switch knobs and selected markers are blocks. Keep the main keylines 1dp so the page still reads as Swiss print. No 3D bevels, no drop shadows, no CRT scanline overlays over text.
- **Images are the exception.** Received SSTV images and photo previews are shown with normal filtering (they are analog pictures, not pixel art) — except the built-in Swiss test card, which is itself pixel-drawn on purpose. The plate frames and captions around them are pixel-typographic.
- **Motion stays restrained.** A block cursor? No. Progress advances in blocks; the live square may blink at 1Hz; nothing flashes, scrolls, or bounces decoratively. Respect system animation settings where feasible.
- **No dark surfaces.** Even the waterfall is ink on paper. Red is still the only accent. No extra "retro" colours.

Fonts and licences: Instrument Sans (OFL), Silkscreen (OFL), Fusion Pixel 12px Proportional SC (OFL; bundled OFL notice). All Latin; Chinese fallback is Fusion Pixel where specified, otherwise system CJK.


## Rules (non-negotiable)

- Background is **pure white** `#FFFFFF`. No dark mode, no dark panels, no gradients, no glass, no blur, no glow.
- Ink is `#111111`. Secondary text is grey, never a coloured card.
- **One** accent: signal red `#E5322D`. Red marks live state, selection, progress and the single primary/destructive cue. Do not flood the screen with red.
- Hairlines are `1dp`, `#D9D9D5`. Use rules and grid lines instead of cards, shadows or pill shapes.
- Corners are square or effectively square (0–2dp). No 16–24dp rounded cards, no floating rounded chips, no pill buttons.
- Type is two-layer: pixel display (Silkscreen + Fusion Pixel) for the masthead, page titles, micro-labels, telemetry numerals, captions and epigraph; Instrument Sans + system CJK for the human layer (subtitles, buttons, settings, fields, mode names, long copy). No serif, no script, no handwriting. Pixel type is not an excuse for illegible 8sp labels: 10sp minimum for Latin captions, 12sp minimum for Chinese labels.
- Layout uses an 8pt spacing system and a 12-column mental grid. Margins are 20–24dp. Align everything to the grid. Left-align almost everything. Asymmetry and scale contrast are welcome; centring everything is not.
- Images and data are the only "colourful" content. UI chrome stays monochrome.
- Icons: only a few functional glyphs, drawn as block-built pixel shapes (arrow, play, stop, close, star, small signal marks). Prefer words over icons. No icon-only bottom navigation, no emoji, no Material icon font.
- Motion: crisp and quick (120–200ms), no bounce, no springy overshoot, no decorative looping animation except a slow scanning line while listening / live progress.
- No "AI app" signifiers: no purple/blue gradients, glassmorphism, glowing borders, generic "AI" sparkles, three identical feature cards, big rounded CTA pills, or lorem ipsum.
- Every interactive element must be a real feature. No dead toggles or invented telemetry.

## Palette

| Token | Value | Use |
|---|---|---|
| Paper | `#FFFFFF` | every background |
| Ink | `#111111` | headings, body, primary button fill |
| Muted | `#6B6B6B` | secondary copy, metadata |
| Faint | `#A6A6A2` | rules labels, disabled |
| Rule | `#D9D9D5` | hairlines, grid |
| Wash | `#F4F4F1` | small flat field / empty frame tint |
| Signal | `#E5322D` | live dot, rules, selection, progress, danger |
| Signal soft | `#FBE9E7` | only a small error strip background |
| Ink-2 | `#2A2A2A` | image overlay text if ever placed on ink |

## Type scale (two layers)

Pixel display layer:
- Masthead wordmark: Silkscreen Bold, 18sp, 0 tracking — `SITV POEM`, followed by an 8dp red square.
- Page title: Fusion Pixel, 40sp, line-height 1.0, no extra bold — e.g. `接收`. (Pixel fonts have one weight; do not fake-bold.)
- Section / plate labels: Silkscreen 10sp uppercase; Chinese companion in Fusion Pixel 12sp.
- Telemetry numerals: Silkscreen Regular/Medium 22–24sp, tabular; units 10sp.
- Footer epigraph: Fusion Pixel 14sp, muted ink; `今日 / TODAY` label in Silkscreen 10sp + Fusion 12sp.
- Mode specs, VIS, time stamps, counts: Silkscreen 10–12sp.

Human layer:
- Subtitle: 13–14sp Instrument Sans / system, muted, line-height 1.5.
- Body: 15sp / 400 / line-height 1.55.
- Buttons: 15sp / 600; Chinese falls back to system CJK semibold. Small English button caption may use Silkscreen 10sp.
- Settings row label: 15sp / 500 Instrument Sans/system; description 12sp muted.
- Mode names, device names, callsigns, notes, editable values: Instrument Sans / system, 14–15sp. (Dynamic content must never depend on the pixel subset.)
- Small meta: 12sp human layer where readability matters; pixel micro-labels are for structure, not for sentences.

English micro-labels sit next to Chinese headings: `01 / RECEIVER`, `PLATE 01`, `AUTO / VIS`, `RX`. English is a technical/editorial accent, not a second full language.



## Screen structures

### Common
- Edge-to-edge, white background, dark status-bar icons. System navigation bar white.
- Top masthead row: `SITV POEM` (left) and a small right-side locale/status marker (e.g. a red square + `RX · TX` or date). 52–56dp tall. No Material TopAppBar.
- Content margin 20dp (24dp on wide screens).
- Bottom tab bar: 4 equal cells — `01 接收`, `02 编码`, `03 档案`, `04 设置`. 1dp top rule; active cell has a 2dp red rule at the top and ink text, inactive is muted. No icons, no pills.
- Every page opens with a title block: `01 / RECEIVER` micro-label, then a large Chinese title, and often a short functional sentence. Keep one clear primary action.

### 01 接收 / Receiver
1. Title block + live status (small red square + `守听中` / `待机`).
2. **Plate**: a black 1dp keylined rectangle, 4:3, containing the live image when receiving, or a monochrome oscilloscope (actual audio waveform) when idle. Registration/crop marks at corners. Small labels above: left `PLATE 01 / <MODE>`, right `VIS <code>` or `AUTO`. This plate is the hero.
   - On white, the scope draws a grey grid and an ink waveform; while listening, a red scanning line appears at the current image row.
   - Idle copy inside: `空中暂时安静。` + `WAITING FOR VIS` (only when not listening) or `正在守听` + `LISTENING FOR VIS`.
   - Completed image remains in the plate with a small `已收到` / `INCOMPLETE` caption.
3. **Ink waterfall** directly below the plate: 72–88dp high, white background, signal density as black ink; red marker at 1900Hz. Frequency ticks at 1.2 / 1.5 / 1.9 / 2.3 kHz. It is a printerly spectrogram, not a neon waterfall.
4. **Mode row** (tap opens mode sheet): `模式 / MODE` + `自动识别 · VIS` or current mode name + `更换` with an arrow. Hairlines above/below.
5. **Telemetry table**: 4 columns separated by hairlines — 输入电平 (bar + dB), 信噪比 (dB), 进度 (%), 已用 (mm:ss). Label small, value large tabular.
6. **Primary button**: full-width black rectangle 56dp, white label `开始守听` + small `START LISTENING`/arrow. While listening: white with 1.5dp black border, red square + `停止守听`; demo/replay/fast labels switch to `停止演示` / `停止回放` / `停止解码`. Secondary actions when idle: `播放演示信号` and `快速解码音频` (both underlined). While a playback session is active: `音频文件 · 全速解码` / `录音回放 · 2× 速度` / `演示信号 · 2× 速度` + `PCM16`.
7. **Sticky save bar** (any time a frame exists, including mid-image): above the tab bar, 1dp ink top rule, white; left = status (`接收中` / `已保存当前画面 · 继续接收` / `已收到` / `已自动保存` / `已保存`) + `模式 · 来源`, right = black `保存当前` or `保存图像`, or outlined `再存一份`. Mid-image saves store an incomplete snapshot without interrupting reception; saved state follows the current frame sequence. It never overlays the image; the scroll content adds bottom inset. Auto-save is off by default, so this is the default manual-save path. While listening with auto-record on, the right side of the secondary row shows a red square + `录音中`.
8. Footer: `今日 / TODAY` + one short original line (rotates by date), then the bottom tabs.

### 02 编码 / Encoder
- Title block: `02 / ENCODER`, `编码`, one line: `把一张图像，交给空气。`
- Receive mode sheet: `数字 DIGITAL` section holds the receive-only `SSDV · ASRTU-1` row (`9k6 BPSK / CCSDS / 48 kHz · 12 kHz IF`, right label `SSDV`), ahead of `常用`. The encoder's mode sheet never shows it. Selecting SSDV on Receive switches the mode row to `SSDV`; the plate caption becomes `9K6 LIVE / DONE / PARTIAL` instead of a VIS code. `播放演示信号` plays the bundled ASRTU-1 SSDV excerpt at 2× when SSDV is selected.
- Plate with the prepared image preview (or empty plate with a plus/crop mark and `选择一张图像`). Same keyline/caption system.
- Actions under plate: `选择图像` (system photo picker), `用测试卡` (bundled) and `编辑图像` (opens the standard canvas editor on the current source image). Below is `编辑记录` plus a count/hint; it opens the saved-edit sheet. 
- Image fitting row: `留边` / `裁切` plain text options (no pill); `留边` keeps the full image with black bars, `裁切` center-fills the target ratio. Custom composition belongs to the editor: use `编辑图像` → `裁剪`/`旋转` and apply; there is no second framing dialog in the encoder.
- Mode row opens TX mode sheet (no Auto, no SSDV). Caption shows `320 × 240`, duration and VIS.
- Under the WAV actions, a quiet `SSDV 包 / JPEG` action (`通用 SSDV · 256 B 包`) opens the `SSDV 编码` bottom sheet: explanatory line, `呼号 / CALLSIGN` (up to 6 alphanumerics; default `SITVPO`), `图像编号 / IMAGE ID` (0–255), `图像尺寸 SIZE` 320×240 / 640×480, `质量 QUALITY` −/+ (0–7), `保存 .ssdv` primary and `分享 .ssdv` secondary. Saving writes `.ssdv` plus the embedded JPEG into `Download/SITVPoem` and sets a notice; the sheet is not a transmitter and has no digital audio output yet.
- Output: a row showing current audio output device (`音频输出 · 系统默认` / device name) that opens a bottom sheet to pick output.
- Primary button: `播放编码音频` / while playing `停止播放`. Show red progress bar and `mm:ss / mm:ss`.
- Secondary: `导出 WAV` (system share sheet), plus a small honest note: `应用不发射射频；请将音频输出送入电台 MIC，由电台完成发射。`
- TX must stop RX first. RX must stop TX first. Never both at once.

### 03 档案 / Archive
- Title block with count: `03 / ARCHIVE`, `档案`, `从空中收到的，都在这里。`; aside switches between `IMAGES` and `RECORDINGS` counts.
- Top category: `图像` / `录音` as plain underlined text tabs. Images keep `全部` / `收藏` filters. Recordings have **no global decode-mode picker**. They start with `本地音频` (`选择 WAV`, full-speed decode, no sound), a concise note, then hairline rows (timestamp, duration, size, source **and the receive mode** such as `自动 VIS` / `Robot 36`) with `快速解码`, `回放 2×`, `选段解码`, `导出`, `分享` and red `删除`; empty state with a `去守听` link. Fast/replay use the mode inherited from the receive session; changing it is done inside `选段解码`, which writes that choice back to the recording. `选择 WAV` imported audio follows the current manual RX mode, else Auto.
- Receive page: when the session gallery has images, a `本次接收 / THIS PASS` row (count + `查看`) opens a tall sheet listing each frame oldest-to-newest with thumbnails, mode, complete/incomplete, duration, source and `保存` (or `已自动存档`/`已保存`). The clip sheet shows the recording's inherited mode (`解码模式 · <mode>`) with local `更换` and `全选`, then `解码选区`; this is the only mode override in the archive and it persists back to the recording.
- Contact sheet: 2-column grid, square-corner keylined images, caption under each: mode + date, red star when favourite. Tap → detail. Bottom end marker `到底 / END OF ARCHIVE` (and `END OF RECORDINGS`).
- Empty state: large blank plate with crop marks, copy, and a text link `去接收`.
- Detail: back link `← 档案`; large image; plate caption (mode, VIS, dimensions); metadata table (收到时间, 时长, 信噪比, 来源, 状态); editable underlined fields for `呼号`, `频率 (MHz)`, `备注` with a `保存修改` action when dirty. Actions: `编辑图像`, `保存到相册`, `分享`, `删除` (confirm in a custom sheet). Red only for delete/live. `编辑图像` opens the standard canvas editor and saves the result as a new archive item (`图像编辑` source), keeping the original; Root then shows the new item.

### 04 设置 / Settings
- Title block `04 / SETTINGS`, `设置`.
- Sections separated by rules, each with a small number/label: `01 输入 / INPUT`, `02 输出 / OUTPUT`, `03 接收 / RECEPTION`, `04 档案 / ARCHIVE`, `05 关于 / ABOUT`.
- Rows are plain: label + small description on the left, value/switch/action on the right. No cards.
- Controls:
  - 接收设备 (bottom sheet with device list; includes `系统默认`)
  - 优先使用未处理音频 (switch; avoids AGC/NS for radio line input)
  - 保持屏幕常亮 while listening/playing (switch)
  - 触感反馈 (switch)
  - 音频输出设备 (bottom sheet)
  - 自动保存收到的图像 (switch; off by default, manual save bar is the default)
  - 接收时自动录音 (switch; on by default; mic listening WAVs are always kept, demo WAVs only when an image was decoded)
  - 清空档案 / 清空录音 (red text actions; custom confirm, empty state disabled/faint)
  - 关于 SITV Poem (opens the full-screen About page; shows version)
- All general/privacy/licence/source text moved out of Settings into About.
- Custom switch: rectangular, 40×22dp, 1.5dp ink outline; on = ink fill with a white 16dp square; off = white with ink square. No Material Switch thumb.

### 统一画布编辑器 / Canvas editor
- Full-screen utility opened from archive detail or encoder. Top bar: icon actions for close, undo, redo and confirm (the caller's apply label is exposed as the confirm action's accessibility description, e.g. `存为新档案` / `用于编码`); while composing text the same check confirms the text (`完成文字`) and undo/redo are disabled. The canvas is a dark ink workspace; chrome stays paper.
- View: the base preview is drawn with a zoom/pan transform. Pinch zooms about the pinch centroid (1×–8×) and pans; one-finger drag on empty canvas pans when the image is larger than the viewport; zoom is clamped to the image. A small paper pill at the bottom-left shows `- / 100% / + / 适应` for explicit zoom control.
- Selection: tap an element to select it; tapping empty space deselects. A Signal outline and Paper/Signal handles appear. Drag a body to move. Text, rectangle and brush handles resize; arrow handles move either endpoint. Text additionally shows a rotated outline, four corner handles and a circular rotate handle above the top edge; dragging the rotate handle gives free 0–360° rotation around the text block centre. Drag on empty canvas pans. Drawing tools remain active after a stroke; tapping the active tool again returns to `选择`.
- Tool rail: eight equal-width icon + label buttons `选择 / 涂鸦 / 文字 / 箭头 / 方框 / 橡皮 / 裁剪 / 旋转`; active tool is an ink block. The options panel shows pre-draw colour and line width for the active drawing tool, selection-specific controls (`字号`, `线宽`, `底条`, `改字`, `删除`) when an object is selected, and a short hint otherwise.
- Text: `文字` opens an **inline composer** above the keyboard (no modal sheet): auto-focused multiline field, max 90 chars, Fusion Pixel, quick inserts `CQ` / `73` / `QSL` / `日期`, `取消` / `完成`. Typing updates the image live; the canvas is non-interactive while composing and the check icon/`完成` confirms. New text is placed at the visible centre and selected. `改字` removes the selected text into the same composer (live preview) and either restores it on cancel or pushes one history entry on confirm. `底条 开/关` controls the contrast plate; `字号` slider 3%–30% of the short side also works as a handle alternative. Text wraps by character and clamps inside the image; rotation is stored per text layer and rounds-trips through edit records.
- Eraser, crop, rotate: `橡皮` removes annotation layers by tap or drag; it never paints white over the base. `裁剪` opens `ImageCropDialog`: full-screen ink canvas, four signal-red corner handles, drag inside to move, dimmed outside, rule-of-thirds, live retained-percentage readout, `1:1 / 4:3 / 3:4` aspect presets and `重置`; top bar close / `应用裁剪`. `旋转` opens a paper sheet with `向左旋转 90°` / `向右旋转 90°`. Crop and rotate first render the current annotations into a new base, replace the base, and clear layers, so later edits operate on the flattened image; an `EditorSnapshot` is pushed first and `撤销` restores the previous base+layers.
- Colours: white / black / red / yellow / blue / green swatches. They apply to the selected layer and become the default for new layers. `线宽` slider 0.4%–3%. `删除` removes the selected layer. Undo/redo store `(base, layers)` snapshots covering add/delete/move/resize/colour/plate/size/width/rotation/erase/crop/rotate; max 20 snapshots. Pinch works at any time: a second finger landing after a one-finger drag started cancels/rolls back that drag and takes over the zoom gesture.
- Encoding edit records: applying an encode edit saves the base image (PNG) + layers (JSON, including text rotation) under filesDir/edit_projects. A second save in the same session updates the same record. Crop/rotate replace the stored base. `编辑记录` lists records (name, source, time, layer count) with `打开` / `删除`; open renders the flattened result for the encoder and reopens the editor on the original base + layers. Max 12 records, newest kept.
- BackHandler cancels the inline text composition first, otherwise cancels the editor; Archive mode applies full-screen insets, Encode mode overlays below the masthead. The editor root applies `imePadding()` so the composer stays above the keyboard. No Material sliders, no rounded cards.

### 05 关于 / About
- Full-screen page reached from `04 设置 → 关于 SITV Poem`; top bar `← 设置` + `关于 ABOUT`; back returns to the same tab.
- Identity block: keylined app icon, `关于 / ABOUT`, `SITV POEM`, one-line description, version + Android; one concise epigraph.
- `01 更新 / UPDATE`: flat wash panel with `当前 / CURRENT` and `最新 / LATEST` values, status line, optional release date/APK size; progress block only while downloading/verifying; black primary action (检查更新 / 下载并安装 / 安装更新 / 重试) with pixel caption; subordinate links (取消下载 / 查看更新内容 / 在 GitHub 查看) and a factual update privacy line. Errors use NoticeStrip; download only on explicit tap, install only after SHA-256 passes.
- `02 信息 / INFO`: version, build type, Android/API, device, ABI, package; diagnostics copy row.
- `03 隐私`, `04 许可与致谢`, `05 链接` (source, releases, issues, third-party notices). Release notes open in the standard bottom sheet, plain-text cleaned, with the GitHub original as the escape hatch.
- No dark hero, no marketing cards, no badges beyond one signal red; same hairline/section rhythm as Settings.

## Bottom sheets and dialogs
- White, full-width, square top corners, 1dp ink top rule, slide-up 180ms, black 40% scrim. No Material rounded sheet. Use BackHandler. Title row with label + `关闭`.
- Confirmation for delete/clear in a centered white square-corner box with 1dp ink border, body copy, plain text actions (`取消` / `删除` in red).

## Copy voice
- Calm, exact, operator-literate. Chinese first; English technical labels where useful. No exclamation marks, no cheerleading, no "AI-powered" language.
- Use correct terms: 守听 (listening), 编码 (encode), 解码 (decode), VIS 校准头, 同步, 呼号, 频率. Be honest: no RF transmission by the app; audio is processed on-device.
- "诗" appears as restraint: a single short line in the receive footer (rotates daily), the encode tagline, and the empty-state voice. It must never obscure a control or look like a greeting card.

## Accessibility / usability
- All tap targets ≥ 44dp. Text contrast at least 4.5:1 for body, 3:1 for large.
- TalkBack content descriptions for icon buttons and custom controls; state semantics for switches (use `Role.Switch`/toggleable).
- Don't rely on colour alone: active tab also changes weight/rule; errors carry text; live state has a label.
- No text smaller than 10sp for decorative labels, 12sp for body/meta. One-hand reach: primary action near the bottom of each page.
- Permission flow: asking for microphone only when the user starts listening; if denied, show an inline explanation + `打开系统设置`; never silently fail. Notifications permission optional for the foreground-service notification.

## Signature elements (use sparingly, consistently)
- Stepped pixel corner marks on image plates and empty frames; 1dp ink keyline.
- A short red block-rule as a "signal" underline, and a tiny red live square (no glow).
- Numbered sections (`01`, `02`, `03`, `04`) in Silkscreen, echoing editorial pagination.
- Footer epigraph: `今日 / TODAY` plus one line in Fusion Pixel.
- Telemetry as a plain newspaper-style data table with pixel numerals.
- Pixel block progress and small block meters; liquid-smooth bars, gradients and shadows are out.
- One repeated detail: on the encode plate, a pixel crop mark pattern; on the receive scope, a dotted pixel grid.

## App icon / test card
- Launcher icon: white field, black pixel wordmark mark (`S` or `SP` in a compact pixel grid) with one red block; no gradients, no dark background. Must read at 48dp.
- Bundled test card (`assets/test_card.png`): a Swiss pixel poster at 320×240 — white, heavy black bar, pixel masthead `SITV POEM`, red square, block grid, `CQ CQ DE SITVPOEM`, the words `RECEIVE / ENCODE`, and a row of grayscale/colour bars for SSTV calibration. Drawn with the same pixel fonts on an integer pixel grid.

