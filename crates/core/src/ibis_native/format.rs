#![allow(dead_code)]
//! A brush code's bytes: `IPBZ`, the version of the app that wrote it (a big-endian u32, 140100 for
//! 14.1.0) and its settings packed with raw DEFLATE. Unpacked, they are one chunk: a u32 kind, the
//! body's length, the body, and the chunk's length again, negated. The body is big-endian numbers
//! in a fixed order, a name (a u16 byte count and Java's modified UTF-8, a u16 0 after it when it
//! isn't empty) and more numbers after it; later versions add to the end. Pictures are named only
//! by the MD5 of their pixels (one white pixel's for none).
//!
//! A brush is kept as its unpacked chunk, and each setting is read from (and written to) its place
//! in it ([`SETTINGS`]), so a brush edited in the studio is the same bytes with those numbers
//! changed, and can be packed into a code again.

/// What a code starts with.
pub const MAGIC: &[u8; 4] = b"IPBZ";
/// The kind of the chunk a brush is.
const BRUSH_CHUNK: u32 = 0x0100_0202;
/// The most a code unpacks to (a brush is under 1 KB).
pub const MOST_UNPACKED: usize = 64 << 10;
/// The MD5 of one white pixel (`ff ff ff ff`): a picture of none.
pub const NO_PICTURE: [u8; 16] =
    [0xa5, 0x4f, 0x00, 0x41, 0xa9, 0xe1, 0x5b, 0x05, 0x0f, 0x25, 0xc4, 0x63, 0xf1, 0xdb, 0x74, 0x49];
/// The most points a curve may have.
const MOST_POINTS: u32 = 256;
/// Where the name starts in the unpacked chunk.
const NAME_AT: usize = 0xc4;

/// Where a setting is kept: at an offset of the fixed part, a number of bytes after the name ends,
/// or as one of the eight numbers version 14.1 adds at the end.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum At {
    Fixed(usize),
    AfterName(usize),
    Late(usize),
}

/// A setting a brush has: its key, its place, its range, and what it is when the code is too old
/// to have it.
#[derive(Clone, Copy, Debug)]
pub struct Setting {
    pub key: &'static str,
    pub at: At,
    pub least: f32,
    pub most: f32,
    pub missing: f32,
}

const fn s(key: &'static str, at: At, least: f32, most: f32, missing: f32) -> Setting {
    Setting { key, at, least, most, missing }
}

use At::{AfterName as N, Fixed as F, Late as L};

/// Every number setting, where exports with one control changed at a time put it.
pub const SETTINGS: &[Setting] = &[
    s("thickness", F(0x14), 0.1, 16384.0, 10.0),
    s("max_thickness", F(0x18), 1.0, 16384.0, 1000.0),
    s("start_thickness", F(0x1c), 0.0, 2.0, 1.0),
    s("end_thickness", F(0x20), 0.0, 2.0, 1.0),
    s("start_opacity", F(0x24), 0.01, 2.0, 1.0),
    s("end_opacity", F(0x28), 0.01, 2.0, 1.0),
    s("angle", F(0x2c), 0.0, 360.0, 0.0),
    s("spacing", F(0x30), 0.01, 2.0, 0.1),
    s("pattern_opacity", F(0x34), 0.0, 1.0, 1.0),
    s("pressure_thickness", F(0x3c), -2.0, 2.0, 0.0),
    s("pressure_opacity", F(0x40), -2.0, 2.0, 0.0),
    s("jitter_angle", F(0x44), 0.0, 1.0, 0.0),
    s("jitter_opacity", F(0x48), 0.0, 1.0, 0.0),
    s("jitter_thickness", F(0x4c), 0.0, 1.0, 0.0),
    s("opacity", F(0x54), 0.0, 1.0, 1.0),
    s("jitter_position", F(0x58), 0.0, 20.0, 0.0),
    s("jitter_spacing", F(0x5c), 0.0, 1.0, 0.0),
    s("jitter_hue", F(0x60), 0.0, 1.0, 0.0),
    s("jitter_saturation", F(0x64), 0.0, 1.0, 0.0),
    s("jitter_brightness", F(0x68), -1.0, 1.0, 0.0),
    s("colour_mix", F(0x6c), 0.0, 1.0, 0.0),
    s("wetness", F(0x70), 0.0, 1.0, 0.0),
    s("dragging", F(0x74), 0.0, 1.0, 0.0),
    s("speed_thickness", F(0x78), -2.0, 2.0, 0.0),
    s("speed_opacity", F(0x7c), -2.0, 2.0, 0.0),
    s("speed_blur", F(0x80), -2.0, 2.0, 0.0),
    s("pressure_blur", F(0x84), -2.0, 2.0, 0.0),
    s("texture_scale", F(0x88), 0.01, 10.0, 1.0),
    s("texture_angle", F(0x8c), 0.0, 360.0, 0.0),
    s("texture_opacity", F(0x90), 0.0, 1.0, 0.0),
    s("texture_moving", F(0x94), 0.0, 1.0, 0.0),
    s("min_thickness", F(0x98), 0.0, 16384.0, 0.3),
    s("shadow_size", N(6), 0.0, 100.0, 0.5),
    s("particle_size", N(10), 0.0, 100.0, 0.05),
    s("particle_density", N(14), 1.0, 100.0, 5.0),
    s("particle_deviation", N(18), -1.0, 1.0, 0.0),
    s("start_blur", N(22), 0.0, 1.0, 0.0),
    s("middle_blur", N(26), 0.0, 1.0, 0.0),
    s("end_blur", N(30), 0.0, 1.0, 0.0),
    s("blur_degree", N(54), 0.0, 1.0, 0.0),
    s("jitter_blur", N(58), 0.0, 1.0, 0.0),
    s("shadow_angle", N(62), 0.0, 360.0, 0.0),
    s("shadow_distance", N(66), 0.0, 100.0, 0.0),
    s("aspect", N(70), -1.0, 1.0, 0.0),
    s("dot", N(74), 0.0, 1.0, 0.0),
    s("texture_lower_limit", N(78), 0.0, 0.5, 0.0),
    s("start_duration", L(0), 0.0, 5.0, 1.0),
    s("end_duration", L(1), 0.0, 5.0, 1.0),
    s("fade_start_length", L(5), 0.0, 1.0, 0.4),
    s("fade_end_length", L(6), 0.0, 1.0, 0.4),
];

/// The blend mode's u16 and the colour's u32, after the name.
const BLEND_AT: usize = 0;
const COLOUR_AT: usize = 2;
/// The blur shape's digest and the second word of switches, after the name.
const BLUR_SHAPE_AT: usize = 34;
const SWITCHES_B_AT: usize = 82;
/// Where the curves start, after the name (16 bytes from 13.0 before them).
const CURVES_AT: usize = 102;
/// The version whose brushes end with the eight numbers [`At::Late`] places are among.
const LATE_VERSION: u32 = 140100;

/// Switches A (the u32 at 0x38) and B (after the seven numbers past the blur shape), by bit.
pub mod switch {
    /// Anti-aliasing: off, the brush lays hard, pixel-stepped edges (on in a fresh copy).
    pub const ANTI_ALIASING: u32 = 1 << 0;
    pub const FOLLOWING_ROTATION: u32 = 1 << 1;
    /// Spacing for less than 3 px: a dab thinner than 3 px is spaced as if 3 px across.
    pub const THIN_SPACING: u32 = 1 << 3;
    /// Max spacing for 30 px: a dab thicker than 30 px is spaced as if 30 px across.
    /// MSAA: with anti-aliasing, a thin dab is spaced at least [`crate::engine::least_step`] apart.
    pub const MSAA: u32 = 1 << 4;
    pub const SPACING_UPPER_LIMIT: u32 = 1 << 9;
    pub const JITTER_COLOUR_PER_STROKE: u32 = 1 << 11;
    pub const JITTER_COLOUR_PER_ENDPOINT: u32 = 1 << 10;
    pub const SCATTER: u32 = 1 << 16;
    /// Angle based on centre: each particle turns by its angle about its dab's middle.
    pub const ANGLE_FROM_CENTRE: u32 = 1 << 17;
    pub const COLOUR_PER_PARTICLE: u32 = 1 << 18;
    pub const ABSOLUTE_PARTICLE: u32 = 1 << 19;
    pub const ABSOLUTE_SHADOW: u32 = 1 << 24;
    pub const TEXTURE_INVERT: u32 = 1 << 22;
    pub const SELECT_SHADOW_COLOUR: u32 = 1 << 25;
    pub const CONSTANT_OPACITY: u32 = 1 << 27;
    /// B.
    pub const THICKNESS_PER_PARTICLE: u32 = 1 << 2;
    pub const POSITION_VERTICAL: u32 = 1 << 3;
    pub const FILL_WITH_CURRENT: u32 = 1 << 5;
    pub const THICKNESS_CURVE: u32 = 1 << 10;
    pub const OPACITY_CURVE: u32 = 1 << 11;
}

/// A brush type.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    Mono,
    Water,
    Double,
    /// A pattern drawn in its own colours.
    Colour,
    Other(u16),
}

/// A brush as its code has it: the version that wrote it and its unpacked chunk, with where its
/// name ends and (from 14.0) where its curves end.
#[derive(Clone, Debug, PartialEq)]
pub struct Ibis {
    pub version: u32,
    pub data: Vec<u8>,
    name_end: usize,
    late_at: Option<usize>,
    pub name: String,
    /// The pressure curves of its thickness and its opacity, each from (0, 0) as they leave them.
    pub curves: Vec<Vec<(f32, f32)>>,
}

fn be16(d: &[u8], at: usize) -> Option<u16> {
    Some(u16::from_be_bytes(*d.get(at..)?.first_chunk::<2>()?))
}

fn be32(d: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_be_bytes(*d.get(at..)?.first_chunk::<4>()?))
}

fn f32_at(d: &[u8], at: usize) -> Option<f32> {
    be32(d, at).map(f32::from_bits).filter(|v| v.is_finite())
}

/// `bytes` unpacked (raw DEFLATE): the app's utilities in the app, the code here elsewhere.
pub fn inflate(bytes: &[u8]) -> Option<Vec<u8>> {
    miniz_oxide::inflate::decompress_to_vec_with_limit(bytes, MOST_UNPACKED)
        .ok()
        .filter(|d| d.len() <= MOST_UNPACKED)
}

impl Ibis {
    /// The brush in a code's bytes; none if they aren't one.
    pub fn read_code(bytes: &[u8]) -> Option<Ibis> {
        let rest = bytes.strip_prefix(MAGIC)?;
        let (version, packed) = rest.split_first_chunk::<4>()?;
        Ibis::read(u32::from_be_bytes(*version), inflate(packed)?)
    }

    /// A brush from its unpacked chunk; none if it doesn't hold together.
    pub fn read(version: u32, data: Vec<u8>) -> Option<Ibis> {
        if be32(&data, 0)? != BRUSH_CHUNK {
            return None;
        }
        let length = be32(&data, 4)? as usize;
        let end = length.checked_add(8)?;
        let closing = i64::from(be32(&data, end)? as i32);
        if closing != -(length as i64 + 8) || data.len() != end + 4 || end < NAME_AT + 2 {
            return None;
        }
        let count = usize::from(be16(&data, NAME_AT)?);
        let text = data.get(NAME_AT + 2..NAME_AT + 2 + count)?;
        let mut name_end = NAME_AT + 2 + count;
        if count > 0 {
            if be16(&data, name_end)? != 0 {
                return None;
            }
            name_end += 2;
        }
        // the colour at least must be there
        if end < name_end + 6 {
            return None;
        }
        let mut b = Ibis { version, name: modified_utf8(text), data, name_end, late_at: None, curves: Vec::new() };
        // the curves, from 14.0; then a word, then 14.1's eight numbers
        let mut at = name_end + CURVES_AT;
        for _ in 0..2 {
            let Some(n) = be32(&b.data, at).filter(|&n| n > 0 && n <= MOST_POINTS && at + 4 + 8 * n as usize <= end)
            else {
                break;
            };
            let points = (0..n as usize)
                .map(|i| {
                    let x = f32_at(&b.data, at + 4 + 8 * i).unwrap_or(0.0).clamp(0.0, 1.0);
                    let y = f32_at(&b.data, at + 8 + 8 * i).unwrap_or(0.0);
                    (x, (1.0 - y).clamp(0.0, 1.0))
                })
                .collect();
            b.curves.push(points);
            at += 4 + 8 * n as usize;
        }
        if b.curves.len() == 2 && at + 4 + 32 <= end {
            b.late_at = Some(at + 4);
        }
        Some(b)
    }

    /// The chunk's end: where its closing word starts.
    fn end(&self) -> usize {
        self.data.len().saturating_sub(4)
    }

    /// The brush as 14.1 keeps it, for one an older version wrote: its chunk carried on with each
    /// part it ends before as a fresh brush has it (13.0's 16 bytes, 14.0's two straight curves and
    /// the word after them, 14.1's eight numbers at what [`Ibis::get`] reads without them), so it
    /// reads and draws as before and every setting has a place. None when it has them already, or
    /// when it ends where no version's brush ends (before 13.0 they end 86 bytes after the name,
    /// in 13 at the curves, in 14.0 a word after them).
    fn grown(&self) -> Option<Ibis> {
        if self.late_at.is_some() {
            return None;
        }
        let (end, curves_at) = (self.end(), self.name_end + CURVES_AT);
        let curves_end = curves_at + self.curves.iter().map(|c| 4 + 8 * c.len()).sum::<usize>();
        let mut tail = Vec::new();
        if self.curves.is_empty() && (end == curves_at - 16 || end == curves_at) {
            if end < curves_at {
                tail.extend_from_slice(&[0; 16]);
            }
            for _ in 0..2 {
                tail.extend_from_slice(&2_u32.to_be_bytes());
                // (0, 0) to (1, 1), each point's height kept upside down
                for v in [0.0_f32, 1.0, 1.0, 0.0] {
                    tail.extend_from_slice(&v.to_be_bytes());
                }
            }
            tail.extend_from_slice(&[0; 4]);
        } else if self.curves.len() == 2 && end == curves_end {
            tail.extend_from_slice(&[0; 4]);
        } else if !(self.curves.len() == 2 && end == curves_end + 4) {
            return None;
        }
        for i in 0..8 {
            let missing = SETTINGS.iter().find(|s| s.at == At::Late(i)).map_or(0.0, |s| s.missing);
            tail.extend_from_slice(&missing.to_be_bytes());
        }
        let mut d = self.data.get(..end)?.to_vec();
        d.extend_from_slice(&tail);
        let length = i32::try_from(d.len() - 8).ok()?;
        d[4..8].copy_from_slice(&length.to_be_bytes());
        d.extend_from_slice(&(-(length + 8)).to_be_bytes());
        Ibis::read(self.version.max(LATE_VERSION), d).filter(|b| b.late_at.is_some())
    }

    fn place(&self, at: At) -> Option<usize> {
        let place = match at {
            At::Fixed(o) => o,
            At::AfterName(o) => self.name_end + o,
            At::Late(i) => self.late_at? + 4 * i,
        };
        (place + 4 <= self.end()).then_some(place)
    }

    /// Setting `key`'s value (what it is when the code is too old to have it; 0 for no such key).
    pub fn get(&self, key: &str) -> f32 {
        let Some(s) = SETTINGS.iter().find(|s| s.key == key) else { return 0.0 };
        self.place(s.at).and_then(|p| f32_at(&self.data, p)).unwrap_or(s.missing)
    }

    /// Sets setting `key` to `value`, within its range; whether the code has a place for it. One of
    /// 14.1's numbers set on a brush an older version wrote carries the brush on to 14.1's layout
    /// first ([`Ibis::grown`]), as the app keeps an older brush once it is changed.
    pub fn set(&mut self, key: &str, value: f32) -> bool {
        let Some(s) = SETTINGS.iter().find(|s| s.key == key) else { return false };
        if matches!(s.at, At::Late(_))
            && self.late_at.is_none()
            && let Some(grown) = self.grown()
        {
            *self = grown;
        }
        let Some(p) = self.place(s.at) else { return false };
        let v = if value.is_finite() { value.clamp(s.least, s.most) } else { s.missing };
        self.data[p..p + 4].copy_from_slice(&v.to_be_bytes());
        true
    }

    pub fn kind(&self) -> Kind {
        match be16(&self.data, 0x0a).unwrap_or(0) {
            0 => Kind::Mono,
            1 => Kind::Water,
            2 => Kind::Double,
            3 => Kind::Colour,
            n => Kind::Other(n),
        }
    }

    pub fn set_kind(&mut self, kind: u16) {
        self.data[0x0a..0x0c].copy_from_slice(&kind.min(2).to_be_bytes());
    }

    pub fn switches(&self) -> u32 {
        be32(&self.data, 0x38).unwrap_or(0)
    }

    pub fn switches_b(&self) -> u32 {
        let p = self.name_end + SWITCHES_B_AT;
        if p + 4 <= self.end() { be32(&self.data, p).unwrap_or(0) } else { 0 }
    }

    /// Turns bit `bit` of switches A (or B) on or off.
    pub fn set_switch(&mut self, b: bool, bit: u32, on: bool) {
        let p = if b { self.name_end + SWITCHES_B_AT } else { 0x38 };
        if p + 4 > self.end() {
            return;
        }
        let w = be32(&self.data, p).unwrap_or(0);
        let w = if on { w | bit } else { w & !bit };
        self.data[p..p + 4].copy_from_slice(&w.to_be_bytes());
    }

    /// The blend mode, by the app's number (0 normal).
    pub fn blend(&self) -> u16 {
        be16(&self.data, self.name_end + BLEND_AT).unwrap_or(0)
    }

    pub fn set_blend(&mut self, blend: u16) {
        let p = self.name_end + BLEND_AT;
        self.data[p..p + 2].copy_from_slice(&blend.to_be_bytes());
    }

    /// The colour it keeps (red, green, blue, alpha): a Double brush's body.
    pub fn colour(&self) -> [u8; 4] {
        be32(&self.data, self.name_end + COLOUR_AT).unwrap_or(u32::MAX).to_be_bytes()
    }

    /// The pictures it names by digest: its pattern, its texture, its blur shape (none for none).
    pub fn pictures(&self) -> [Option<[u8; 16]>; 3] {
        let digest = |at: usize| {
            (be32(&self.data, at) == Some(16))
                .then(|| self.data.get(at + 4..at + 20)?.try_into().ok())
                .flatten()
                .filter(|d: &[u8; 16]| *d != NO_PICTURE)
        };
        let shape = self.name_end + BLUR_SHAPE_AT;
        [digest(0x9c), digest(0xb0), if shape + 20 <= self.end() { digest(shape) } else { None }]
    }

    /// The brush named `name` (empty: none, as one keeping its base brush's name): the same chunk
    /// with the name's bytes in place of the old; none if the name is too long for one.
    pub fn renamed(&self, name: &str) -> Option<Ibis> {
        let text = to_modified_utf8(name);
        let count = u16::try_from(text.len()).ok()?;
        let mut d = self.data.get(..NAME_AT)?.to_vec();
        d.extend_from_slice(&count.to_be_bytes());
        d.extend_from_slice(&text);
        if !text.is_empty() {
            d.extend_from_slice(&[0, 0]);
        }
        d.extend_from_slice(self.data.get(self.name_end..self.end())?);
        let length = i32::try_from(d.len() - 8).ok()?;
        d[4..8].copy_from_slice(&length.to_be_bytes());
        d.extend_from_slice(&(-(length + 8)).to_be_bytes());
        Ibis::read(self.version, d)
    }

    /// The pressure curve of its thickness (0) or its opacity (1), if it is on.
    pub fn curve(&self, which: usize) -> Option<&[(f32, f32)]> {
        let bit = if which == 0 { switch::THICKNESS_CURVE } else { switch::OPACITY_CURVE };
        (self.switches_b() & bit != 0).then(|| self.curves.get(which).map(Vec::as_slice)).flatten()
    }
}

/// A string as Java's modified UTF-8: each UTF-16 unit on its own (a character past the first
/// 65536 as its two halves, three bytes each), and a nul as two bytes.
fn to_modified_utf8(text: &str) -> Vec<u8> {
    let mut out = Vec::with_capacity(text.len());
    for u in text.encode_utf16() {
        match u {
            1..=0x7f => out.push(u as u8),
            0 | 0x80..=0x7ff => out.extend_from_slice(&[0xc0 | (u >> 6) as u8, 0x80 | (u & 0x3f) as u8]),
            _ => out.extend_from_slice(&[
                0xe0 | (u >> 12) as u8,
                0x80 | ((u >> 6) & 0x3f) as u8,
                0x80 | (u & 0x3f) as u8,
            ]),
        }
    }
    out
}

/// Java's modified UTF-8 as a string: UTF-8 but for a character past the first 65536, written as
/// its two UTF-16 halves of three bytes each. Anything else that isn't UTF-8 comes as U+FFFD.
fn modified_utf8(bytes: &[u8]) -> String {
    let mut units: Vec<u16> = Vec::with_capacity(bytes.len());
    let mut rest = bytes;
    while let Some((&b, tail)) = rest.split_first() {
        let c = |i: usize| tail.get(i).copied().filter(|c| c & 0xc0 == 0x80).map(|c| u16::from(c & 0x3f));
        let (unit, used) = match b {
            0x00..=0x7f => (u16::from(b), 1),
            0xc0..=0xdf => c(0).map_or((0xfffd, 1), |c0| ((u16::from(b & 0x1f) << 6) | c0, 2)),
            0xe0..=0xef => match (c(0), c(1)) {
                (Some(c0), Some(c1)) => ((u16::from(b & 0x0f) << 12) | (c0 << 6) | c1, 3),
                _ => (0xfffd, 1),
            },
            0xf0..=0xf7 => match rest.get(..4).and_then(|f| std::str::from_utf8(f).ok()).and_then(|s| s.chars().next())
            {
                Some(ch) => {
                    let mut pair = [0u16; 2];
                    units.extend_from_slice(ch.encode_utf16(&mut pair));
                    rest = rest.get(4..).unwrap_or_default();
                    continue;
                }
                None => (0xfffd, 1),
            },
            _ => (0xfffd, 1),
        };
        units.push(unit);
        rest = rest.get(used..).unwrap_or_default();
    }
    String::from_utf16_lossy(&units)
}

