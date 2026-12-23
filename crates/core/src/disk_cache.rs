use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{LazyLock, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

use procraft_engine::document::LayerId;

static ENABLED: AtomicBool = AtomicBool::new(true);
static MAX_BYTES: AtomicU64 = AtomicU64::new(2 * 1024 * 1024 * 1024); // default 2 GB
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
        evict_if_needed();
    }
}

#[uniffi::export]
pub fn disk_cache_usage_bytes() -> u64 {
    let Some(root) = root_dir() else { return 0 };
    folder_size(&root)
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
    let Some(path) = layer_cache_path(artwork_dir, id) else { return };
    if let Some(parent) = path.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let (src_len, src_secs, src_nanos) = source_path.and_then(file_stamp).unwrap_or((0, 0, 0));
    let payload = ready.encode_cache();
    let mut buf = Vec::with_capacity(HEADER_V2_LEN + payload.len());
    buf.extend_from_slice(MAGIC_V2);
    buf.extend_from_slice(&width.to_le_bytes());
    buf.extend_from_slice(&height.to_le_bytes());
    buf.extend_from_slice(&hash.to_le_bytes());
    buf.extend_from_slice(&src_len.to_le_bytes());
    buf.extend_from_slice(&src_secs.to_le_bytes());
    buf.extend_from_slice(&src_nanos.to_le_bytes());
    buf.extend_from_slice(&payload);

    let seq = TMP_SEQ.fetch_add(1, Ordering::Relaxed);
    let tmp = path.with_extension(format!("{seq}.tmp"));
    if fs::write(&tmp, &buf).is_ok() {
        if fs::rename(&tmp, &path).is_ok() {
            if let Some(old_raw) = legacy_raw_path(artwork_dir, id) {
                let _ = fs::remove_file(old_raw);
            }
            touch_entry_throttled(artwork_dir);
        } else {
            let _ = fs::remove_file(&tmp);
        }
    }
}

pub(crate) fn read_layer_ready(
    artwork_dir: &Path,
    id: LayerId,
    width: u32,
    height: u32,
    source_path: &Path,
) -> Option<(u64, procraft_gpu::ReadyToPark)> {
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
