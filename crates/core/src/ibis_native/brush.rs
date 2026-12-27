#![allow(dead_code)]
//! Native ibisPaint brush loading, colour-tip conversion (`TipKind::RedTint` & `Picture`), and look building.

use super::format::{Ibis, Kind, switch};
use super::rec::{Record, fields, u32_of};

pub const UNNAMED: &str = "Untitled Brush";
pub const SOFT_TIPS: u32 = 6;
const TIP_SIDE: u32 = 128;
pub const PATTERN_TIP: u32 = SOFT_TIPS;
pub const UNDER_SIDE: u32 = 16;

/// Keep up to 512px tips natively so fine internal lines remain crisp even on squashed stamps.
const MOST_TIP_SIDE: u32 = 512;

#[derive(Clone, Debug, PartialEq)]
pub struct Mask {
    pub width: u32,
    pub height: u32,
    pub pixels: Vec<u8>,
    pub digest: Option<[u8; 16]>,
    pub shrunk: u32,
    pub inverted: bool,
    /// Optional straight RGBA pixels (4 bytes/pixel) for colour / red-tinted tips.
    pub rgba: Option<Vec<u8>>,
    /// Host `TipKind`: 0 = Mask, 1 = Picture (multi-hue), 2 = Lightness, 4 = RedTint (ibisPaint red-template).
    pub tip_kind: u8,
}

impl Mask {
    pub fn plain(width: u32, height: u32, pixels: Vec<u8>) -> Mask {
        Mask { width, height, pixels, digest: None, shrunk: 1, inverted: false, rgba: None, tip_kind: 0 }
    }

    pub fn record(&self) -> Vec<u8> {
        let mut r = Record::new();
        r.word(1, self.width).word(2, self.height).field(3, &self.pixels);
        if let Some(d) = &self.digest {
            r.field(4, d);
        }
        if self.shrunk > 1 {
            r.word(5, self.shrunk);
        }
        if self.inverted {
            r.byte(6, 1);
        }
        if let Some(rgba) = &self.rgba {
            r.field(7, rgba);
        }
        if self.tip_kind > 0 {
            r.byte(8, self.tip_kind);
        }
        r.bytes()
    }

    /// Tip record formatted as straight RGBA for `TipKind::Picture` (1), `Lightness` (2), or `RedTint` (4).
    pub fn tip_record_rgba(&self, kind: u8) -> Vec<u8> {
        let mut r = Record::new();
        r.word(1, self.width).word(2, self.height);
        if let Some(rgba) = &self.rgba {
            r.field(3, rgba);
        } else if kind == 4 {
            // Solid red-template round tip: R=255, G=0, B=0 -> tints 100% to brush colour
            let px: Vec<u8> = self.pixels.iter().flat_map(|&a| [255_u8, 0_u8, 0_u8, a]).collect();
            r.field(3, &px);
        } else {
            let tone = if kind == 2 { 128_u8 } else { 255_u8 };
            let px: Vec<u8> = self.pixels.iter().flat_map(|&a| [tone, tone, tone, a]).collect();
            r.field(3, &px);
        }
        r.bytes()
    }

    pub fn read(bytes: &[u8]) -> Option<Mask> {
        let mut m = Mask::plain(0, 0, Vec::new());
        for (id, v) in fields(bytes) {
            match id {
                1 => m.width = u32_of(v)?,
                2 => m.height = u32_of(v)?,
                3 => m.pixels = v.to_vec(),
                4 => m.digest = v.try_into().ok(),
                5 => m.shrunk = u32_of(v)?.max(1),
                6 => m.inverted = v.first() == Some(&1),
                7 => m.rgba = Some(v.to_vec()),
                8 => m.tip_kind = v.first().copied().unwrap_or(0),
                _ => {}
            }
        }
        let n = u64::from(m.width) * u64::from(m.height);
        if m.rgba.as_ref().is_some_and(|r| r.len() as u64 != n * 4) {
            m.rgba = None;
            m.tip_kind = 0;
        }
        // Upgrade older saved Lightness (2) attached tips to RedTint (4) seamlessly
        if m.tip_kind == 2
            && let Some(rgba) = &mut m.rgba
        {
            for px in rgba.chunks_exact_mut(4) {
                let g = px[0];
                px[0] = 255;
                px[1] = g;
                px[2] = g;
            }
            m.tip_kind = 4;
        }
        (m.width > 0 && m.height > 0 && m.pixels.len() as u64 == n).then_some(m)
    }

    fn at(&self, u: f32, v: f32) -> u8 {
        let x = ((u * self.width as f32) as u32).min(self.width - 1);
        let y = ((v * self.height as f32) as u32).min(self.height - 1);
        self.pixels[(y * self.width + x) as usize]
    }
}

#[derive(Clone, Debug)]
pub struct Brush {
    pub ibis: Ibis,
    pub pictures: [Option<Mask>; 3],
}

pub fn load(data: &[u8]) -> Option<Brush> {
    let (mut version, mut chunk, mut pictures) = (None, None, [None, None, None]);
    for (id, v) in fields(data) {
        match id {
            1 => version = u32_of(v),
            2 => chunk = Some(v.to_vec()),
            3..=5 => pictures[usize::from(id - 3)] = Mask::read(v),
            _ => {}
        }
    }
    Some(Brush { ibis: Ibis::read(version?, chunk?)?, pictures })
}

pub fn decode(bytes: &[u8]) -> Option<(usize, usize, Vec<u8>)> {
    let img = image::load_from_memory(bytes).ok()?;
    let rgba = img.to_rgba8();
    let (w, h) = (rgba.width() as usize, rgba.height() as usize);
    if w == 0 || h == 0 {
        return None;
    }
    Some((w, h, rgba.into_raw()))
}

fn coverage(px: &[[u8; 4]]) -> impl Iterator<Item = u8> + '_ {
    let clear = px.iter().any(|p| p[3] < 255);
    px.iter().map(move |p| {
        if clear {
            p[3]
        } else {
            let luma = ((77 * u32::from(p[0]) + 150 * u32::from(p[1]) + 29 * u32::from(p[2]) + 128) >> 8).min(255) as u8;
            255 - luma
        }
    })
}

pub fn mask_of(w: usize, h: usize, rgba: &[u8]) -> Mask {
    Mask::plain(w as u32, h as u32, coverage(rgba.as_chunks::<4>().0).collect())
}

/// Converts a colour pattern RGBA image into GPU tip pixels and its `TipKind`:
/// - Multi-hue pictures (rainbow, prism, multi-colour gradients) use `TipKind::Picture` (1).
/// - Red-template / line-art-with-fill patterns (braids, feathers, leaves, chains, stitches, sparkles)
///   use `TipKind::RedTint` (4): `colour * (R - white) + white`.
///   For white-filled line patterns whose generator filled near-white (e.g. 0.85 -> 213..220),
///   the white plateau is lifted cleanly to pure 255 so interiors stay crisp white even on black ink!
pub fn colour_tip_data(rgba: &[u8]) -> (Vec<u8>, u8) {
    let px = rgba.as_chunks::<4>().0;
    let multi_hue = px.iter().any(|&[r, g, b, a]| {
        a >= 64 && (g > r.saturating_add(24) || b > r.saturating_add(24) || (i16::from(g) - i16::from(b)).abs() > 40)
    });
    if multi_hue {
        return (rgba.to_vec(), 1);
    }

    let mut out = Vec::with_capacity(rgba.len());
    for &[r, g, b, a] in px {
        let w = g.min(b);
        out.extend_from_slice(&[r.max(w), w, w, a]);
    }
    (out, 4)
}

pub fn mask_of_colour(w: usize, h: usize, rgba: &[u8]) -> Mask {
    let mut m = mask_of(w, h, rgba);
    let (tip_rgba, kind) = colour_tip_data(rgba);
    m.rgba = Some(tip_rgba);
    m.tip_kind = kind;
    m
}

pub fn fitted(m: &Mask) -> Mask {
    let scale = m.width.max(m.height).div_ceil(MOST_TIP_SIDE).max(1);
    if scale == 1 {
        return m.clone();
    }
    let (w, h) = (m.width.div_ceil(scale), m.height.div_ceil(scale));
    let mut pixels = Vec::with_capacity((w * h) as usize);
    let mut rgba_out = m.rgba.as_ref().map(|_| Vec::with_capacity((w * h * 4) as usize));
    for y in 0..h {
        for x in 0..w {
            let (mut sum, mut n) = (0_u32, 0_u32);
            let (mut sr, mut sg, mut sb, mut sa) = (0_u32, 0_u32, 0_u32, 0_u32);
            for sy in y * scale..((y + 1) * scale).min(m.height) {
                for sx in x * scale..((x + 1) * scale).min(m.width) {
                    let idx = (sy * m.width + sx) as usize;
                    sum += u32::from(m.pixels[idx]);
                    if let Some(src) = &m.rgba {
                        let o = idx * 4;
                        let a = u32::from(src[o + 3]);
                        sr += u32::from(src[o]) * a;
                        sg += u32::from(src[o + 1]) * a;
                        sb += u32::from(src[o + 2]) * a;
                        sa += a;
                    }
                    n += 1;
                }
            }
            let cnt = n.max(1);
            pixels.push((sum / cnt) as u8);
            if let Some(dst) = &mut rgba_out {
                let a = (sa / cnt) as u8;
                if sa > 0 {
                    dst.extend_from_slice(&[
                        (sr / sa).min(255) as u8,
                        (sg / sa).min(255) as u8,
                        (sb / sa).min(255) as u8,
                        a,
                    ]);
                } else {
                    dst.extend_from_slice(&[0, 0, 0, 0]);
                }
            }
        }
    }
    Mask {
        digest: m.digest,
        shrunk: m.shrunk * scale,
        inverted: m.inverted,
        rgba: rgba_out,
        tip_kind: m.tip_kind,
        ..Mask::plain(w, h, pixels)
    }
}

fn aliased_tip() -> Mask {
    let half = TIP_SIDE as f32 / 2.0;
    let pixels = (0..TIP_SIDE * TIP_SIDE)
        .map(|i| {
            let (x, y) = ((i % TIP_SIDE) as f32 + 0.5 - half, (i / TIP_SIDE) as f32 + 0.5 - half);
            if x * x + y * y <= half * half { 255 } else { 0 }
        })
        .collect();
    Mask::plain(TIP_SIDE, TIP_SIDE, pixels)
}

fn round_tip(k: u32) -> Mask {
    let soft = (k as f32 / (SOFT_TIPS - 1) as f32).max(1.5 / TIP_SIDE as f32);
    let half = TIP_SIDE as f32 / 2.0;
    let gamma = if k == 0 { 1.0 } else { 1.0 + 0.85 * soft };
    let pixels = (0..TIP_SIDE * TIP_SIDE)
        .map(|i| {
            let (x, y) = ((i % TIP_SIDE) as f32 + 0.5 - half, (i / TIP_SIDE) as f32 + 0.5 - half);
            let r = (x * x + y * y).sqrt() / half;
            let u = ((1.0 - r) / soft).clamp(0.0, 1.0);
            let g = u * u * (3.0 - 2.0 * u);
            (255.0 * g.powf(gamma)).round() as u8
        })
        .collect();
    Mask::plain(TIP_SIDE, TIP_SIDE, pixels)
}

const SHAPED_SIDE: u32 = 32;

fn shaped_tip(k: u32, shape: &Mask) -> Mask {
    let soft = k as f32 / (SOFT_TIPS - 1) as f32;
    let half = SHAPED_SIDE as f32 / 2.0;
    let side = ((soft * SHAPED_SIDE as f32).round() as u32).max(1);
    let kernel: Vec<(f32, f32, f32)> = (0..side * side)
        .filter_map(|i| {
            let (u, v) = (((i % side) as f32 + 0.5) / side as f32, ((i / side) as f32 + 0.5) / side as f32);
            let w = f32::from(shape.at(u, v));
            if w > 0.0 { Some(((u - 0.5) * side as f32, (v - 0.5) * side as f32, w)) } else { None }
        })
        .collect();
    if kernel.is_empty() {
        return round_tip(k);
    }
    let r = (half * (1.0 - soft)).max(0.5);
    let mut sums = vec![0.0_f32; (SHAPED_SIDE * SHAPED_SIDE) as usize];
    for (i, s) in sums.iter_mut().enumerate() {
        let (x, y) = ((i as u32 % SHAPED_SIDE) as f32 + 0.5 - half, (i as u32 / SHAPED_SIDE) as f32 + 0.5 - half);
        *s = kernel.iter().filter(|(dx, dy, _)| (x - dx).powi(2) + (y - dy).powi(2) <= r * r).map(|k| k.2).sum();
    }
    let most = sums.iter().copied().fold(0.0, f32::max);
    if most <= 0.0 {
        return round_tip(k);
    }
    Mask::plain(SHAPED_SIDE, SHAPED_SIDE, sums.iter().map(|s| (255.0 * s / most).round() as u8).collect())
}

pub fn texture_mask(ibis: &Ibis, texture: &Mask) -> Mask {
    let invert = ibis.switches() & switch::TEXTURE_INVERT != 0;
    let floor = ibis.get("texture_lower_limit").clamp(0.0, 1.0);
    let pixels = texture
        .pixels
        .iter()
        .map(|&v| {
            let v = f32::from(if invert { 255 - v } else { v }) / 255.0;
            (255.0 * (floor + (1.0 - floor) * v)).round() as u8
        })
        .collect();
    Mask { pixels, ..texture.clone() }
}

const TEXTURE_MULTIPLY: u32 = 32;

fn texture_look(ibis: &Ibis, texture: &Mask) -> Vec<u8> {
    let m = texture_mask(ibis, texture);
    let mut r = Record::new();
    r.word(1, m.width).word(2, m.height).field(3, &m.pixels);
    r.real(4, ibis.get("texture_scale").max(0.01) * texture.shrunk as f32);
    r.word(5, TEXTURE_MULTIPLY);
    r.real(7, ibis.get("texture_angle").to_radians());
    r.bytes()
}

pub fn app_blend(blend: u16) -> Option<u32> {
    Some(match blend {
        0 | 34 | 38 => 0,
        2 => 1,
        13 => 2,
        14 => 3,
        15 => 4,
        16 => 5,
        17 => 6,
        9 => 7,
        18 => 8,
        1 | 19 => 9,
        20 => 10,
        5 => 11,
        21 => 12,
        22 => 13,
        42 => 14,
        24 => 15,
        25 => 16,
        43 => 17,
        27 => 18,
        28 => 19,
        7 => 20,
        29 => 21,
        39 => 22,
        40 => 23,
        41 => 24,
        37 => 25,
        11 | 35 => 29,
        _ => return None,
    })
}

const ERASER: u16 = 6;

pub fn is_active_water(ibis: &Ibis) -> bool {
    ibis.kind() == Kind::Water && (ibis.get("colour_mix") > 0.001 || ibis.get("wetness") > 0.001)
}

impl Brush {
    pub fn with_built_in(mut self) -> Brush {
        let colour_brush = self.ibis.kind() == Kind::Colour;
        let named = self.ibis.pictures();
        for (k, slot) in self.pictures.iter_mut().enumerate() {
            if let (None, Some(d)) = (&slot, named[k]) {
                *slot = super::pictures::mask_for(&d, k, colour_brush);
            }
        }
        // Strip accidental RGBA colour tips on non-Colour brushes (e.g. cached older imports)
        if !colour_brush
            && let Some(p) = &mut self.pictures[0]
            && p.rgba.is_some()
        {
            p.rgba = None;
            p.tip_kind = 0;
        }
        self
    }

    pub fn look(&self) -> Vec<u8> {
        let mut look = Record::new();
        let tip_kind = self.pictures[0].as_ref().map_or(0, |p| if p.rgba.is_some() { p.tip_kind } else { 0 });
        if tip_kind > 0 {
            look.byte(7, tip_kind);
        }
        let aliased = self.ibis.switches() & switch::ANTI_ALIASING == 0;
        for k in 0..SOFT_TIPS {
            let tip = match &self.pictures[2] {
                Some(shape) if k > 0 => shaped_tip(k, shape),
                _ if k == 0 && aliased => aliased_tip(),
                _ => round_tip(k),
            };
            if tip_kind > 0 {
                look.field(1, &tip.tip_record_rgba(tip_kind));
            } else {
                look.field(1, &tip.record());
            }
        }
        if let Some(p) = &self.pictures[0] {
            if tip_kind > 0 {
                look.field(1, &p.tip_record_rgba(tip_kind));
            } else {
                look.field(1, &p.record());
            }
        }
        let kind = self.ibis.kind();
        let active_water = is_active_water(&self.ibis);
        // Colour/RedTint tips layer stamp-over-stamp (Build::Over) so overlapping outlines & white fills never clip!
        let behind_blend = matches!(self.ibis.blend(), 11 | 35);
        let wash = (kind == Kind::Mono || (kind == Kind::Water && !active_water))
            && tip_kind == 0
            && !behind_blend
            && (self.ibis.switches() & switch::CONSTANT_OPACITY != 0);
        look.byte(2, u8::from(wash));
        let blend = self.ibis.blend();
        if let Some(n) = app_blend(blend).filter(|&n| n != 0) {
            look.word(3, n);
        }
        look.byte(4, u8::from(blend == ERASER));
        if let Some(t) = &self.pictures[1] {
            look.field(5, &texture_look(&self.ibis, t));
        }
        if active_water {
            look.byte(9, 1);
            look.word(11, UNDER_SIDE);
        }
        look.bytes()
    }
}
