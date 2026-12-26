//! Filling by colour (dropping a colour on the canvas): a flood from a point over the pixels whose
//! colour is near its own, and the colour poured into it so that soft edges stay soft.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock};

use crate::selection::Mask;

/// How far past the threshold (as a colour distance, 0..1) the fill fades out.
pub const FADE: f32 = 0.09;

/// Sentinel `gap_px` value enabling Smart Gap Closing (endpoint-tangent bridging without wall dilation).
pub const SMART_GAP: u32 = u32::MAX;

/// Builds a smart barrier mask from raw obstacle pixels (`obs`):
/// 1. Seals 1px diagonal staircase leaks and 1px pinholes without thickening walls.
/// 2. Detects true stroke endpoints and bridges forward along each endpoint's tangent cone
///    (up to 14 px) to other walls/endpoints, so intact narrow hair corridors stay open.
fn build_smart_barrier(obs: &[bool], w: usize, h: usize) -> Vec<bool> {
    let n = w * h;
    let mut barrier = obs.to_vec();
    if w < 5 || h < 5 || obs.len() < n {
        return barrier;
    }

    // Step 1: Seal 1px diagonal checkerboard leaks & 1px pinholes.
    for y in 0..h - 1 {
        let r0 = y * w;
        let r1 = r0 + w;
        for x in 0..w - 1 {
            let a = obs[r0 + x];
            let b = obs[r0 + x + 1];
            let c = obs[r1 + x];
            let d = obs[r1 + x + 1];
            if a && d && !b && !c {
                barrier[r0 + x + 1] = true;
            } else if !a && !d && b && c {
                barrier[r0 + x] = true;
            }
        }
    }
    for y in 1..h - 1 {
        let row = y * w;
        for x in 1..w - 1 {
            let i = row + x;
            if !obs[i] {
                let cnt = u8::from(obs[i - 1])
                    + u8::from(obs[i + 1])
                    + u8::from(obs[i - w])
                    + u8::from(obs[i + w]);
                if cnt >= 3 {
                    barrier[i] = true;
                }
            }
        }
    }

    // Step 2: Detect true line endpoints (pixels whose local ink in a 7x7 window lies strictly behind).
    let mut is_tip = vec![false; n];
    let mut tip_dir = vec![(0.0f32, 0.0f32); n];
    let mut tip_pixels: Vec<usize> = Vec::new();

    for y in 3..h - 3 {
        let row = y * w;
        for x in 3..w - 3 {
            let i = row + x;
            if !obs[i] {
                continue;
            }
            let h_both = obs[i - 1] && obs[i + 1];
            let v_both = obs[i - w] && obs[i + w];
            if h_both && v_both {
                continue;
            }
            let mut sx = 0.0f32;
            let mut sy = 0.0f32;
            let mut cnt = 0usize;
            for dy in -3isize..=3 {
                let ny = (y as isize + dy) as usize;
                let nrow = ny * w;
                for dx in -3isize..=3 {
                    if dx == 0 && dy == 0 {
                        continue;
                    }
                    let nx = (x as isize + dx) as usize;
                    if obs[nrow + nx] {
                        sx += dx as f32;
                        sy += dy as f32;
                        cnt += 1;
                    }
                }
            }
            if cnt < 3 || cnt > 22 {
                continue;
            }
            let clen = sx.hypot(sy);
            if clen < 1.2 {
                continue;
            }
            let ox = -sx / clen;
            let oy = -sy / clen;
            // True endpoint check: in the outer ring (r^2 in 4..=10), ink MUST exist strictly
            // behind the tip (dot <= -0.72 * r) and NEVER forward or sideways (rejects walls & 90-deg corners).
            let mut bad_ink = false;
            let mut back_ring = 0usize;
            'fwd: for dy in -3isize..=3 {
                let ny = (y as isize + dy) as usize;
                let nrow = ny * w;
                for dx in -3isize..=3 {
                    if dx == 0 && dy == 0 {
                        continue;
                    }
                    let r2 = dx * dx + dy * dy;
                    if r2 > 10 {
                        continue;
                    }
                    if obs[nrow + (x as isize + dx) as usize] {
                        let r = (r2 as f32).sqrt();
                        let dot = dx as f32 * ox + dy as f32 * oy;
                        if dot > 0.35 * r || (r2 >= 4 && dot > -0.72 * r) {
                            bad_ink = true;
                            break 'fwd;
                        }
                        if r2 >= 4 {
                            back_ring += 1;
                        }
                    }
                }
            }
            if !bad_ink && back_ring >= 1 {
                is_tip[i] = true;
                tip_dir[i] = (ox, oy);
                tip_pixels.push(i);
            }
        }
    }

    if tip_pixels.is_empty() {
        return barrier;
    }

    // Step 3: Cluster adjacent tip pixels into single representative endpoints.
    let mut visited_tip = vec![false; n];
    let mut endpoints: Vec<(f32, f32, f32, f32, usize)> = Vec::new();
    let mut q = std::collections::VecDeque::new();
    for &start in &tip_pixels {
        if visited_tip[start] {
            continue;
        }
        visited_tip[start] = true;
        q.push_back(start);
        let (mut cx, mut cy, mut dx, mut dy, mut cnt) = (0.0f32, 0.0f32, 0.0f32, 0.0f32, 0usize);
        while let Some(p) = q.pop_front() {
            let px = p % w;
            let py = p / w;
            cx += px as f32;
            cy += py as f32;
            dx += tip_dir[p].0;
            dy += tip_dir[p].1;
            cnt += 1;
            for ny in py.saturating_sub(1)..=(py + 1).min(h - 1) {
                for nx in px.saturating_sub(1)..=(px + 1).min(w - 1) {
                    let ni = ny * w + nx;
                    if is_tip[ni] && !visited_tip[ni] {
                        visited_tip[ni] = true;
                        q.push_back(ni);
                    }
                }
            }
        }
        let dl = dx.hypot(dy);
        if dl > 0.25 {
            endpoints.push((cx / cnt as f32, cy / cnt as f32, dx / dl, dy / dl, start));
        }
    }

    // Step 4: For each endpoint, cast rays in a +-28 deg forward cone (up to 14 px)
    // and bridge to the closest non-self obstacle pixel.
    const ANGLES: [f32; 5] = [0.0, 0.24, -0.24, 0.48, -0.48];
    const MAX_BRIDGE: f32 = 14.0;
    let mut geo_mark = vec![0u32; n];
    let mut geo_gen = 0u32;
    let mut geo_q = std::collections::VecDeque::new();

    for &(tx, ty, odx, ody, rep_idx) in &endpoints {
        geo_gen = geo_gen.wrapping_add(1);
        if geo_gen == 0 {
            geo_mark.fill(0);
            geo_gen = 1;
        }
        geo_q.clear();
        geo_mark[rep_idx] = geo_gen;
        geo_q.push_back((rep_idx, 0u8));
        while let Some((p, d)) = geo_q.pop_front() {
            if d >= 20 {
                continue;
            }
            let px = p % w;
            let py = p / w;
            for ny in py.saturating_sub(1)..=(py + 1).min(h - 1) {
                let nrow = ny * w;
                for nx in px.saturating_sub(1)..=(px + 1).min(w - 1) {
                    let ni = nrow + nx;
                    if obs[ni] && geo_mark[ni] != geo_gen {
                        geo_mark[ni] = geo_gen;
                        geo_q.push_back((ni, d + 1));
                    }
                }
            }
        }

        let base_ang = ody.atan2(odx);
        let mut best: Option<(f32, isize, isize)> = None;
        for &da in &ANGLES {
            let ang = base_ang + da;
            let (rx, ry) = (ang.cos(), ang.sin());
            let mut left_ink = false;
            let mut step = 1.0f32;
            while step <= MAX_BRIDGE {
                let qx = (tx + rx * step).round() as isize;
                let qy = (ty + ry * step).round() as isize;
                if qx < 0 || qy < 0 || qx >= w as isize || qy >= h as isize {
                    break;
                }
                let qi = qy as usize * w + qx as usize;
                if !obs[qi] {
                    left_ink = true;
                } else if left_ink {
                    if geo_mark[qi] != geo_gen {
                        let score = step * (1.0 + 0.18 * da.abs());
                        if best.is_none_or(|b| score < b.0) {
                            best = Some((score, qx, qy));
                        }
                    }
                    break;
                }
                step += 0.75;
            }
        }

        if let Some((_, hx, hy)) = best {
            let (mut x0, mut y0) = (tx.round() as isize, ty.round() as isize);
            let dx = (hx - x0).abs();
            let sx = if x0 < hx { 1 } else { -1 };
            let dy = -(hy - y0).abs();
            let sy = if y0 < hy { 1 } else { -1 };
            let mut err = dx + dy;
            loop {
                if x0 >= 0 && y0 >= 0 && x0 < w as isize && y0 < h as isize {
                    barrier[y0 as usize * w + x0 as usize] = true;
                }
                if x0 == hx && y0 == hy {
                    break;
                }
                let e2 = 2 * err;
                if e2 >= dy && e2 <= dx && y0 >= 0 && y0 < h as isize {
                    let nx = (x0 + sx).clamp(0, w as isize - 1) as usize;
                    barrier[y0 as usize * w + nx] = true;
                }
                if e2 >= dy {
                    err += dy;
                    x0 += sx;
                }
                if e2 <= dx {
                    err += dx;
                    y0 += sy;
                }
            }
        }
    }

    barrier
}


/// A flood is first worked out on its own thread, quickest when it fills little; past this share
/// of the picture (one in so many pixels) it is worked out again on every core, quicker then.
pub(crate) const FLOOD_HERE_MOST: usize = 8;

/// The most pixels of `pixels` a flood fills on its own thread before going over to every core
/// ([`FLOOD_HERE_MOST`]). Never on Android: on the Legion every core was slower than one (a 4K
/// flood 23-25 ms against 19, the screen off), though on a computer 2.5 times quicker.
pub(crate) fn flood_here_most(pixels: usize) -> usize {
    if cfg!(target_os = "android") { usize::MAX } else { pixels / FLOOD_HERE_MOST }
}

/// The most pixels a flood works each pixel's reach out for (8K x 4K): past it, the memory the
/// lists may take outweighs the speed, and each fill is a flood.
pub(crate) const REACH_MOST: u64 = 8192 * 4096;

/// The reach is worked out only for a fill over at least one in so many of the picture's pixels:
/// a fill over less is quicker flooded again than read off the reach, which goes over every pixel
/// (and working it out takes a core a while).
pub(crate) const REACH_LEAST: usize = 8;

/// Whether working out the reach of `pixels` pixels, `bytes` each at most while it runs (its
/// lists included), is worth its memory here: within [`REACH_MOST`], and within an eighth of the
/// device's layer budget (half its memory), so a tablet with little doesn't run short for it.
pub(crate) fn reach_fits(pixels: u64, bytes: u64) -> bool {
    reach_fits_within(pixels, bytes, crate::document::layer_budget())
}

/// [`reach_fits`] with a layer budget of `budget` bytes.
fn reach_fits_within(pixels: u64, bytes: u64, budget: u64) -> bool {
    pixels <= REACH_MOST && pixels.saturating_mul(bytes) <= budget / 8
}

/// The pixels' colour distances from a seed pixel, kept to flood again at another threshold.
pub struct Flood {
    width: u32,
    height: u32,
    seed: (u32, u32),
    /// Each pixel's distance from the seed's colour: the largest difference of their
    /// premultiplied channels, 0..255.
    distance: Arc<Vec<u8>>,
    /// The seed pixel's colour (premultiplied RGBA8).
    pub colour: [u8; 4],
    /// Each pixel's reach, worked out on a thread of its own once a second mask is asked for (a
    /// threshold dragged): the least threshold (as a distance) at which the fill gets to it,
    /// over every way there from the seed it was worked out from. With it a fill is one pass
    /// over the pixels; until then, a flood.
    reach: Arc<OnceLock<Vec<u8>>>,
    /// A mask has been asked for, and the reach is being worked out: a flood measured for one
    /// fill (a tap, a point moved on to another colour) never starts it.
    asked: AtomicBool,
    reaching: AtomicBool,
}

impl Flood {
    /// `pixels` (premultiplied RGBA8, `width` x `height`) measured from the pixel at `seed`; None
    /// when the seed is off the picture.
    pub fn new(width: u32, height: u32, pixels: &[u8], seed: (u32, u32)) -> Option<Flood> {
        let count = width as usize * height as usize;
        if seed.0 >= width || seed.1 >= height || pixels.len() < count * 4 {
            return None;
        }
        let i = (seed.1 as usize * width as usize + seed.0 as usize) * 4;
        let colour: [u8; 4] = pixels.get(i..i + 4)?.try_into().ok()?;

        let mut dist_vec = vec![0u8; count];
        let cores = crate::par::cores().max(1);
        if count >= 262_144 && cores > 1 {
            let rows_per_band = (height as usize).div_ceil(cores).max(1);
            let band_px = rows_per_band * width as usize;
            std::thread::scope(|scope| {
                for (d_chunk, p_chunk) in dist_vec.chunks_mut(band_px).zip(pixels[..count * 4].chunks(band_px * 4)) {
                    scope.spawn(move || {
                        for (dst, px) in d_chunk.iter_mut().zip(p_chunk.as_chunks::<4>().0) {
                            *dst = distance(px, &colour);
                        }
                    });
                }
            });
        } else {
            for (dst, px) in dist_vec.iter_mut().zip(pixels[..count * 4].as_chunks::<4>().0) {
                *dst = distance(px, &colour);
            }
        }
        let distance = Arc::new(dist_vec);
        Some(Flood {
            width,
            height,
            seed,
            distance,
            colour,
            reach: Arc::new(OnceLock::new()),
            asked: AtomicBool::new(false),
            reaching: AtomicBool::new(false),
        })
    }

    /// The pixel the fill is measured from, now `seed`, for a seed of the same colour (the
    /// distances stay as they are, and so does the reach: see [`Flood::mask`]). False, and left
    /// as it was, if `seed` is off the picture.
    pub fn reseed(&mut self, seed: (u32, u32)) -> bool {
        let on = seed.0 < self.width && seed.1 < self.height;
        if on {
            self.seed = seed;
        }
        on
    }

    /// The pixel the fill is measured from.
    pub fn seed(&self) -> (u32, u32) {
        self.seed
    }

    /// How much each pixel takes the fill at `threshold` (0..1): the pixels joined to the seed
    /// through pixels within reach, fully where the distance is within the threshold, fading out
    /// over [`FADE`] past it.
    pub fn mask(&self, threshold: f32) -> Mask {
        self.mask_bounded(threshold).0
    }

    /// [`Flood::mask`], with a rectangle (x, y, width, height) holding all it takes where that is
    /// known without going over every pixel (a fill flooded on this thread): the rest of the mask
    /// is none. A small fill on a large canvas is then worked on where it is.
    pub fn mask_bounded(&self, threshold: f32) -> (Mask, Option<[u32; 4]>) {
        // The reach may be from an earlier seed of this colour: a fill from there that gets to
        // this seed is the area joined to both, the same from either, so it holds for that.
        let seed = self.seed.1 as usize * self.width as usize + self.seed.0 as usize;
        let cut = farthest(threshold);
        match self.reach.get().filter(|reach| reach.get(seed).is_some_and(|&r| r <= cut)) {
            Some(reach) => (self.by_reach(reach, threshold), None),
            None => {
                let again = self.asked.swap(true, Ordering::Relaxed);
                let count = self.distance.len();
                let (mask, bounds, filled) = match self.by_scanlines(threshold, flood_here_most(count)) {
                    Some((mask, bounds, filled)) => (mask, Some(bounds), filled),
                    None => (self.by_runs(threshold), None, count),
                };
                // a second fill over much of the picture: the next are read off the reach
                if again && filled.saturating_mul(REACH_LEAST) >= count && !self.reaching.swap(true, Ordering::Relaxed)
                {
                    self.work_out_reach();
                }
                (mask, bounds)
            }
        }
    }

    /// [`Flood::mask`] by each pixel's reach: one pass.
    /// [`Flood::mask_bounded`] with Smart Gap Closing (endpoint-tangent bridging, zero wall dilation).
    fn mask_bounded_smart(&self, threshold: f32) -> (Mask, Option<[u32; 4]>) {
        let (w, h) = (self.width as usize, self.height as usize);
        let n = w.saturating_mul(h);
        let cut = farthest(threshold);
        let seed_x = self.seed.0 as usize;
        let seed_y = self.seed.1 as usize;
        if w == 0 || h == 0 || seed_x >= w || seed_y >= h || self.distance.len() < n {
            return (Mask::empty(self.width, self.height), Some([0, 0, 0, 0]));
        }
        if cut == 255 {
            return self.mask_bounded(threshold);
        }
        let seed_idx = seed_y * w + seed_x;
        if self.distance[seed_idx] > cut {
            return (Mask::empty(self.width, self.height), Some([0, 0, 0, 0]));
        }
        let obs: Vec<bool> = self.distance[..n].iter().map(|&d| d > cut).collect();
        let barrier = build_smart_barrier(&obs, w, h);
        if barrier[seed_idx] {
            return self.mask_bounded(threshold);
        }
        let weights = weights(threshold);
        let mut m = Mask::empty(self.width, self.height);
        let mut stack = vec![(seed_x, seed_y)];
        let (mut x0, mut x1, mut y0, mut y1) = (usize::MAX, 0usize, usize::MAX, 0usize);
        let mut any = false;
        while let Some((sx, sy)) = stack.pop() {
            let row = sy * w;
            if m.data[row + sx] != 0 || barrier[row + sx] {
                continue;
            }
            let mut l = sx;
            while l > 0 && m.data[row + l - 1] == 0 && !barrier[row + l - 1] {
                l -= 1;
            }
            let mut rr = sx;
            while rr + 1 < w && m.data[row + rr + 1] == 0 && !barrier[row + rr + 1] {
                rr += 1;
            }
            for x in l..=rr {
                let wt = weights.get(usize::from(self.distance[row + x])).copied().unwrap_or(0).max(1);
                m.data[row + x] = wt;
            }
            x0 = x0.min(l);
            x1 = x1.max(rr);
            y0 = y0.min(sy);
            y1 = y1.max(sy);
            any = true;
            for ny in [sy.wrapping_sub(1), sy + 1] {
                if ny >= h {
                    continue;
                }
                let nrow = ny * w;
                let mut xi = l;
                while xi <= rr {
                    if m.data[nrow + xi] == 0 && !barrier[nrow + xi] {
                        stack.push((xi, ny));
                        while xi <= rr && m.data[nrow + xi] == 0 && !barrier[nrow + xi] {
                            xi += 1;
                        }
                    } else {
                        xi += 1;
                    }
                }
            }
        }
        let u = |v: usize| u32::try_from(v).unwrap_or(u32::MAX);
        let bounds = if any { [u(x0), u(y0), u(x1 + 1 - x0), u(y1 + 1 - y0)] } else { [0, 0, 0, 0] };
        (m, Some(bounds))
    }

    /// [`Flood::mask_bounded`] with morphological gap closing (or Smart Gap Closing when `gap_px == SMART_GAP`).
    pub fn mask_bounded_gap(&self, threshold: f32, gap_px: u32) -> (Mask, Option<[u32; 4]>) {
        if gap_px == SMART_GAP {
            return self.mask_bounded_smart(threshold);
        }
        let gap_px = gap_px.min(20);
        if gap_px == 0 {
            return self.mask_bounded(threshold);
        }
        let (w, h) = (self.width as usize, self.height as usize);
        let n = w.saturating_mul(h);
        let cut = farthest(threshold);
        let seed_x = self.seed.0 as usize;
        let seed_y = self.seed.1 as usize;
        if w == 0 || h == 0 || seed_x >= w || seed_y >= h || self.distance.len() < n {
            return (Mask::empty(self.width, self.height), Some([0, 0, 0, 0]));
        }
        if cut == 255 {
            return self.mask_bounded(threshold);
        }
        let seed_idx = seed_y * w + seed_x;
        if self.distance[seed_idx] > cut {
            return (Mask::empty(self.width, self.height), Some([0, 0, 0, 0]));
        }

        let r = gap_px.div_ceil(2) as usize;
        const OBS: u8 = 1;
        const THICK: u8 = 2;
        const IN: u8 = 4;
        const OUT: u8 = 8;

        let mut state = vec![0u8; n];
        let slots = 2 * r + 1;
        let mut h_buf = vec![0u8; slots * w];
        let mut col_cnt = vec![0u32; w];
        let fill_h = |ry: usize, dst: &mut [u8]| {
            let row_start = ry * w;
            let mut cnt = 0usize;
            for x0 in 0..=r.min(w - 1) {
                if self.distance[row_start + x0] > cut {
                    cnt += 1;
                }
            }
            for x in 0..w {
                dst[x] = u8::from(cnt > 0);
                if x + r + 1 < w && self.distance[row_start + x + r + 1] > cut {
                    cnt += 1;
                }
                if x >= r && self.distance[row_start + x - r] > cut {
                    cnt -= 1;
                }
            }
        };
        for ry in 0..=r.min(h - 1) {
            let slot = ry % slots;
            let dst = &mut h_buf[slot * w..(slot + 1) * w];
            fill_h(ry, dst);
            for (c, &v) in col_cnt.iter_mut().zip(dst.iter()) {
                *c += u32::from(v);
            }
        }
        for ry in 0..h {
            let row_start = ry * w;
            for rx in 0..w {
                let i = row_start + rx;
                state[i] = u8::from(self.distance[i] > cut) | if col_cnt[rx] > 0 { THICK } else { 0 };
            }
            if ry >= r {
                let old_slot = (ry - r) % slots;
                let old = &h_buf[old_slot * w..(old_slot + 1) * w];
                for (c, &v) in col_cnt.iter_mut().zip(old.iter()) {
                    *c -= u32::from(v);
                }
            }
            let add_y = ry + r + 1;
            if add_y < h {
                let new_slot = add_y % slots;
                let dst = &mut h_buf[new_slot * w..(new_slot + 1) * w];
                fill_h(add_y, dst);
                for (c, &v) in col_cnt.iter_mut().zip(dst.iter()) {
                    *c += u32::from(v);
                }
            }
        }

        if state[seed_idx] & THICK != 0 {
            return self.mask_bounded(threshold);
        }

        // Phase 1: Scanline flood IN from seed over open (!OBS && !THICK) pixels.
        let mut stack = vec![(seed_x, seed_y)];
        while let Some((sx, sy)) = stack.pop() {
            let row = sy * w;
            if state[row + sx] & (OBS | THICK | IN) != 0 {
                continue;
            }
            let mut l = sx;
            while l > 0 && state[row + l - 1] & (OBS | THICK | IN) == 0 {
                l -= 1;
            }
            let mut rr = sx;
            while rr + 1 < w && state[row + rr + 1] & (OBS | THICK | IN) == 0 {
                rr += 1;
            }
            for x in l..=rr {
                state[row + x] |= IN;
            }
            for ny in [sy.wrapping_sub(1), sy + 1] {
                if ny >= h {
                    continue;
                }
                let nrow = ny * w;
                let mut xi = l;
                while xi <= rr {
                    if state[nrow + xi] & (OBS | THICK | IN) == 0 {
                        stack.push((xi, ny));
                        while xi <= rr && state[nrow + xi] & (OBS | THICK | IN) == 0 {
                            xi += 1;
                        }
                    } else {
                        xi += 1;
                    }
                }
            }
        }

        // Phase 2: Simultaneous multi-source BFS back into THICK && !OBS band (OUT before IN).
        let mut cur_out: Vec<usize> = Vec::new();
        let mut cur_in: Vec<usize> = Vec::new();
        for s in &mut state {
            if *s & (OBS | THICK | IN) == 0 {
                *s |= OUT;
            }
        }
        for ry in 0..h {
            let row = ry * w;
            for rx in 0..w {
                let i = row + rx;
                let s = state[i];
                if s & (OUT | IN) == 0 {
                    continue;
                }
                let touches = (rx > 0 && state[i - 1] == THICK)
                    || (rx + 1 < w && state[i + 1] == THICK)
                    || (ry > 0 && state[i - w] == THICK)
                    || (ry + 1 < h && state[i + w] == THICK);
                if touches {
                    if s & OUT != 0 {
                        cur_out.push(i);
                    } else {
                        cur_in.push(i);
                    }
                }
            }
        }
        let mut next_out: Vec<usize> = Vec::new();
        let mut next_in: Vec<usize> = Vec::new();
        while !cur_out.is_empty() || !cur_in.is_empty() {
            for &p in &cur_out {
                let x = p % w;
                let y = p / w;
                if x > 0 && state[p - 1] == THICK { state[p - 1] |= OUT; next_out.push(p - 1); }
                if x + 1 < w && state[p + 1] == THICK { state[p + 1] |= OUT; next_out.push(p + 1); }
                if y > 0 && state[p - w] == THICK { state[p - w] |= OUT; next_out.push(p - w); }
                if y + 1 < h && state[p + w] == THICK { state[p + w] |= OUT; next_out.push(p + w); }
            }
            for &p in &cur_in {
                let x = p % w;
                let y = p / w;
                if x > 0 && state[p - 1] == THICK { state[p - 1] |= IN; next_in.push(p - 1); }
                if x + 1 < w && state[p + 1] == THICK { state[p + 1] |= IN; next_in.push(p + 1); }
                if y > 0 && state[p - w] == THICK { state[p - w] |= IN; next_in.push(p - w); }
                if y + 1 < h && state[p + w] == THICK { state[p + w] |= IN; next_in.push(p + w); }
            }
            cur_out.clear();
            cur_in.clear();
            std::mem::swap(&mut cur_out, &mut next_out);
            std::mem::swap(&mut cur_in, &mut next_in);
        }

        let weights = weights(threshold);
        let mut m = Mask::empty(self.width, self.height);
        let (mut x0, mut x1, mut y0, mut y1) = (usize::MAX, 0usize, usize::MAX, 0usize);
        let mut any = false;
        for ry in 0..h {
            let row = ry * w;
            for rx in 0..w {
                let i = row + rx;
                if state[i] & IN != 0 {
                    m.data[i] = weights.get(usize::from(self.distance[i])).copied().unwrap_or(0).max(1);
                    x0 = x0.min(rx);
                    x1 = x1.max(rx);
                    y0 = y0.min(ry);
                    y1 = y1.max(ry);
                    any = true;
                }
            }
        }
        let u = |v: usize| u32::try_from(v).unwrap_or(u32::MAX);
        let bounds = if any { [u(x0), u(y0), u(x1 + 1 - x0), u(y1 + 1 - y0)] } else { [0, 0, 0, 0] };
        (m, Some(bounds))
    }

    fn by_reach(&self, reach: &[u8], threshold: f32) -> Mask {
        let weights = weights(threshold);
        let cut = farthest(threshold);
        let mut m = Mask::empty(self.width, self.height);
        for ((v, &r), &d) in m.data.iter_mut().zip(reach).zip(self.distance.iter()) {
            if r <= cut {
                *v = weights.get(usize::from(d)).copied().unwrap_or(0);
            }
        }
        m
    }

    /// [`Flood::mask`] by a flood on this thread: scanlines from the seed, each span filled whole,
    /// then the runs above and below it seeded; with the rectangle holding what it filled (x, y,
    /// width, height) and how many pixels that was. None once it has filled more than `most`
    /// pixels (a large fill is quicker on every core, [`Flood::by_runs`]).
    fn by_scanlines(&self, threshold: f32, most: usize) -> Option<(Mask, [u32; 4], usize)> {
        let weights = weights(threshold);
        // the farthest distance the fill reaches (the weights only fall with distance)
        let cut = weights.iter().rposition(|&v| v > 0).unwrap_or(0) as u8;
        let mut m = Mask::empty(self.width, self.height);
        let (w, h) = (self.width as usize, self.height as usize);
        // a pixel not yet filled (filled ones are at least 1) that the fill can reach
        let open = |(m, d): (&u8, &u8)| *m == 0 && *d <= cut;
        // scanlines: each span filled whole, then the runs above and below it seeded; each row
        // looked along as a slice
        let mut stack = vec![(self.seed.0 as usize, self.seed.1 as usize)];
        let mut filled = 0;
        // what it filled: least and most across and down
        let (mut x0, mut x1, mut y0, mut y1) = (usize::MAX, 0, usize::MAX, 0);
        while let Some((x, y)) = stack.pop() {
            let row = y * w;
            let (Some(line), Some(far)) = (m.data.get_mut(row..row + w), self.distance.get(row..row + w)) else {
                continue;
            };
            if !line.get(x).zip(far.get(x)).is_some_and(open) {
                continue;
            }
            let mut l = x;
            while l > 0 && open((&line[l - 1], &far[l - 1])) {
                l -= 1;
            }
            let mut r = x;
            while r + 1 < w && open((&line[r + 1], &far[r + 1])) {
                r += 1;
            }
            filled += r + 1 - l;
            if filled > most {
                return None;
            }
            (x0, x1, y0, y1) = (x0.min(l), x1.max(r), y0.min(y), y1.max(y));
            for (v, &d) in line.get_mut(l..=r).unwrap_or_default().iter_mut().zip(far.get(l..=r).unwrap_or_default()) {
                *v = weights.get(usize::from(d)).copied().unwrap_or(0);
            }
            for ny in [y.wrapping_sub(1), y + 1] {
                if ny >= h {
                    continue;
                }
                let nrow = ny * w;
                let under = m.data.get(nrow + l..=nrow + r).unwrap_or_default();
                let far_under = self.distance.get(nrow + l..=nrow + r).unwrap_or_default();
                let mut xi = 0;
                let len = under.len();
                while xi < len {
                    if open((&under[xi], &far_under[xi])) {
                        let start = xi;
                        while xi < len && open((&under[xi], &far_under[xi])) {
                            xi += 1;
                        }
                        stack.push((l + start, ny));
                    } else {
                        xi += 1;
                    }
                }
            }
        }
        let n = |v: usize| u32::try_from(v).unwrap_or(u32::MAX);
        let bounds = if filled == 0 { [0, 0, 0, 0] } else { [n(x0), n(y0), n(x1 + 1 - x0), n(y1 + 1 - y0)] };
        Some((m, bounds, filled))
    }

    /// [`Flood::mask`] by a flood, worked out on every core ([`joined`]).
    fn by_runs(&self, threshold: f32) -> Mask {
        let weights = weights(threshold);
        let (w, h) = (self.width as usize, self.height as usize);
        let seed = (self.seed.0 as usize, self.seed.1 as usize);
        let data = joined(&self.distance, w, h, seed, farthest(threshold), |i| {
            self.distance.get(i).and_then(|&d| weights.get(usize::from(d))).copied().unwrap_or(0)
        });
        Mask { width: self.width, height: self.height, data }
    }

    /// Starts working out each pixel's reach on a thread of its own (none for very large
    /// pictures, nor if a thread can't start: the fills stay floods). The thread stops if the
    /// flood is let go first.
    fn work_out_reach(&self) {
        // a distance and a reach a pixel, and lists of up to four bytes a pixel
        if !reach_fits(u64::from(self.width) * u64::from(self.height), 6) {
            return;
        }
        let (distance, reach) = (self.distance.clone(), self.reach.clone());
        let (w, h, seed) = (self.width as usize, self.height as usize, (self.seed.0 as usize, self.seed.1 as usize));
        let _ = std::thread::Builder::new().name("flood reach".to_owned()).spawn(move || {
            let wanted = || Arc::strong_count(&reach) > 1;
            if let Some(found) = reaches(&distance, w, h, seed, u8::MAX, &wanted) {
                let _ = reach.set(found);
            }
        });
    }
}

/// Each pixel's reach (see [`Flood::reach`]) over `far`, the distances (0 to `top`) of a `w` x
/// `h` picture, from `seed`: a flood level by level, from the least distance up, each level's
/// scanlines filling what it reaches. A pixel past the level it is met at is reached at its own
/// distance, whichever way it is met, so it waits once in that level's list. What no level below
/// `top` reaches is reached at it. None if it is no longer `wanted` (asked now and then).
pub(crate) fn reaches<T>(
    far: &[T],
    w: usize,
    h: usize,
    seed: (usize, usize),
    top: T,
    wanted: &dyn Fn() -> bool,
) -> Option<Vec<T>>
where
    T: Copy + Ord + Into<usize> + TryFrom<usize>,
{
    // not yet reached (or reached at the top)
    let open_mark = top;
    let mut reach = vec![open_mark; w * h];
    // pixels waiting in a later level's list, a bit each
    let mut waiting = vec![0u64; (w * h).div_ceil(64)];
    let mut levels: Vec<Vec<u32>> = vec![Vec::new(); top.into() + 1];
    let index = |i: usize| u32::try_from(i).unwrap_or(u32::MAX);
    let start = seed.1 * w + seed.0;
    if let Some(list) = far.get(start).and_then(|&d| levels.get_mut(d.into())) {
        list.push(index(start));
    }
    let mut spans = 0u32;
    for level in 0..top.into() {
        let Ok(lv) = T::try_from(level) else { break };
        let open = |i: usize, reach: &[T]| reach.get(i) == Some(&open_mark) && far.get(i).is_some_and(|&d| d <= lv);
        while let Some(i) = levels.get_mut(level).and_then(Vec::pop) {
            let i = i as usize;
            if !open(i, &reach) {
                continue;
            }
            spans = spans.wrapping_add(1);
            if spans.is_multiple_of(4096) && !wanted() {
                return None;
            }
            let (y, x) = (i / w, i % w);
            let row = y * w;
            let mut l = x;
            while l > 0 && open(row + l - 1, &reach) {
                l -= 1;
            }
            let mut r = x;
            while r + 1 < w && open(row + r + 1, &reach) {
                r += 1;
            }
            if let Some(span) = reach.get_mut(row + l..=row + r) {
                span.fill(lv);
            }
            // what meets the span: runs within this level go on now, pixels past it wait (once)
            // for their own
            let mut meet = |j: usize, levels: &mut Vec<Vec<u32>>, reach: &[T]| -> bool {
                let Some(&d) = far.get(j) else { return false };
                if reach.get(j) != Some(&open_mark) {
                    return false;
                }
                if d <= lv {
                    if let Some(list) = levels.get_mut(level) {
                        list.push(index(j));
                    }
                    return true;
                }
                if let Some(word) = waiting.get_mut(j / 64) {
                    let bit = 1u64 << (j % 64);
                    if *word & bit == 0 {
                        *word |= bit;
                        if let Some(list) = levels.get_mut(d.into()) {
                            list.push(index(j));
                        }
                    }
                }
                false
            };
            if l > 0 {
                meet(row + l - 1, &mut levels, &reach);
            }
            if r + 1 < w {
                meet(row + r + 1, &mut levels, &reach);
            }
            for ny in [y.wrapping_sub(1), y + 1] {
                if ny >= h {
                    continue;
                }
                let nrow = ny * w;
                let mut xi = l;
                while xi <= r {
                    if meet(nrow + xi, &mut levels, &reach) {
                        // the rest of this run is reached from there
                        while xi < r && open(nrow + xi + 1, &reach) {
                            xi += 1;
                        }
                    }
                    xi += 1;
                }
            }
        }
    }
    Some(reach)
}

/// The pixels of a `w` x `h` picture joined to `seed` (side by side or one above the other)
/// through pixels whose `far` is at most `cut`, each given `value(i)` (its index), the rest 0. The
/// rows' runs within the cut are found in bands side by side, each run joined to those it
/// touches in the row above (a union-find), then the bands' edges are joined and the seed's runs
/// filled, again side by side: a flood's result, on every core.
pub(crate) fn joined<T: Copy + PartialOrd + Sync>(
    far: &[T],
    w: usize,
    h: usize,
    seed: (usize, usize),
    cut: T,
    value: impl Fn(usize) -> u8 + Sync,
) -> Vec<u8> {
    let mut out = vec![0u8; w * h];
    let start = seed.1 * w + seed.0;
    if seed.0 >= w || seed.1 >= h || far.len() < w * h || !far.get(start).is_some_and(|&d| d <= cut) {
        return out;
    }
    let band = h.div_ceil(crate::par::cores()).max(1);
    let bands: Vec<(usize, usize)> = (0..h).step_by(band).map(|y0| (y0, (y0 + band).min(h))).collect();
    // each band's runs (first and last x), where each of its rows starts in them, and their
    // union-find, its runs joined to those above them within it
    let found = crate::par::side_by_side(&bands, |&(y0, y1)| {
        let mut runs: Vec<[u32; 2]> = Vec::new();
        let mut rows: Vec<usize> = Vec::with_capacity(y1 - y0 + 1);
        let mut parent: Vec<u32> = Vec::new();
        for y in y0..y1 {
            rows.push(runs.len());
            let line = far.get(y * w..(y + 1) * w).unwrap_or_default();
            let mut from: Option<usize> = None;
            for (x, &d) in line.iter().enumerate() {
                match (d <= cut, from) {
                    (true, None) => from = Some(x),
                    (false, Some(s)) => {
                        runs.push([s as u32, x as u32 - 1]);
                        from = None;
                    }
                    _ => {}
                }
            }
            if let Some(s) = from {
                runs.push([s as u32, w as u32 - 1]);
            }
            parent.extend(parent.len() as u32..runs.len() as u32);
            if let (Some(&above), Some(&here)) = (rows.len().checked_sub(2).and_then(|i| rows.get(i)), rows.last()) {
                join_runs(&runs, &mut parent, above..here, here..runs.len());
            }
        }
        rows.push(runs.len());
        (runs, rows, parent)
    });
    // all of them in one union-find, each band's runs after the last band's
    let mut runs: Vec<[u32; 2]> = Vec::new();
    let mut parent: Vec<u32> = Vec::new();
    // where each row's runs start in `runs`, and the end
    let mut rows: Vec<usize> = Vec::with_capacity(h + 1);
    for (band_runs, band_rows, band_parent) in found.into_iter().flatten() {
        let offset = runs.len();
        rows.extend(band_rows.iter().take(band_rows.len().saturating_sub(1)).map(|r| r + offset));
        parent.extend(band_parent.iter().map(|p| p + offset as u32));
        runs.extend(band_runs);
    }
    rows.push(runs.len());
    if rows.len() != h + 1 {
        return out;
    }
    let row = |y: usize| rows.get(y).copied().unwrap_or(0)..rows.get(y + 1).copied().unwrap_or(0);
    for &(y0, _) in bands.iter().skip(1) {
        join_runs(&runs, &mut parent, row(y0 - 1), row(y0));
    }
    let x = seed.0 as u32;
    let Some(first) = row(seed.1).find(|&i| runs.get(i).is_some_and(|&[x0, x1]| x0 <= x && x <= x1)) else {
        return out;
    };
    let mine = run_root(&mut parent, first);
    let inside: Vec<bool> = (0..runs.len()).map(|i| run_root(&mut parent, i) == mine).collect();
    // the seed's runs filled, band by band side by side
    std::thread::scope(|scope| {
        for ((y0, y1), part) in bands.iter().copied().zip(out.chunks_mut(band * w)) {
            let (runs, inside, value, row) = (&runs, &inside, &value, &row);
            crate::par::beside(scope, move || {
                for y in y0..y1 {
                    for i in row(y) {
                        let (Some(&[x0, x1]), Some(true)) = (runs.get(i), inside.get(i).copied()) else { continue };
                        let at = (y - y0) * w;
                        let base = y * w;
                        for (x, v) in
                            part.get_mut(at + x0 as usize..=at + x1 as usize).unwrap_or_default().iter_mut().enumerate()
                        {
                            *v = value(base + x0 as usize + x);
                        }
                    }
                }
            });
        }
    });
    out
}

/// Joins each run in `below` to each in `above` it touches (the rows next to each other, runs in
/// order along them).
fn join_runs(runs: &[[u32; 2]], parent: &mut [u32], above: std::ops::Range<usize>, below: std::ops::Range<usize>) {
    let (mut a, mut b) = (above.start, below.start);
    while a < above.end && b < below.end {
        let (Some(&[a0, a1]), Some(&[b0, b1])) = (runs.get(a), runs.get(b)) else { return };
        if a0 <= b1 && b0 <= a1 {
            let (ra, rb) = (run_root(parent, a), run_root(parent, b));
            if ra != rb
                && let Some(p) = parent.get_mut(ra.max(rb))
            {
                *p = ra.min(rb) as u32;
            }
        }
        if a1 < b1 {
            a += 1;
        } else {
            b += 1;
        }
    }
}

/// The run that stands for every run joined to `i` (halving the way there as it goes).
fn run_root(parent: &mut [u32], mut i: usize) -> usize {
    loop {
        let Some(&p) = parent.get(i) else { return i };
        if p as usize == i {
            return i;
        }
        let up = parent.get(p as usize).copied().unwrap_or(p);
        if let Some(slot) = parent.get_mut(i) {
            *slot = up;
        }
        i = up as usize;
    }
}

/// The farthest distance a fill at `threshold` reaches (the weights only fall with distance).
fn farthest(threshold: f32) -> u8 {
    weights(threshold).iter().rposition(|&v| v > 0).unwrap_or(0) as u8
}

/// How much a pixel at each distance takes a fill at `threshold` (0..1): fully within it,
/// fading out over [`FADE`] past it.
fn weights(threshold: f32) -> [u8; 256] {
    let t = threshold.clamp(0.0, 1.0) * 255.0;
    let fade = FADE * 255.0;
    std::array::from_fn(|d| {
        let d = d as f32;
        if d <= t { 255 } else { (((t + fade - d) / fade).clamp(0.0, 1.0) * 255.0).round() as u8 }
    })
}

/// The largest difference of two premultiplied pixels' channels.
fn distance(a: &[u8; 4], b: &[u8; 4]) -> u8 {
    a.iter().zip(b).map(|(x, y)| x.abs_diff(*y)).max().unwrap_or(0)
}

/// How far past a flood's bounds a soft edge is followed, pixels.
pub const EDGE_MOST: usize = 32;

pub fn expand_mask(mask: &mut [u8], width: usize, height: usize, expand_px: f32) {
    if expand_px <= 0.01 {
        return;
    }

    let mut min_x = width;
    let mut max_x = 0;
    let mut min_y = height;
    let mut max_y = 0;

    for y in 0..height {
        let row_start = y * width;
        for x in 0..width {
            if mask[row_start + x] >= 128 {
                min_x = min_x.min(x);
                max_x = max_x.max(x);
                min_y = min_y.min(y);
                max_y = max_y.max(y);
            }
        }
    }

    if min_x > max_x || min_y > max_y {
        return;
    }

    let pad = expand_px.ceil() as usize + 1;
    min_x = min_x.saturating_sub(pad);
    min_y = min_y.saturating_sub(pad);
    max_x = (max_x + pad).min(width.saturating_sub(1));
    max_y = (max_y + pad).min(height.saturating_sub(1));

    let bw = max_x - min_x + 1;
    let bh = max_y - min_y + 1;

    let mut dist2 = vec![f32::INFINITY; bw * bh];

    for x in 0..bw {
        let mut d = f32::INFINITY;
        for y in 0..bh {
            let i = (min_y + y) * width + (min_x + x);
            if mask[i] >= 128 {
                d = 0.0;
            } else {
                d += 1.0;
            }
            dist2[y * bw + x] = d * d;
        }
        d = f32::INFINITY;
        for y in (0..bh).rev() {
            let i = (min_y + y) * width + (min_x + x);
            if mask[i] >= 128 {
                d = 0.0;
            } else {
                d += 1.0;
            }
            if d * d < dist2[y * bw + x] {
                dist2[y * bw + x] = d * d;
            }
        }
    }

    let mut final_dist = vec![f32::INFINITY; bw * bh];
    let r = expand_px.ceil() as i32 + 1;

    for y in 0..bh {
        for x in 0..bw {
            let mut min_d2 = dist2[y * bw + x];
            if min_d2 > 0.0 {
                let start_x = (x as i32 - r).max(0) as usize;
                let end_x = (x as i32 + r).min(bw as i32 - 1) as usize;
                for nx in start_x..=end_x {
                    let d2 = dist2[y * bw + nx];
                    let dx = (x as i32 - nx as i32) as f32;
                    let cur_d2 = d2 + dx * dx;
                    if cur_d2 < min_d2 {
                        min_d2 = cur_d2;
                    }
                }
            }
            final_dist[y * bw + x] = min_d2;
        }
    }

    for y in 0..bh {
        for x in 0..bw {
            let d2 = final_dist[y * bw + x];
            let i = (min_y + y) * width + (min_x + x);
            if d2 == 0.0 {
                mask[i] = 255;
                continue;
            }
            let d = d2.sqrt();
            if d <= expand_px {
                mask[i] = 255;
            } else if d < expand_px + 1.0 {
                let alpha = ((1.0 - (d - expand_px)) * 255.0).round() as u8;
                mask[i] = mask[i].max(alpha);
            }
        }
    }
}

/// `mask`, a flood out of see-through `pixels` (premultiplied RGBA8), taken on up the soft edges it
/// stopped at, each pixel as much as the one below it on the way up: the colour goes behind them
/// as far as their solid middle, leaving no pale rim between a fill and its line. Only ever up, so
/// it stops at a line's middle, and a flat half-covered area (none of it above the next) stays out.
pub fn under_edges(mask: &mut Mask, pixels: &[u8]) {
    if let Some(bounds) = mask.bounds() {
        under_edges_within(mask, pixels, bounds);
    }
}

/// [`under_edges`] of a mask that takes nothing outside `bounds` (x, y, width, height): what it
/// takes after is within [`EDGE_MOST`] of them.
pub fn under_edges_within(mask: &mut Mask, pixels: &[u8], bounds: [u32; 4]) {
    let (w, h) = (mask.width as usize, mask.height as usize);
    let [x, y, bw, bh] = bounds;
    let alpha = |i: usize| pixels.get(i * 4 + 3).copied().unwrap_or(0);
    // what was taken reaches the edge it stopped at from either side, so a pass each way
    let (left, right) = ((x as usize).saturating_sub(EDGE_MOST), (x as usize + bw as usize + EDGE_MOST).min(w));
    let (top, bottom) = ((y as usize).saturating_sub(EDGE_MOST), (y as usize + bh as usize + EDGE_MOST).min(h));
    let mut step = |cx: usize, cy: usize| {
        let at = cy * w + cx;
        let here = alpha(at);
        if here == 0 || mask.data.get(at).is_none_or(|m| *m == 255) {
            return;
        }
        let mut most = mask.data.get(at).copied().unwrap_or(0);
        for ny in cy.saturating_sub(1)..(cy + 2).min(h) {
            for nx in cx.saturating_sub(1)..(cx + 2).min(w) {
                let near = ny * w + nx;
                if here > alpha(near) {
                    most = most.max(mask.data.get(near).copied().unwrap_or(0));
                }
            }
        }
        if let Some(m) = mask.data.get_mut(at) {
            *m = most;
        }
    };
    for cy in top..bottom {
        for cx in left..right {
            step(cx, cy);
        }
    }
    for cy in (top..bottom).rev() {
        for cx in (left..right).rev() {
            step(cx, cy);
        }
    }
}

/// Pours `colour` (RGB, 0..1) into `pixels` (premultiplied RGBA8) as much as `mask` takes it,
/// where the flood was measured on these same pixels from a seed of colour `seed`. What there is
/// of the seed's colour becomes the new colour, each channel scaled so that black and white stay
/// as they are (the dark edge of a line on white keeps its darkness); where the seed is
/// see-through the colour goes behind what is there, so a line's soft edge stays over it.
/// `alpha_lock` keeps each pixel's coverage.
pub fn pour(pixels: &mut [u8], mask: &Mask, seed: [u8; 4], colour: [f32; 3], alpha_lock: bool) {
    let [sr, sg, sb, sa] = seed.map(f32::from);
    let seed_a = sa / 255.0;
    let seed_rgb = [sr, sg, sb].map(|c| if sa > 0.0 { c / sa } else { 0.0 });
    let colour = colour.map(|c| c.clamp(0.0, 1.0));
    pour_with(pixels, mask, alpha_lock, |[r, g, b, a]| {
        let mut out = [0.0; 4];
        for (((o, p), s), f) in out.iter_mut().zip([r, g, b]).zip(seed_rgb).zip(colour) {
            // behind: the colour under what is there
            let behind = p + (1.0 - a) * f;
            // recoloured: the seed's colour taken to the new one, coverage kept
            let recoloured = if a > 0.0 { recolour(p / a, s, f) * a } else { 0.0 };
            *o = behind + (recoloured - behind) * seed_a;
        }
        // opaque behind, as covered as it was recoloured
        let [r, g, b, _] = out;
        [r, g, b, 1.0 + (a - 1.0) * seed_a]
    });
}

/// Pours `colour` (RGB, 0..1) over `pixels` (premultiplied RGBA8) as much as `mask` takes it: for a
/// flood measured on another layer. `alpha_lock` keeps each pixel's coverage.
pub fn pour_over(pixels: &mut [u8], mask: &Mask, colour: [f32; 3], alpha_lock: bool) {
    let [r, g, b] = colour.map(|c| c.clamp(0.0, 1.0));
    pour_with(pixels, mask, alpha_lock, |_| [r, g, b, 1.0]);
}

/// Each pixel `mask` takes moved toward what `full` (from the pixel, premultiplied 0..1) makes of
/// it, as far as the mask goes.
fn pour_with(pixels: &mut [u8], mask: &Mask, alpha_lock: bool, full: impl Fn([f32; 4]) -> [f32; 4]) {
    // a filled area is mostly runs of the same pixel taking the same amount: made once each run
    let mut last: Option<([u8; 4], u8, [u8; 4])> = None;
    for (px, &m) in pixels.as_chunks_mut::<4>().0.iter_mut().zip(&mask.data) {
        if m == 0 {
            continue;
        }
        if let Some((was, k, made)) = last
            && was == *px
            && k == m
        {
            *px = made;
            continue;
        }
        let input = *px;
        let k = f32::from(m) / 255.0;
        let p = px.map(|v| f32::from(v) / 255.0);
        let mut out = p;
        for ((o, t), q) in out.iter_mut().zip(full(p)).zip(p) {
            *o = q + (t - q) * k;
        }
        let [mut r, mut g, mut b, mut a] = out;
        if alpha_lock {
            let was = p[3];
            let scale = if a > 0.0 { was / a } else { 0.0 };
            (r, g, b, a) = (r * scale, g * scale, b * scale, was);
        }
        let a = a.clamp(0.0, 1.0);
        *px = [r.clamp(0.0, a), g.clamp(0.0, a), b.clamp(0.0, a), a].map(|v| (v * 255.0).round() as u8);
        last = Some((input, m, *px));
    }
}

/// A channel `p` (0..1) with the seed's `s` taken to `f`: darker than the seed scaled toward
/// black, lighter toward white.
fn recolour(p: f32, s: f32, f: f32) -> f32 {
    if p <= s { if s > 0.0 { p / s * f } else { f } } else { f + (p - s) / (1.0 - s) * (1.0 - f) }
}

pub fn erase(pixels: &mut [u8], mask: &Mask, alpha_lock: bool) {
    if alpha_lock {
        return;
    }
    for (px, &m) in pixels.as_chunks_mut::<4>().0.iter_mut().zip(&mask.data) {
        if m == 0 {
            continue;
        }
        if m == 255 {
            *px = [0, 0, 0, 0];
            continue;
        }
        let keep = 1.0 - (f32::from(m) / 255.0);
        for c in px.iter_mut() {
            *c = (f32::from(*c) * keep).round() as u8;
        }
    }
}

/// Close-and-Fill (Lasso Bucket) with morphological gap closing and concave/hole exterior seeding.
/// Seeds exterior flood from ALL open pixels outside the lasso (`lasso < 128`) so excluded bays
/// (like a face cutout) always stop cleanly at line-art outlines rather than at the lasso boundary.
/// Returns `(mask, bg_color)`.
pub fn lasso_bucket_mask_gap(
    lasso: &Mask,
    source_rgba: &[u8],
    width: u32,
    height: u32,
    threshold: f32,
    gap_px: u32,
) -> (Mask, [u8; 4]) {
    let mut out = Mask::empty(width, height);
    let Some([bx, by, bw, bh]) = lasso.bounds() else { return (out, [0, 0, 0, 0]) };
    let (w, h) = (width as usize, height as usize);
    if w == 0 || h == 0 || source_rgba.len() < w.saturating_mul(h).saturating_mul(4) {
        return (out, [0, 0, 0, 0]);
    }

    let smart = gap_px == SMART_GAP;
    let r = if smart { 0 } else { gap_px.min(20).div_ceil(2) as usize };
    let pad = if smart { 6 } else { (r + 2).max(2) };
    let px0 = (bx as usize).saturating_sub(pad);
    let py0 = (by as usize).saturating_sub(pad);
    let px1 = (bx as usize + bw as usize + pad).min(w);
    let py1 = (by as usize + bh as usize + pad).min(h);
    let rw = px1.saturating_sub(px0);
    let rh = py1.saturating_sub(py0);
    if rw == 0 || rh == 0 {
        return (out, [0, 0, 0, 0]);
    }

    // Detect background color from exterior pixels along the ROI perimeter (fallback to all perimeter).
    let mut ext_counts = std::collections::HashMap::<[u8; 4], usize>::new();
    let mut all_counts = std::collections::HashMap::<[u8; 4], usize>::new();
    let mut sample_border = |x: usize, y: usize| {
        let idx = y * w + x;
        if let Some(chunk) = source_rgba.get(idx * 4..idx * 4 + 4) {
            let color = [chunk[0], chunk[1], chunk[2], chunk[3]];
            *all_counts.entry(color).or_insert(0) += 1;
            if lasso.data.get(idx).copied().unwrap_or(0) < 128 {
                *ext_counts.entry(color).or_insert(0) += 1;
            }
        }
    };
    for x in px0..px1 {
        sample_border(x, py0);
        sample_border(x, py1 - 1);
    }
    for y in py0..py1 {
        sample_border(px0, y);
        sample_border(px1 - 1, y);
    }
    let chosen_counts = if !ext_counts.is_empty() { ext_counts } else { all_counts };
    let bg_color = chosen_counts
        .into_iter()
        .max_by_key(|&(_, count)| count)
        .map_or([0, 0, 0, 0], |(c, _)| c);

    // Map threshold gently so thin anti-aliased 1px hair strokes stay solid barriers even when
    // ColorDrop's shared threshold is left at 0.5..0.85.
    let open_cut = (threshold.clamp(0.0, 1.0) * 96.0).round().clamp(12.0, 96.0) as u8;

    let rn = rw * rh;
    let mut dist_bg = vec![0u8; rn];
    let mut in_lasso = vec![false; rn];
    for ry in 0..rh {
        let gy = py0 + ry;
        let row_r = ry * rw;
        let row_g = gy * w + px0;
        for rx in 0..rw {
            let gidx = row_g + rx;
            let px: [u8; 4] = source_rgba[gidx * 4..gidx * 4 + 4].try_into().unwrap();
            dist_bg[row_r + rx] = distance(&px, &bg_color);
            in_lasso[row_r + rx] = lasso.data[gidx] >= 128;
        }
    }

    const OBS: u8 = 1;
    const THICK: u8 = 2;
    const IN: u8 = 4;
    const OUT: u8 = 8;

    let mut state = vec![0u8; rn];
    if smart {
        let obs: Vec<bool> = dist_bg.iter().map(|&d| d > open_cut).collect();
        let barrier = build_smart_barrier(&obs, rw, rh);
        for i in 0..rn {
            if barrier[i] {
                state[i] = OBS;
            }
        }
    } else if r == 0 {
        for i in 0..rn {
            if dist_bg[i] > open_cut {
                state[i] = OBS;
            }
        }
    } else {
        // O(rn) separable sliding-window dilation of barrier pixels (same technique as mask_bounded_gap).
        let slots = 2 * r + 1;
        let mut h_buf = vec![0u8; slots * rw];
        let mut col_cnt = vec![0u32; rw];
        let fill_h = |ry: usize, dst: &mut [u8]| {
            let row_start = ry * rw;
            let mut cnt = 0usize;
            for x0 in 0..=r.min(rw - 1) {
                if dist_bg[row_start + x0] > open_cut {
                    cnt += 1;
                }
            }
            for x in 0..rw {
                dst[x] = u8::from(cnt > 0);
                if x + r + 1 < rw && dist_bg[row_start + x + r + 1] > open_cut {
                    cnt += 1;
                }
                if x >= r && dist_bg[row_start + x - r] > open_cut {
                    cnt -= 1;
                }
            }
        };
        for ry in 0..=r.min(rh - 1) {
            let slot = ry % slots;
            let dst = &mut h_buf[slot * rw..(slot + 1) * rw];
            fill_h(ry, dst);
            for (c, &v) in col_cnt.iter_mut().zip(dst.iter()) {
                *c += u32::from(v);
            }
        }
        for ry in 0..rh {
            let row_start = ry * rw;
            for rx in 0..rw {
                let i = row_start + rx;
                state[i] = u8::from(dist_bg[i] > open_cut) | if col_cnt[rx] > 0 { THICK } else { 0 };
            }
            if ry >= r {
                let old_slot = (ry - r) % slots;
                let old = &h_buf[old_slot * rw..(old_slot + 1) * rw];
                for (c, &v) in col_cnt.iter_mut().zip(old.iter()) {
                    *c -= u32::from(v);
                }
            }
            let add_y = ry + r + 1;
            if add_y < rh {
                let new_slot = add_y % slots;
                let dst = &mut h_buf[new_slot * rw..(new_slot + 1) * rw];
                fill_h(add_y, dst);
                for (c, &v) in col_cnt.iter_mut().zip(dst.iter()) {
                    *c += u32::from(v);
                }
            }
        }
    }

    // Phase 1: Scanline flood OUT over open (!THICK && !OBS) space seeded from ALL exterior pixels
    // (`!in_lasso`), including concave bays and self-intersecting cutouts like an excluded face.
    let mut stack: Vec<(usize, usize)> = Vec::new();
    for ry in 0..rh {
        let row = ry * rw;
        let mut rx = 0;
        while rx < rw {
            if !in_lasso[row + rx] && state[row + rx] & (OBS | THICK | OUT) == 0 {
                stack.push((rx, ry));
                while let Some((sx, sy)) = stack.pop() {
                    let srow = sy * rw;
                    if state[srow + sx] & (OBS | THICK | OUT) != 0 {
                        continue;
                    }
                    let mut l = sx;
                    while l > 0 && state[srow + l - 1] & (OBS | THICK | OUT) == 0 {
                        l -= 1;
                    }
                    let mut rr = sx;
                    while rr + 1 < rw && state[srow + rr + 1] & (OBS | THICK | OUT) == 0 {
                        rr += 1;
                    }
                    for x in l..=rr {
                        state[srow + x] |= OUT;
                    }
                    for ny in [sy.wrapping_sub(1), sy + 1] {
                        if ny >= rh {
                            continue;
                        }
                        let nrow = ny * rw;
                        let mut xi = l;
                        while xi <= rr {
                            if state[nrow + xi] & (OBS | THICK | OUT) == 0 {
                                stack.push((xi, ny));
                                while xi <= rr && state[nrow + xi] & (OBS | THICK | OUT) == 0 {
                                    xi += 1;
                                }
                            } else {
                                xi += 1;
                            }
                        }
                    }
                }
            }
            rx += 1;
        }
    }

    // Phase 2: Simultaneous multi-source BFS back into dilated non-barrier band (THICK && !OBS).
    // Exterior (OUT) expands before interior (IN) so tiny gaps seal cleanly right down the middle.
    if r > 0 {
        let mut cur_out: Vec<usize> = Vec::new();
        let mut cur_in: Vec<usize> = Vec::new();
        for i in 0..rn {
            let s = state[i];
            if s & OBS != 0 {
                continue;
            }
            if s & THICK == 0 && s & OUT == 0 {
                state[i] = s | IN;
            } else if s & THICK != 0 && !in_lasso[i] && s & OUT == 0 {
                // Exterior pixels sitting inside the dilated band also seed OUT directly.
                state[i] = s | OUT;
            }
        }
        for ry in 0..rh {
            let row = ry * rw;
            for rx in 0..rw {
                let i = row + rx;
                let s = state[i];
                if s & (OUT | IN) == 0 {
                    continue;
                }
                let touches = (rx > 0 && state[i - 1] == THICK)
                    || (rx + 1 < rw && state[i + 1] == THICK)
                    || (ry > 0 && state[i - rw] == THICK)
                    || (ry + 1 < rh && state[i + rw] == THICK);
                if touches {
                    if s & OUT != 0 {
                        cur_out.push(i);
                    } else {
                        cur_in.push(i);
                    }
                }
            }
        }
        let mut next_out: Vec<usize> = Vec::new();
        let mut next_in: Vec<usize> = Vec::new();
        while !cur_out.is_empty() || !cur_in.is_empty() {
            for &p in &cur_out {
                let x = p % rw;
                let y = p / rw;
                if x > 0 && state[p - 1] == THICK { state[p - 1] |= OUT; next_out.push(p - 1); }
                if x + 1 < rw && state[p + 1] == THICK { state[p + 1] |= OUT; next_out.push(p + 1); }
                if y > 0 && state[p - rw] == THICK { state[p - rw] |= OUT; next_out.push(p - rw); }
                if y + 1 < rh && state[p + rw] == THICK { state[p + rw] |= OUT; next_out.push(p + rw); }
            }
            for &p in &cur_in {
                let x = p % rw;
                let y = p / rw;
                if x > 0 && state[p - 1] == THICK { state[p - 1] |= IN; next_in.push(p - 1); }
                if x + 1 < rw && state[p + 1] == THICK { state[p + 1] |= IN; next_in.push(p + 1); }
                if y > 0 && state[p - rw] == THICK { state[p - rw] |= IN; next_in.push(p - rw); }
                if y + 1 < rh && state[p + rw] == THICK { state[p + rw] |= IN; next_in.push(p + rw); }
            }
            cur_out.clear();
            cur_in.clear();
            std::mem::swap(&mut cur_out, &mut next_out);
            std::mem::swap(&mut cur_in, &mut next_in);
        }
    }

    // Phase 3: Fill every enclosed non-barrier pixel inside the lasso (!OBS && !OUT).
    // Sealed narrow pockets (narrower than 2*r) stay !OUT and fill cleanly too.
    let mut filled = vec![0u8; rn];
    for i in 0..rn {
        if in_lasso[i] && state[i] & (OBS | OUT) == 0 {
            filled[i] = 255;
        }
    }

    // Phase 4: Uphill edge-hug into adjacent outline pixels (works on BOTH transparent lineart
    // and opaque white composites, stops cleanly at the outline's core without leaving halos
    // or painting stray whiskers outside the filled silhouette).
    let mut frontier: Vec<usize> = Vec::new();
    for ry in 0..rh {
        let row = ry * rw;
        for rx in 0..rw {
            let i = row + rx;
            if filled[i] != 0 {
                let touches_obs = (rx > 0 && filled[i - 1] == 0 && state[i - 1] & OBS != 0)
                    || (rx + 1 < rw && filled[i + 1] == 0 && state[i + 1] & OBS != 0)
                    || (ry > 0 && filled[i - rw] == 0 && state[i - rw] & OBS != 0)
                    || (ry + 1 < rh && filled[i + rw] == 0 && state[i + rw] & OBS != 0);
                if touches_obs {
                    frontier.push(i);
                }
            }
        }
    }
    let mut next_frontier: Vec<usize> = Vec::new();
    for _pass in 0..3 {
        if frontier.is_empty() {
            break;
        }
        for &p in &frontier {
            let x = p % rw;
            let y = p / rw;
            let base_d = dist_bg[p];
            let y0 = y.saturating_sub(1);
            let y1 = (y + 1).min(rh - 1);
            let x0 = x.saturating_sub(1);
            let x1 = (x + 1).min(rw - 1);
            for ny in y0..=y1 {
                let nrow = ny * rw;
                for nx in x0..=x1 {
                    let ni = nrow + nx;
                    if filled[ni] == 0 && state[ni] & OBS != 0 && dist_bg[ni] > base_d {
                        filled[ni] = 255;
                        next_frontier.push(ni);
                    }
                }
            }
        }
        frontier.clear();
        std::mem::swap(&mut frontier, &mut next_frontier);
    }

    for ry in 0..rh {
        let grow = (py0 + ry) * w + px0;
        let rrow = ry * rw;
        out.data[grow..grow + rw].copy_from_slice(&filled[rrow..rrow + rw]);
    }
    (out, bg_color)
}

pub fn lasso_bucket_mask(lasso: &Mask, source_rgba: &[u8], width: u32, height: u32, threshold: f32) -> Mask {
    lasso_bucket_mask_gap(lasso, source_rgba, width, height, threshold, 2).0
}

/// Extends `mask` uphill along colour/alpha distance from `seed` (up to 3 passes) so
/// anti-aliased outlines on both transparent and opaque layers stay halo-free.
pub fn under_contrast_edges_within(mask: &mut Mask, pixels: &[u8], seed: [u8; 4], bounds: [u32; 4]) {
    let (w, h) = (mask.width as usize, mask.height as usize);
    let [bx, by, bw, bh] = bounds;
    let n = w.saturating_mul(h);
    if w == 0 || h == 0 || bw == 0 || bh == 0 || mask.data.len() < n || pixels.len() < n.saturating_mul(4) {
        return;
    }
    let x0 = (bx as usize).min(w);
    let y0 = (by as usize).min(h);
    let x1 = (bx as usize).saturating_add(bw as usize).min(w);
    let y1 = (by as usize).saturating_add(bh as usize).min(h);
    if x1 <= x0 || y1 <= y0 {
        return;
    }
    let dist_at = |idx: usize| -> u8 {
        let o = idx * 4;
        let px = [pixels[o], pixels[o + 1], pixels[o + 2], pixels[o + 3]];
        distance(&px, &seed)
    };
    let mut frontier: Vec<usize> = Vec::new();
    for y in y0..y1 {
        let row = y * w;
        for x in x0..x1 {
            let i = row + x;
            if mask.data[i] == 0 {
                continue;
            }
            let touches = (x > 0 && mask.data[i - 1] == 0)
                || (x + 1 < w && mask.data[i + 1] == 0)
                || (y > 0 && mask.data[i - w] == 0)
                || (y + 1 < h && mask.data[i + w] == 0);
            if touches {
                frontier.push(i);
            }
        }
    }
    let mut next_frontier: Vec<usize> = Vec::new();
    for _pass in 0..3 {
        if frontier.is_empty() {
            break;
        }
        for &p in &frontier {
            let x = p % w;
            let y = p / w;
            let base_d = dist_at(p);
            let fill_val = if mask.data[p] >= 128 { 255 } else { mask.data[p] };
            let ny0 = y.saturating_sub(1);
            let ny1 = (y + 1).min(h - 1);
            let nx0 = x.saturating_sub(1);
            let nx1 = (x + 1).min(w - 1);
            for ny in ny0..=ny1 {
                let nrow = ny * w;
                for nx in nx0..=nx1 {
                    let ni = nrow + nx;
                    if mask.data[ni] == 0 && dist_at(ni) > base_d {
                        mask.data[ni] = fill_val;
                        next_frontier.push(ni);
                    }
                }
            }
        }
        frontier.clear();
        std::mem::swap(&mut frontier, &mut next_frontier);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ORANGE: [f32; 3] = [1.0, 136.0 / 255.0, 72.0 / 255.0];

    /// A row of pixels, each (grey, alpha) as premultiplied black or grey over nothing.
    fn row(px: &[[u8; 4]]) -> Vec<u8> {
        px.iter().flatten().copied().collect()
    }

    /// How long a pour's area over most of a 4K layer takes at a few thresholds (redone a frame at
    /// a time while one slides): run on a device with `--ignored --nocapture`.
    #[test]
    #[ignore]
    fn pour_cost() {
        let (w, h) = (3840u32, 2160u32);
        let mut px = vec![0u8; (w * h * 4) as usize];
        for (i, p) in px.chunks_mut(4).enumerate() {
            let (x, y) = (i as u32 % w, i as u32 / w);
            let v = (100 + x * 60 / w + y * 40 / h) as u8;
            let blob = (x as i32 - 1900).pow(2) + (y as i32 - 1000).pow(2) < 400 * 400;
            p.copy_from_slice(&if blob { [30, 30, 40, 255] } else { [v, v, v, 255] });
        }
        let start = std::time::Instant::now();
        let Some(flood) = Flood::new(w, h, &px, (100, 100)) else { return };
        println!("measured: {:.1} ms", start.elapsed().as_secs_f64() * 1000.0);
        let start = std::time::Instant::now();
        std::hint::black_box(flood.by_runs(0.2));
        println!("a fill by flood (before the reach is in): {:.1} ms", start.elapsed().as_secs_f64() * 1000.0);
        let start = std::time::Instant::now();
        std::hint::black_box(flood.by_scanlines(0.2, usize::MAX));
        println!("the same on one thread: {:.1} ms", start.elapsed().as_secs_f64() * 1000.0);
        let start = std::time::Instant::now();
        std::hint::black_box(reaches(&flood.distance, w as usize, h as usize, (100, 100), u8::MAX, &|| true));
        println!("each pixel's reach (on its own thread): {:.1} ms", start.elapsed().as_secs_f64() * 1000.0);
        // the thread's own (started by a second fill), before the fills are timed
        flood.mask(0.2);
        flood.mask(0.2);
        while flood.reach.get().is_none() {
            std::thread::yield_now();
        }
        for threshold in [0.05f32, 0.2, 0.5] {
            let mut each = Vec::new();
            for _ in 0..5 {
                let start = std::time::Instant::now();
                std::hint::black_box(flood.mask(threshold));
                each.push(start.elapsed().as_secs_f64() * 1000.0);
            }
            each.sort_by(f64::total_cmp);
            println!("pour {threshold}: {:.1} ms (fastest {:.1})", each[2], each[0]);
        }
    }

    /// The fill at `threshold` the plain way: a scanline flood over the pixels within reach.
    fn flooded(flood: &Flood, threshold: f32) -> Vec<u8> {
        let weights = weights(threshold);
        let cut = weights.iter().rposition(|&v| v > 0).unwrap_or(0) as u8;
        let (w, h) = (flood.width as usize, flood.height as usize);
        let mut m = vec![0u8; w * h];
        let mut stack = vec![(flood.seed.0 as usize, flood.seed.1 as usize)];
        while let Some((x, y)) = stack.pop() {
            let i = y * w + x;
            if m[i] != 0 || flood.distance[i] > cut {
                continue;
            }
            m[i] = weights[usize::from(flood.distance[i])].max(1);
            for (nx, ny) in [(x.wrapping_sub(1), y), (x + 1, y), (x, y.wrapping_sub(1)), (x, y + 1)] {
                if nx < w && ny < h {
                    stack.push((nx, ny));
                }
            }
        }
        // reached but weighed nothing (past the fade): as the masks keep it
        for (v, &d) in m.iter_mut().zip(flood.distance.iter()) {
            if *v != 0 {
                *v = weights[usize::from(d)];
            }
        }
        m
    }

    #[test]
    fn the_flood_by_reach_fills_what_a_plain_flood_does() {
        for seed in 0u32..40 {
            let mut state = seed;
            let mut next = |n: u32| {
                state = state.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                (state >> 8) % n.max(1)
            };
            let (w, h) = (8 + next(40), 8 + next(30));
            // blobs of a few greys over noise, so there are walls, gaps and soft steps
            let greys: Vec<u8> = (0..4).map(|_| next(256) as u8).collect();
            let mut px = vec![0u8; (w * h * 4) as usize];
            for p in px.chunks_mut(4) {
                let g = greys[next(4) as usize].saturating_add(next(20) as u8);
                p.copy_from_slice(&[g, g, g, 255]);
            }
            let start = (next(w), next(h));
            let Some(mut flood) = Flood::new(w, h, &px, start) else { continue };
            let at = (start.0 as usize, start.1 as usize);
            let reach = reaches(&flood.distance, w as usize, h as usize, at, u8::MAX, &|| true).unwrap();
            for threshold in [0.0f32, 0.03, 0.1, 0.25, 0.5, 0.8, 1.0] {
                let plain = flooded(&flood, threshold);
                assert_eq!(flood.by_reach(&reach, threshold).data, plain, "seed {seed} threshold {threshold}");
                assert_eq!(flood.by_runs(threshold).data, plain, "seed {seed} threshold {threshold}");
                let (here, bounds, _) = flood.by_scanlines(threshold, usize::MAX).unwrap();
                let mask = Mask { width: w, height: h, data: plain.clone() };
                assert_eq!(Some(bounds), mask.bounds(), "seed {seed} threshold {threshold}");
                assert_eq!(here.data, plain, "seed {seed} threshold {threshold}");
            }
            // moved on to other pixels of the seed's colour, the reach kept from the first
            let _ = flood.reach.set(reach);
            let same: Vec<(u32, u32)> = px
                .chunks(4)
                .enumerate()
                .filter(|(_, p)| *p == flood.colour)
                .map(|(i, _)| (i as u32 % w, i as u32 / w))
                .take(6)
                .collect();
            for to in same {
                assert!(flood.reseed(to));
                for threshold in [0.0f32, 0.03, 0.1, 0.25, 0.5, 0.8, 1.0] {
                    let plain = flooded(&flood, threshold);
                    assert_eq!(flood.mask(threshold).data, plain, "seed {seed} moved to {to:?} threshold {threshold}");
                }
            }
        }
    }

    #[test]
    fn a_large_fill_goes_over_to_every_core_and_comes_out_the_same() {
        let px: Vec<u8> =
            (0..64u32 * 64).flat_map(|i| if i % 64 == 40 { [0, 0, 0, 255] } else { [200, 0, 0, 255] }).collect();
        let flood = Flood::new(64, 64, &px, (3, 3)).unwrap();
        // left of the line: 40 columns, more than the one thread is let fill
        assert!(flood.by_scanlines(0.1, 64 * 64 / FLOOD_HERE_MOST).is_none());
        let filled = flood.mask(0.1);
        assert_eq!(filled.data, flooded(&flood, 0.1));
        assert_eq!(filled.data.iter().filter(|&&v| v == 255).count(), 40 * 64);
    }

    #[test]
    fn a_flood_works_its_reach_out_only_once_a_second_fill_is_asked_for() {
        // shades a step apart, which a fill at 0.1 goes over: it takes the whole picture
        let px: Vec<u8> = (0..64u32 * 64).flat_map(|i| [(i % 7 * 6) as u8, 0, 0, 255]).collect();
        let flood = Flood::new(64, 64, &px, (3, 3)).unwrap();
        let first = flood.mask(0.1);
        assert!(first.data.iter().all(|&v| v > 0));
        std::thread::sleep(std::time::Duration::from_millis(50));
        assert!(flood.reach.get().is_none(), "one fill, no reach");
        assert_eq!(flood.mask(0.1).data, first.data);
        let start = std::time::Instant::now();
        while flood.reach.get().is_none() && start.elapsed().as_secs() < 10 {
            std::thread::yield_now();
        }
        assert!(flood.reach.get().is_some(), "a second fill starts the reach");
        assert_eq!(flood.mask(0.1).data, first.data);
    }

    #[test]
    fn a_small_fill_never_works_its_reach_out() {
        // stripes too far apart for a fill at 0.1 to cross: it takes a thin band of the picture,
        // known by the rectangle round it
        let px: Vec<u8> = (0..64u32 * 64).flat_map(|i| [(i % 7 * 30) as u8, 0, 0, 255]).collect();
        let flood = Flood::new(64, 64, &px, (3, 3)).unwrap();
        for _ in 0..3 {
            let (mask, bounds) = flood.mask_bounded(0.1);
            assert_eq!(bounds, mask.bounds());
            assert!(mask.data.iter().filter(|&&v| v > 0).count() < 64 * 64 / REACH_LEAST);
        }
        std::thread::sleep(std::time::Duration::from_millis(50));
        assert!(flood.reach.get().is_none() && !flood.reaching.load(Ordering::Relaxed));
    }

    #[test]
    fn the_reach_is_worked_out_only_where_its_memory_fits() {
        // a 4 GB tablet (a 2 GiB layer budget): even 8K x 4K fits; a 2 GB one (1 GiB): a 4K
        // canvas's reach fits, an 8K x 4K one's doesn't; nothing past 8K x 4K anywhere
        let gib = 1u64 << 30;
        assert!(reach_fits_within(8192 * 4096, 8, 2 * gib));
        assert!(reach_fits_within(3840 * 2160, 8, gib));
        assert!(!reach_fits_within(8192 * 4096, 6, gib));
        assert!(!reach_fits_within(REACH_MOST + 1, 1, 64 * gib));
    }

    #[test]
    fn the_reach_stops_once_no_one_wants_it() {
        // a step of distance a column, so each level adds spans on every row
        let far: Vec<u8> = (0..512 * 512).map(|i| (i % 256) as u8).collect();
        assert!(reaches(&far, 512, 512, (0, 0), u8::MAX, &|| false).is_none());
        assert!(reaches(&far, 512, 512, (0, 0), u8::MAX, &|| true).is_some());
    }

    #[test]
    fn the_flood_stops_at_a_line_and_fades_past_the_threshold() {
        // empty, a soft edge (alpha 0.31), the line's near-solid edge (0.91), the line, empty
        let px = row(&[[0, 0, 0, 0], [0, 0, 0, 79], [0, 0, 0, 232], [0, 0, 0, 255], [0, 0, 0, 0]]);
        let f = Flood::new(5, 1, &px, (0, 0)).unwrap();
        let m = f.mask(0.867);
        assert_eq!(m.data[0], 255);
        assert_eq!(m.data[1], 255);
        // 0.91 is 0.043 past the threshold: about half way through the fade
        assert!((110..=140).contains(&m.data[2]), "{}", m.data[2]);
        assert_eq!(m.data[3], 0);
        // beyond the line it is not joined
        assert_eq!(m.data[4], 0);
        // at the most everything is joined
        assert!(f.mask(1.0).data.iter().all(|&v| v == 255));
        assert!(Flood::new(5, 1, &px, (5, 0)).is_none());
    }

    #[test]
    fn the_flood_goes_round_corners() {
        // a wall with a gap at the bottom: the fill gets round it
        #[rustfmt::skip]
        let wall = [
            0, 1, 0,
            0, 1, 0,
            0, 0, 0,
        ];
        let px: Vec<u8> = wall.iter().flat_map(|&w| if w == 1 { [0, 0, 0, 255] } else { [0, 0, 0, 0] }).collect();
        let m = Flood::new(3, 3, &px, (0, 0)).unwrap().mask(0.5);
        assert_eq!(m.data, vec![255, 0, 255, 255, 0, 255, 255, 255, 255]);
    }

    #[test]
    fn a_fill_goes_on_up_a_soft_edge_to_the_lines_middle_and_no_further() {
        // a row: see-through, a line's rim up to its solid middle and down again, see-through
        let alphas = [0u8, 0, 40, 120, 220, 255, 220, 120, 40, 0, 0];
        let pixels: Vec<u8> = alphas.iter().flat_map(|a| [0, 0, 0, *a]).collect();
        let mut mask = Mask { width: 11, height: 1, data: vec![255, 255, 255, 0, 0, 0, 0, 0, 0, 0, 0] };
        under_edges(&mut mask, &pixels);
        assert_eq!(mask.data, vec![255, 255, 255, 255, 255, 255, 0, 0, 0, 0, 0]);
        // an even half-covered area beside the flood stays out, past its first pixel
        let alphas = [0u8, 0, 128, 128, 128, 128];
        let pixels: Vec<u8> = alphas.iter().flat_map(|a| [0, 0, 0, *a]).collect();
        let mut mask = Mask { width: 6, height: 1, data: vec![255, 255, 0, 0, 0, 0] };
        under_edges(&mut mask, &pixels);
        assert_eq!(mask.data, vec![255, 255, 255, 0, 0, 0]);
    }

    #[test]
    fn colour_goes_behind_a_soft_edge() {
        // as measured: a line's edge at alpha 0.31 over white turns into the line over the fill
        let mut px = row(&[[0, 0, 0, 0], [0, 0, 0, 79]]);
        let mask = Mask { width: 2, height: 1, data: vec![255, 255] };
        pour(&mut px, &mask, [0, 0, 0, 0], ORANGE, false);
        assert_eq!(&px[0..4], &[255, 136, 72, 255]);
        // 255 * 0.69 and so on, opaque
        assert_eq!(&px[4..8], &[176, 94, 50, 255]);
    }

    #[test]
    fn a_coloured_area_is_recoloured_keeping_its_shading() {
        // white with a grey edge: the grey takes the new colour, as dark as it was
        let mut px = row(&[[255, 255, 255, 255], [128, 128, 128, 255], [0, 0, 0, 255]]);
        let mask = Mask { width: 3, height: 1, data: vec![255, 255, 255] };
        pour(&mut px, &mask, [255, 255, 255, 255], ORANGE, false);
        assert_eq!(&px[0..4], &[255, 136, 72, 255]);
        assert_eq!(&px[4..8], &[128, 68, 36, 255]);
        assert_eq!(&px[8..12], &[0, 0, 0, 255]);
        // on black, lighter greys stay lighter
        let mut px = row(&[[0, 0, 0, 255], [255, 255, 255, 255]]);
        pour(&mut px, &Mask { width: 2, height: 1, data: vec![255, 255] }, [0, 0, 0, 255], ORANGE, false);
        assert_eq!(&px[0..4], &[255, 136, 72, 255]);
        assert_eq!(&px[4..8], &[255, 255, 255, 255]);
    }

    #[test]
    fn the_mask_weighs_the_pour_and_alpha_lock_keeps_coverage() {
        let mut px = row(&[[0, 0, 0, 0], [0, 0, 0, 0], [0, 0, 0, 128]]);
        let mask = Mask { width: 3, height: 1, data: vec![0, 128, 255] };
        let mut locked = px.clone();
        pour(&mut px, &mask, [0, 0, 0, 0], ORANGE, false);
        assert_eq!(&px[0..4], &[0, 0, 0, 0]);
        assert_eq!(px[7], 128);
        // locked: nothing where there was nothing; the half covered pixel stays half covered
        pour(&mut locked, &mask, [0, 0, 0, 0], ORANGE, true);
        assert_eq!(&locked[4..8], &[0, 0, 0, 0]);
        assert_eq!(locked[11], 128);
        assert!(locked[8] > 0);
        // over: the colour as the mask takes it
        let mut over = row(&[[0, 0, 0, 0], [0, 0, 0, 255]]);
        pour_over(&mut over, &Mask { width: 2, height: 1, data: vec![255, 255] }, ORANGE, false);
        assert_eq!(over, row(&[[255, 136, 72, 255], [255, 136, 72, 255]]));
    }
}
