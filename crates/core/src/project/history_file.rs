use std::collections::HashMap;
use std::fs;
use std::path::Path;
use std::sync::Arc;

use procraft_engine::canvas_history::{History, Pixels, Region, Selection, Step};
use procraft_engine::document::{Document, LayerId};
use procraft_gpu::{Canvas, PendingHistory};
use serde::{Deserialize, Serialize};

use crate::{MobileError, State};

use super::file_error;

const VERSION: u32 = 1;
const PCH2_MAGIC: &[u8; 4] = b"PCH2";
const PCH2_FLAG_OPT: u8 = 1;
const PCH2_META_LIMIT: usize = 128 << 20;
const PCH2_BLOB_LIMIT: usize = 512 << 20;
const PCH2_MAX_BLOBS: usize = 200_000;

/// The undo history's file in an artwork's folder. It is kept out of the artwork's own file, which
/// the gallery reads for every artwork it shows, and names the save it was written with: one
/// written by an earlier version (which drops that name) or a save cut short leaves it unused.
/// Written as compact binary `PCH2` (deduped + RGBA delta + zlib); older plain JSON files still read.
pub(crate) const FILE: &str = "history.json";

#[derive(Deserialize)]
struct ReadFileOptSave {
    #[serde(default)]
    save: Option<String>,
    history: ProjectHistory,
}

#[derive(Serialize)]
struct WriteMeta<'a> {
    save: &'a str,
    version: u32,
    canvas: History<u32>,
    crop: Option<CropMeta>,
    layers: &'a [(LayerId, u64)],
}

#[derive(Deserialize)]
struct ReadMeta {
    save: String,
    version: u32,
    canvas: History<u32>,
    crop: Option<CropMeta>,
    layers: Vec<(LayerId, u64)>,
}

#[derive(Clone, Deserialize, Serialize)]
struct CropMeta {
    document: Box<Document>,
    canvas: History<u32>,
    redo_after: Option<u64>,
}

fn fnv1a_bytes(bytes: &[u8]) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for &b in bytes {
        h ^= u64::from(b);
        h = h.wrapping_mul(0x1000_0000_01b3);
    }
    h
}

fn rgba_delta_encode(rgba: &[u8]) -> Option<Vec<u8>> {
    let (pixels, rem) = rgba.as_chunks::<4>();
    if !rem.is_empty() {
        return None;
    }
    let n = pixels.len();
    if n == 0 {
        return Some(Vec::new());
    }
    let mut out = vec![0u8; rgba.len()];
    let mut planes = out.chunks_exact_mut(n);
    let (Some(pr), Some(pg), Some(pb), Some(pa)) =
        (planes.next(), planes.next(), planes.next(), planes.next())
    else {
        return None;
    };
    let mut prev = [0u8; 4];
    for ((((&[r, g, b, a], dr), dg), db), da) in pixels
        .iter()
        .zip(pr.iter_mut())
        .zip(pg.iter_mut())
        .zip(pb.iter_mut())
        .zip(pa.iter_mut())
    {
        *dr = r.wrapping_sub(prev[0]);
        *dg = g.wrapping_sub(prev[1]);
        *db = b.wrapping_sub(prev[2]);
        *da = a.wrapping_sub(prev[3]);
        prev = [r, g, b, a];
    }
    Some(out)
}

fn rgba_delta_decode(encoded: &[u8]) -> Option<Vec<u8>> {
    if encoded.len() % 4 != 0 {
        return None;
    }
    let n = encoded.len() / 4;
    if n == 0 {
        return Some(Vec::new());
    }
    let mut planes = encoded.chunks_exact(n);
    let (Some(pr), Some(pg), Some(pb), Some(pa)) =
        (planes.next(), planes.next(), planes.next(), planes.next())
    else {
        return None;
    };
    let mut out = vec![0u8; encoded.len()];
    let (out_px, _) = out.as_chunks_mut::<4>();
    let mut prev = [0u8; 4];
    for ((((&dr, &dg), &db), &da), dst) in pr
        .iter()
        .zip(pg.iter())
        .zip(pb.iter())
        .zip(pa.iter())
        .zip(out_px.iter_mut())
    {
        let r = prev[0].wrapping_add(dr);
        let g = prev[1].wrapping_add(dg);
        let b = prev[2].wrapping_add(db);
        let a = prev[3].wrapping_add(da);
        *dst = [r, g, b, a];
        prev = [r, g, b, a];
    }
    Some(out)
}

struct PackedBlob {
    tag: u8,
    raw_len: u32,
    data: Vec<u8>,
}

struct BlobJob {
    pixels: Pixels,
    raw_len: Option<usize>,
    is_rgba: bool,
    out: Option<PackedBlob>,
}

struct BlobPacker {
    level: u8,
    jobs: Vec<BlobJob>,
    dedup: HashMap<(u8, u64), Vec<u32>>,
}

impl BlobPacker {
    fn new(level: u8) -> Self {
        Self { level, jobs: Vec::new(), dedup: HashMap::new() }
    }

    fn push(&mut self, pixels: &Pixels, raw_len: Option<usize>, is_rgba: bool) -> Result<u32, String> {
        let mode: u8 = if raw_len.is_some() { if is_rgba { 2 } else { 1 } } else { 0 };
        let key = (mode, fnv1a_bytes(&pixels.0));
        if let Some(indices) = self.dedup.get(&key) {
            for &idx in indices {
                if let Some(existing) = self.jobs.get(idx as usize)
                    && (Arc::ptr_eq(&existing.pixels.0, &pixels.0) || *existing.pixels.0 == *pixels.0)
                {
                    return Ok(idx);
                }
            }
        }
        let idx = u32::try_from(self.jobs.len()).map_err(|_| "too many history blobs".to_owned())?;
        self.jobs.push(BlobJob { pixels: pixels.clone(), raw_len, is_rgba, out: None });
        self.dedup.entry(key).or_default().push(idx);
        Ok(idx)
    }

    fn encode_one(level: u8, pixels: &Pixels, raw_len: Option<usize>, is_rgba: bool) -> PackedBlob {
        if let Some(expected) = raw_len
            && let Ok(expected_u32) = u32::try_from(expected)
            && expected <= PCH2_BLOB_LIMIT
            && let Some(raw) = pixels.unpack(expected)
        {
            let candidate = if is_rgba {
                rgba_delta_encode(&raw).map(|delta| (2u8, miniz_oxide::deflate::compress_to_vec_zlib(&delta, level)))
            } else {
                Some((1u8, miniz_oxide::deflate::compress_to_vec_zlib(&raw, level)))
            };
            if let Some((tag, comp)) = candidate
                && comp.len() < pixels.0.len()
                && u32::try_from(comp.len()).is_ok()
            {
                return PackedBlob { tag, raw_len: expected_u32, data: comp };
            }
        }
        let fallback_len = u32::try_from(pixels.0.len()).unwrap_or(0);
        PackedBlob { tag: 0, raw_len: fallback_len, data: (*pixels.0).clone() }
    }

    fn finish(mut self) -> Vec<PackedBlob> {
        let level = self.level;
        if self.jobs.len() > 1 {
            procraft_engine::par::each_part(&mut self.jobs, 1, |part| {
                for job in part {
                    job.out = Some(Self::encode_one(level, &job.pixels, job.raw_len, job.is_rgba));
                }
            });
        } else {
            for job in &mut self.jobs {
                job.out = Some(Self::encode_one(level, &job.pixels, job.raw_len, job.is_rgba));
            }
        }
        self.jobs
            .into_iter()
            .filter_map(|j| j.out)
            .collect()
    }
}

fn pack_history(h: &History, doc: Option<&Document>, packer: &mut BlobPacker) -> Result<History<u32>, String> {
    let area = doc.and_then(|d| usize::try_from(u64::from(d.width()).saturating_mul(u64::from(d.height()))).ok());
    let layer_bytes = area.and_then(|a| a.checked_mul(4));
    let pack_steps = |steps: &[Step], packer: &mut BlobPacker| -> Result<Vec<Step<u32>>, String> {
        let mut out = Vec::with_capacity(steps.len());
        for s in steps {
            let mut px = Vec::with_capacity(s.pixels.len());
            for r in &s.pixels {
                let rw = i64::from(r.rect[2]) - i64::from(r.rect[0]);
                let rh = i64::from(r.rect[3]) - i64::from(r.rect[1]);
                let r_len = if rw > 0 && rh > 0 {
                    usize::try_from(rw.saturating_mul(rh).saturating_mul(4)).ok()
                } else {
                    None
                };
                let id = packer.push(&r.pixels, r_len, true)?;
                px.push(Region { layer: r.layer, rect: r.rect, pixels: id });
            }
            let selection = match &s.selection {
                Some(Selection::Mask(m)) => Some(Selection::Mask(packer.push(m, area, false)?)),
                Some(Selection::Clear) => Some(Selection::Clear),
                None => None,
            };
            out.push(Step {
                made: s.made,
                name: s.name.clone(),
                doc: s.doc.clone(),
                pixels: px,
                selection,
                flip: s.flip.clone(),
                stores: s.stores.clone(),
            });
        }
        Ok(out)
    };
    let undo = pack_steps(&h.undo, packer)?;
    let redo = pack_steps(&h.redo, packer)?;
    let selection = match &h.selection {
        Some(m) => Some(packer.push(m, area, false)?),
        None => None,
    };
    let mut layers = Vec::with_capacity(h.layers.len());
    for (id, p) in &h.layers {
        layers.push((*id, packer.push(p, layer_bytes, true)?));
    }
    Ok(History {
        steps_made: h.steps_made,
        undo,
        redo,
        selection,
        layers,
        stores: h.stores.clone(),
        next_plane: h.next_plane,
    })
}

fn unpack_history(h: History<u32>, blobs: &[Pixels]) -> Result<History, String> {
    let get = |idx: u32| -> Result<Pixels, String> {
        blobs.get(idx as usize).cloned().ok_or_else(|| "history blob out of range".to_owned())
    };
    let unpack_steps = |steps: Vec<Step<u32>>| -> Result<Vec<Step>, String> {
        let mut out = Vec::with_capacity(steps.len());
        for s in steps {
            let mut px = Vec::with_capacity(s.pixels.len());
            for r in s.pixels {
                px.push(Region { layer: r.layer, rect: r.rect, pixels: get(r.pixels)? });
            }
            let selection = match s.selection {
                Some(Selection::Mask(idx)) => Some(Selection::Mask(get(idx)?)),
                Some(Selection::Clear) => Some(Selection::Clear),
                None => None,
            };
            out.push(Step {
                made: s.made,
                name: s.name,
                doc: s.doc,
                pixels: px,
                selection,
                flip: s.flip,
                stores: s.stores,
            });
        }
        Ok(out)
    };
    let undo = unpack_steps(h.undo)?;
    let redo = unpack_steps(h.redo)?;
    let selection = h.selection.map(get).transpose()?;
    let mut layers = Vec::with_capacity(h.layers.len());
    for (id, idx) in h.layers {
        layers.push((id, get(idx)?));
    }
    Ok(History { steps_made: h.steps_made, undo, redo, selection, layers, stores: h.stores, next_plane: h.next_plane })
}

fn encode_pch2(save: &str, history: &ProjectHistory, doc: Option<&Document>, level: u8, flags: u8) -> Result<Vec<u8>, String> {
    let mut packer = BlobPacker::new(level);
    let canvas = pack_history(&history.canvas, doc, &mut packer)?;
    let crop = match &history.crop {
        Some(c) => Some(CropMeta {
            document: c.document.clone(),
            canvas: pack_history(&c.canvas, Some(&c.document), &mut packer)?,
            redo_after: c.redo_after,
        }),
        None => None,
    };
    let meta = WriteMeta { save, version: history.version, canvas, crop, layers: &history.layers };
    let meta_json = serde_json::to_vec(&meta).map_err(|e| e.to_string())?;
    let meta_comp = miniz_oxide::deflate::compress_to_vec_zlib(&meta_json, level);
    let blobs = packer.finish();
    let meta_comp_len = u32::try_from(meta_comp.len()).map_err(|_| "history metadata too large".to_owned())?;
    let blob_count = u32::try_from(blobs.len()).map_err(|_| "too many history blobs".to_owned())?;

    let mut out = Vec::with_capacity(13 + meta_comp.len() + blobs.iter().map(|b| 9 + b.data.len()).sum::<usize>());
    out.extend_from_slice(PCH2_MAGIC);
    out.push(flags);
    out.extend_from_slice(&meta_comp_len.to_le_bytes());
    out.extend_from_slice(&blob_count.to_le_bytes());
    out.extend_from_slice(&meta_comp);
    for b in blobs {
        let comp_len = u32::try_from(b.data.len()).map_err(|_| "history blob too large".to_owned())?;
        out.push(b.tag);
        out.extend_from_slice(&b.raw_len.to_le_bytes());
        out.extend_from_slice(&comp_len.to_le_bytes());
        out.extend_from_slice(&b.data);
    }
    Ok(out)
}

struct ByteCursor<'a> {
    data: &'a [u8],
    at: usize,
}

impl<'a> ByteCursor<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, at: 0 }
    }

    fn take(&mut self, n: usize) -> Option<&'a [u8]> {
        let end = self.at.checked_add(n)?;
        let slice = self.data.get(self.at..end)?;
        self.at = end;
        Some(slice)
    }

    fn u8(&mut self) -> Option<u8> {
        self.take(1)?.first().copied()
    }

    fn u32_le(&mut self) -> Option<u32> {
        let b = self.take(4)?;
        let arr: [u8; 4] = b.try_into().ok()?;
        Some(u32::from_le_bytes(arr))
    }
}

fn decode_pch2(bytes: &[u8], expected_save: Option<&str>) -> Result<(Option<String>, ProjectHistory), String> {
    let mut c = ByteCursor::new(bytes);
    if c.take(4) != Some(PCH2_MAGIC.as_slice()) {
        return Err("invalid history header".to_owned());
    }
    let _flags = c.u8().ok_or_else(|| "truncated history flags".to_owned())?;
    let meta_comp_len = c.u32_le().ok_or_else(|| "truncated history meta length".to_owned())? as usize;
    let blob_count = c.u32_le().ok_or_else(|| "truncated history blob count".to_owned())? as usize;
    if meta_comp_len > (64 << 20) || blob_count > PCH2_MAX_BLOBS {
        return Err("history header out of bounds".to_owned());
    }
    let meta_comp = c.take(meta_comp_len).ok_or_else(|| "truncated history metadata".to_owned())?;
    let meta_json = miniz_oxide::inflate::decompress_to_vec_zlib_with_limit(meta_comp, PCH2_META_LIMIT)
        .map_err(|_| "corrupt history metadata".to_owned())?;
    let meta: ReadMeta = serde_json::from_slice(&meta_json).map_err(|e| e.to_string())?;
    if let Some(want) = expected_save
        && meta.save != want
    {
        return Err("it is from another save".to_owned());
    }
    let mut jobs: Vec<(u8, usize, &[u8], Option<Result<Pixels, String>>)> = Vec::with_capacity(blob_count);
    for _ in 0..blob_count {
        let tag = c.u8().ok_or_else(|| "truncated history blob tag".to_owned())?;
        let raw_len = c.u32_le().ok_or_else(|| "truncated history blob raw length".to_owned())? as usize;
        let comp_len = c.u32_le().ok_or_else(|| "truncated history blob length".to_owned())? as usize;
        if raw_len > PCH2_BLOB_LIMIT || comp_len > PCH2_BLOB_LIMIT {
            return Err("history blob too large".to_owned());
        }
        let comp = c.take(comp_len).ok_or_else(|| "truncated history blob bytes".to_owned())?;
        jobs.push((tag, raw_len, comp, None));
    }
    let decode_one = |tag: u8, raw_len: usize, comp: &[u8]| -> Result<Pixels, String> {
        match tag {
            0 => Ok(Pixels(Arc::new(comp.to_vec()))),
            1 => {
                let raw = miniz_oxide::inflate::decompress_to_vec_zlib_with_limit(comp, raw_len.max(1))
                    .map_err(|_| "corrupt history mask blob".to_owned())?;
                if raw.len() != raw_len {
                    return Err("history mask blob length mismatch".to_owned());
                }
                Ok(Pixels::pack(&raw))
            }
            2 => {
                let encoded = miniz_oxide::inflate::decompress_to_vec_zlib_with_limit(comp, raw_len.max(1))
                    .map_err(|_| "corrupt history pixel blob".to_owned())?;
                if encoded.len() != raw_len {
                    return Err("history pixel blob length mismatch".to_owned());
                }
                let raw = rgba_delta_decode(&encoded).ok_or_else(|| "invalid history delta blob".to_owned())?;
                Ok(Pixels::pack(&raw))
            }
            _ => Err("unknown history blob tag".to_owned()),
        }
    };
    if jobs.len() > 1 {
        procraft_engine::par::each_part(&mut jobs, 1, |part| {
            for (tag, raw_len, comp, slot) in part {
                *slot = Some(decode_one(*tag, *raw_len, comp));
            }
        });
    } else {
        for (tag, raw_len, comp, slot) in &mut jobs {
            *slot = Some(decode_one(*tag, *raw_len, comp));
        }
    }
    let mut blobs = Vec::with_capacity(blob_count);
    for (_, _, _, slot) in jobs {
        blobs.push(slot.ok_or_else(|| "missing decoded history blob".to_owned())??);
    }
    let canvas = unpack_history(meta.canvas, &blobs)?;
    let crop = match meta.crop {
        Some(cm) => Some(CropHistory {
            document: cm.document,
            canvas: unpack_history(cm.canvas, &blobs)?,
            redo_after: cm.redo_after,
        }),
        None => None,
    };
    Ok((Some(meta.save), ProjectHistory { version: meta.version, canvas, crop, layers: meta.layers }))
}

/// Reads either compact `PCH2` binary history or legacy plain-JSON `history.json`.
pub(super) fn read_bytes(bytes: &[u8]) -> Result<(Option<String>, ProjectHistory), String> {
    read_bytes_for(bytes, None)
}

fn read_bytes_for(bytes: &[u8], expected_save: Option<&str>) -> Result<(Option<String>, ProjectHistory), String> {
    if bytes.starts_with(PCH2_MAGIC) {
        return decode_pch2(bytes, expected_save);
    }
    let file: ReadFileOptSave = serde_json::from_slice(bytes).map_err(|e| e.to_string())?;
    if let Some(want) = expected_save
        && file.save.as_deref() != Some(want)
    {
        return Err("it is from another save".to_owned());
    }
    Ok((file.save, file.history))
}

/// Writes `history` whole into `path` as compact binary `PCH2`, as saved with `save`.
pub(super) fn write_with_doc(
    path: &Path,
    save: &str,
    history: &ProjectHistory,
    doc: Option<&Document>,
) -> Result<(), MobileError> {
    let encoded = encode_pch2(save, history, doc, 6, 0)
        .map_err(|e| file_error(crate::message!("writing undo history"), e))?;
    crate::storage::write(path, encoded).map_err(|e| file_error(crate::message!("writing undo history"), e))
}

/// Writes `history` whole into `path`, as saved with the artwork file naming `save`.
#[allow(dead_code)]
pub(super) fn write(path: &Path, save: &str, history: &ProjectHistory) -> Result<(), MobileError> {
    write_with_doc(path, save, history, None)
}

/// The undo history saved in `dir` with the artwork file naming `save`. None if it is missing,
/// damaged or from another save, which leaves one line in the log: the artwork opens without it.
pub(crate) fn read(dir: &Path, save: &str) -> Option<ProjectHistory> {
    let t0 = std::time::Instant::now();
    let read = || -> Result<ProjectHistory, String> {
        let bytes = fs::read(dir.join(FILE)).map_err(|e| e.to_string())?;
        let is_pch2 = bytes.starts_with(PCH2_MAGIC);
        let (_, history) = read_bytes_for(&bytes, Some(save))?;
        log::info!(
            "open_perf: read_history pch2={is_pch2} bytes={} in {:?}",
            bytes.len(),
            t0.elapsed()
        );
        Ok(history)
    };
    read().inspect_err(|e| log::warn!("opening without undo history: {e}")).ok()
}

/// Losslessly re-packs an existing `history.json` into max-compressed `PCH2` (level 9) if smaller.
/// Preserves the exact `save` identifier so `artwork.json` needs no rewrite.
pub(super) fn optimize_file(dir: &Path, doc: Option<&Document>) -> u64 {
    let path = dir.join(FILE);
    let Ok(bytes) = fs::read(&path) else { return 0 };
    if bytes.starts_with(PCH2_MAGIC) && bytes.get(4) == Some(&PCH2_FLAG_OPT) {
        return 0;
    }
    let old_len = bytes.len() as u64;
    let Ok((Some(save), history)) = read_bytes(&bytes) else { return 0 };
    let Ok(packed) = encode_pch2(&save, &history, doc, 9, PCH2_FLAG_OPT) else { return 0 };
    let new_len = packed.len() as u64;
    if new_len >= old_len {
        return 0;
    }
    let tmp = path.with_extension("opt.tmp");
    if crate::storage::write(&tmp, &packed).is_ok() && fs::rename(&tmp, &path).is_ok() {
        return old_len - new_len;
    }
    let _ = fs::remove_file(&tmp);
    0
}

#[derive(Clone, Deserialize, Serialize)]
pub(crate) struct ProjectHistory {
    version: u32,
    canvas: History,
    pub(crate) crop: Option<CropHistory>,
    layers: Vec<(LayerId, u64)>,
}

#[derive(Clone, Deserialize, Serialize)]
pub(crate) struct CropHistory {
    document: Box<Document>,
    canvas: History,
    pub(crate) redo_after: Option<u64>,
}

impl ProjectHistory {
    pub(crate) fn steps_made(&self) -> u64 {
        self.canvas.steps_made
    }
}

pub(super) enum Capture {
    Opened(Arc<ProjectHistory>),
    Reading(Box<HistoryReads>),
}

pub(super) struct HistoryReads {
    canvas: PendingHistory,
    crop: Option<CropCapture>,
}

pub(super) enum CropCapture {
    Opened(CropHistory),
    Reading(Box<Document>, PendingHistory, Option<u64>),
}

impl Capture {
    /// The hashes are from the same save as the history. A save interrupted while replacing
    /// layer files can leave a different picture beside the old artwork.json.
    pub(super) fn finish(self, layers: Vec<(LayerId, u64)>) -> Result<ProjectHistory, MobileError> {
        match self {
            Self::Opened(history) => Ok(Arc::unwrap_or_clone(history)),
            Self::Reading(reads) => {
                let HistoryReads { canvas, crop } = *reads;
                let read = |history: PendingHistory| {
                    history.finish().map_err(|e| file_error(crate::message!("reading undo history"), e))
                };
                let crop = match crop {
                    Some(CropCapture::Opened(crop)) => Some(crop),
                    Some(CropCapture::Reading(document, canvas, redo_after)) => {
                        Some(CropHistory { document, canvas: read(canvas)?, redo_after })
                    }
                    None => None,
                };
                Ok(ProjectHistory { version: VERSION, canvas: read(canvas)?, crop, layers })
            }
        }
    }
}

impl State {
    pub(super) fn capture_history(&self) -> Result<Option<Capture>, MobileError> {
        let (Some(canvas), Some(gpu)) = (self.canvas.as_deref(), self.gpu.as_ref()) else {
            return Ok(self.opened_history.clone().map(Capture::Opened));
        };
        if !self.idle() || self.scene.is_some() {
            return Ok(None);
        }
        let read = |canvas: &Canvas, doc: &Document, whole| {
            canvas.start_history(gpu, doc, whole).map_err(|e| file_error(crate::message!("reading undo history"), e))
        };
        let crop = if let Some((canvas, doc)) = &self.crop_undo {
            Some(CropCapture::Reading(Box::new(doc.clone()), read(canvas, doc, true)?, None))
        } else if let Some((canvas, doc, steps)) =
            self.crop_redo.as_ref().filter(|(_, _, after)| canvas.steps_made() == *after)
        {
            Some(CropCapture::Reading(Box::new(doc.clone()), read(canvas, doc, true)?, Some(*steps)))
        } else {
            self.opened_crop
                .as_ref()
                .filter(|c| c.redo_after.is_none_or(|after| canvas.steps_made() == after))
                .cloned()
                .map(CropCapture::Opened)
        };
        if crop.is_none() && !canvas.can_undo() && !canvas.can_redo() {
            return Ok(None);
        }
        Ok(Some(Capture::Reading(Box::new(HistoryReads { canvas: read(canvas, &self.doc, false)?, crop }))))
    }

    pub(crate) fn restore_opened_history(&mut self, hashes: &HashMap<LayerId, u64>) -> bool {
        let Some(history) = self.opened_history.take() else { return false };
        if history.version != VERSION || history.layers.iter().any(|(id, hash)| hashes.get(id) != Some(hash)) {
            log::warn!("undo history does not match the saved layers");
            return false;
        }
        let (Some(canvas), Some(gpu)) = (self.canvas.as_deref_mut(), self.gpu.as_ref()) else { return false };
        let history = Arc::unwrap_or_clone(history);
        if let Err(e) = canvas.restore_history(gpu, history.canvas) {
            log::warn!("opening undo history: {e}");
            return false;
        }
        self.opened_crop = history.crop;
        self.pending_stores.clear();
        self.sync_selection();
        true
    }

    /// The other side of a crop stays compressed until it is needed.
    pub(crate) fn load_opened_crop(&mut self, undo: bool) -> bool {
        let Some(saved) = self.opened_crop.as_ref().filter(|c| c.redo_after.is_none() == undo) else {
            return true;
        };
        let Some(gpu) = self.gpu.as_ref() else { return false };
        let doc = (*saved.document).clone().repaired();
        let made = Canvas::unfilled(gpu, &doc).and_then(|mut canvas| {
            if let Some(current) = &self.canvas {
                canvas.set_resident_budget(current.resident_budget());
            }
            canvas.restore_history(gpu, saved.canvas.clone())?;
            canvas.fill_rest(gpu, &doc);
            Ok(Box::new(canvas))
        });
        match made {
            Ok(canvas) => {
                if let Some(after) = saved.redo_after {
                    self.crop_redo = Some((canvas, doc, after));
                } else {
                    self.crop_undo = Some((canvas, doc));
                }
                self.opened_crop = None;
                true
            }
            Err(e) => {
                log::warn!("opening crop history: {e}");
                false
            }
        }
    }
}
