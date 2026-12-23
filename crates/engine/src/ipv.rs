//! Reading ibisPaint artwork (`.ipv`) binary containers: chunk framing,
//! document/layer metadata (`0x01000600`), and `RPNG` sparse raster caches (`0x01000500`).

use std::collections::BTreeMap;
use std::io::{Read, Seek, SeekFrom};

use crate::document::BlendMode;

const CHUNK_HEADER: u32 = 0x0100_0100;
const CHUNK_RASTER: u32 = 0x0100_0500;
const CHUNK_META: u32 = 0x0100_0600;
const CHUNK_LAYER_PAINT: u32 = 0x0300_0402;
const CHUNK_LAYER_GROUP: u32 = 0x0300_0403;

const MAX_META_LEN: usize = 16 << 20;
const MAX_LAYER_COUNT: usize = 10_000;

/// Errors returned while parsing an `.ipv` file.
#[derive(Debug)]
pub enum IpvError {
    Io(std::io::Error),
    TooLarge,
    TooManyLayers(usize),
    Unreadable(&'static str),
}

impl From<std::io::Error> for IpvError {
    fn from(e: std::io::Error) -> Self {
        Self::Io(e)
    }
}

/// Byte span of a raster payload inside the `.ipv` file.
#[derive(Clone, Copy, Debug)]
pub struct IpvChunkRef {
    pub offset: u64,
    pub len: u64,
    pub has_rpng: bool,
}

/// Layer metadata extracted from the trailing `0x01000600` chunk (bottom to top).
#[derive(Clone, Debug)]
pub struct IpvLayerMeta {
    pub id: i32,
    pub is_group: bool,
    pub name: String,
    pub visible: bool,
    pub clipped: bool,
    pub collapsed: bool,
    pub opacity: f32,
    pub blend: BlendMode,
    pub parent_id: Option<i32>,
}

/// Lightweight index of an `.ipv` file built by seeking over chunk headers.
#[derive(Clone, Debug)]
pub struct IpvIndex {
    pub width: u32,
    pub height: u32,
    pub title: String,
    pub layers: Vec<IpvLayerMeta>,
    pub images: BTreeMap<i32, IpvChunkRef>,
    pub composite: Option<IpvChunkRef>,
}

/// Parsed `RPNG` header, RLE span table, and embedded PNG bytes.
pub struct RpngParts<'a> {
    pub cv_w: u32,
    pub cv_h: u32,
    pub rect_w: u32,
    pub rect_h: u32,
    pub left: u32,
    pub top: u32,
    pub png_w: u32,
    pub png_h: u32,
    pub rle: &'a [u8],
    pub png: &'a [u8],
}

fn read_u16_be(b: &[u8], at: usize) -> Option<u16> {
    let s = b.get(at..at.checked_add(2)?)?;
    Some(u16::from_be_bytes([s[0], s[1]]))
}

fn read_u32_be(b: &[u8], at: usize) -> Option<u32> {
    let s = b.get(at..at.checked_add(4)?)?;
    Some(u32::from_be_bytes([s[0], s[1], s[2], s[3]]))
}

fn read_i32_be(b: &[u8], at: usize) -> Option<i32> {
    let s = b.get(at..at.checked_add(4)?)?;
    Some(i32::from_be_bytes([s[0], s[1], s[2], s[3]]))
}

fn read_f32_be(b: &[u8], at: usize) -> Option<f32> {
    read_u32_be(b, at).map(f32::from_bits)
}

fn is_layer_chunk(ct: u32) -> bool {
    ct == CHUNK_LAYER_PAINT || ct == CHUNK_LAYER_GROUP
}

/// Maps ibisPaint's numeric blend mode to ProCraft's [`BlendMode`].
pub fn blend_from_ibis(blend: i32) -> BlendMode {
    match blend {
        1 => BlendMode::Add,
        2 => BlendMode::Multiply,
        5 => BlendMode::Overlay,
        7 => BlendMode::Subtract,
        9 => BlendMode::Screen,
        13 => BlendMode::Darken,
        14 => BlendMode::ColorBurn,
        15 => BlendMode::LinearBurn,
        16 => BlendMode::DarkerColor,
        17 => BlendMode::Lighten,
        18 => BlendMode::ColorDodge,
        19 => BlendMode::Add,
        20 => BlendMode::LighterColor,
        21 => BlendMode::SoftLight,
        22 => BlendMode::HardLight,
        24 => BlendMode::LinearLight,
        25 => BlendMode::PinLight,
        27 => BlendMode::Difference,
        28 => BlendMode::Exclusion,
        29 => BlendMode::Divide,
        37 => BlendMode::Luminosity,
        39 => BlendMode::Hue,
        40 => BlendMode::Saturation,
        41 => BlendMode::Color,
        42 => BlendMode::VividLight,
        43 => BlendMode::HardMix,
        _ => BlendMode::Normal,
    }
}

/// Premultiplies straight RGB by `alpha` (`0..=255`).
#[inline]
pub fn premul_channel(c: u8, a: u8) -> u8 {
    ((u32::from(c) * u32::from(a) + 127) / 255) as u8
}

/// Converts a straight-alpha RGBA8 buffer into premultiplied RGBA8 in place.
pub fn premultiply_in_place(rgba: &mut [u8]) {
    for px in rgba.chunks_exact_mut(4) {
        let a = px[3];
        if a == 255 {
            continue;
        }
        if a == 0 {
            px[0] = 0;
            px[1] = 0;
            px[2] = 0;
        } else {
            px[0] = premul_channel(px[0], a);
            px[1] = premul_channel(px[1], a);
            px[2] = premul_channel(px[2], a);
        }
    }
}

/// Flattens a straight-alpha RGBA8 image onto opaque white (returns opaque RGBA8).
pub fn flatten_straight_on_white(rgba: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(rgba.len());
    for px in rgba.chunks_exact(4) {
        let a = u32::from(px[3]);
        if a == 255 {
            out.extend_from_slice(&[px[0], px[1], px[2], 255]);
        } else {
            let inv = 255 - a;
            let r = ((u32::from(px[0]) * a + 255 * inv + 127) / 255) as u8;
            let g = ((u32::from(px[1]) * a + 255 * inv + 127) / 255) as u8;
            let b = ((u32::from(px[2]) * a + 255 * inv + 127) / 255) as u8;
            out.extend_from_slice(&[r, g, b, 255]);
        }
    }
    out
}

/// Scans an `.ipv` file without loading raster payloads into memory.
pub fn parse_index<R: Read + Seek>(r: &mut R) -> Result<IpvIndex, IpvError> {
    let file_len = r.seek(SeekFrom::End(0))?;
    r.seek(SeekFrom::Start(0))?;

    let mut pos: u64 = 0;
    let mut hdr_dims: Option<(u32, u32)> = None;
    let mut images: BTreeMap<i32, IpvChunkRef> = BTreeMap::new();
    let mut composite: Option<IpvChunkRef> = None;
    let mut meta_bytes: Option<Vec<u8>> = None;
    let mut chunks_seen: u64 = 0;

    while pos.saturating_add(12) <= file_len {
        let mut head = [0u8; 8];
        if r.read_exact(&mut head).is_err() {
            break;
        }
        let ct = u32::from_be_bytes([head[0], head[1], head[2], head[3]]);
        let bl = u32::from_be_bytes([head[4], head[5], head[6], head[7]]);
        let body_off = pos + 8;
        let end = match body_off.checked_add(u64::from(bl)) {
            Some(e) if e.saturating_add(4) <= file_len => e,
            _ => return Err(IpvError::Unreadable("truncated chunk")),
        };

        if chunks_seen == 0 && ct != CHUNK_HEADER {
            return Err(IpvError::Unreadable("missing ipv header chunk"));
        }

        if ct == CHUNK_HEADER && bl >= 16 {
            let mut hbuf = [0u8; 16];
            r.read_exact(&mut hbuf)?;
            if let (Some(w), Some(h)) = (read_u32_be(&hbuf, 8), read_u32_be(&hbuf, 12))
                && w > 0
                && h > 0
            {
                hdr_dims = Some((w, h));
            }
        } else if ct == CHUNK_RASTER && bl >= 22 {
            let mut rbuf = [0u8; 22];
            r.read_exact(&mut rbuf)?;
            if let (Some(lid), Some(has_rpng), Some(plen)) =
                (read_i32_be(&rbuf, 8), read_u32_be(&rbuf, 12), read_u32_be(&rbuf, 18))
                && plen > 0
                && 22u64.saturating_add(u64::from(plen)) <= u64::from(bl)
            {
                let cref = IpvChunkRef {
                    offset: body_off + 22,
                    len: u64::from(plen),
                    has_rpng: has_rpng == 1,
                };
                if lid == -1 && has_rpng == 0 {
                    composite = Some(cref);
                } else if lid >= 0 {
                    images.insert(lid, cref);
                }
            }
        } else if ct == CHUNK_META && (bl as usize) <= MAX_META_LEN {
            let mut buf = vec![0u8; bl as usize];
            r.read_exact(&mut buf)?;
            meta_bytes = Some(buf);
        }

        r.seek(SeekFrom::Start(end))?;
        let mut close_buf = [0u8; 4];
        r.read_exact(&mut close_buf)?;
        let cl = i32::from_be_bytes(close_buf);
        let expected = -(i64::from(bl) + 8);
        if i64::from(cl) != expected {
            return Err(IpvError::Unreadable("bad chunk closing length"));
        }
        pos = end + 4;
        chunks_seen += 1;
    }

    if let Some(mb) = meta_bytes.as_deref()
        && let Ok(parsed) = parse_meta(mb, hdr_dims)
    {
        return Ok(IpvIndex {
            width: parsed.0,
            height: parsed.1,
            title: parsed.2,
            layers: parsed.3,
            images,
            composite,
        });
    }

    // Fallback: if trailing metadata couldn't be parsed but composite PNG exists, salvage it.
    if let (Some((w, h)), Some(_)) = (hdr_dims, composite) {
        return Ok(IpvIndex {
            width: w,
            height: h,
            title: String::new(),
            layers: Vec::new(),
            images,
            composite,
        });
    }

    Err(IpvError::Unreadable("no readable metadata or composite"))
}

fn find_layer_table(mb: &[u8], start: usize) -> Option<(usize, usize)> {
    // Expected layout: 10 bytes padding/active id, then u32 layer_count, then layer chunk.
    if let Some(at) = start.checked_add(10)
        && let Some(cnt) = read_u32_be(mb, at)
        && (cnt as usize) <= MAX_LAYER_COUNT
    {
        if cnt == 0 {
            return Some((at + 4, 0));
        }
        if let Some(next_ct) = read_u32_be(mb, at + 4)
            && is_layer_chunk(next_ct)
        {
            return Some((at + 4, cnt as usize));
        }
    }
    // Slight version drift fallback: scan up to 64 bytes past `start`.
    let max_off = mb.len().min(start.saturating_add(64));
    for at in start..max_off {
        let (Some(cnt), Some(next_ct)) = (read_u32_be(mb, at), read_u32_be(mb, at + 4)) else {
            continue;
        };
        if (1..=MAX_LAYER_COUNT).contains(&(cnt as usize)) && is_layer_chunk(next_ct) {
            return Some((at + 4, cnt as usize));
        }
    }
    None
}

fn parse_meta(
    mb: &[u8],
    hdr_dims: Option<(u32, u32)>,
) -> Result<(u32, u32, String, Vec<IpvLayerMeta>), IpvError> {
    let _ver = read_u32_be(mb, 0).ok_or(IpvError::Unreadable("short meta"))?;
    let id_len = usize::from(read_u16_be(mb, 4).ok_or(IpvError::Unreadable("short meta id"))?);
    let mut p = 6usize.checked_add(id_len).ok_or(IpvError::Unreadable("bad meta id"))?;
    let title_len = usize::from(read_u16_be(mb, p).ok_or(IpvError::Unreadable("short title"))?);
    p = p.checked_add(2).ok_or(IpvError::Unreadable("bad title"))?;
    let title_end = p.checked_add(title_len).ok_or(IpvError::Unreadable("bad title len"))?;
    let title_slice = mb.get(p..title_end).ok_or(IpvError::Unreadable("truncated title"))?;
    let title = String::from_utf8_lossy(title_slice).into_owned();
    p = title_end;

    // 16B reserved + 24B (3 x f64 timestamps) + 8B + 2B = 50B before canvas width/height.
    let wh_at = p.checked_add(50).ok_or(IpvError::Unreadable("bad meta dims"))?;
    let cw = read_u32_be(mb, wh_at).ok_or(IpvError::Unreadable("missing meta width"))?;
    let ch = read_u32_be(mb, wh_at + 4).ok_or(IpvError::Unreadable("missing meta height"))?;
    let (width, height) = if cw > 0 && ch > 0 {
        (cw, ch)
    } else {
        hdr_dims.ok_or(IpvError::Unreadable("invalid canvas dims"))?
    };
    p = wh_at + 8;

    let author_len = usize::from(read_u16_be(mb, p).ok_or(IpvError::Unreadable("short author"))?);
    p = p
        .checked_add(2)
        .and_then(|v| v.checked_add(author_len))
        .ok_or(IpvError::Unreadable("bad author len"))?;

    let (mut lp, lcnt) = find_layer_table(mb, p).ok_or(IpvError::Unreadable("missing layer table"))?;
    if lcnt > MAX_LAYER_COUNT {
        return Err(IpvError::TooManyLayers(lcnt));
    }

    let mut layers = Vec::with_capacity(lcnt);
    for _ in 0..lcnt {
        let lct = read_u32_be(mb, lp).ok_or(IpvError::Unreadable("short layer chunk"))?;
        let lbl = read_u32_be(mb, lp + 4).ok_or(IpvError::Unreadable("short layer len"))? as usize;
        let lb_start = lp.checked_add(8).ok_or(IpvError::Unreadable("bad layer offset"))?;
        let lb_end = lb_start.checked_add(lbl).ok_or(IpvError::Unreadable("bad layer end"))?;
        let lb = mb.get(lb_start..lb_end).ok_or(IpvError::Unreadable("truncated layer"))?;
        let lcl = read_i32_be(mb, lb_end).ok_or(IpvError::Unreadable("missing layer close"))?;
        if i64::from(lcl) != -(i64::from(lbl as u32) + 8) {
            return Err(IpvError::Unreadable("bad layer closing length"));
        }
        lp = lb_end.saturating_add(4);

        if !is_layer_chunk(lct) || lb.len() < 23 {
            continue;
        }
        let lid = match read_i32_be(lb, 0) {
            Some(v) if v >= 0 => v,
            _ => continue, // skip ibisPaint's system/selection layer (-1)
        };
        let vis_byte = lb[4];
        let raw_op = read_f32_be(lb, 5).unwrap_or(1.0);
        let opacity = if raw_op.is_finite() { raw_op.clamp(0.0, 1.0) } else { 1.0 };
        let blend = blend_from_ibis(read_i32_be(lb, 9).unwrap_or(0));
        let nlen = usize::from(read_u16_be(lb, 21).unwrap_or(0));
        let name_end = match 23usize.checked_add(nlen) {
            Some(e) if e <= lb.len() => e,
            _ => continue,
        };
        let name = String::from_utf8_lossy(&lb[23..name_end]).into_owned();
        let rest = &lb[name_end..];
        let collapsed = read_u32_be(rest, 4).is_some_and(|v| (v & 0x80) != 0);
        let parent_id = read_i32_be(rest, 8).filter(|&v| v >= 0);

        layers.push(IpvLayerMeta {
            id: lid,
            is_group: lct == CHUNK_LAYER_GROUP,
            name,
            visible: (vis_byte & 0x01) != 0,
            clipped: (vis_byte & 0x02) != 0,
            collapsed,
            opacity,
            blend,
            parent_id,
        });
    }

    Ok((width, height, title, layers))
}

/// Parses an `RPNG` payload slice into its geometry header, RLE span bytes, and PNG bytes.
pub fn parse_rpng(payload: &[u8]) -> Result<RpngParts<'_>, IpvError> {
    if payload.get(0..4) != Some(b"RPNG") {
        return Err(IpvError::Unreadable("missing RPNG magic"));
    }
    let hlen = read_u32_be(payload, 4).ok_or(IpvError::Unreadable("short RPNG header"))? as usize;
    if hlen < 45 {
        return Err(IpvError::Unreadable("RPNG header too short"));
    }
    let hdr_end = 8usize.checked_add(hlen).ok_or(IpvError::Unreadable("bad RPNG header len"))?;
    let hdr = payload.get(8..hdr_end).ok_or(IpvError::Unreadable("truncated RPNG header"))?;

    let cv_w = read_u32_be(hdr, 5).ok_or(IpvError::Unreadable("RPNG cv_w"))?;
    let cv_h = read_u32_be(hdr, 9).ok_or(IpvError::Unreadable("RPNG cv_h"))?;
    let rect_w = read_u32_be(hdr, 13).ok_or(IpvError::Unreadable("RPNG rect_w"))?;
    let rect_h = read_u32_be(hdr, 17).ok_or(IpvError::Unreadable("RPNG rect_h"))?;
    let left = read_u32_be(hdr, 21).ok_or(IpvError::Unreadable("RPNG left"))?;
    let top = read_u32_be(hdr, 25).ok_or(IpvError::Unreadable("RPNG top"))?;
    let png_w = read_u32_be(hdr, 29).ok_or(IpvError::Unreadable("RPNG png_w"))?;
    let png_h = read_u32_be(hdr, 33).ok_or(IpvError::Unreadable("RPNG png_h"))?;

    let rlen = read_u32_be(payload, hdr_end).ok_or(IpvError::Unreadable("missing RPNG rle len"))? as usize;
    let rle_start = hdr_end.checked_add(4).ok_or(IpvError::Unreadable("bad rle start"))?;
    let rle_end = rle_start.checked_add(rlen).ok_or(IpvError::Unreadable("bad rle len"))?;
    let rle = payload.get(rle_start..rle_end).ok_or(IpvError::Unreadable("truncated RPNG rle"))?;

    let plen = read_u32_be(payload, rle_end).ok_or(IpvError::Unreadable("missing RPNG png len"))? as usize;
    let png_start = rle_end.checked_add(4).ok_or(IpvError::Unreadable("bad png start"))?;
    let png_end = png_start.checked_add(plen).ok_or(IpvError::Unreadable("bad png len"))?;
    let png = payload.get(png_start..png_end).ok_or(IpvError::Unreadable("truncated RPNG png"))?;

    Ok(RpngParts { cv_w, cv_h, rect_w, rect_h, left, top, png_w, png_h, rle, png })
}

/// Unpacks an `RPNG` straight-alpha PNG pixel buffer (stored bottom-up) into a top-down
/// premultiplied RGBA8 canvas buffer of size `doc_w * doc_h * 4`.
pub fn unpack_rpng_premul(
    parts: &RpngParts<'_>,
    raw_rgba: &[u8],
    doc_w: u32,
    doc_h: u32,
) -> Result<Vec<u8>, IpvError> {
    let out_pixels = (doc_w as usize).checked_mul(doc_h as usize).ok_or(IpvError::TooLarge)?;
    let out_bytes = out_pixels.checked_mul(4).ok_or(IpvError::TooLarge)?;
    let mut out = vec![0u8; out_bytes];

    let pw = parts.png_w as usize;
    let ph = parts.png_h as usize;
    let rw = parts.rect_w as usize;
    let rh = parts.rect_h as usize;
    if pw == 0 || ph == 0 || rw == 0 || rh == 0 || parts.cv_h == 0 {
        return Ok(out);
    }

    let total_rect = rw.checked_mul(rh).ok_or(IpvError::TooLarge)?;
    let total_png = pw.checked_mul(ph).ok_or(IpvError::TooLarge)?;
    let need = total_png.checked_mul(4).ok_or(IpvError::TooLarge)?;
    if raw_rgba.len() < need {
        return Err(IpvError::Unreadable("RPNG pixel buffer smaller than header"));
    }

    let doc_w_us = doc_w as usize;
    let doc_h_us = doc_h as usize;
    let cv_h_us = parts.cv_h as usize;
    let left_us = parts.left as usize;
    let top_us = parts.top as usize;

    let mut d_idx: usize = 0;
    let mut s_idx: usize = 0;

    for pair in parts.rle.chunks_exact(4) {
        let skip = usize::from(u16::from_be_bytes([pair[0], pair[1]]));
        let take = usize::from(u16::from_be_bytes([pair[2], pair[3]]));
        d_idx = d_idx.saturating_add(skip);
        if d_idx >= total_rect {
            break;
        }
        for _ in 0..take {
            if d_idx >= total_rect || s_idx >= total_png {
                break;
            }
            let rx = d_idx % rw;
            let ry = d_idx / rw;
            let cx = left_us + rx;
            let cy_bu = top_us + ry;
            if cx < doc_w_us && cy_bu < cv_h_us {
                let cy = cv_h_us - 1 - cy_bu;
                if cy < doc_h_us {
                    let sy = ph - 1 - (s_idx / pw);
                    let sx = s_idx % pw;
                    let si = (sy * pw + sx) * 4;
                    let di = (cy * doc_w_us + cx) * 4;
                    let a = raw_rgba[si + 3];
                    if a == 255 {
                        out[di] = raw_rgba[si];
                        out[di + 1] = raw_rgba[si + 1];
                        out[di + 2] = raw_rgba[si + 2];
                        out[di + 3] = 255;
                    } else if a > 0 {
                        out[di] = premul_channel(raw_rgba[si], a);
                        out[di + 1] = premul_channel(raw_rgba[si + 1], a);
                        out[di + 2] = premul_channel(raw_rgba[si + 2], a);
                        out[di + 3] = a;
                    }
                }
            }
            d_idx += 1;
            s_idx += 1;
        }
    }

    Ok(out)
}
