//! Print the real airtime of every SSTV mode at 48 kHz (VIS header + image).
//! Usage: cargo run --release --example mode_durations
use sstv::Mode;
use sstvpoem_core::Encoder;

fn main() {
    let rate = 48_000u32;
    println!("id\tmode\twidth\theight\tseconds\tms");
    for (index, mode) in Mode::ALL.iter().enumerate() {
        let id = index as i32 + 1;
        let w = mode.image_width() as usize;
        let h = mode.image_height() as usize;
        let pixels = vec![0i32; w * h];
        match Encoder::new(id, w as i32, h as i32, &pixels, rate) {
            Ok(encoder) => {
                let ms = encoder.total_samples() * 1000 / u64::from(rate);
                println!(
                    "{}\t{:?}\t{}\t{}\t{:.2}\t{}",
                    id,
                    mode,
                    w,
                    h,
                    encoder.total_samples() as f64 / f64::from(rate),
                    ms
                );
            }
            Err(e) => println!("{id}\t{mode:?}\tERROR\t{e}"),
        }
    }
}
