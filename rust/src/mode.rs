//! Mode ids shared with the Android side.
//!
//! The ids are the ones in `docs/ARCHITECTURE.md`: 0 is Auto (VIS detection),
//! and 1..=20 map 1:1 to [`sstv::Mode::ALL`] (the 18 Dayton modes plus Martin M3/M4).

use sstv::Mode;

/// Number of transmittable modes (ids 1..=20).
pub const TRANSMIT_MODES: i32 = 20;

/// Mode id used for "Auto detect" / VIS.
pub const AUTO_MODE_ID: i32 = 0;

/// Resolve a receiver mode id (`0..=20`) to an `sstv` mode.
///
/// Returns `None` for ids outside the table; callers must not panic on bad
/// ids coming from the other side of the JNI boundary.
pub fn mode_from_id(id: i32) -> Option<Mode> {
    if id == AUTO_MODE_ID {
        return Some(Mode::Auto);
    }
    transmit_mode_from_id(id)
}

/// Resolve an encoder/transmit mode id (`1..=20`) to an `sstv` mode.
///
/// Auto (0) is receiver-only and is rejected here.
pub fn transmit_mode_from_id(id: i32) -> Option<Mode> {
    if (1..=TRANSMIT_MODES).contains(&id) {
        Mode::ALL.get((id - 1) as usize).copied()
    } else {
        None
    }
}

/// The wire id for a concrete `sstv` mode. `Mode::Auto` maps to 0.
pub fn id_from_mode(mode: Mode) -> i32 {
    if mode == Mode::Auto {
        return AUTO_MODE_ID;
    }
    Mode::ALL
        .iter()
        .position(|candidate| *candidate == mode)
        .map_or(0, |index| index as i32 + 1)
}

/// Human-readable name for a mode id, matching the Android `ModeCatalog`.
///
/// Empty string for unknown ids and for Auto (which has no fixed name until a
/// VIS header identifies the mode).
pub fn name_from_id(id: i32) -> &'static str {
    match id {
        1 => "Scottie S1",
        2 => "Scottie S2",
        3 => "Scottie DX",
        4 => "Martin M1",
        5 => "Martin M2",
        6 => "Robot 36",
        7 => "Robot 72",
        8 => "Wrasse SC2-180",
        9 => "Pasokon P3",
        10 => "Pasokon P5",
        11 => "Pasokon P7",
        12 => "PD-50",
        13 => "PD-90",
        14 => "PD-120",
        15 => "PD-160",
        16 => "PD-180",
        17 => "PD-240",
        18 => "PD-290",
        19 => "Martin M3",
        20 => "Martin M4",
        _ => "",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ids_round_trip() {
        assert_eq!(id_from_mode(Mode::Auto), 0);
        for (index, mode) in Mode::ALL.iter().enumerate() {
            let id = index as i32 + 1;
            assert_eq!(mode_from_id(id), Some(*mode));
            assert_eq!(transmit_mode_from_id(id), Some(*mode));
            assert_eq!(id_from_mode(*mode), id);
            assert!(!name_from_id(id).is_empty());
        }
        assert_eq!(mode_from_id(0), Some(Mode::Auto));
        assert_eq!(transmit_mode_from_id(0), None);
        assert_eq!(mode_from_id(21), None);
        assert_eq!(mode_from_id(-1), None);
        assert_eq!(transmit_mode_from_id(999), None);
        assert_eq!(name_from_id(0), "");
        assert_eq!(name_from_id(21), "");
    }

    #[test]
    fn dimensions_match_contract_table() {
        let expected = [
            (1, 320u32, 256u32),
            (2, 320, 256),
            (3, 320, 256),
            (4, 320, 256),
            (5, 320, 256),
            (6, 320, 240),
            (7, 320, 240),
            (8, 320, 256),
            (9, 640, 496),
            (10, 640, 496),
            (11, 640, 496),
            (12, 320, 256),
            (13, 320, 256),
            (14, 640, 496),
            (15, 512, 400),
            (16, 640, 496),
            (17, 640, 496),
            (18, 800, 616),
            (19, 320, 128),
            (20, 320, 128),
        ];
        for (id, width, height) in expected {
            let mode = transmit_mode_from_id(id).expect("mode");
            assert_eq!(mode.image_width(), width, "width of mode {id}");
            assert_eq!(mode.image_height(), height, "height of mode {id}");
        }
    }
}
