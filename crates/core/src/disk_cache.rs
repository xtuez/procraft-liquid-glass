use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{LazyLock, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

use procraft_engine::document::LayerId;

static ENABLED: AtomicBool = AtomicBool::new(true);
static MAX_BYTES: AtomicU64 = AtomicU64::new(2 * 1024 * 1024 * 1024); // default 2 GB
static CACHED_USAGE_BYTES: AtomicU64 = AtomicU64::new(0);
static ROOT: Mutex<Option<PathBuf>> = Mutex::new(None);
static TMP_SEQ: AtomicU64 = AtomicU64::new(0);
static LAST_TOUCH: LazyLock<Mutex<HashMap<PathBuf, u64>>> = LazyLock::new(|| Mutex::new(HashMap::new()));

const MAGIC_V2: &[u8; 4] = b"PCL2";
const HEADER_V2_LEN: usize = 40;

#[uniffi::export]
pub fn configure_disk_cache(dir: String, max_bytes: u64, enabled: bool) {
    ENABLED.store(enabled, Ordering::Relaxed);
    MAX_BYTES.store(max_bytes, Ordering::Relaxed);
    let path = PathBuf::from(dir);
    let _ = fs::create_dir_all(&path);
    if let Ok(mut guard) = ROOT.lock() {
        *guard = Some(path);
    }
    if max_bytes > 0 {
        std::thread::spawn(evict_if_needed);
    }
}

#[uniffi::export]
pub fn disk_cache_usage_bytes() -> u64 {
    let Some(root) = root_dir() else { return 0 };
    let used = folder_size(&root);
    CACHED_USAGE_BYTES.store(used, Ordering::Relaxed);
    used
}

#[uniffi::export]
pub fn disk_cache_usage_cached() -> u64 {
    CACHED_USAGE_BYTES.load(Ordering::Relaxed)
}

#[uniffi::export]
pub fn clear_disk_cache() {
    let Some(root) = root_dir() else { return };
    if let Ok(entries) = fs::read_dir(&root) {
        for e in entries.flatten() {
            let p = e.path();
            if p.is_dir() {
                let _ = fs::remove_dir_all(&p);
            } else {
                let _ = fs::remove_file(&p);
            }
        }
    }
    if let Ok(mut map) = LAST_TOUCH.lock() {
        map.clear();
    }
    if let Ok(mut ram) = RAM_LAYERS.lock() {
        ram.clear();
    }
    if let Ok(mut ram) = RAM_COMPOSITES.lock() {
        ram.clear();
    }
    CACHED_USAGE_BYTES.store(0, Ordering::Relaxed);
}

fn root_dir() -> Option<PathBuf> {
    ROOT.lock().ok().and_then(|g| g.clone())
}

pub(crate) fn is_enabled() -> bool {
    is_active()
}

fn is_active() -> bool {
    ENABLED.load(Ordering::Relaxed) && MAX_BYTES.load(Ordering::Relaxed) > 0 && root_dir().is_some()
}

fn artwork_key(dir: &Path) -> String {
    let s = dir.to_string_lossy();
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for b in s.as_bytes() {
        h ^= u64::from(*b);
        h = h.wrapping_mul(0x1000_0000_01b3);
    }
    format!("{h:016x}")
}

fn entry_dir(artwork_dir: &Path) -> Option<PathBuf> {
    let root = root_dir()?;
    Some(root.join(artwork_key(artwork_dir)))
}

fn layer_cache_path(artwork_dir: &Path, id: LayerId) -> Option<PathBuf> {
    Some(entry_dir(artwork_dir)?.join(format!("{}.pcl2", id.0)))
}

fn legacy_raw_path(artwork_dir: &Path, id: LayerId) -> Option<PathBuf> {
    Some(entry_dir(artwork_dir)?.join(format!("{}.raw", id.0)))
}

fn now_secs() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

fn touch_entry_throttled(artwork_dir: &Path) {
    let Some(d) = entry_dir(artwork_dir) else { return };
    let now = now_secs();
    if let Ok(mut map) = LAST_TOUCH.lock() {
        if map.get(&d).is_some_and(|&prev| now.saturating_sub(prev) < 60) {
            return;
        }
        map.insert(d.clone(), now);
    }
    let _ = fs::create_dir_all(&d);
    let _ = fs::write(d.join(".atime"), now.to_string());
}

fn file_stamp(path: &Path) -> Option<(u64, u64, u32)> {
    let meta = fs::metadata(path).ok()?;
    let dur = meta.modified().ok()?.duration_since(UNIX_EPOCH).ok()?;
    Some((meta.len(), dur.as_secs(), dur.subsec_nanos()))
}

pub(crate) fn write_layer(
    artwork_dir: &Path,
    id: LayerId,
    width: u32,
    height: u32,
    hash: u64,
    rgba: &[u8],
    source_path: Option<&Path>,
) {
    if !is_active() {
        return;
    }
    let expected = (width as usize).saturating_mul(height as usize).saturating_mul(4);
    if rgba.len() != expected {
        return;
    }
    let ready = procraft_gpu::ReadyToPark::of(rgba, width, height);
    write_layer_ready(artwork_dir, id, width, height, hash, source_path, &ready);
}

pub(crate) fn refresh_layer_if_cached(
    artwork_dir: &Path,
    id: LayerId,
    width: u32,
    height: u32,
    hash: u64,
    rgba: &[u8],
    source_path: &Path,
) {
    if !is_active() {
        return;
    }
    if layer_cache_path(artwork_dir, id).is_some_and(|p| p.is_file()) {
        write_layer(artwork_dir, id, width, height, hash, rgba, Some(source_path));
    }
}

struct PendingCacheWrite {
    artwork_dir: PathBuf,
    path: PathBuf,
    id: LayerId,
    width: u32,
    height: u32,
    hash: u64,
    source_path: Option<PathBuf>,
    payload: Vec<u8>,
}

static CACHE_WRITER: LazyLock<std::sync::mpsc::SyncSender<PendingCacheWrite>> = LazyLock::new(|| {
    let (tx, rx) = std::sync::mpsc::sync_channel::<PendingCacheWrite>(128);
    std::thread::spawn(move || {
        while let Ok(job) = rx.recv() {
            if let Some(parent) = job.path.parent() {
                let _ = fs::create_dir_all(parent);
            }
            let (src_len, src_secs, src_nanos) = job.source_path.as_deref().and_then(file_stamp).unwrap_or((0, 0, 0));
            let mut buf = Vec::with_capacity(HEADER_V2_LEN + job.payload.len());
            buf.extend_from_slice(MAGIC_V2);
            buf.extend_from_slice(&job.width.to_le_bytes());
            buf.extend_from_slice(&job.height.to_le_bytes());
            buf.extend_from_slice(&job.hash.to_le_bytes());
            buf.extend_from_slice(&src_len.to_le_bytes());
            buf.extend_from_slice(&src_secs.to_le_bytes());
            buf.extend_from_slice(&src_nanos.to_le_bytes());
            buf.extend_from_slice(&job.payload);

            let seq = TMP_SEQ.fetch_add(1, Ordering::Relaxed);
            let tmp = job.path.with_extension(format!("{seq}.tmp"));
            if fs::write(&tmp, &buf).is_ok() {
                if fs::rename(&tmp, &job.path).is_ok() {
                    if let Some(old_raw) = legacy_raw_path(&job.artwork_dir, job.id) {
                        let _ = fs::remove_file(old_raw);
                    }
                    touch_entry_throttled(&job.artwork_dir);
                } else {
                    let _ = fs::remove_file(&tmp);
                }
            }
        }
    });
    tx
});

pub(crate) fn write_layer_ready(
    artwork_dir: &Path,
    id: LayerId,
    width: u32,
    height: u32,
    hash: u64,
    source_path: Option<&Path>,
    ready: &procraft_gpu::ReadyToPark,
) {
    if !is_active() {
        return;
    }
    if let Ok(mut ram) = RAM_LAYERS.lock() {
        let stamp = source_path.and_then(file_stamp).unwrap_or((0, 0, 0));
        ram.put(artwork_dir, id, width, height, hash, stamp, ready.clone());
    }
    let Some(path) = layer_cache_path(artwork_dir, id) else { return };
    let payload = ready.encode_cache();
    let _ = CACHE_WRITER.try_send(PendingCacheWrite {
        artwork_dir: artwork_dir.to_path_buf(),
        path,
        id,
        width,
        height,
        hash,
        source_path: source_path.map(Path::to_path_buf),
        payload,
    });
}

pub(crate) fn read_layer_ready(
    artwork_dir: &Path,
    id: LayerId,
    width: u32,
    height: u32,
    source_path: &Path,
) -> Option<(u64, procraft_gpu::ReadyToPark)> {
    let cur_stamp = file_stamp(source_path).unwrap_or((0, 0, 0));
    if let Ok(mut ram) = RAM_LAYERS.lock()
        && let Some(hit) = ram.get(artwork_dir, id, width, height, cur_stamp)
    {
        return Some(hit);
    }
    if !is_active() {
        return None;
    }
    let path = layer_cache_path(artwork_dir, id)?;
    let bytes = fs::read(&path).ok()?;
    if bytes.len() < HEADER_V2_LEN || &bytes[0..4] != MAGIC_V2 {
        return None;
    }
    let w = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
    let h = u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]);
    if w != width || h != height {
        return None;
    }
    let hash = u64::from_le_bytes([
        bytes[12], bytes[13], bytes[14], bytes[15], bytes[16], bytes[17], bytes[18], bytes[19],
    ]);
    let src_len = u64::from_le_bytes([
        bytes[20], bytes[21], bytes[22], bytes[23], bytes[24], bytes[25], bytes[26], bytes[27],
    ]);
    let src_secs = u64::from_le_bytes([
        bytes[28], bytes[29], bytes[30], bytes[31], bytes[32], bytes[33], bytes[34], bytes[35],
    ]);
    let src_nanos = u32::from_le_bytes([bytes[36], bytes[37], bytes[38], bytes[39]]);
    if src_len != 0 {
        let (cur_len, cur_secs, cur_nanos) = file_stamp(source_path)?;
        if cur_len != src_len || cur_secs != src_secs || cur_nanos != src_nanos {
            return None;
        }
    }
    let ready = procraft_gpu::ReadyToPark::decode_cache(&bytes[HEADER_V2_LEN..], width, height)?;
    if let Ok(mut ram) = RAM_LAYERS.lock() {
        ram.put(artwork_dir, id, width, height, hash, cur_stamp, ready.clone());
    }
    touch_entry_throttled(artwork_dir);
    Some((hash, ready))
}

pub(crate) fn write_preview(artwork_dir: &Path, bytes: &[u8], is_png: bool) {
    if !is_active() || bytes.is_empty() {
        return;
    }
    let Some(dir) = entry_dir(artwork_dir) else { return };
    let _ = fs::create_dir_all(&dir);
    let (target_name, other_name) = if is_png { ("preview.png", "preview.jpg") } else { ("preview.jpg", "preview.png") };
    let target = dir.join(target_name);
    let seq = TMP_SEQ.fetch_add(1, Ordering::Relaxed);
    let tmp = dir.join(format!("{target_name}.{seq}.tmp"));
    if fs::write(&tmp, bytes).is_ok() {
        if fs::rename(&tmp, &target).is_ok() {
            let _ = fs::remove_file(dir.join(other_name));
            touch_entry_throttled(artwork_dir);
        } else {
            let _ = fs::remove_file(&tmp);
        }
    }
}

pub(crate) fn evict_if_needed() {
    let Some(root) = root_dir() else { return };
    let limit = MAX_BYTES.load(Ordering::Relaxed);
    let Ok(entries) = fs::read_dir(&root) else { return };
    let mut items: Vec<(u64, u64, PathBuf)> = Vec::new();
    let mut total: u64 = 0;
    for e in entries.flatten() {
        let p = e.path();
        if !p.is_dir() {
            continue;
        }
        let size = folder_size(&p);
        total = total.saturating_add(size);
        let atime = fs::read_to_string(p.join(".atime"))
            .ok()
            .and_then(|s| s.trim().parse::<u64>().ok())
            .unwrap_or(0);
        items.push((atime, size, p));
    }
    if total <= limit {
        return;
    }
    items.sort_by_key(|(atime, _, _)| *atime);
    for (_, size, p) in items {
        if total <= limit {
            break;
        }
        if fs::remove_dir_all(&p).is_ok() {
            total = total.saturating_sub(size);
        }
    }
}

fn folder_size(dir: &Path) -> u64 {
    let Ok(entries) = fs::read_dir(dir) else { return 0 };
    let mut sum: u64 = 0;
    for e in entries.flatten() {
        let p = e.path();
        if p.is_dir() {
            sum = sum.saturating_add(folder_size(&p));
        } else if let Ok(m) = e.metadata() {
            sum = sum.saturating_add(m.len());
        }
    }
    sum
}


const RAM_LAYER_BUDGET: usize = 192 * 1024 * 1024;
const RAM_COMPOSITE_BUDGET: usize = 64 * 1024 * 1024;
const MAGIC_COMP: &[u8; 4] = b"PCC1";

struct RamLayerEntry {
    width: u32,
    height: u32,
    hash: u64,
    stamp: (u64, u64, u32),
    bytes: usize,
    tick: u64,
    ready: procraft_gpu::ReadyToPark,
}

struct RamLayerLru {
    tick: u64,
    total_bytes: usize,
    map: HashMap<(PathBuf, u64), RamLayerEntry>,
}

impl RamLayerLru {
    fn new() -> Self {
        Self { tick: 0, total_bytes: 0, map: HashMap::new() }
    }
    fn get(&mut self, dir: &Path, id: LayerId, w: u32, h: u32, stamp: (u64, u64, u32)) -> Option<(u64, procraft_gpu::ReadyToPark)> {
        let key = (dir.to_path_buf(), id.0);
        let e = self.map.get_mut(&key)?;
        if e.width != w || e.height != h || (e.stamp.0 != 0 && stamp.0 != 0 && e.stamp != stamp) {
            return None;
        }
        self.tick = self.tick.wrapping_add(1);
        e.tick = self.tick;
        Some((e.hash, e.ready.clone()))
    }
    fn put(&mut self, dir: &Path, id: LayerId, w: u32, h: u32, hash: u64, stamp: (u64, u64, u32), ready: procraft_gpu::ReadyToPark) {
        let bytes = ready.bytes().max(4096);
        if bytes > RAM_LAYER_BUDGET / 2 {
            return;
        }
        let key = (dir.to_path_buf(), id.0);
        if let Some(old) = self.map.remove(&key) {
            self.total_bytes = self.total_bytes.saturating_sub(old.bytes);
        }
        while self.total_bytes.saturating_add(bytes) > RAM_LAYER_BUDGET && !self.map.is_empty() {
            if let Some(oldest) = self.map.iter().min_by_key(|(_, v)| v.tick).map(|(k, _)| k.clone()) {
                if let Some(rem) = self.map.remove(&oldest) {
                    self.total_bytes = self.total_bytes.saturating_sub(rem.bytes);
                }
            } else {
                break;
            }
        }
        self.tick = self.tick.wrapping_add(1);
        self.total_bytes = self.total_bytes.saturating_add(bytes);
        self.map.insert(key, RamLayerEntry { width: w, height: h, hash, stamp, bytes, tick: self.tick, ready });
    }
    fn clear(&mut self) {
        self.map.clear();
        self.total_bytes = 0;
    }
}

struct RamCompEntry {
    stamp: (u64, u64, u32),
    bytes: usize,
    tick: u64,
    snap: procraft_gpu::CompositeSnapshot,
}

struct RamCompLru {
    tick: u64,
    total_bytes: usize,
    map: HashMap<PathBuf, RamCompEntry>,
}

impl RamCompLru {
    fn new() -> Self {
        Self { tick: 0, total_bytes: 0, map: HashMap::new() }
    }
    fn get(&mut self, dir: &Path, w: u32, h: u32, stamp: (u64, u64, u32)) -> Option<procraft_gpu::CompositeSnapshot> {
        let e = self.map.get_mut(dir)?;
        if e.snap.width != w || e.snap.height != h || e.stamp != stamp {
            return None;
        }
        self.tick = self.tick.wrapping_add(1);
        e.tick = self.tick;
        Some(e.snap.clone())
    }
    fn put(&mut self, dir: &Path, stamp: (u64, u64, u32), snap: procraft_gpu::CompositeSnapshot) {
        let bytes = snap.below_lz4.len().saturating_add(snap.above_lz4.len()).max(4096);
        if bytes > RAM_COMPOSITE_BUDGET {
            return;
        }
        if let Some(old) = self.map.remove(dir) {
            self.total_bytes = self.total_bytes.saturating_sub(old.bytes);
        }
        while self.total_bytes.saturating_add(bytes) > RAM_COMPOSITE_BUDGET && !self.map.is_empty() {
            if let Some(oldest) = self.map.iter().min_by_key(|(_, v)| v.tick).map(|(k, _)| k.clone()) {
                if let Some(rem) = self.map.remove(&oldest) {
                    self.total_bytes = self.total_bytes.saturating_sub(rem.bytes);
                }
            } else {
                break;
            }
        }
        self.tick = self.tick.wrapping_add(1);
        self.total_bytes = self.total_bytes.saturating_add(bytes);
        self.map.insert(dir.to_path_buf(), RamCompEntry { stamp, bytes, tick: self.tick, snap });
    }
    fn clear(&mut self) {
        self.map.clear();
        self.total_bytes = 0;
    }
}

static RAM_LAYERS: LazyLock<Mutex<RamLayerLru>> = LazyLock::new(|| Mutex::new(RamLayerLru::new()));
static RAM_COMPOSITES: LazyLock<Mutex<RamCompLru>> = LazyLock::new(|| Mutex::new(RamCompLru::new()));

fn composite_cache_path(artwork_dir: &Path) -> Option<PathBuf> {
    Some(entry_dir(artwork_dir)?.join("composite.pcc1"))
}

pub(crate) fn write_composite(artwork_dir: &Path, snap: procraft_gpu::CompositeSnapshot) {
    let Some(stamp) = file_stamp(&artwork_dir.join("artwork.json")) else {
        log::warn!("open_perf: write_composite no artwork.json stamp");
        return;
    };
    if let Ok(mut ram) = RAM_COMPOSITES.lock() {
        ram.put(artwork_dir, stamp, snap.clone());
    }
    if !is_active() {
        return;
    }
    let Some(path) = composite_cache_path(artwork_dir) else { return };
    let dir_owned = artwork_dir.to_path_buf();
    std::thread::spawn(move || {
        if let Some(parent) = path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let mut buf = Vec::with_capacity(64 + snap.below_items.len() * 8 + snap.above_items.len() * 8 + snap.below_lz4.len() + snap.above_lz4.len());
        buf.extend_from_slice(MAGIC_COMP);
        buf.extend_from_slice(&snap.width.to_le_bytes());
        buf.extend_from_slice(&snap.height.to_le_bytes());
        buf.extend_from_slice(&stamp.0.to_le_bytes());
        buf.extend_from_slice(&stamp.1.to_le_bytes());
        buf.extend_from_slice(&stamp.2.to_le_bytes());
        buf.extend_from_slice(&snap.below_key.to_le_bytes());
        buf.extend_from_slice(&snap.above_key.to_le_bytes());
        buf.extend_from_slice(&(snap.below_items.len() as u32).to_le_bytes());
        for id in &snap.below_items {
            buf.extend_from_slice(&id.0.to_le_bytes());
        }
        buf.extend_from_slice(&(snap.above_items.len() as u32).to_le_bytes());
        for id in &snap.above_items {
            buf.extend_from_slice(&id.0.to_le_bytes());
        }
        buf.extend_from_slice(&(snap.below_lz4.len() as u32).to_le_bytes());
        buf.extend_from_slice(&snap.below_lz4);
        buf.extend_from_slice(&(snap.above_lz4.len() as u32).to_le_bytes());
        buf.extend_from_slice(&snap.above_lz4);
        let seq = TMP_SEQ.fetch_add(1, Ordering::Relaxed);
        let tmp = path.with_extension(format!("{seq}.tmp"));
        if fs::write(&tmp, &buf).is_ok() {
            if fs::rename(&tmp, &path).is_ok() {
                touch_entry_throttled(&dir_owned);
            } else {
                let _ = fs::remove_file(&tmp);
            }
        }
    });
}

/// Restamps the cached full composite snapshot in RAM (and rewrites the file header asynchronously)
/// when `artwork.json` changed metadata (e.g. `tracked_ms`) without changing any rendered layer.
pub(crate) fn refresh_composite_stamp_if_matches(
    artwork_dir: &Path,
    width: u32,
    height: u32,
    below_key: u64,
    below_items: &[LayerId],
) -> bool {
    let Some(new_stamp) = file_stamp(&artwork_dir.join("artwork.json")) else {
        return false;
    };
    let disk_ok = !is_active() || composite_cache_path(artwork_dir).is_some_and(|p| p.is_file());
    let result = if let Ok(mut ram) = RAM_COMPOSITES.lock() {
        let next_tick = ram.tick.wrapping_add(1);
        let matched = if let Some(e) = ram.map.get_mut(artwork_dir)
            && e.snap.width == width
            && e.snap.height == height
            && e.snap.above_items.is_empty()
            && e.snap.below_key == below_key
            && e.snap.below_items.as_slice() == below_items
        {
            let same_stamp = e.stamp == new_stamp;
            e.tick = next_tick;
            if !same_stamp {
                e.stamp = new_stamp;
            }
            let snap_opt = (!same_stamp || !disk_ok).then(|| e.snap.clone());
            Some(snap_opt)
        } else {
            None
        };
        if matched.is_some() {
            ram.tick = next_tick;
        }
        matched
    } else {
        None
    };
    let Some(snap_opt) = result else {
        return false;
    };
    if let Some(snap) = snap_opt {
        write_composite(artwork_dir, snap);
    }
    true
}

pub(crate) fn has_fresh_composite(artwork_dir: &Path, width: u32, height: u32) -> bool {
    let Some(stamp) = file_stamp(&artwork_dir.join("artwork.json")) else { return false };
    let ram_ok = RAM_COMPOSITES
        .lock()
        .ok()
        .and_then(|mut ram| ram.get(artwork_dir, width, height, stamp))
        .is_some();
    if !ram_ok {
        return false;
    }
    if !is_active() {
        return true;
    }
    composite_cache_path(artwork_dir).is_some_and(|p| p.is_file())
}

pub(crate) fn read_composite(artwork_dir: &Path, width: u32, height: u32) -> Option<procraft_gpu::CompositeSnapshot> {
    let Some(stamp) = file_stamp(&artwork_dir.join("artwork.json")) else {
        log::info!("open_perf: read_composite miss (no artwork.json stamp)");
        return None;
    };
    if let Ok(mut ram) = RAM_COMPOSITES.lock()
        && let Some(hit) = ram.get(artwork_dir, width, height, stamp)
    {
        log::info!("open_perf: read_composite RAM HIT");
        return Some(hit);
    }
    if !is_active() {
        log::info!("open_perf: read_composite miss (disk cache inactive)");
        return None;
    }
    let path = composite_cache_path(artwork_dir)?;
    let Ok(b) = fs::read(&path) else {
        log::info!("open_perf: read_composite miss (no composite.pcc1 file)");
        return None;
    };
    if b.len() < 56 || &b[0..4] != MAGIC_COMP {
        return None;
    }
    let mut at = 4usize;
    let take_u32 = |at: &mut usize| -> Option<u32> {
        let s = b.get(*at..*at + 4)?;
        *at += 4;
        Some(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
    };
    let take_u64 = |at: &mut usize| -> Option<u64> {
        let s = b.get(*at..*at + 8)?;
        *at += 8;
        Some(u64::from_le_bytes([s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7]]))
    };
    let w = take_u32(&mut at)?;
    let h = take_u32(&mut at)?;
    if w != width || h != height {
        return None;
    }
    let s_len = take_u64(&mut at)?;
    let s_secs = take_u64(&mut at)?;
    let s_nanos = take_u32(&mut at)?;
    if (s_len, s_secs, s_nanos) != stamp {
        log::info!("open_perf: read_composite miss (stamp mismatch saved={s_len}:{s_secs}:{s_nanos} cur={}:{}:{})", stamp.0, stamp.1, stamp.2);
        return None;
    }
    let below_key = take_u64(&mut at)?;
    let above_key = take_u64(&mut at)?;
    let bn = take_u32(&mut at)? as usize;
    let mut below_items = Vec::with_capacity(bn);
    for _ in 0..bn {
        below_items.push(LayerId(take_u64(&mut at)?));
    }
    let an = take_u32(&mut at)? as usize;
    let mut above_items = Vec::with_capacity(an);
    for _ in 0..an {
        above_items.push(LayerId(take_u64(&mut at)?));
    }
    let bl = take_u32(&mut at)? as usize;
    let below_lz4: std::sync::Arc<[u8]> = std::sync::Arc::from(b.get(at..at + bl)?);
    at += bl;
    let al = take_u32(&mut at)? as usize;
    let above_lz4: std::sync::Arc<[u8]> = std::sync::Arc::from(b.get(at..at + al)?);
    let snap = procraft_gpu::CompositeSnapshot { width: w, height: h, below_key, above_key, below_items, above_items, below_lz4, above_lz4 };
    if let Ok(mut ram) = RAM_COMPOSITES.lock() {
        ram.put(artwork_dir, stamp, snap.clone());
    }
    touch_entry_throttled(artwork_dir);
    Some(snap)
}
#[derive(Clone, Debug, uniffi::Record)]
pub struct RustProjectStorage {
    pub dir: String,
    pub artwork_bytes: u64,
    pub timelapse_bytes: u64,
    pub cache_bytes: u64,
    pub cache_paths: Vec<String>,
}

fn dir_files_and_bytes(dir: &Path) -> (u64, Vec<String>) {
    let Ok(entries) = fs::read_dir(dir) else { return (0, Vec::new()) };
    let mut sum: u64 = 0;
    let mut files = Vec::new();
    for e in entries.flatten() {
        let p = e.path();
        if let Ok(m) = e.metadata() {
            if m.is_file() {
                sum = sum.saturating_add(m.len());
                files.push(p.to_string_lossy().into_owned());
            } else if m.is_dir() {
                let (sub_b, sub_f) = dir_files_and_bytes(&p);
                sum = sum.saturating_add(sub_b);
                files.extend(sub_f);
            }
        }
    }
    (sum, files)
}

/// Pure-Rust parallel-friendly native storage scanner: single pass over disk_cache_dir + fast native
/// directory traversal for every artwork (replaces heavy JVM File.listFiles recursion).
#[uniffi::export]
pub fn scan_projects_storage(artwork_dirs: Vec<String>, disk_cache_dir: String) -> Vec<RustProjectStorage> {
    let cache_root = Path::new(&disk_cache_dir);
    let mut cache_by_subdir: HashMap<String, (u64, Vec<String>)> = HashMap::new();
    let mut loose_cache_files: Vec<(String, String, u64)> = Vec::new();
    let mut total_cache_bytes: u64 = 0;

    if let Ok(entries) = fs::read_dir(cache_root) {
        for e in entries.flatten() {
            let p = e.path();
            if let Ok(m) = e.metadata() {
                if m.is_dir() {
                    let (b, fs_list) = dir_files_and_bytes(&p);
                    total_cache_bytes = total_cache_bytes.saturating_add(b);
                    if let Some(name) = p.file_name().and_then(|n| n.to_str()) {
                        cache_by_subdir.insert(name.to_owned(), (b, fs_list));
                    }
                } else if m.is_file() {
                    let len = m.len();
                    total_cache_bytes = total_cache_bytes.saturating_add(len);
                    let fname = p.file_name().map(|n| n.to_string_lossy().to_ascii_lowercase()).unwrap_or_default();
                    loose_cache_files.push((fname, p.to_string_lossy().into_owned(), len));
                }
            }
        }
    }
    CACHED_USAGE_BYTES.store(total_cache_bytes, Ordering::Relaxed);

    let mut out = Vec::with_capacity(artwork_dirs.len());
    for dir_str in artwork_dirs {
        let dir_path = Path::new(&dir_str);
        let tl_bytes = folder_size(&dir_path.join("timelapse"));
        let total_dir = folder_size(dir_path);
        let art_bytes = total_dir.saturating_sub(tl_bytes);

        let mut c_bytes: u64 = 0;
        let mut c_paths: Vec<String> = Vec::new();

        let key = artwork_key(dir_path);
        if let Some((b, list)) = cache_by_subdir.get(&key) {
            c_bytes = c_bytes.saturating_add(*b);
            c_paths.extend(list.iter().cloned());
        }

        let boards_dir = dir_path.join("boards");
        if let Ok(boards) = fs::read_dir(&boards_dir) {
            for be in boards.flatten() {
                let bp = be.path();
                if bp.is_dir() {
                    let bkey = artwork_key(&bp);
                    if let Some((b, list)) = cache_by_subdir.get(&bkey) {
                        c_bytes = c_bytes.saturating_add(*b);
                        c_paths.extend(list.iter().cloned());
                    }
                }
            }
        }

        if !loose_cache_files.is_empty()
            && let Some(folder_name) = dir_path.file_name().and_then(|n| n.to_str())
        {
            let needle = folder_name.to_ascii_lowercase();
            for (fname, full_p, len) in &loose_cache_files {
                if fname.contains(&needle) {
                    c_bytes = c_bytes.saturating_add(*len);
                    c_paths.push(full_p.clone());
                }
            }
        }

        out.push(RustProjectStorage {
            dir: dir_str,
            artwork_bytes: art_bytes,
            timelapse_bytes: tl_bytes,
            cache_bytes: c_bytes,
            cache_paths: c_paths,
        });
    }
    out
}

#[uniffi::export]
pub fn delete_paths_native(paths: Vec<String>) -> u64 {
    let mut freed: u64 = 0;
    for p in paths {
        let path = Path::new(&p);
        if let Ok(m) = fs::metadata(path) {
            let len = m.len();
            if fs::remove_file(path).is_ok() {
                freed = freed.saturating_add(len);
            }
        }
    }
    let prev = CACHED_USAGE_BYTES.load(Ordering::Relaxed);
    CACHED_USAGE_BYTES.store(prev.saturating_sub(freed), Ordering::Relaxed);
    freed
}
