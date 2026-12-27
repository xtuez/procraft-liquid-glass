//! Built-in native Rust ibisPaint brush engine (zero WASM plugin dependency).
//! Handles look generation, stroke dab synthesis, and built-in ibisPaint patterns/textures/recipes
//! directly inside `procraft-core` for both `+ -> From QR` and existing imported ibisPaint brushes.

pub mod brush;
pub mod engine;
pub mod format;
pub mod grain;
pub mod pictures;
pub mod rec;

use std::sync::{Arc, Mutex, OnceLock};

use procraft_engine::input::Sample as HostSample;

use crate::plugin_brushes::{BrushLook, Starting, read_look};

/// Engine identifier shared with previously imported ibisPaint brushes for seamless backwards compatibility.
pub const ENGINE_KEY: &str = "io.github.artcraftandroid.ibis-brushes.ibis";

const LOOK_CACHE_CAP: usize = 32;
const BRUSH_CACHE_CAP: usize = 32;

pub(crate) fn is_native_ibis(key: &str) -> bool {
    key == ENGINE_KEY
}

/// Counts parsed ibisPaint brushes whose pattern digest is a custom pattern not present in built-in assets.
pub(crate) fn set_custom_pattern_dir(path: String) {
    pictures::set_custom_dir(path);
}

pub(crate) fn missing_pattern_count(brushes: &[procraft_engine::ibis::IbisBrush]) -> usize {
    brushes.iter().filter(|b| b.pattern.is_some_and(|d| !pictures::has_any(&d, 0))).count()
}

/// Returns unique lowercase 32-hex MD5 digests needed by `brushes` that are not yet available locally.
pub(crate) fn missing_digests(brushes: &[procraft_engine::ibis::IbisBrush]) -> Vec<String> {
    let mut out = Vec::new();
    for b in brushes {
        for (slot, dig) in [(0, b.pattern), (1, b.texture), (2, b.third_picture)] {
            if let Some(d) = dig
                && !pictures::has_any(&d, slot)
            {
                let h = pictures::digest_hex(&d);
                if !out.contains(&h) {
                    out.push(h);
                }
            }
        }
    }
    out
}

fn brush_cache() -> &'static Mutex<Vec<(u64, Arc<brush::Brush>)>> {
    static CACHE: OnceLock<Mutex<Vec<(u64, Arc<brush::Brush>)>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(Vec::new()))
}

fn look_cache() -> &'static Mutex<Vec<(u64, Arc<BrushLook>)>> {
    static CACHE: OnceLock<Mutex<Vec<(u64, Arc<BrushLook>)>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(Vec::new()))
}

fn load_cached_brush(data: &[u8], id: u64) -> Option<Arc<brush::Brush>> {
    {
        let mut cache = brush_cache().lock().unwrap_or_else(|e| e.into_inner());
        if let Some(pos) = cache.iter().position(|(k, _)| *k == id) {
            let entry = cache.remove(pos);
            let b = Arc::clone(&entry.1);
            cache.push(entry);
            return Some(b);
        }
    }
    let loaded = Arc::new(brush::load(data)?.with_built_in());
    {
        let mut cache = brush_cache().lock().unwrap_or_else(|e| e.into_inner());
        cache.retain(|(k, _)| *k != id);
        cache.push((id, Arc::clone(&loaded)));
        let over = cache.len().saturating_sub(BRUSH_CACHE_CAP);
        cache.drain(..over);
    }
    Some(loaded)
}

pub(crate) fn look_of(data: &[u8], id: u64) -> Option<Arc<BrushLook>> {
    {
        let mut cache = look_cache().lock().unwrap_or_else(|e| e.into_inner());
        if let Some(pos) = cache.iter().position(|(k, _)| *k == id) {
            let entry = cache.remove(pos);
            let l = Arc::clone(&entry.1);
            cache.push(entry);
            return Some(l);
        }
    }
    let b = load_cached_brush(data, id)?;
    let look_bytes = b.look();
    let look = Arc::new(read_look(&look_bytes, id)?);
    {
        let mut cache = look_cache().lock().unwrap_or_else(|e| e.into_inner());
        cache.retain(|(k, _)| *k != id);
        cache.push((id, Arc::clone(&look)));
        let over = cache.len().saturating_sub(LOOK_CACHE_CAP);
        cache.drain(..over);
    }
    Some(look)
}

pub(crate) struct NativeStroke {
    stroke: engine::Stroke,
}

impl NativeStroke {
    pub(crate) fn begin(
        data: &[u8],
        id: u64,
        starting: &Starting,
        under: Option<(i32, i32, u32, Vec<u8>)>,
        (width, height): (u32, u32),
    ) -> Option<NativeStroke> {
        let b = load_cached_brush(data, id)?;
        let begin = engine::Begin {
            colour: starting.colour.map(|c| if c.is_finite() { c.clamp(0.0, 1.0) } else { 0.0 }),
            diameter: starting.diameter.max(0.01),
            seed: starting.seed.max(1),
            canvas: [width as f32, height as f32],
        };
        let mut stroke = engine::Stroke::new(b, begin);
        if let Some((x0, y0, side, pixels)) = under {
            let mut bytes = Vec::with_capacity(12 + pixels.len());
            bytes.extend_from_slice(&x0.to_le_bytes());
            bytes.extend_from_slice(&y0.to_le_bytes());
            bytes.extend_from_slice(&side.to_le_bytes());
            bytes.extend_from_slice(&pixels);
            stroke.under = engine::Under::read(&bytes);
        }
        Some(NativeStroke { stroke })
    }

    pub(crate) fn tell_under(&mut self, told_bytes: &[u8]) {
        let told: Vec<[f32; 4]> = told_bytes
            .as_chunks::<16>()
            .0
            .iter()
            .map(|b| {
                let f = rec::f32s(b);
                [f[0], f[1], f[2], f[3]].map(|v| if v.is_finite() { v.clamp(0.0, 1.0) } else { 0.0 })
            })
            .collect();
        self.stroke.told(&told);
    }

    pub(crate) fn add_samples(&mut self, samples: &[HostSample], first_ms: f64) -> Vec<u8> {
        let converted: Vec<engine::Sample> = samples
            .iter()
            .map(|s| engine::Sample {
                x: s.pos.x,
                y: s.pos.y,
                pressure: s.pressure,
                ms: (s.time_ms - first_ms).max(0.0),
            })
            .collect();
        self.stroke.add(&converted);
        let dabs = std::mem::take(&mut self.stroke.out);
        let mut out = Vec::with_capacity(dabs.len() * 96);
        for d in &dabs {
            d.write(&mut out);
        }
        out
    }

    pub(crate) fn preview_bytes(&self, samples: &[HostSample], first_ms: f64) -> Vec<u8> {
        let converted: Vec<engine::Sample> = samples
            .iter()
            .map(|s| engine::Sample {
                x: s.pos.x,
                y: s.pos.y,
                pressure: s.pressure,
                ms: (s.time_ms - first_ms).max(0.0),
            })
            .collect();
        let mut temp = self.stroke.preview_clone();
        temp.add(&converted);
        temp.walk_to_pen();
        let mut out = Vec::with_capacity(temp.out.len() * 96);
        for d in &temp.out {
            d.write(&mut out);
        }
        out
    }

    pub(crate) fn finish(&mut self) -> Vec<u8> {
        self.stroke.finish();
        let dabs = std::mem::take(&mut self.stroke.out);
        let mut out = Vec::with_capacity(dabs.len() * 96);
        for d in &dabs {
            d.write(&mut out);
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn native_ibis_assets_and_red_tint_work() {
        assert!(!pictures::built().is_empty(), "embedded pictures.bin unpacked");
        assert!(!pictures::grown_all().is_empty(), "embedded recipes.tsv parsed");
        // Verify braid-3-line produces TipKind::RedTint (4) with pure white interior (255,255,255)
        let mut d = [0u8; 16];
        let hex = "6d5cc780abec18c9b65d90cd0de5f513";
        for i in 0..16 {
            d[i] = u8::from_str_radix(&hex[2 * i..2 * i + 2], 16).unwrap();
        }
        let m = pictures::mask(&d, 0).expect("braid-3-line mask");
        assert_eq!(m.tip_kind, 4, "uses TipKind::RedTint");
        let rgba = m.rgba.as_ref().expect("has RGBA");
        let pure_white = rgba.chunks_exact(4).filter(|p| p[3] > 200 && p[0] == 255 && p[1] == 255 && p[2] == 255).count();
        assert!(pure_white > 1000, "interior lifted to pure white, got {pure_white} px");
    }

    #[test]
    fn all_extracted_ibis_assets_decode() {
        let all = pictures::built();
        assert!(all.len() >= 299, "expected >=299 real assets, got {}", all.len());
        for item in all {
            let decoded = brush::decode(&item.png);
            assert!(decoded.is_some(), "failed to decode asset {:?}", item.digest);
        }
        println!("Verified {} real ibisPaint PNG assets decode cleanly!", all.len());
    }

    #[test]
    fn inspect_user_qr_if_present() {
        let p = std::path::Path::new(r"C:\Users\xtuz\Downloads\f80e19e9fbd4adfb0ac0cc642181079e.jpg");
        let Ok(bytes) = std::fs::read(p) else { return };
        let Some((w, h, rgba)) = brush::decode(&bytes) else { return };
        let grey: Vec<u8> = rgba
            .chunks_exact(4)
            .map(|px| {
                let (r, g, b, a) = (u32::from(px[0]), u32::from(px[1]), u32::from(px[2]), u32::from(px[3]));
                let v = (299 * r + 587 * g + 114 * b + 500) / 1000;
                ((v * a + 255 * (255 - a) + 127) / 255) as u8
            })
            .collect();
        let codes = procraft_engine::ibis::read_picture_codes(w, h, &grey);
        println!("=== USER QR DECODED ({} codes) ===", codes.len());
        let map_tsv = include_str!("../../../../plugins/ibis-brushes/pictures/map.tsv");
        for code in &codes {
            if let Some(ib) = procraft_engine::ibis::read_code(code) {
                let hex_opt = |o: Option<[u8; 16]>| {
                    o.map(|d| d.iter().map(|b| format!("{b:02x}")).collect::<String>()).unwrap_or_else(|| "NONE".into())
                };
                let pat = hex_opt(ib.pattern);
                let tex = hex_opt(ib.texture);
                let blur3 = hex_opt(ib.third_picture);
                println!("NAME={:?} KIND={:?} VER={} ID={} BASE={}", ib.name, ib.kind, ib.app_version, ib.id, ib.base);
                println!("THICK={} MIN={} MAX={} OP={} PAT_OP={}", ib.thickness, ib.min_thickness, ib.max_thickness, ib.opacity, ib.pattern_opacity);
                println!("ANGLE={} SPACING={} ASPECT={} DOT={} BLEND={} COL={:?}", ib.angle, ib.spacing, ib.aspect, ib.dot, ib.blend, ib.colour);
                println!("SW_A={:#010x} SW_B={:#010x}", ib.switches, ib.switches_b);
                println!("JITTER={:?} PARTICLES={:?} SHADOW={:?} BLUR={:?}", ib.jitter, ib.particles, ib.shadow, ib.blur);
                println!("PAT={} TEX={} BLUR3={}", pat, tex, blur3);
                for line in map_tsv.lines() {
                    if line.contains(&pat) || (tex != "NONE" && line.contains(&tex)) || (blur3 != "NONE" && line.contains(&blur3)) {
                        println!("MAP_MATCH: {line}");
                    }
                }
            }
        }
    }
}
