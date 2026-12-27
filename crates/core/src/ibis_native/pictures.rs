#![allow(dead_code)]
//! Built-in ibisPaint brush patterns, textures, and blur shapes embedded directly in `procraft-core`.

use std::path::PathBuf;
use std::sync::{OnceLock, RwLock};

use super::brush::{Mask, decode, fitted, mask_of, mask_of_colour};
use super::grain::{Recipe, SIDE, draw};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Use {
    Tip,
    ColourTip,
    Texture,
    Blur,
}

pub struct Built {
    pub digest: [u8; 16],
    pub used: Use,
    pub png: Vec<u8>,
}

pub struct Grown {
    pub digest: [u8; 16],
    pub used: Use,
    pub recipe: Recipe,
}

static PICTURES_BIN: &[u8] = include_bytes!("ibis_assets.bin");
static RECIPES_TSV: &str = include_str!("../../../../plugins/ibis-brushes/pictures/recipes.tsv");

pub fn built() -> &'static [Built] {
    static BUILT: OnceLock<Vec<Built>> = OnceLock::new();
    BUILT.get_or_init(|| unpack(PICTURES_BIN).unwrap_or_default())
}

pub fn grown_all() -> &'static [Grown] {
    static GROWN: OnceLock<Vec<Grown>> = OnceLock::new();
    GROWN.get_or_init(|| parse_recipes(RECIPES_TSV))
}

pub fn unpack(bytes: &[u8]) -> Option<Vec<Built>> {
    let (count, mut rest) = bytes.strip_prefix(b"PICS")?.split_first_chunk::<4>()?;
    let count = u32::from_le_bytes(*count) as usize;
    let mut rows = Vec::with_capacity(count.min(4096));
    for _ in 0..count {
        let (row, after) = rest.split_first_chunk::<21>()?;
        rest = after;
        let used = match row[16] {
            0 => Use::Tip,
            1 => Use::ColourTip,
            2 => Use::Texture,
            3 => Use::Blur,
            _ => return None,
        };
        let len = u32::from_le_bytes([row[17], row[18], row[19], row[20]]) as usize;
        rows.push((*row.first_chunk::<16>()?, used, len));
    }
    let mut out = Vec::with_capacity(rows.len());
    for (digest, used, len) in rows {
        let (png, after) = rest.split_at_checked(len)?;
        rest = after;
        out.push(Built { digest, used, png: png.to_vec() });
    }
    rest.is_empty().then_some(out)
}

fn hex_digest(hex: &str) -> Option<[u8; 16]> {
    if hex.len() != 32 {
        return None;
    }
    let mut out = [0u8; 16];
    for (i, slot) in out.iter_mut().enumerate() {
        *slot = u8::from_str_radix(&hex[2 * i..2 * i + 2], 16).ok()?;
    }
    Some(out)
}

fn parse_recipes(tsv: &str) -> Vec<Grown> {
    let mut out = Vec::new();
    for line in tsv.lines().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) {
        let f: Vec<&str> = line.split('\t').collect();
        if f.len() < 5 {
            continue;
        }
        let Some(digest) = hex_digest(f[0]) else { continue };
        let used = match f[2] {
            "pattern-mono" => Use::Tip,
            "pattern-colour" => Use::ColourTip,
            "texture" => Use::Texture,
            "blur" => Use::Blur,
            _ => continue,
        };
        let mut r = Recipe::DEFAULT;
        for kv in f[4].split(' ') {
            let Some((k, vs)) = kv.split_once('=') else { continue };
            let Ok(v) = vs.parse::<f64>() else { continue };
            if !v.is_finite() {
                continue;
            }
            match k {
                "seed" => r.seed = v,
                "slope" => r.slope = v,
                "stretch" => r.stretch = v,
                "angle" => r.angle = v,
                "low_cut" => r.low_cut = v,
                "high_cut" => r.high_cut = v,
                "ridge" => r.ridge = v,
                "slope2" => r.slope2 = v,
                "stretch2" => r.stretch2 = v,
                "angle2" => r.angle2 = v,
                "low_cut2" => r.low_cut2 = v,
                "mix2" => r.mix2 = v,
                "wave" => r.wave = v,
                "wu" => r.wu = v,
                "wv" => r.wv = v,
                "wu2" => r.wu2 = v,
                "wv2" => r.wv2 = v,
                "wu3" => r.wu3 = v,
                "wv3" => r.wv3 = v,
                "emboss" => r.emboss = v,
                "light" => r.light = v,
                "mean" => r.mean = v,
                "spread" => r.spread = v,
                "skew" => r.skew = v,
                "shape" => r.shape = v,
                "cx" => r.cx = v,
                "cy" => r.cy = v,
                "rx" => r.rx = v,
                "ry" => r.ry = v,
                "corner" => r.corner = v,
                "lobes" => r.lobes = v,
                "lobe" => r.lobe = v,
                "turn" => r.turn = v,
                "hole" => r.hole = v,
                "ragged" => r.ragged = v,
                "rough" => r.rough = v,
                "soft" => r.soft = v,
                "fade" => r.fade = v,
                _ => {}
            }
        }
        out.push(Grown { digest, used, recipe: r });
    }
    out
}

fn fits(used: Use, slot: usize) -> bool {
    match slot {
        0 => matches!(used, Use::Tip | Use::ColourTip),
        1 => used == Use::Texture,
        _ => used == Use::Blur,
    }
}

fn custom_dir_lock() -> &'static RwLock<Option<PathBuf>> {
    static CUSTOM_DIR: OnceLock<RwLock<Option<PathBuf>>> = OnceLock::new();
    CUSTOM_DIR.get_or_init(|| RwLock::new(None))
}

pub fn set_custom_dir(path: String) {
    if let Ok(mut g) = custom_dir_lock().write() {
        *g = if path.is_empty() { None } else { Some(PathBuf::from(path)) };
    }
}

pub fn digest_hex(digest: &[u8; 16]) -> String {
    let mut s = String::with_capacity(32);
    for b in digest {
        use std::fmt::Write;
        let _ = write!(&mut s, "{b:02x}");
    }
    s
}

pub fn custom_path(digest: &[u8; 16]) -> Option<PathBuf> {
    let dir = custom_dir_lock().read().ok()?.clone()?;
    let p = dir.join(format!("{}.png", digest_hex(digest)));
    p.is_file().then_some(p)
}

pub fn has_any(digest: &[u8; 16], slot: usize) -> bool {
    find(digest, slot).is_some() || grown(digest, slot).is_some() || custom_path(digest).is_some()
}

pub fn find(digest: &[u8; 16], slot: usize) -> Option<&'static Built> {
    built().iter().find(|b| &b.digest == digest && fits(b.used, slot))
}

pub fn grown(digest: &[u8; 16], slot: usize) -> Option<&'static Grown> {
    grown_all().iter().find(|g| &g.digest == digest && fits(g.used, slot))
}

/// High-resolution 512x512 unquantized `TipKind::RedTint` renderer for white-filled line braids
/// (`braid-3-line` and `braid-4-line`), giving crisp thin outlines, visible tapered feather/hair veins,
/// and pure `#FFFFFF` interiors without 256-colour palette banding.
fn highres_line_braid(digest: &[u8; 16]) -> Option<Mask> {
    const BRAID_3_LINE: [u8; 16] =
        [0x6d, 0x5c, 0xc7, 0x80, 0xab, 0xec, 0x18, 0xc9, 0xb6, 0x5d, 0x90, 0xcd, 0x0d, 0xe5, 0xf5, 0x13];
    const BRAID_4_LINE: [u8; 16] =
        [0x71, 0xf9, 0xa1, 0x98, 0x7e, 0x2f, 0x8b, 0x6a, 0xef, 0x17, 0x8b, 0x13, 0x88, 0xe7, 0x66, 0xf9];

    struct Strand {
        x: f32,
        y: f32,
        a: f32,
        b: f32,
        t: f32,
        k: f32,
        p: f32,
    }

    let (strands, ow, hw, hair_a, hairs): (&[Strand], f32, f32, f32, f32) = if *digest == BRAID_3_LINE {
        (
            &[
                Strand { x: 131.22, y: 165.0, a: 95.76, b: 65.0, t: 27.37, k: 0.03, p: 0.51 },
                Strand { x: 127.5, y: 109.25, a: 97.75, b: 58.0, t: 14.2, k: 0.34, p: 0.87 },
            ],
            1.65,
            0.95,
            0.44,
            5.0,
        )
    } else if *digest == BRAID_4_LINE {
        (
            &[
                Strand { x: 105.0, y: 150.0, a: 90.0, b: 57.5, t: 2.12, k: -0.08, p: 0.79 },
                Strand { x: 105.0, y: 100.0, a: 80.75, b: 45.0, t: -18.97, k: -0.04, p: 1.04 },
                Strand { x: 75.97, y: 125.0, a: 60.56, b: 30.0, t: 13.31, k: -0.27, p: 0.83 },
            ],
            1.45,
            0.85,
            0.42,
            5.0,
        )
    } else {
        return None;
    };

    const SIDE_HI: usize = 512;
    let mut pixels = vec![0u8; SIDE_HI * SIDE_HI];
    let mut rgba = vec![0u8; SIDE_HI * SIDE_HI * 4];
    let inv = 256.0 / SIDE_HI as f32;
    // 2x2 supersampling per pixel for silky thin lines
    const SUB: [f32; 2] = [0.25, 0.75];

    for py in 0..SIDE_HI {
        for px in 0..SIDE_HI {
            let mut sum_a = 0.0_f32;
            let mut sum_w_pm = 0.0_f32;
            for &sy in &SUB {
                let y = (py as f32 + sy) * inv;
                for &sx in &SUB {
                    let x = (px as f32 + sx) * inv;
                    let keep = ((250.0 - x) / 30.0).clamp(0.0, 1.0);
                    let mut out_a = 0.0_f32;
                    let mut out_w_pm = 0.0_f32;
                    for (idx, st) in strands.iter().enumerate() {
                        let rad = st.t.to_radians();
                        let (ct, sn) = (rad.cos(), rad.sin());
                        let u = (x - st.x) * ct + (y - st.y) * sn;
                        let v0 = -(x - st.x) * sn + (y - st.y) * ct;
                        let s = (u / st.a.max(1.0)).clamp(-1.0, 1.0);
                        let v = v0 - st.k * st.b * (s * s - 0.5);
                        let half = st.b * (1.0 - s * s).max(0.0).powf(st.p.max(0.05));
                        let inside = (half - v.abs()).min((st.a.max(1.0) - u.abs()) * 0.5);
                        let la = ((inside * 2.0 + 0.5).clamp(0.0, 1.0)) * keep;
                        if la <= 0.0 {
                            continue;
                        }
                        let across = v / half.max(1e-3);
                        // Crisp thin outer contour
                        let mut ink = ((ow - inside) * 2.0 + 0.5).clamp(0.0, 1.0) * 0.88;
                        // Delicate tapered feather/hair veins curving along the strand
                        let lv = across * hairs + 0.37 * (idx as f32 + 1.0);
                        let dist = (lv - lv.round()).abs() * st.b / hairs;
                        let vein_fade = (inside / (ow * 2.2).max(1.0)).clamp(0.0, 1.0) * (1.0 - s * s).max(0.0).sqrt();
                        let vein = ((hw * 0.5 - dist) * 2.0 + 0.5).clamp(0.0, 1.0) * hair_a * vein_fade;
                        if vein > ink {
                            ink = vein;
                        }
                        let w_val = (1.0 - ink).clamp(0.0, 1.0);
                        // Source-over in white-channel premultiplied space (R is always 1.0)
                        out_w_pm = w_val * la + out_w_pm * (1.0 - la);
                        out_a = la + out_a * (1.0 - la);
                    }
                    sum_a += out_a;
                    sum_w_pm += out_w_pm;
                }
            }
            let a = (sum_a * 0.25).clamp(0.0, 1.0);
            let i = py * SIDE_HI + px;
            let a_u8 = (a * 255.0).round() as u8;
            pixels[i] = a_u8;
            if a > 1e-4 {
                let w_u8 = (((sum_w_pm * 0.25) / a).clamp(0.0, 1.0) * 255.0).round() as u8;
                let o = i * 4;
                rgba[o] = 255;
                rgba[o + 1] = w_u8;
                rgba[o + 2] = w_u8;
                rgba[o + 3] = a_u8;
            }
        }
    }

    let mut m = Mask::plain(SIDE_HI as u32, SIDE_HI as u32, pixels);
    m.rgba = Some(rgba);
    m.tip_kind = 4;
    Some(m)
}

fn is_colour_rgba(rgba: &[u8]) -> bool {
    let px = rgba.as_chunks::<4>().0;
    let has_alpha = px.iter().any(|p| p[3] < 255);
    let has_hue = px.iter().any(|&[r, g, b, a]| {
        a >= 32 && (r.abs_diff(g) > 6 || g.abs_diff(b) > 6 || r.abs_diff(b) > 6)
    });
    // Opaque grayscale PNG (color_type=0, e.g. CDN mono patterns) is ALWAYS a monochrome mask.
    if !has_alpha && !has_hue {
        return false;
    }
    // Pure black + alpha silhouette is also a monochrome mask so it tints to the active brush colour.
    let has_bright = px.iter().any(|&[r, g, b, a]| a >= 32 && (r > 16 || g > 16 || b > 16));
    has_hue || (has_alpha && has_bright)
}

pub fn mask(digest: &[u8; 16], slot: usize) -> Option<Mask> {
    mask_for(digest, slot, true)
}

pub fn mask_for(digest: &[u8; 16], slot: usize, colour_brush: bool) -> Option<Mask> {
    if let Some(built) = find(digest, slot) {
        let (w, h, rgba) = decode(&built.png)?;
        let m = if slot == 0 && colour_brush && built.used == Use::ColourTip && is_colour_rgba(&rgba) {
            mask_of_colour(w, h, &rgba)
        } else {
            mask_of(w, h, &rgba)
        };
        return Some(fitted(&m));
    }
    if let Some(path) = custom_path(digest)
        && let Ok(bytes) = std::fs::read(&path)
        && let Some((w, h, rgba)) = decode(&bytes)
    {
        let m = if slot == 0 && colour_brush && is_colour_rgba(&rgba) {
            mask_of_colour(w, h, &rgba)
        } else {
            mask_of(w, h, &rgba)
        };
        return Some(fitted(&m));
    }
    let g = grown(digest, slot)?;
    Some(Mask::plain(SIDE as u32, SIDE as u32, draw(&g.recipe)))
}
