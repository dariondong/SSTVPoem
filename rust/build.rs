//! Build the vendored GPL-3.0-or-later C DSP pieces for Android and host:
//! OpenHoshimi's ASRTU-1 9k6 BPSK/CCSDS soundmodem and the DSLWP SSDV
//! packet/JPEG decoder. The Rust core talks to small C shims only; see
//! src/ssdv.rs for the FFI surface.

fn main() {
    let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR"));

    println!("cargo:rerun-if-changed=build.rs");
    println!("cargo:rerun-if-changed=vendor/openhoshimi_soundmodem");
    println!("cargo:rerun-if-changed=vendor/ssdv_dslwp");

    let sm = root.join("vendor/openhoshimi_soundmodem");
    cc::Build::new()
        .include(sm.join("csrc"))
        .include(sm.join("vendor"))
        .files([
            sm.join("csrc/sm_api.c"),
            sm.join("csrc/smdsp.c"),
            sm.join("vendor/ccsds.c"),
            sm.join("vendor/fifobuf.c"),
            sm.join("vendor/metrics.c"),
            sm.join("vendor/randomizer.c"),
            sm.join("vendor/rs.c"),
            sm.join("vendor/tab.c"),
            sm.join("vendor/viterbi27.c"),
        ])
        .warnings(false)
        .compile("sitv_soundmodem");

    let ssdv = root.join("vendor/ssdv_dslwp");
    cc::Build::new()
        .include(&ssdv)
        .files([
            ssdv.join("ssdv.c"),
            ssdv.join("rs8.c"),
            ssdv.join("sitv_ssdv_bridge.c"),
        ])
        .warnings(false)
        .compile("sitv_ssdv");

    println!("cargo:rustc-link-lib=m");
}
