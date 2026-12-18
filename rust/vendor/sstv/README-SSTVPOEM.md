# Vendored sstv 0.1.2 (SSTVPoem patch)

Source: crates.io `sstv` 0.1.2 (MIT, see `LICENSE`), vendored so SSTVPoem can
make one small decoder change without waiting for an upstream release.

Changes in `src/decoder/`:

- `stream.rs`: `reorigin()` keeps the already-demodulated lookahead, so the
  decoder can inspect the next VIS header without losing it.
- `acquire.rs`: `find_vis_within()` performs a bounded lookahead for a complete
  VIS preamble/VIS header at a scanline boundary.
- `mod.rs`: before decoding a row, check whether a valid VIS header begins
  before this image would end. If it does, emit `ImageEnd { complete: false }`
  and return to searching rather than consuming the next image's header as
  scanlines. `search()` uses `reorigin()` so a header found in the lookahead can
  immediately become the next image.

This fixes back-to-back/mid-stream SSTV where a previous image is truncated or
was acquired without its VIS header: the next image is now cut at its own VIS
instead of being stitched into the previous image. All other decoding behaviour
is unchanged. Covered by SSTVPoem's receiver tests
(`rust/tests/e2e.rs`, including `manual_midstream_acquisition_is_cut_at_the_next_vis`).

The patch is MIT-licensed like the upstream crate. SSTVPoem as a whole is
GPL-3.0-or-later; see the repository LICENSE and licenses.
