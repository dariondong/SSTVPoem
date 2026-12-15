# SSTVPoem — Design Direction

## One sentence

A **Swiss International Style** receiver/encoder: white paper, black ink, one signal red, a strict grid, plain grotesque type, and nothing that looks like a generic AI app.

The name is **SSTVPoem** — the "poem" is in the pacing and the editorial voice, not in decoration.

## Rules (non-negotiable)

- Background is **pure white** `#FFFFFF`. No dark mode, no dark panels, no gradients, no glass, no blur, no glow.
- Ink is `#111111`. Secondary text is grey, never a coloured card.
- **One** accent: signal red `#E5322D`. Red marks live state, selection, progress and the single primary/destructive cue. Do not flood the screen with red.
- Hairlines are `1dp`, `#D9D9D5`. Use rules and grid lines instead of cards, shadows or pill shapes.
- Corners are square or effectively square (0–2dp). No 16–24dp rounded cards, no floating rounded chips, no pill buttons.
- Type is one grotesque family (Instrument Sans for Latin, system Noto Sans CJK for Chinese). No serif, no script, no handwriting, no decorative fonts. Headlines are tight and large; labels are small, uppercase, modest tracking. Avoid the "tiny mono uppercase + tracking 2px" AI cliché. No mono type outside true telemetry if needed at all.
- Layout uses an 8pt spacing system and a 12-column mental grid. Margins are 20–24dp. Align everything to the grid. Left-align almost everything. Asymmetry and scale contrast are welcome; centring everything is not.
- Images and data are the only "colourful" content. UI chrome stays monochrome.
- Icons: only a few functional glyphs (arrow, play, stop, close, star). Prefer words over icons. No icon-only bottom navigation, no emoji.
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

## Type scale (Instrument Sans + system CJK)

- Masthead: 20sp / 700 / -0.2sp — `SSTV POEM`
- Page title: 36–40sp / 600–700 / -1.2sp, line-height ~1.0 — e.g. `接收`
- Section label: 10sp / 600 / +0.8sp, uppercase, muted
- Plate caption: 10sp / 500 / +0.6sp, uppercase; values tabular
- Body: 15sp / 400 / line-height 1.55
- Small: 12sp / 400–500 / line-height 1.45
- Telemetry numeral: 20–24sp / 500, tabular (`tnum`)
- Footer poem line: 14sp / 400 / muted, one line, breathing room

English micro-labels sit next to Chinese headings: `01 / RECEIVER`, `SSTV POEM`, `AUTO / VIS`, `RX`. English is a technical/editorial accent, not a second full language.

## Screen structures

### Common
- Edge-to-edge, white background, dark status-bar icons. System navigation bar white.
- Top masthead row: `SSTV POEM` (left) and a small right-side locale/status marker (e.g. a red square + `RX · TX` or date). 52–56dp tall. No Material TopAppBar.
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
6. **Primary button**: full-width black rectangle 56dp, white label `开始守听` + small `START LISTENING`/arrow. While listening: white with 1.5dp black border, red square + `停止守听`. One-line secondary action: `播放演示信号` (underlined text) + micro note `音频只在本机处理`. 
7. Footer: `今日 / TODAY` + one short original line (rotates by date), then the bottom tabs.

### 02 编码 / Encoder
- Title block: `02 / ENCODER`, `编码`, one line: `把一张图像，交给空气。`
- Plate with the prepared image preview (or empty plate with a plus/crop mark and `选择一张图像`). Same keyline/caption system.
- Actions under plate: `选择图像` (system photo picker) and `使用测试卡` (bundled). 
- Image fitting row: `留边` / `裁切` two plain text options (no pill); `留边` keeps full image with black bars, `裁切` fills the target ratio.
- Mode row opens TX mode sheet (no Auto). Caption shows `320 × 240`, duration and VIS.
- Output: a row showing current audio output device (`音频输出 · 系统默认` / device name) that opens a bottom sheet to pick output.
- Primary button: `播放编码音频` / while playing `停止播放`. Show red progress bar and `mm:ss / mm:ss`.
- Secondary: `导出 WAV` (system share sheet), plus a small honest note: `应用不发射射频；请将音频输出送入电台 MIC，由电台完成发射。`
- TX must stop RX first. RX must stop TX first. Never both at once.

### 03 档案 / Archive
- Title block with count: `03 / ARCHIVE`, `档案`, `N 张来自空中的图像。`
- Filter: `全部` / `收藏` as plain underlined text tabs. Optional: small mode filter is out of scope unless trivial.
- Contact sheet: 2-column grid, square-corner keylined images, caption under each: mode + date, red star when favourite. Tap → detail.
- Empty state: large blank plate with crop marks, copy, and a text link `去接收`.
- Detail: back link `← 档案`; large image; plate caption (mode, VIS, dimensions); metadata table (收到时间, 时长, 信噪比, 来源, 状态); editable underlined fields for `呼号`, `频率 (MHz)`, `备注` with a `保存修改` action when dirty. Actions: `收藏`, `保存到相册`, `分享`, `删除` (confirm in a custom sheet). Red only for delete/live. `再次编码` may be added if the plumbing is simple.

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
  - 自动保存收到的图像 (switch)
  - 清空档案 (red text action; custom confirm)
  - 版本, 源代码 (opens GitHub), and a factual privacy line.
- Custom switch: rectangular, 40×22dp, 1.5dp ink outline; on = ink fill with a white 16dp square; off = white with ink square. No Material Switch thumb.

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
- Crop/registration marks on image plates and empty frames.
- A short red rule that acts as a "signal" underline, and a tiny red live square.
- Numbered sections (`01`, `02`, `03`, `04`) echoing editorial pagination.
- Footer epigraph: `今日 / TODAY` plus one line.
- Telemetry as a plain newspaper-style data table.
