# Vendored sstv (SITV Poem patch)

Source: crates.io `sstv` 0.1.2 (MIT, see `LICENSE`), vendored so SITV Poem can
make one small decoder change without waiting for an upstream release.

Changes in `src/decoder/`:

- `stream.rs`: `reorigin()` keeps the already-demodulated lookahead, so the
  decoder can inspect the next VIS header without losing it.
- `acquire.rs`: `find_vis_within()` performs a bounded lookahead for a complete
  VIS preamble/VIS header at a scanline boundary. A second helper,
  `find_preamble_within()`, is used only in manual (known-mode) receive: it
  accepts the leader/break/leader preamble and 30 ms start bit even when the
  VIS code/parity bits are unreadable. The following search then locks the new
  image by its line-sync spacing.
- `mod.rs`: before decoding a row, check whether a valid VIS header begins
  before this image would end. If it does, emit `ImageEnd { complete: false }`
  and return to searching rather than consuming the next image's header as
  scanlines. `search()` uses `reorigin()` so a header found in the lookahead can
  immediately become the next image.

This fixes back-to-back/mid-stream SSTV where a previous image is truncated or
was acquired without its VIS header: the next image is now cut at its own VIS
instead of being stitched into the previous image. In manual mode, a damaged or
unreadable VIS code no longer prevents that cut as long as the preamble/start
bit survives; automatic mode still requires a valid VIS (it has to identify the
mode). All other decoding behaviour is unchanged. Covered by SITV Poem's
receiver tests (`rust/tests/e2e.rs`, 13 cases, including
`manual_mode_soft_preamble_cuts_when_next_vis_is_unreadable` and
`martin_m3_and_m4_auto_round_trip`).

The patch is MIT-licensed like the upstream crate. SITV Poem as a whole is
GPL-3.0-or-later; see the repository LICENSE and licenses.

Mode additions:

- Martin M3 (VIS 36, 320×128, 128 lines of 446.446 ms) and Martin M4
  (VIS 32, 320×128, 128 lines of 226.798 ms) were added to `Mode`, with the
  KB4YZ (1999) timings as transcribed by slowrx and the VIS map from the same
  source. They are appended after the 18 Dayton modes so existing mode ids do
  not move. They use the existing Martin green-blue-red sequence and need no
  decoder change beyond the mode table.
