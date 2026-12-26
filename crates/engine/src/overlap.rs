//! Smart multi-scale overlap solver for thin 1px staircases, dense hair locks, and thick strokes.
//! - 0.5px zero-gap bilinear rays prevent jumping across 1-2px gaps between crowded parallel lines.
//! - Sub-pixel cross-section centerline snapping & valley checks keep thick strokes centered and
//!   tightly packed parallel strokes distinct.
//! - Adaptive ribbon-span splitting cleans hair lock interiors flush to edges without erasing
//!   inter-lock gaps when the lasso is drawn loosely.

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum OverlapMode {
    /// Cuts losing strokes cleanly behind winning hair ribbons / strokes (with Swap support).
    CutOverlap,
    /// Only trims short overshoot tails ending inside the lasso past a crossing line.
    TrimOvershoot,
}

#[derive(Clone, Copy, Debug)]
pub struct OverlapParams {
    pub mode: OverlapMode,
    /// Break gap (pixels) for single-line X-junctions; negative (< 0.0) enables automatic sizing.
    pub gap_px: f32,
    /// Feather width (pixels) on the outer edge of single-line break gaps (0.20..=2.0).
    pub feather_px: f32,
    /// Maximum tail length (pixels) considered an overshoot in `TrimOvershoot` mode.
    pub max_overshoot_px: f32,
}

impl Default for OverlapParams {
    fn default() -> Self {
        Self {
            mode: OverlapMode::CutOverlap,
            gap_px: -1.0,
            feather_px: 0.40,
            max_overshoot_px: 26.0,
        }
    }
}

#[derive(Clone, Debug)]
pub struct OverlapFixResult {
    /// Row-major erase mask (0..=255) for the automatic winner choice.
    pub primary_erase: Vec<u8>,
    /// Row-major erase mask (0..=255) with crossing winners swapped.
    pub swapped_erase: Vec<u8>,
    /// Number of crossing intersections detected inside the lasso mask.
    pub crossings_found: usize,
    /// True when `swapped_erase` differs from `primary_erase`.
    pub can_swap: bool,
}

const N_ANGLES: usize = 36;
const BIN_RAD: f32 = std::f32::consts::PI / (N_ANGLES as f32);
const TRACE_STEP: f32 = 1.0;

#[inline]
fn angle_cos_sin(bin: usize) -> (f32, f32) {
    let rad = (bin as f32) * BIN_RAD;
    (rad.cos(), rad.sin())
}

#[inline]
fn bin_diff(a: usize, b: usize) -> usize {
    let d = a.abs_diff(b);
    d.min(N_ANGLES - d)
}

#[inline]
fn angle_to_bin(theta: f32) -> usize {
    let t = theta.rem_euclid(std::f32::consts::PI);
    ((t / BIN_RAD).round() as usize) % N_ANGLES
}

#[inline]
fn wrap_angle_pi(a: f32) -> f32 {
    let mut d = a.rem_euclid(std::f32::consts::TAU);
    if d > std::f32::consts::PI {
        d -= std::f32::consts::TAU;
    }
    d
}

#[inline]
fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    if (edge1 - edge0).abs() < 1e-6 {
        return if x >= edge1 { 1.0 } else { 0.0 };
    }
    let t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

#[inline]
fn wall_bounds(hw: f32) -> (f32, f32) {
    // Thin 1px jagged diagonals need ~0.52px corner protection; thicker strokes hug their exact AA edge.
    let inner = if hw <= 0.70 { 0.52 } else { (hw - 0.14).max(0.52) };
    (inner, inner + 0.30)
}

#[inline]
fn point_to_segment_closest(px: f32, py: f32, ax: f32, ay: f32, bx: f32, by: f32) -> (f32, f32, f32) {
    let abx = bx - ax;
    let aby = by - ay;
    let len_sq = abx * abx + aby * aby;
    if len_sq <= 1e-6 {
        return ((px - ax).hypot(py - ay), ax, ay);
    }
    let t = (((px - ax) * abx + (py - ay) * aby) / len_sq).clamp(0.0, 1.0);
    let qx = ax + abx * t;
    let qy = ay + aby * t;
    ((px - qx).hypot(py - qy), qx, qy)
}

#[inline]
fn point_to_segment_dist(px: f32, py: f32, ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
    point_to_segment_closest(px, py, ax, ay, bx, by).0
}

fn polyline_dist(px: f32, py: f32, pts: &[(f32, f32)]) -> f32 {
    if pts.is_empty() {
        return f32::MAX;
    }
    if pts.len() == 1 {
        return (px - pts[0].0).hypot(py - pts[0].1);
    }
    let mut best = f32::MAX;
    for seg in pts.windows(2) {
        let d = point_to_segment_dist(px, py, seg[0].0, seg[0].1, seg[1].0, seg[1].1);
        if d < best {
            best = d;
        }
    }
    best
}

fn polyline_closest(px: f32, py: f32, pts: &[(f32, f32)]) -> (f32, (f32, f32)) {
    if pts.is_empty() {
        return (f32::MAX, (px, py));
    }
    if pts.len() == 1 {
        return ((px - pts[0].0).hypot(py - pts[0].1), pts[0]);
    }
    let mut best = f32::MAX;
    let mut best_pt = pts[0];
    for seg in pts.windows(2) {
        let (d, qx, qy) = point_to_segment_closest(px, py, seg[0].0, seg[0].1, seg[1].0, seg[1].1);
        if d < best {
            best = d;
            best_pt = (qx, qy);
        }
    }
    (best, best_pt)
}

fn polyline_cum_s(pts: &[(f32, f32)]) -> Vec<f32> {
    let mut cum = Vec::with_capacity(pts.len());
    let mut acc = 0.0f32;
    for (i, p) in pts.iter().enumerate() {
        if i > 0 {
            let prev = pts[i - 1];
            acc += (p.0 - prev.0).hypot(p.1 - prev.1);
        }
        cum.push(acc);
    }
    cum
}

fn polyline_len(pts: &[(f32, f32)]) -> f32 {
    pts.windows(2).map(|s| (s[1].0 - s[0].0).hypot(s[1].1 - s[0].1)).sum()
}

fn polyline_project_range(
    px: f32,
    py: f32,
    pts: &[(f32, f32)],
    cum: &[f32],
    seg_lo: usize,
    seg_hi: usize,
) -> (f32, f32) {
    let mut best_d2 = f32::MAX;
    let mut best_s = 0.0f32;
    let last_seg = pts.len().saturating_sub(2);
    let lo = seg_lo.min(last_seg);
    let hi = seg_hi.min(last_seg);
    for si in lo..=hi {
        let (ax, ay) = pts[si];
        let (bx, by) = pts[si + 1];
        let abx = bx - ax;
        let aby = by - ay;
        let len_sq = abx * abx + aby * aby;
        if len_sq <= 1e-6 {
            continue;
        }
        let t = (((px - ax) * abx + (py - ay) * aby) / len_sq).clamp(0.0, 1.0);
        let qx = ax + abx * t;
        let qy = ay + aby * t;
        let d2 = (px - qx) * (px - qx) + (py - qy) * (py - qy);
        if d2 < best_d2 {
            best_d2 = d2;
            best_s = cum[si] + t * len_sq.sqrt();
        }
    }
    (best_d2.sqrt(), best_s)
}

fn polyline_signed_dist(px: f32, py: f32, poly: &[(f32, f32)], side_sign: f32) -> (f32, f32) {
    if poly.len() < 2 {
        if let Some(&(ax, ay)) = poly.first() {
            let d = (px - ax).hypot(py - ay);
            return (d, d);
        }
        return (f32::MAX, f32::MAX);
    }
    let mut best_d2 = f32::MAX;
    let mut best_signed = 0.0f32;
    for seg in poly.windows(2) {
        let (ax, ay) = seg[0];
        let (bx, by) = seg[1];
        let abx = bx - ax;
        let aby = by - ay;
        let len_sq = abx * abx + aby * aby;
        if len_sq <= 1e-6 {
            continue;
        }
        let t = (((px - ax) * abx + (py - ay) * aby) / len_sq).clamp(0.0, 1.0);
        let qx = ax + abx * t;
        let qy = ay + aby * t;
        let dx = px - qx;
        let dy = py - qy;
        let d2 = dx * dx + dy * dy;
        if d2 < best_d2 {
            best_d2 = d2;
            let inv_len = len_sq.sqrt().recip();
            let nx = -aby * inv_len * side_sign;
            let ny = abx * inv_len * side_sign;
            best_signed = dx * nx + dy * ny;
        }
    }
    (best_d2.sqrt(), best_signed)
}

fn seg_unit_tangent(pts: &[(f32, f32)], seg: usize) -> (f32, f32) {
    if pts.len() < 2 {
        return (1.0, 0.0);
    }
    let s = seg.min(pts.len() - 2);
    let dx = pts[s + 1].0 - pts[s].0;
    let dy = pts[s + 1].1 - pts[s].1;
    let l = dx.hypot(dy).max(1e-4);
    (dx / l, dy / l)
}

fn extract_ink(rgba: &[u8], w: usize, h: usize) -> Vec<f32> {
    let n = w * h;
    let mut transparent = 0usize;
    for i in 0..n {
        if rgba[i * 4 + 3] < 220 {
            transparent += 1;
        }
    }
    let mut ink = vec![0.0f32; n];
    if transparent * 10 >= n {
        for i in 0..n {
            ink[i] = f32::from(rgba[i * 4 + 3]) / 255.0;
        }
        return ink;
    }
    let step = (n / 4096).max(1);
    let mut lumas = Vec::with_capacity(n / step + 1);
    for i in (0..n).step_by(step) {
        let r = f32::from(rgba[i * 4]) / 255.0;
        let g = f32::from(rgba[i * 4 + 1]) / 255.0;
        let b = f32::from(rgba[i * 4 + 2]) / 255.0;
        lumas.push(0.299 * r + 0.587 * g + 0.114 * b);
    }
    lumas.sort_by(|a, b| a.total_cmp(b));
    let median = lumas.get(lumas.len() / 2).copied().unwrap_or(1.0);
    if median >= 0.35 {
        let bg = lumas.get((lumas.len() * 85) / 100).copied().unwrap_or(1.0);
        let denom = bg.max(0.25);
        for i in 0..n {
            let l = (0.299 * f32::from(rgba[i * 4])
                + 0.587 * f32::from(rgba[i * 4 + 1])
                + 0.114 * f32::from(rgba[i * 4 + 2]))
                / 255.0;
            ink[i] = ((bg - l) / denom).clamp(0.0, 1.0);
        }
    } else {
        let bg = lumas.get((lumas.len() * 15) / 100).copied().unwrap_or(0.0);
        let denom = (1.0 - bg).max(0.25);
        for i in 0..n {
            let l = (0.299 * f32::from(rgba[i * 4])
                + 0.587 * f32::from(rgba[i * 4 + 1])
                + 0.114 * f32::from(rgba[i * 4 + 2]))
                / 255.0;
            ink[i] = ((l - bg) / denom).clamp(0.0, 1.0);
        }
    }
    ink
}

#[inline]
fn sample_bilinear(ink: &[f32], w: usize, h: usize, x: f32, y: f32) -> f32 {
    if x < 0.0 || y < 0.0 || x > (w - 1) as f32 || y > (h - 1) as f32 {
        return 0.0;
    }
    let x0 = x.floor() as usize;
    let y0 = y.floor() as usize;
    let x1 = (x0 + 1).min(w - 1);
    let y1 = (y0 + 1).min(h - 1);
    let fx = x - x0 as f32;
    let fy = y - y0 as f32;
    let row0 = y0 * w;
    let row1 = y1 * w;
    let top = ink[row0 + x0] + (ink[row0 + x1] - ink[row0 + x0]) * fx;
    let bot = ink[row1 + x0] + (ink[row1 + x1] - ink[row1 + x0]) * fx;
    top + (bot - top) * fy
}

#[inline]
fn max_ink_near(ink: &[f32], w: usize, h: usize, x: f32, y: f32, radius: f32) -> f32 {
    let cx = x.round() as isize;
    let cy = y.round() as isize;
    let r = radius.ceil() as isize;
    let r2 = radius * radius;
    let mut best = 0.0f32;
    for dy in -r..=r {
        for dx in -r..=r {
            let nx = cx + dx;
            let ny = cy + dy;
            if nx < 0 || ny < 0 || nx >= w as isize || ny >= h as isize {
                continue;
            }
            let fx = nx as f32 - x;
            let fy = ny as f32 - y;
            if fx * fx + fy * fy <= r2 {
                let v = ink[ny as usize * w + nx as usize];
                if v > best {
                    best = v;
                }
            }
        }
    }
    best
}

#[inline]
fn inside_lasso_pixel(mask: &[u8], w: usize, h: usize, x: f32, y: f32, min_alpha: u8) -> bool {
    let xi = x.round() as isize;
    let yi = y.round() as isize;
    if xi < 0 || yi < 0 || xi >= w as isize || yi >= h as isize {
        return false;
    }
    mask[yi as usize * w + xi as usize] >= min_alpha
}

#[inline]
fn inside_lasso_strict(mask: &[u8], w: usize, h: usize, x: f32, y: f32) -> bool {
    let xi = x.round() as isize;
    let yi = y.round() as isize;
    if xi < 1 || yi < 1 || xi + 1 >= w as isize || yi + 1 >= h as isize {
        return false;
    }
    for (dx, dy) in [(0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)] {
        if mask[(yi + dy) as usize * w + (xi + dx) as usize] < 200 {
            return false;
        }
    }
    true
}

/// Checks if a clear low-ink valley exists between `a` and `b` (separates parallel strokes even 2px apart).
fn has_valley_between(ink: &[f32], w: usize, h: usize, a: (f32, f32), b: (f32, f32), thr: f32) -> bool {
    let dist = (b.0 - a.0).hypot(b.1 - a.1);
    if dist < 1.30 {
        return false;
    }
    let steps = (dist * 2.5).ceil().clamp(3.0, 14.0) as usize;
    let valley_thr = (thr * 0.72).clamp(0.08, 0.22);
    for s in 1..steps {
        let t = s as f32 / steps as f32;
        let mx = a.0 + (b.0 - a.0) * t;
        let my = a.1 + (b.1 - a.1) * t;
        if sample_bilinear(ink, w, h, mx, my) < valley_thr {
            return true;
        }
    }
    false
}

/// Strict 0.5px zero-gap bilinear ray continuity (returns pixel-equivalent length up to `max_dist`).
/// Never jumps across even a 1px white gap between parallel strokes, while staying solid on 1px staircases.
fn ray_continuity(
    ink: &[f32],
    w: usize,
    h: usize,
    x: f32,
    y: f32,
    dx: f32,
    dy: f32,
    max_dist: f32,
    thr: f32,
) -> f32 {
    let min_ink = (thr * 0.55).clamp(0.06, 0.18);
    let norm = (thr * 2.0).clamp(0.32, 0.48);
    let wf = (w - 1) as f32;
    let hf = (h - 1) as f32;
    let steps = (max_dist * 2.0).round().max(1.0) as usize;
    let mut score = 0.0f32;
    let mut misses = 0u32;
    for s in 1..=steps {
        let r = s as f32 * 0.5;
        let px = x + dx * r;
        let py = y + dy * r;
        if px < 0.0 || py < 0.0 || px > wf || py > hf {
            break;
        }
        let v = sample_bilinear(ink, w, h, px, py);
        if v >= min_ink {
            score += 0.5 * (v / norm).clamp(0.0, 1.0);
            misses = 0;
        } else {
            misses += 1;
            if misses >= 2 {
                break;
            }
        }
    }
    score
}

/// Measures the exact 1D cross-section perpendicular to `theta` at `(x, y)` (zero gap jumping).
/// Returns `(half_w, center_shift_along_normal, balance_0_to_1, peak_ink, ok)`.
fn measure_cross_section(
    ink: &[f32],
    w: usize,
    h: usize,
    x: f32,
    y: f32,
    theta: f32,
    thr: f32,
) -> (f32, f32, f32, f32, bool) {
    let peak = sample_bilinear(ink, w, h, x, y);
    if peak < thr * 0.65 {
        return (0.55, 0.0, 0.0, peak, false);
    }
    let (nx, ny) = (-theta.sin(), theta.cos());
    let edge_thr = (peak * 0.46).max(thr * 0.72);

    let mut d_pos = 0.0f32;
    let mut prev_v = peak;
    for step in 1..=30 {
        let d = step as f32 * 0.25;
        let v = sample_bilinear(ink, w, h, x + nx * d, y + ny * d);
        if v < edge_thr {
            let frac = ((prev_v - edge_thr) / (prev_v - v).max(1e-4)).clamp(0.0, 1.0);
            d_pos = (step - 1) as f32 * 0.25 + 0.25 * frac;
            break;
        }
        d_pos = d;
        prev_v = v;
    }

    let mut d_neg = 0.0f32;
    prev_v = peak;
    for step in 1..=30 {
        let d = step as f32 * 0.25;
        let v = sample_bilinear(ink, w, h, x - nx * d, y - ny * d);
        if v < edge_thr {
            let frac = ((prev_v - edge_thr) / (prev_v - v).max(1e-4)).clamp(0.0, 1.0);
            d_neg = (step - 1) as f32 * 0.25 + 0.25 * frac;
            break;
        }
        d_neg = d;
        prev_v = v;
    }

    let hw = ((d_pos + d_neg) * 0.5).clamp(0.45, 7.5);
    let shift = (d_pos - d_neg) * 0.5;
    let bal = d_pos.min(d_neg) / d_pos.max(d_neg).max(0.25);
    (hw, shift, bal, peak, true)
}

/// Evaluates continuous line response across 36 angles.
/// Returns `(best_bin, best_tot, second_tot, best_min_side, best_max_side, center_bal)`.
fn probe_orientation(
    ink: &[f32],
    w: usize,
    h: usize,
    x: f32,
    y: f32,
    max_dist: f32,
    thr: f32,
) -> (usize, f32, f32, f32, f32, f32) {
    let mut totals = [0.0f32; N_ANGLES];
    let mut mins = [0.0f32; N_ANGLES];
    let mut maxs = [0.0f32; N_ANGLES];
    let mut min_hw = f32::MAX;

    for bin in 0..N_ANGLES {
        let (dx, dy) = angle_cos_sin(bin);
        let p = ray_continuity(ink, w, h, x, y, dx, dy, max_dist, thr);
        let n = ray_continuity(ink, w, h, x, y, -dx, -dy, max_dist, thr);
        totals[bin] = p + n;
        mins[bin] = p.min(n);
        maxs[bin] = p.max(n);
        let hw = (p + n) * 0.5;
        if hw < min_hw {
            min_hw = hw;
        }
    }
    let min_hw = min_hw.min(6.0);

    let mut best_bin = 0usize;
    let mut best_tot = 0.0f32;
    for (bin, &t) in totals.iter().enumerate() {
        if t > best_tot {
            best_tot = t;
            best_bin = bin;
        }
    }

    let perp_bin = (best_bin + N_ANGLES / 2) % N_ANGLES;
    let center_bal = mins[perp_bin] / maxs[perp_bin].max(0.25);

    let mut second_tot = 0.0f32;
    for (bin, &t) in totals.iter().enumerate() {
        let bd = bin_diff(bin, best_bin);
        if bd >= 3 {
            let sin_d = (bd as f32 * BIN_RAD).sin().max(0.22);
            let self_half = (min_hw + 0.55) / sin_d;
            if mins[bin] >= (self_half + 1.2).max(2.0) && t >= (2.0 * self_half + 2.4).max(4.8) && t > second_tot {
                second_tot = t;
            }
        }
    }

    (best_bin, best_tot, second_tot, mins[best_bin], maxs[best_bin], center_bal)
}

/// Checks if a secondary line crosses `(x, y)` using the strand's OWN known half-width `known_hw`
/// (so thick solid-black crossing diamonds never inflate the threshold and hide real crossings).
fn has_crossing_at(
    ink: &[f32],
    w: usize,
    h: usize,
    x: f32,
    y: f32,
    theta: f32,
    known_hw: f32,
    thr: f32,
) -> bool {
    let cur_bin = angle_to_bin(theta);
    let max_dist = (9.0 + known_hw * 3.0).clamp(9.0, 16.0);
    for bin in 0..N_ANGLES {
        let bd = bin_diff(bin, cur_bin);
        if bd < 3 {
            continue;
        }
        let sin_d = (bd as f32 * BIN_RAD).sin().max(0.22);
        let self_half = (known_hw + 0.55) / sin_d;
        let need_min = (self_half + 1.2).max(2.0);
        if need_min > max_dist - 0.5 {
            continue;
        }
        let (dx, dy) = angle_cos_sin(bin);
        let p = ray_continuity(ink, w, h, x, y, dx, dy, max_dist, thr);
        let n = ray_continuity(ink, w, h, x, y, -dx, -dy, max_dist, thr);
        if p >= need_min && n >= need_min && p + n >= (2.0 * self_half + 2.4).max(5.0) {
            return true;
        }
    }
    false
}

#[derive(Clone)]
struct Strand {
    pts: Vec<(f32, f32)>,
    cum_s: Vec<f32>,
    half_w: f32,
    mean_ink: f32,
    total_len: f32,
    mean_dir: (f32, f32),
    open_start: bool,
    open_end: bool,
}

impl Strand {
    fn score(&self) -> f32 {
        let open_bonus = f32::from(u8::from(self.open_start)) + f32::from(u8::from(self.open_end));
        self.half_w * 28.0 + self.mean_ink * 25.0 + self.total_len.min(180.0) * 0.25 + open_bonus * 8.0
    }
}

fn trace_direction(
    ink: &[f32],
    w: usize,
    h: usize,
    start: (f32, f32),
    init_theta: f32,
    init_hw: f32,
    thr: f32,
) -> Vec<(f32, f32)> {
    const DELTAS: [f32; 5] = [-0.14, -0.07, 0.0, 0.07, 0.14];
    let wf = (w - 1) as f32;
    let hf = (h - 1) as f32;

    let mut out = Vec::with_capacity(80);
    let mut cur = start;
    let mut theta = init_theta;
    let mut cur_hw = init_hw.clamp(0.45, 6.0);
    let mut miss = 0usize;
    let mut cross_cooldown = 0u8;

    for step in 0..280 {
        let look_dist = (8.0 + cur_hw * 3.5).clamp(8.0, 16.0);
        let mut best_theta = theta;
        let mut best_score = -1.0f32;
        for &dt in &DELTAS {
            let ct = theta + dt;
            let s = ray_continuity(ink, w, h, cur.0, cur.1, ct.cos(), ct.sin(), look_dist, thr)
                - 0.38 * (dt.abs() / 0.14);
            if s > best_score {
                best_score = s;
                best_theta = ct;
            }
        }

        let probe_theta = if cross_cooldown > 0 { theta } else { best_theta };
        let (dx, dy) = (probe_theta.cos(), probe_theta.sin());
        let mut q = (cur.0 + dx * TRACE_STEP, cur.1 + dy * TRACE_STEP);
        if q.0 < 0.0 || q.1 < 0.0 || q.0 > wf || q.1 > hf {
            break;
        }

        let at_cross = has_crossing_at(ink, w, h, q.0, q.1, probe_theta, cur_hw, thr);
        if at_cross {
            cross_cooldown = 2;
        } else if cross_cooldown > 0 {
            cross_cooldown -= 1;
        }

        // Exact sub-pixel centerline snapping only when clear of crossings.
        if !at_cross && cross_cooldown == 0 {
            let (hw, shift, _bal, _pk, ok) = measure_cross_section(ink, w, h, q.0, q.1, probe_theta, thr);
            if ok && hw <= cur_hw * 1.45 + 0.45 {
                let (nx, ny) = (-dy, dx);
                let max_shift = if cur_hw <= 0.85 { 0.32 } else { 0.55 };
                let clamped = shift.clamp(-max_shift, max_shift);
                q.0 = (q.0 + nx * clamped).clamp(0.0, wf);
                q.1 = (q.1 + ny * clamped).clamp(0.0, hf);
                cur_hw = cur_hw * 0.85 + hw * 0.15;
            }
        }

        let here = max_ink_near(ink, w, h, q.0, q.1, (cur_hw * 0.70).clamp(0.72, 1.45));
        if here >= thr * 0.50 {
            miss = 0;
        } else {
            let ahead = ray_continuity(ink, w, h, q.0, q.1, theta.cos(), theta.sin(), 5.0, thr);
            miss += 1;
            if miss >= 3 || ahead < 1.0 {
                break;
            }
        }

        if !at_cross && cross_cooldown == 0 {
            let dtheta = wrap_angle_pi(best_theta - theta);
            theta += dtheta * 0.35;
        }

        cur = q;
        out.push(cur);

        if step >= 16 && (cur.0 - start.0).hypot(cur.1 - start.1) < 2.0 {
            break;
        }
    }

    if miss > 0 && out.len() >= miss {
        out.truncate(out.len() - miss);
    }
    out
}

fn measure_strand_stats(ink: &[f32], w: usize, h: usize, pts: &[(f32, f32)], thr: f32) -> (f32, f32) {
    // Pass 1: collect all raw cross-sections and use the 25th percentile as a crossing-immune width estimate.
    let mut raw_hws = Vec::with_capacity(pts.len());
    let mut raw_entries: Vec<(usize, f32, f32, f32)> = Vec::with_capacity(pts.len());
    for i in 0..pts.len() {
        let p = pts[i];
        let a = pts[i.saturating_sub(1)];
        let b = pts[(i + 1).min(pts.len() - 1)];
        let dx = b.0 - a.0;
        let dy = b.1 - a.1;
        if dx.hypot(dy) < 1e-4 {
            continue;
        }
        let theta = dy.atan2(dx);
        let (hw, _sh, _bal, pk, ok) = measure_cross_section(ink, w, h, p.0, p.1, theta, thr);
        if ok {
            raw_hws.push(hw);
            raw_entries.push((i, theta, hw, pk));
        }
    }
    if raw_hws.is_empty() {
        return (0.55, 0.5);
    }
    raw_hws.sort_by(|a, b| a.total_cmp(b));
    let rough_hw = raw_hws[raw_hws.len() / 4];

    // Pass 2: take median width & ink strictly on clean non-crossing segments.
    let mut clean_hws = Vec::with_capacity(raw_entries.len());
    let mut ink_sum = 0.0f32;
    let mut ink_cnt = 0usize;
    for &(i, theta, hw, pk) in &raw_entries {
        let p = pts[i];
        if hw <= rough_hw * 1.65 + 0.5 && !has_crossing_at(ink, w, h, p.0, p.1, theta, rough_hw, thr) {
            clean_hws.push(hw);
            ink_sum += pk;
            ink_cnt += 1;
        }
    }

    let half_w = if !clean_hws.is_empty() {
        clean_hws.sort_by(|a, b| a.total_cmp(b));
        clean_hws[clean_hws.len() / 2]
    } else {
        rough_hw
    };
    let mean_ink = if ink_cnt > 0 {
        (ink_sum / ink_cnt as f32).clamp(0.0, 1.0)
    } else {
        let s: f32 = raw_entries.iter().map(|e| e.3).sum();
        (s / raw_entries.len() as f32).clamp(0.0, 1.0)
    };
    (half_w.clamp(0.45, 7.5), mean_ink)
}

fn mean_strand_dir(pts: &[(f32, f32)]) -> (f32, f32) {
    if pts.len() < 2 {
        return (1.0, 0.0);
    }
    let mut c2 = 0.0f32;
    let mut s2 = 0.0f32;
    for seg in pts.windows(2) {
        let dx = seg[1].0 - seg[0].0;
        let dy = seg[1].1 - seg[0].1;
        let len = dx.hypot(dy);
        if len < 1e-4 {
            continue;
        }
        let theta = dy.atan2(dx);
        c2 += (2.0 * theta).cos() * len;
        s2 += (2.0 * theta).sin() * len;
    }
    let avg = 0.5 * s2.atan2(c2);
    (avg.cos(), avg.sin())
}

fn end_tangent(pts: &[(f32, f32)], at_start: bool) -> (f32, f32) {
    let k = 6usize.min(pts.len().saturating_sub(1)).max(1);
    if at_start {
        let dx = pts[0].0 - pts[k].0;
        let dy = pts[0].1 - pts[k].1;
        let l = dx.hypot(dy).max(1e-4);
        (dx / l, dy / l)
    } else {
        let n = pts.len();
        let dx = pts[n - 1].0 - pts[n - 1 - k].0;
        let dy = pts[n - 1].1 - pts[n - 1 - k].1;
        let l = dx.hypot(dy).max(1e-4);
        (dx / l, dy / l)
    }
}

/// Valley-aware duplicate check: rejects phantom double traces inside a single thick stroke,
/// while preserving closely packed parallel strokes separated by a white gap.
fn is_duplicate_strand(
    candidate: &[(f32, f32)],
    existing: &[Strand],
    ink: &[f32],
    w: usize,
    h: usize,
    thr: f32,
) -> bool {
    if candidate.len() < 2 || existing.is_empty() {
        return false;
    }
    let cdir = mean_strand_dir(candidate);
    for ex in existing {
        let dot = (cdir.0 * ex.mean_dir.0 + cdir.1 * ex.mean_dir.1).abs();
        if dot < 0.90 {
            continue;
        }
        let dup_tol = (ex.half_w + 0.85).clamp(1.15, 3.6);
        let mut hits = 0usize;
        for &(px, py) in candidate {
            let (d, q) = polyline_closest(px, py, &ex.pts);
            if d <= dup_tol && (d <= 1.15 || !has_valley_between(ink, w, h, (px, py), q, thr)) {
                hits += 1;
            }
        }
        if hits * 100 >= candidate.len() * 55 {
            return true;
        }
    }
    false
}

/// Ensures a candidate strand owns real ink pixels outside all already-extracted strands
/// (of ANY orientation), eliminating phantom bridge/chord segments inside thick crossing diamonds.
fn has_exclusive_ink(
    candidate: &[(f32, f32)],
    existing: &[Strand],
    ink: &[f32],
    w: usize,
    h: usize,
    thr: f32,
) -> bool {
    if existing.is_empty() {
        return true;
    }
    let min_ink = (thr * 0.45).clamp(0.06, 0.16);
    let mut ink_pts = 0usize;
    let mut excl_pts = 0usize;
    for &(px, py) in candidate {
        if sample_bilinear(ink, w, h, px, py) < min_ink {
            continue;
        }
        ink_pts += 1;
        let covered = existing
            .iter()
            .any(|ex| polyline_dist(px, py, &ex.pts) <= ex.half_w + 0.55);
        if !covered {
            excl_pts += 1;
        }
    }
    excl_pts >= 4 && excl_pts * 100 >= ink_pts.max(1) * 22
}

fn has_ink_support(ink: &[f32], w: usize, h: usize, pts: &[(f32, f32)], thr: f32) -> bool {
    if pts.is_empty() {
        return false;
    }
    let mut hits = 0usize;
    for &(px, py) in pts {
        if max_ink_near(ink, w, h, px, py, 0.72) >= thr * 0.48 {
            hits += 1;
        }
    }
    hits * 100 >= pts.len() * 72
}

fn mark_strand_angles(
    used_angles: &mut [u64],
    ink: &[f32],
    w: usize,
    h: usize,
    pts: &[(f32, f32)],
    half_w: f32,
    thr: f32,
) {
    let max_d = (half_w + 0.45).max(0.90);
    let rad = max_d.ceil() as isize;
    for seg in pts.windows(2) {
        let dx = seg[1].0 - seg[0].0;
        let dy = seg[1].1 - seg[0].1;
        if dx.hypot(dy) < 1e-4 {
            continue;
        }
        let bin = angle_to_bin(dy.atan2(dx));
        let mut mask = 0u64;
        for db in -3isize..=3 {
            let b = (bin as isize + db).rem_euclid(N_ANGLES as isize) as usize;
            mask |= 1u64 << b;
        }
        let mx = ((seg[0].0 + seg[1].0) * 0.5).round() as isize;
        let my = ((seg[0].1 + seg[1].1) * 0.5).round() as isize;
        for oy in -rad..=rad {
            for ox in -rad..=rad {
                let nx = mx + ox;
                let ny = my + oy;
                if nx < 0 || ny < 0 || nx >= w as isize || ny >= h as isize {
                    continue;
                }
                let nidx = ny as usize * w + nx as usize;
                if ink[nidx] < thr * 0.50 {
                    continue;
                }
                let (d, qx, qy) = point_to_segment_closest(nx as f32, ny as f32, seg[0].0, seg[0].1, seg[1].0, seg[1].1);
                if d <= max_d && (d <= half_w.max(1.05) || !has_valley_between(ink, w, h, (qx, qy), (nx as f32, ny as f32), thr)) {
                    used_angles[nidx] |= mask;
                }
            }
        }
    }
}

fn is_open_endpoint(pt: (f32, f32), lasso_mask: &[u8], w: usize, h: usize) -> bool {
    if pt.0 <= 2.5 || pt.1 <= 2.5 || pt.0 >= (w as f32 - 3.5) || pt.1 >= (h as f32 - 3.5) {
        return true;
    }
    !inside_lasso_pixel(lasso_mask, w, h, pt.0, pt.1, 128)
}

fn make_strand(pts: Vec<(f32, f32)>, ink: &[f32], lasso_mask: &[u8], w: usize, h: usize, thr: f32) -> Strand {
    let cum_s = polyline_cum_s(&pts);
    let total_len = cum_s.last().copied().unwrap_or(0.0);
    let (half_w, mean_ink) = measure_strand_stats(ink, w, h, &pts, thr);
    let mean_dir = mean_strand_dir(&pts);
    let open_start = is_open_endpoint(*pts.first().unwrap(), lasso_mask, w, h);
    let open_end = is_open_endpoint(*pts.last().unwrap(), lasso_mask, w, h);
    Strand { pts, cum_s, half_w, mean_ink, total_len, mean_dir, open_start, open_end }
}

fn point_at_arc(pts: &[(f32, f32)], cum: &[f32], s: f32) -> (f32, f32) {
    if pts.is_empty() {
        return (0.0, 0.0);
    }
    if s <= 0.0 || pts.len() == 1 {
        return pts[0];
    }
    let total = *cum.last().unwrap_or(&0.0);
    if s >= total {
        return *pts.last().unwrap();
    }
    let mut lo = 0usize;
    let mut hi = pts.len() - 1;
    while lo + 1 < hi {
        let mid = (lo + hi) / 2;
        if cum[mid] <= s {
            lo = mid;
        } else {
            hi = mid;
        }
    }
    let seg_len = (cum[hi] - cum[lo]).max(1e-5);
    let t = ((s - cum[lo]) / seg_len).clamp(0.0, 1.0);
    (
        pts[lo].0 + (pts[hi].0 - pts[lo].0) * t,
        pts[lo].1 + (pts[hi].1 - pts[lo].1) * t,
    )
}

/// Merges two collinear segments of the SAME stroke that overlap across a dense crossing.
/// Valley checks guarantee distinct parallel strokes are never merged.
fn try_overlap_merge(
    a: &Strand,
    b: &Strand,
    ink: &[f32],
    w: usize,
    h: usize,
    thr: f32,
) -> Option<(f32, Vec<(f32, f32)>)> {
    let dot = (a.mean_dir.0 * b.mean_dir.0 + a.mean_dir.1 * b.mean_dir.1).abs();
    if dot < 0.92 || a.pts.len() < 4 || b.pts.len() < 4 {
        return None;
    }
    let va = (a.pts.last()?.0 - a.pts[0].0, a.pts.last()?.1 - a.pts[0].1);
    let vb = (b.pts.last()?.0 - b.pts[0].0, b.pts.last()?.1 - b.pts[0].1);
    let mut pb = b.pts.clone();
    if va.0 * vb.0 + va.1 * vb.1 < 0.0 {
        pb.reverse();
    }
    let cb = polyline_cum_s(&pb);
    let len_a = a.total_len;
    let len_b = cb.last().copied().unwrap_or(0.0);
    if len_a < 6.0 || len_b < 6.0 {
        return None;
    }
    let tol = (a.half_w.max(b.half_w) + 1.0).clamp(1.25, 2.8);

    let mut best: Option<(f32, Vec<(f32, f32)>)> = None;
    for (p1, c1, l1, p2, c2, l2) in [
        (&a.pts[..], &a.cum_s[..], len_a, &pb[..], &cb[..], len_b),
        (&pb[..], &cb[..], len_b, &a.pts[..], &a.cum_s[..], len_a),
    ] {
        let p_end1 = *p1.last().unwrap();
        let p_start2 = p2[0];
        let (d_start2, q_on_1) = polyline_closest(p_start2.0, p_start2.1, p1);
        let (d_end1, q_on_2) = polyline_closest(p_end1.0, p_end1.1, p2);
        if d_start2 > tol || d_end1 > tol {
            continue;
        }
        let (_, s1_start) = polyline_project_range(p_start2.0, p_start2.1, p1, c1, 0, p1.len().saturating_sub(2));
        let (_, s2_end) = polyline_project_range(p_end1.0, p_end1.1, p2, c2, 0, p2.len().saturating_sub(2));
        if s1_start < 2.0 || s1_start > l1 - 1.0 || s2_end < 1.0 || s2_end > l2 - 2.0 {
            continue;
        }
        let ov_len = (l1 - s1_start).max(s2_end);
        if ov_len > 42.0 || ov_len >= 0.70 * l1.min(l2) {
            continue;
        }
        if has_valley_between(ink, w, h, p_start2, q_on_1, thr) || has_valley_between(ink, w, h, p_end1, q_on_2, thr) {
            continue;
        }
        let m1 = point_at_arc(p1, c1, (s1_start + l1) * 0.5);
        let m2 = point_at_arc(p2, c2, s2_end * 0.5);
        if (m1.0 - m2.0).hypot(m1.1 - m2.1) > tol || has_valley_between(ink, w, h, m1, m2, thr) {
            continue;
        }

        let steps = (ov_len / TRACE_STEP).ceil().clamp(2.0, 50.0) as usize;
        let mut merged = Vec::with_capacity(p1.len() + p2.len());
        for (k, &pt) in p1.iter().enumerate() {
            if c1[k] < s1_start - 0.1 {
                merged.push(pt);
            }
        }
        for m in 0..=steps {
            let t = m as f32 / steps as f32;
            let q1 = point_at_arc(p1, c1, s1_start + t * (l1 - s1_start));
            let q2 = point_at_arc(p2, c2, t * s2_end);
            merged.push((q1.0 * (1.0 - t) + q2.0 * t, q1.1 * (1.0 - t) + q2.1 * t));
        }
        for (k, &pt) in p2.iter().enumerate() {
            if c2[k] > s2_end + 0.1 {
                merged.push(pt);
            }
        }
        let cost = d_start2 + d_end1;
        if best.as_ref().is_none_or(|b| cost < b.0) {
            best = Some((cost, merged));
        }
    }
    best
}

fn stitch_strands(mut strands: Vec<Strand>, ink: &[f32], lasso_mask: &[u8], w: usize, h: usize, thr: f32) -> Vec<Strand> {
    loop {
        let mut best_gap: Option<(f32, usize, bool, usize, bool)> = None;
        for i in 0..strands.len() {
            for j in (i + 1)..strands.len() {
                for ei in [false, true] {
                    let pi = if ei { *strands[i].pts.first().unwrap() } else { *strands[i].pts.last().unwrap() };
                    let ti = end_tangent(&strands[i].pts, ei);
                    for ej in [false, true] {
                        let pj = if ej { *strands[j].pts.first().unwrap() } else { *strands[j].pts.last().unwrap() };
                        let dx = pj.0 - pi.0;
                        let dy = pj.1 - pi.1;
                        let dist = dx.hypot(dy);
                        if dist > 10.0 || dist < 0.01 {
                            continue;
                        }
                        let tj = end_tangent(&strands[j].pts, ej);
                        let gdir = (dx / dist, dy / dist);
                        let ai = ti.0 * gdir.0 + ti.1 * gdir.1;
                        let aj = -(tj.0 * gdir.0 + tj.1 * gdir.1);
                        if ai >= 0.91 && aj >= 0.91 && (dist <= 4.0 || !has_valley_between(ink, w, h, pi, pj, thr)) {
                            if best_gap.is_none_or(|b| dist < b.0) {
                                best_gap = Some((dist, i, ei, j, ej));
                            }
                        }
                    }
                }
            }
        }
        if let Some((_, i, ei, j, ej)) = best_gap {
            let mut sj = strands.remove(j);
            let mut si = strands.remove(i);
            if ei {
                si.pts.reverse();
            }
            if !ej {
                sj.pts.reverse();
            }
            si.pts.extend(sj.pts);
            strands.push(make_strand(si.pts, ink, lasso_mask, w, h, thr));
            continue;
        }

        let mut best_ov: Option<(f32, usize, usize, Vec<(f32, f32)>)> = None;
        for i in 0..strands.len() {
            for j in (i + 1)..strands.len() {
                if let Some((cost, merged)) = try_overlap_merge(&strands[i], &strands[j], ink, w, h, thr) {
                    if best_ov.as_ref().is_none_or(|b| cost < b.0) {
                        best_ov = Some((cost, i, j, merged));
                    }
                }
            }
        }
        if let Some((_, i, j, merged)) = best_ov {
            strands.remove(j);
            strands.remove(i);
            strands.push(make_strand(merged, ink, lasso_mask, w, h, thr));
            continue;
        }
        break;
    }
    strands
}

fn extract_strands(ink: &[f32], lasso_mask: &[u8], w: usize, h: usize, thr: f32) -> Vec<Strand> {
    let n = w * h;
    let wf = (w - 1) as f32;
    let hf = (h - 1) as f32;
    let mut seeds: Vec<(f32, usize, usize)> = Vec::new();
    let mut used_angles = vec![0u64; n];

    for y in 0..h {
        let row = y * w;
        for x in 0..w {
            let idx = row + x;
            if ink[idx] < thr {
                continue;
            }
            let (bin, tot, sec, min_side, max_side, center_bal) =
                probe_orientation(ink, w, h, x as f32, y as f32, 11.0, thr);
            if min_side >= 2.6 && tot >= 6.8 && sec <= tot * 0.66 {
                let prio = (tot - sec * 0.45) * (0.45 + 0.55 * ink[idx])
                    + center_bal * 3.0
                    + if lasso_mask[idx] >= 128 { 1.5 } else { 0.0 };
                seeds.push((prio, idx, bin));
            } else if max_side >= 4.2 && sec <= tot * 0.66 {
                let prio = max_side * 0.45 * (0.45 + 0.55 * ink[idx]) + center_bal * 1.5;
                seeds.push((prio, idx, bin));
            }
        }
    }
    seeds.sort_by(|a, b| b.0.total_cmp(&a.0));

    let mut strands = Vec::new();
    for (_prio, idx, bin) in seeds {
        if strands.len() >= 128 {
            break;
        }
        if (used_angles[idx] & (1u64 << bin)) != 0 {
            continue;
        }
        let raw_x = (idx % w) as f32;
        let raw_y = (idx / w) as f32;
        let theta = (bin as f32) * BIN_RAD;

        // Snap seed directly onto the true cross-section centerline before tracing.
        let (seed_hw, shift, _bal, _pk, ok) = measure_cross_section(ink, w, h, raw_x, raw_y, theta, thr);
        let (sx, sy, init_hw) = if ok && seed_hw <= 5.5 {
            let (nx, ny) = (-theta.sin(), theta.cos());
            let clamped = shift.clamp(-seed_hw, seed_hw);
            ((raw_x + nx * clamped).clamp(0.0, wf), (raw_y + ny * clamped).clamp(0.0, hf), seed_hw)
        } else {
            (raw_x, raw_y, 0.55)
        };

        let fwd = trace_direction(ink, w, h, (sx, sy), theta, init_hw, thr);
        let bwd = trace_direction(ink, w, h, (sx, sy), theta + std::f32::consts::PI, init_hw, thr);

        let mut pts = Vec::with_capacity(bwd.len() + 1 + fwd.len());
        pts.extend(bwd.into_iter().rev());
        pts.push((sx, sy));
        pts.extend(fwd);

        let total_len = polyline_len(&pts);
        if pts.len() < 4 || total_len < 6.0 {
            continue;
        }
        if !has_ink_support(ink, w, h, &pts, thr) {
            continue;
        }
        if is_duplicate_strand(&pts, &strands, ink, w, h, thr) {
            continue;
        }
        if !has_exclusive_ink(&pts, &strands, ink, w, h, thr) {
            continue;
        }
        let strand = make_strand(pts, ink, lasso_mask, w, h, thr);
        mark_strand_angles(&mut used_angles, ink, w, h, &strand.pts, strand.half_w, thr);
        strands.push(strand);
    }

    stitch_strands(strands, ink, lasso_mask, w, h, thr)
}

#[derive(Clone)]
struct Crossing {
    a: usize,
    b: usize,
    ix: f32,
    iy: f32,
    a_seg: usize,
    b_seg: usize,
    a_s: f32,
    b_s: f32,
    sin_ang: f32,
}

fn find_crossings(strands: &[Strand], lasso_mask: &[u8], w: usize, h: usize) -> Vec<Crossing> {
    let mut crossings: Vec<Crossing> = Vec::new();
    for i in 0..strands.len() {
        let pa = &strands[i].pts;
        let ca = &strands[i].cum_s;
        let last_a = pa.len().saturating_sub(2);
        for j in (i + 1)..strands.len() {
            let pb = &strands[j].pts;
            let cb = &strands[j].cum_s;
            let last_b = pb.len().saturating_sub(2);
            let mut pair_hits: Vec<Crossing> = Vec::new();

            for sa in 0..pa.len().saturating_sub(1) {
                let (ax, ay) = pa[sa];
                let (bx, by) = pa[sa + 1];
                let abx = bx - ax;
                let aby = by - ay;
                let len_a = abx.hypot(aby);
                if len_a < 1e-4 {
                    continue;
                }
                for sb in 0..pb.len().saturating_sub(1) {
                    let (cx, cy) = pb[sb];
                    let (dx, dy) = pb[sb + 1];
                    let cdx = dx - cx;
                    let cdy = dy - cy;
                    let len_b = cdx.hypot(cdy);
                    if len_b < 1e-4 {
                        continue;
                    }
                    let denom = abx * cdy - aby * cdx;
                    let cos_ang = ((abx * cdx + aby * cdy) / (len_a * len_b)).abs().clamp(0.0, 1.0);
                    // Allow acute hair crossings down to ~11 degrees.
                    if denom.abs() < 1e-5 || cos_ang > 0.982 {
                        continue;
                    }
                    let acx = cx - ax;
                    let acy = cy - ay;
                    let u = (acx * cdy - acy * cdx) / denom;
                    let v = (acx * aby - acy * abx) / denom;

                    let u_lo = if sa == 0 { -0.5 } else { 0.0 };
                    let u_hi = if sa == last_a { 1.5 } else { 1.0 };
                    let v_lo = if sb == 0 { -0.5 } else { 0.0 };
                    let v_hi = if sb == last_b { 1.5 } else { 1.0 };
                    if u < u_lo || u > u_hi || v < v_lo || v > v_hi {
                        continue;
                    }

                    let ix = ax + abx * u;
                    let iy = ay + aby * u;
                    // Strictly inside lasso so glancing the rim never causes unwanted offside cuts.
                    if !inside_lasso_pixel(lasso_mask, w, h, ix, iy, 180) {
                        continue;
                    }
                    if pair_hits.iter().any(|c| (c.ix - ix).hypot(c.iy - iy) < 2.2) {
                        continue;
                    }
                    let a_s = (ca[sa] + u.clamp(0.0, 1.0) * len_a).clamp(0.0, strands[i].total_len);
                    let b_s = (cb[sb] + v.clamp(0.0, 1.0) * len_b).clamp(0.0, strands[j].total_len);
                    let sin_ang = (1.0 - cos_ang * cos_ang).max(0.036).sqrt();
                    pair_hits.push(Crossing { a: i, b: j, ix, iy, a_seg: sa, b_seg: sb, a_s, b_s, sin_ang });
                }
            }
            crossings.extend(pair_hits);
        }
    }
    crossings
}

fn arc_split(pts: &[(f32, f32)], seg_idx: usize, ix: f32, iy: f32) -> (Vec<(f32, f32)>, f32, Vec<(f32, f32)>, f32) {
    let mut left = Vec::with_capacity(seg_idx + 2);
    for p in &pts[..=seg_idx.min(pts.len() - 1)] {
        left.push(*p);
    }
    left.push((ix, iy));
    let len_l = polyline_len(&left);

    let start_r = (seg_idx + 1).min(pts.len() - 1);
    let mut right = Vec::with_capacity(pts.len() - start_r + 1);
    right.push((ix, iy));
    for p in &pts[start_r..] {
        right.push(*p);
    }
    let len_r = polyline_len(&right);
    (left, len_l, right, len_r)
}

fn sub_polyline_around(pts: &[(f32, f32)], seg_idx: usize, ix: f32, iy: f32, max_arc: f32) -> Vec<(f32, f32)> {
    let mut back = Vec::new();
    let mut acc = 0.0f32;
    let mut prev = (ix, iy);
    for k in (0..=seg_idx.min(pts.len() - 1)).rev() {
        let p = pts[k];
        acc += (p.0 - prev.0).hypot(p.1 - prev.1);
        back.push(p);
        prev = p;
        if acc >= max_arc {
            break;
        }
    }
    back.reverse();
    back.push((ix, iy));
    acc = 0.0;
    prev = (ix, iy);
    for p in &pts[(seg_idx + 1).min(pts.len())..] {
        acc += (p.0 - prev.0).hypot(p.1 - prev.1);
        back.push(*p);
        prev = *p;
        if acc >= max_arc {
            break;
        }
    }
    back
}

/// Assigns participating strands to orientation families and ranks ONLY participating families (0..num_fams).
fn assign_orientation_families(strands: &[Strand], crossings: &[Crossing]) -> (Vec<usize>, Vec<bool>, usize) {
    let m = strands.len();
    let mut participates = vec![false; m];
    for c in crossings {
        participates[c.a] = true;
        participates[c.b] = true;
    }

    let strand_bins: Vec<usize> = strands
        .iter()
        .map(|s| angle_to_bin(s.mean_dir.1.atan2(s.mean_dir.0)))
        .collect();

    let mut assigned = vec![usize::MAX; m];
    let mut fam_count = 0usize;

    loop {
        let mut hist = [0.0f32; N_ANGLES];
        let mut any_left = false;
        for i in 0..m {
            if assigned[i] == usize::MAX && participates[i] {
                any_left = true;
                hist[strand_bins[i]] += strands[i].total_len.max(8.0);
            }
        }
        if !any_left {
            break;
        }

        let mut best_bin = 0usize;
        let mut best_w = -1.0f32;
        for b in 0..N_ANGLES {
            let prev = (b + N_ANGLES - 1) % N_ANGLES;
            let next = (b + 1) % N_ANGLES;
            let val = 0.2 * hist[prev] + 0.6 * hist[b] + 0.2 * hist[next];
            if val > best_w {
                best_w = val;
                best_bin = b;
            }
        }

        let mut grabbed = 0usize;
        for i in 0..m {
            if assigned[i] == usize::MAX && participates[i] && bin_diff(strand_bins[i], best_bin) <= 3 {
                assigned[i] = fam_count;
                grabbed += 1;
            }
        }
        if grabbed == 0 {
            break;
        }
        fam_count += 1;
        if fam_count >= 8 {
            break;
        }
    }

    // Any remaining participating strands fall into their nearest existing family.
    if fam_count == 0 {
        return (vec![0; m], participates, 0);
    }
    for i in 0..m {
        if participates[i] && assigned[i] == usize::MAX {
            assigned[i] = fam_count - 1;
        }
    }

    let mut fam_scores = vec![(0.0f32, 0usize); fam_count];
    for (i, s) in strands.iter().enumerate() {
        let f = assigned[i];
        if f < fam_count {
            fam_scores[f].0 += s.score();
            fam_scores[f].1 += 1;
        }
    }

    let mut order: Vec<(usize, f32)> = fam_scores
        .into_iter()
        .enumerate()
        .filter(|&(_, (_, cnt))| cnt > 0)
        .map(|(f, (sum, cnt))| (f, sum / cnt as f32))
        .collect();
    order.sort_by(|a, b| b.1.total_cmp(&a.1));

    let active_fams = order.len();
    let mut rank_of_fam = vec![0usize; fam_count];
    for (rank, (f, _)) in order.into_iter().enumerate() {
        rank_of_fam[f] = rank;
    }

    let ranks = assigned
        .into_iter()
        .map(|f| if f < fam_count { rank_of_fam[f] } else { usize::MAX })
        .collect();
    (ranks, participates, active_fams.saturating_sub(1))
}

#[derive(Clone)]
struct LosingHit {
    win_idx: usize,
    win_seg: usize,
    lose_seg: usize,
    lose_s: f32,
    ix: f32,
    iy: f32,
    sin_ang: f32,
}

fn protect_strands_factor(
    xf: f32,
    yf: f32,
    strands: &[Strand],
    protected_indices: &[usize],
) -> f32 {
    let mut factor = 1.0f32;
    for &wi in protected_indices {
        let ws = &strands[wi];
        let d_other = polyline_dist(xf, yf, &ws.pts);
        let (inner, outer) = wall_bounds(ws.half_w);
        if d_other <= inner {
            return 0.0;
        }
        if d_other < outer {
            factor = factor.min(smoothstep(inner, outer, d_other));
        }
    }
    factor
}

/// Partitions sorted crossings along a losing strand into distinct hair-lock ribbons.
/// Prevents merging two separate hair locks across an empty gap when the lasso is drawn large.
fn split_into_ribbon_groups(
    hits: &[LosingHit],
    strands: &[Strand],
    rank_of: &[usize],
) -> Vec<(usize, usize)> {
    if hits.is_empty() {
        return Vec::new();
    }
    // Step 1: rough splits where consecutive winning strands have different families, non-parallel directions,
    // or perpendicular spacing > 26 px.
    let mut rough: Vec<(usize, usize)> = Vec::new();
    let mut start = 0usize;
    for k in 0..hits.len().saturating_sub(1) {
        let ha = &hits[k];
        let hb = &hits[k + 1];
        let sa = &strands[ha.win_idx];
        let sb = &strands[hb.win_idx];
        let same_fam = rank_of[ha.win_idx] == rank_of[hb.win_idx];
        let dir_dot = (sa.mean_dir.0 * sb.mean_dir.0 + sa.mean_dir.1 * sb.mean_dir.1).abs();
        let ds = (hb.lose_s - ha.lose_s).max(0.0);
        let d_perp = ds * 0.5 * (ha.sin_ang + hb.sin_ang);
        if !same_fam || dir_dot < 0.85 || d_perp > 26.0 || ds > 55.0 {
            rough.push((start, k));
            start = k + 1;
        }
    }
    rough.push((start, hits.len() - 1));

    // Step 2: adaptive inter-lock split inside runs with >= 3 crossings (detects wide empty gap between locks).
    let mut out = Vec::with_capacity(rough.len());
    for (rs, re) in rough {
        let count = re - rs + 1;
        if count <= 2 {
            out.push((rs, re));
            continue;
        }
        let mut gaps = Vec::with_capacity(count - 1);
        for k in rs..re {
            let ds = (hits[k + 1].lose_s - hits[k].lose_s).max(0.0);
            let d_perp = ds * 0.5 * (hits[k].sin_ang + hits[k + 1].sin_ang);
            gaps.push(d_perp);
        }
        let min_gap = gaps.iter().copied().fold(f32::MAX, f32::min);
        let split_thr = (min_gap * 1.95).max(min_gap + 5.5).max(9.0);
        let mut sub_s = rs;
        for (gi, &g) in gaps.iter().enumerate() {
            if g > split_thr {
                out.push((sub_s, rs + gi));
                sub_s = rs + gi + 1;
            }
        }
        out.push((sub_s, re));
    }
    out
}

/// Erases losing strand `lose_idx` strictly INSIDE the winning hair ribbon between `h0` and `h1`.
fn paint_ribbon_span_cut(
    erase: &mut [u8],
    ink_raw: &[f32],
    lasso_mask: &[u8],
    w: usize,
    h: usize,
    strands: &[Strand],
    protected_indices: &[usize],
    lose_idx: usize,
    h0: &LosingHit,
    h1: &LosingHit,
) {
    let ls = &strands[lose_idx];
    let w0 = &strands[h0.win_idx];
    let w1 = &strands[h1.win_idx];

    let s_lo = h0.lose_s;
    let s_hi = h1.lose_s;
    if s_hi <= s_lo + 0.25 {
        return;
    }

    let delta0 = ((w0.half_w + ls.half_w + 1.8) / h0.sin_ang).clamp(2.5, 16.0);
    let delta1 = ((w1.half_w + ls.half_w + 1.8) / h1.sin_ang).clamp(2.5, 16.0);

    let win0_local = sub_polyline_around(&w0.pts, h0.win_seg, h0.ix, h0.iy, delta0 + 10.0);
    let win1_local = sub_polyline_around(&w1.pts, h1.win_seg, h1.ix, h1.iy, delta1 + 10.0);

    let t0 = seg_unit_tangent(&w0.pts, h0.win_seg);
    let d_in0 = seg_unit_tangent(&ls.pts, h0.lose_seg);
    let sign0 = if t0.0 * d_in0.1 - t0.1 * d_in0.0 >= 0.0 { 1.0 } else { -1.0 };

    let t1 = seg_unit_tangent(&w1.pts, h1.win_seg);
    let d_fwd1 = seg_unit_tangent(&ls.pts, h1.lose_seg);
    let d_in1 = (-d_fwd1.0, -d_fwd1.1);
    let sign1 = if t1.0 * d_in1.1 - t1.1 * d_in1.0 >= 0.0 { 1.0 } else { -1.0 };

    let s_min = (s_lo - delta0).max(0.0);
    let s_max = (s_hi + delta1).min(ls.total_len);
    let last_seg = ls.pts.len().saturating_sub(2);
    let mut seg_lo = 0usize;
    while seg_lo < last_seg && ls.cum_s[seg_lo + 1] < s_min {
        seg_lo += 1;
    }
    let mut seg_hi = seg_lo;
    while seg_hi < last_seg && ls.cum_s[seg_hi] <= s_max {
        seg_hi += 1;
    }

    let lose_reach = ls.half_w + 1.75;
    let pad = lose_reach + 2.0;
    let (mut x0, mut y0, mut x1, mut y1) = (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for p in &ls.pts[seg_lo..=(seg_hi + 1).min(ls.pts.len() - 1)] {
        x0 = x0.min(p.0);
        y0 = y0.min(p.1);
        x1 = x1.max(p.0);
        y1 = y1.max(p.1);
    }
    let ix0 = ((x0 - pad).floor() as isize).clamp(0, w as isize - 1) as usize;
    let iy0 = ((y0 - pad).floor() as isize).clamp(0, h as isize - 1) as usize;
    let ix1 = ((x1 + pad).ceil() as isize).clamp(0, w as isize - 1) as usize;
    let iy1 = ((y1 + pad).ceil() as isize).clamp(0, h as isize - 1) as usize;

    let (wall0_in, wall0_full) = wall_bounds(w0.half_w);
    let (wall1_in, wall1_full) = wall_bounds(w1.half_w);

    for y in iy0..=iy1 {
        let row = y * w;
        let yf = y as f32;
        for x in ix0..=ix1 {
            let idx = row + x;
            let lm = lasso_mask[idx];
            if lm < 180 || ink_raw[idx] <= 0.01 {
                continue;
            }
            let xf = x as f32;
            let (d_lose, s_proj) = polyline_project_range(xf, yf, &ls.pts, &ls.cum_s, seg_lo, seg_hi);
            if d_lose > lose_reach || s_proj < s_min || s_proj > s_max {
                continue;
            }

            let mut cut = 1.0f32;
            if s_proj <= s_lo + delta0 + 3.0 {
                let (_d0, h0_signed) = polyline_signed_dist(xf, yf, &win0_local, sign0);
                if h0_signed <= wall0_in {
                    continue;
                }
                cut = cut.min(smoothstep(wall0_in, wall0_full, h0_signed));
            }
            if s_proj >= s_hi - delta1 - 3.0 {
                let (_d1, h1_signed) = polyline_signed_dist(xf, yf, &win1_local, sign1);
                if h1_signed <= wall1_in {
                    continue;
                }
                cut = cut.min(smoothstep(wall1_in, wall1_full, h1_signed));
            }
            if cut <= 0.004 {
                continue;
            }

            cut = cut.min(protect_strands_factor(xf, yf, strands, protected_indices));
            if cut <= 0.004 {
                continue;
            }
            cut *= 1.0 - smoothstep(ls.half_w + 1.10, lose_reach, d_lose);
            cut *= f32::from(lm) / 255.0;
            let q = (cut * 255.0).round().clamp(0.0, 255.0) as u8;
            if q > erase[idx] {
                erase[idx] = q;
            }
        }
    }
}

fn paint_single_cross_cut(
    erase: &mut [u8],
    ink_raw: &[f32],
    lasso_mask: &[u8],
    w: usize,
    h: usize,
    strands: &[Strand],
    protected_indices: &[usize],
    win_local: &[(f32, f32)],
    win_hw: f32,
    lose_local: &[(f32, f32)],
    lose_hw: f32,
    ix: f32,
    iy: f32,
    trim_whole: bool,
    trim_side_sign: f32,
    gap_px: f32,
    feather_px: f32,
) {
    if win_local.is_empty() || lose_local.is_empty() {
        return;
    }
    let pad = if trim_whole {
        lose_hw + 2.5
    } else {
        win_hw + gap_px + feather_px + lose_hw + 2.5
    };
    let (mut x0, mut y0, mut x1, mut y1) = (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for &(px, py) in lose_local {
        x0 = x0.min(px);
        y0 = y0.min(py);
        x1 = x1.max(px);
        y1 = y1.max(py);
    }
    let ix0 = ((x0 - pad).floor() as isize).clamp(0, w as isize - 1) as usize;
    let iy0 = ((y0 - pad).floor() as isize).clamp(0, h as isize - 1) as usize;
    let ix1 = ((x1 + pad).ceil() as isize).clamp(0, w as isize - 1) as usize;
    let iy1 = ((y1 + pad).ceil() as isize).clamp(0, h as isize - 1) as usize;

    let (protect_inner, protect_full) = wall_bounds(win_hw);
    let cut_end = protect_full + 0.05 + gap_px;
    let feather = feather_px.max(0.20);
    let lose_reach = lose_hw + 1.35;
    let cross_limit = win_hw + gap_px + feather + lose_hw + 3.0;

    for y in iy0..=iy1 {
        let row = y * w;
        let yf = y as f32;
        for x in ix0..=ix1 {
            let idx = row + x;
            let lm = lasso_mask[idx];
            if lm < 180 || ink_raw[idx] <= 0.01 {
                continue;
            }
            let xf = x as f32;
            if !trim_whole && (xf - ix).hypot(yf - iy) > cross_limit {
                continue;
            }
            let d_lose = polyline_dist(xf, yf, lose_local);
            if d_lose > lose_reach {
                continue;
            }

            let prot = protect_strands_factor(xf, yf, strands, protected_indices);
            if prot <= 0.004 {
                continue;
            }
            let mut cut = if trim_whole {
                let (_d, h_signed) = polyline_signed_dist(xf, yf, win_local, trim_side_sign);
                if h_signed <= protect_inner {
                    continue;
                }
                smoothstep(protect_inner, protect_full, h_signed).min(prot)
            } else {
                let d_win = polyline_dist(xf, yf, win_local);
                if d_win <= protect_inner {
                    continue;
                }
                let p_fade = smoothstep(protect_inner, protect_full, d_win).min(prot);
                let o_fade = 1.0 - smoothstep(cut_end, cut_end + feather, d_win);
                p_fade * o_fade
            };

            if cut <= 0.004 {
                continue;
            }
            cut *= 1.0 - smoothstep(lose_hw + 0.55, lose_reach, d_lose);
            cut *= f32::from(lm) / 255.0;
            let q = (cut * 255.0).round().clamp(0.0, 255.0) as u8;
            if q > erase[idx] {
                erase[idx] = q;
            }
        }
    }
}

/// Solves overlapping line-art strokes inside `lasso_mask` over a premultiplied RGBA ROI (`w` × `h`).
pub fn fix_overlaps(rgba: &[u8], lasso_mask: &[u8], w: u32, h: u32, params: OverlapParams) -> OverlapFixResult {
    let (wu, hu) = (w as usize, h as usize);
    let n = wu.saturating_mul(hu);
    let empty = || OverlapFixResult {
        primary_erase: vec![0u8; n],
        swapped_erase: vec![0u8; n],
        crossings_found: 0,
        can_swap: false,
    };
    if wu < 5 || hu < 5 || rgba.len() < n * 4 || lasso_mask.len() < n {
        return empty();
    }

    let ink_raw = extract_ink(rgba, wu, hu);
    let mut max_ink = 0.0f32;
    for i in 0..n {
        if lasso_mask[i] > 0 && ink_raw[i] > max_ink {
            max_ink = ink_raw[i];
        }
    }
    if max_ink < 0.08 {
        return empty();
    }

    let thr = (max_ink * 0.24).clamp(0.09, 0.28);
    let strands = extract_strands(&ink_raw, lasso_mask, wu, hu, thr);
    if strands.len() < 2 {
        return empty();
    }

    let crossings = find_crossings(&strands, lasso_mask, wu, hu);
    if crossings.is_empty() {
        return empty();
    }

    let (rank_of, participates, max_rank) = assign_orientation_families(&strands, &crossings);
    let gap_param = if params.gap_px < 0.0 { -1.0 } else { params.gap_px.clamp(0.0, 6.0) };
    let feather_param = params.feather_px.clamp(0.20, 2.5);
    let max_over = params.max_overshoot_px.max(4.0);

    let mut primary = vec![0u8; n];
    let mut swapped = vec![0u8; n];

    if params.mode == OverlapMode::TrimOvershoot {
        let mut crossings_found = 0usize;
        for c in &crossings {
            let sa = &strands[c.a];
            let sb = &strands[c.b];
            let (al, al_len, ar, ar_len) = arc_split(&sa.pts, c.a_seg, c.ix, c.iy);
            let (bl, bl_len, br, br_len) = arc_split(&sb.pts, c.b_seg, c.ix, c.iy);

            let a_left_stub = !sa.open_start && al_len <= max_over && ar_len > al_len * 1.15;
            let a_right_stub = !sa.open_end && ar_len <= max_over && al_len > ar_len * 1.15;
            let b_left_stub = !sb.open_start && bl_len <= max_over && br_len > bl_len * 1.15;
            let b_right_stub = !sb.open_end && br_len <= max_over && bl_len > br_len * 1.15;
            if !(a_left_stub || a_right_stub || b_left_stub || b_right_stub) {
                continue;
            }
            crossings_found += 1;

            let b_local = sub_polyline_around(&sb.pts, c.b_seg, c.ix, c.iy, max_over + sb.half_w + 6.0);
            let a_local = sub_polyline_around(&sa.pts, c.a_seg, c.ix, c.iy, max_over + sa.half_w + 6.0);
            let tb = seg_unit_tangent(&sb.pts, c.b_seg);
            let ta = seg_unit_tangent(&sa.pts, c.a_seg);

            if a_left_stub || a_right_stub {
                let da = seg_unit_tangent(&sa.pts, c.a_seg);
                let stub_dir = if a_left_stub { (-da.0, -da.1) } else { da };
                let sign = if tb.0 * stub_dir.1 - tb.1 * stub_dir.0 >= 0.0 { 1.0 } else { -1.0 };
                let stub = if a_left_stub { &al } else { &ar };
                paint_single_cross_cut(
                    &mut primary, &ink_raw, lasso_mask, wu, hu, &strands, &[c.b],
                    &b_local, sb.half_w, stub, sa.half_w, c.ix, c.iy, true, sign, 0.0, feather_param,
                );
            }
            if b_left_stub || b_right_stub {
                let db = seg_unit_tangent(&sb.pts, c.b_seg);
                let stub_dir = if b_left_stub { (-db.0, -db.1) } else { db };
                let sign = if ta.0 * stub_dir.1 - ta.1 * stub_dir.0 >= 0.0 { 1.0 } else { -1.0 };
                let stub = if b_left_stub { &bl } else { &br };
                paint_single_cross_cut(
                    &mut primary, &ink_raw, lasso_mask, wu, hu, &strands, &[c.a],
                    &a_local, sa.half_w, stub, sb.half_w, c.ix, c.iy, true, sign, 0.0, feather_param,
                );
            }
        }
        swapped = primary.clone();
        return OverlapFixResult { primary_erase: primary, swapped_erase: swapped, crossings_found, can_swap: false };
    }

    let crossings_found = crossings.len();
    for (is_swap, dst) in [(false, &mut primary), (true, &mut swapped)] {
        let eff_rank = |si: usize| {
            let r = rank_of[si];
            if r == usize::MAX {
                usize::MAX
            } else if is_swap {
                max_rank.saturating_sub(r)
            } else {
                r
            }
        };
        let a_wins_over_b = |a: usize, b: usize| -> bool {
            let ra = eff_rank(a);
            let rb = eff_rank(b);
            if ra != rb {
                ra < rb
            } else if !is_swap {
                strands[a].score() >= strands[b].score()
            } else {
                strands[a].score() < strands[b].score()
            }
        };

        let mut hits_by_loser: Vec<Vec<LosingHit>> = vec![Vec::new(); strands.len()];
        for c in &crossings {
            if a_wins_over_b(c.a, c.b) {
                hits_by_loser[c.b].push(LosingHit {
                    win_idx: c.a,
                    win_seg: c.a_seg,
                    lose_seg: c.b_seg,
                    lose_s: c.b_s,
                    ix: c.ix,
                    iy: c.iy,
                    sin_ang: c.sin_ang,
                });
            } else {
                hits_by_loser[c.a].push(LosingHit {
                    win_idx: c.b,
                    win_seg: c.b_seg,
                    lose_seg: c.a_seg,
                    lose_s: c.a_s,
                    ix: c.ix,
                    iy: c.iy,
                    sin_ang: c.sin_ang,
                });
            }
        }

        for (lose_idx, hits) in hits_by_loser.iter_mut().enumerate() {
            if hits.is_empty() {
                continue;
            }
            hits.sort_by(|a, b| a.lose_s.total_cmp(&b.lose_s));

            let lose_rank = eff_rank(lose_idx);
            let protected: Vec<usize> = (0..strands.len())
                .filter(|&k| k != lose_idx && (!participates[k] || eff_rank(k) < lose_rank || hits.iter().any(|h| h.win_idx == k)))
                .collect();

            let groups = split_into_ribbon_groups(hits, &strands, &rank_of);
            for (g_start, g_end) in groups {
                if g_end > g_start {
                    paint_ribbon_span_cut(
                        dst, &ink_raw, lasso_mask, wu, hu, &strands, &protected,
                        lose_idx, &hits[g_start], &hits[g_end],
                    );
                } else {
                    let h0 = &hits[g_start];
                    let ws = &strands[h0.win_idx];
                    let ls = &strands[lose_idx];
                    let (ll, ll_len, lr, lr_len) = arc_split(&ls.pts, h0.lose_seg, h0.ix, h0.iy);
                    // Only trim genuinely tiny dangling overshoots in CutOverlap so loose lassos never clip real hair tips.
                    let real_stub_l = !ls.open_start
                        && ll_len <= 8.0
                        && lr_len >= ll_len * 2.5
                        && inside_lasso_strict(lasso_mask, wu, hu, ll[0].0, ll[0].1);
                    let real_stub_r = !ls.open_end
                        && lr_len <= 8.0
                        && ll_len >= lr_len * 2.5
                        && inside_lasso_strict(lasso_mask, wu, hu, lr.last().unwrap().0, lr.last().unwrap().1);

                    if real_stub_l || real_stub_r {
                        let tw = seg_unit_tangent(&ws.pts, h0.win_seg);
                        let dl = seg_unit_tangent(&ls.pts, h0.lose_seg);
                        let stub_dir = if real_stub_l { (-dl.0, -dl.1) } else { dl };
                        let sign = if tw.0 * stub_dir.1 - tw.1 * stub_dir.0 >= 0.0 { 1.0 } else { -1.0 };
                        let stub = if real_stub_l { &ll } else { &lr };
                        let win_local = sub_polyline_around(&ws.pts, h0.win_seg, h0.ix, h0.iy, 16.0);
                        paint_single_cross_cut(
                            dst, &ink_raw, lasso_mask, wu, hu, &strands, &protected,
                            &win_local, ws.half_w, stub, ls.half_w, h0.ix, h0.iy, true, sign, 0.0, feather_param,
                        );
                    } else {
                        let auto_gap = if gap_param < 0.0 {
                            (ws.half_w * 0.55).clamp(0.65, 1.80)
                        } else {
                            gap_param
                        };
                        let eff_feather = if gap_param < 0.0 {
                            (auto_gap * 0.45).clamp(0.25, 0.55)
                        } else {
                            feather_param
                        };
                        let cut_arc = ws.half_w + auto_gap + eff_feather + ls.half_w + 3.5;
                        let win_local = sub_polyline_around(&ws.pts, h0.win_seg, h0.ix, h0.iy, cut_arc + 6.0);
                        let lose_local = sub_polyline_around(&ls.pts, h0.lose_seg, h0.ix, h0.iy, cut_arc);
                        paint_single_cross_cut(
                            dst, &ink_raw, lasso_mask, wu, hu, &strands, &protected,
                            &win_local, ws.half_w, &lose_local, ls.half_w, h0.ix, h0.iy, false, 1.0, auto_gap, eff_feather,
                        );
                    }
                }
            }
        }
    }

    let can_swap = swapped != primary;
    OverlapFixResult { primary_erase: primary, swapped_erase: swapped, crossings_found, can_swap }
}

/// Applies `erase_mask` (0..=255) onto premultiplied RGBA `pixels` in place.
pub fn apply_erase_mask(pixels: &mut [u8], erase_mask: &[u8]) {
    for (px, &m) in pixels.chunks_exact_mut(4).zip(erase_mask.iter()) {
        if m == 0 || px[3] == 0 {
            continue;
        }
        let keep = 255u16 - u16::from(m);
        for c in px.iter_mut() {
            *c = ((u16::from(*c) * keep + 127) / 255) as u8;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn draw_line_aa(rgba: &mut [u8], w: usize, h: usize, x0: f32, y0: f32, x1: f32, y1: f32, half_w: f32) {
        for y in 0..h {
            for x in 0..w {
                let d = point_to_segment_dist(x as f32, y as f32, x0, y0, x1, y1);
                let a = (1.0 - smoothstep(half_w - 0.3, half_w + 0.45, d)).clamp(0.0, 1.0);
                if a > 0.01 {
                    let i = (y * w + x) * 4;
                    let ua = (a * 255.0).round() as u8;
                    if ua > rgba[i + 3] {
                        rgba[i] = 0;
                        rgba[i + 1] = 0;
                        rgba[i + 2] = 0;
                        rgba[i + 3] = ua;
                    }
                }
            }
        }
    }

    fn draw_line_staircase(rgba: &mut [u8], w: usize, h: usize, mut x0: isize, mut y0: isize, x1: isize, y1: isize) {
        let dx = (x1 - x0).abs();
        let sx = if x0 < x1 { 1 } else { -1 };
        let dy = -(y1 - y0).abs();
        let sy = if y0 < y1 { 1 } else { -1 };
        let mut err = dx + dy;
        loop {
            if x0 >= 0 && y0 >= 0 && x0 < w as isize && y0 < h as isize {
                let i = (y0 as usize * w + x0 as usize) * 4;
                rgba[i] = 0;
                rgba[i + 1] = 0;
                rgba[i + 2] = 0;
                rgba[i + 3] = 255;
            }
            if x0 == x1 && y0 == y1 {
                break;
            }
            let e2 = 2 * err;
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

    fn oval_mask(w: usize, h: usize, cx: f32, cy: f32, rx: f32, ry: f32) -> Vec<u8> {
        let mut m = vec![0u8; w * h];
        for y in 0..h {
            for x in 0..w {
                let nx = (x as f32 - cx) / rx;
                let ny = (y as f32 - cy) / ry;
                if nx * nx + ny * ny <= 1.0 {
                    m[y * w + x] = 255;
                }
            }
        }
        m
    }

    #[test]
    fn empty_roi_is_noop() {
        let rgba = vec![0u8; 32 * 32 * 4];
        let mask = vec![255u8; 32 * 32];
        let res = fix_overlaps(&rgba, &mask, 32, 32, OverlapParams::default());
        assert_eq!(res.crossings_found, 0);
        assert!(!res.can_swap);
        assert!(res.primary_erase.iter().all(|&v| v == 0));
    }

    #[test]
    fn staircase_1px_single_strand_has_zero_cuts() {
        let (w, h) = (96usize, 96usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_staircase(&mut rgba, w, h, 68, 4, 28, 92);
        let mask = oval_mask(w, h, 48.0, 48.0, 20.0, 24.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        assert_eq!(res.crossings_found, 0);
        assert!(res.primary_erase.iter().all(|&v| v == 0));
    }

    #[test]
    fn x_junction_detects_crossing_and_swaps() {
        let (w, h) = (96usize, 96usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_aa(&mut rgba, w, h, 6.0, 48.0, 90.0, 48.0, 2.2);
        draw_line_aa(&mut rgba, w, h, 48.0, 6.0, 48.0, 90.0, 1.2);
        let mask = oval_mask(w, h, 48.0, 48.0, 24.0, 24.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        assert!(res.crossings_found >= 1);
        assert!(res.can_swap);
        assert_eq!(res.primary_erase[48 * w + 48], 0);
        let p_cut = (43..=45).map(|y| res.primary_erase[y * w + 48]).max().unwrap_or(0);
        assert!(p_cut > 150, "expected vertical losing strand cut, got {p_cut}");
        assert_eq!(res.primary_erase[30 * w + 48], 0);
        let s_cut = (44..=46).map(|x| res.swapped_erase[48 * w + x]).max().unwrap_or(0);
        assert!(s_cut > 150, "expected horizontal swapped losing strand cut, got {s_cut}");
        assert_eq!(res.swapped_erase[48 * w + 30], 0);
    }

    #[test]
    fn tight_oval_staircase_lattice_2x2() {
        let (w, h) = (128usize, 128usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_staircase(&mut rgba, w, h, 36, 4, 88, 124);
        draw_line_staircase(&mut rgba, w, h, 40, 4, 92, 124);
        draw_line_staircase(&mut rgba, w, h, 88, 4, 36, 124);
        draw_line_staircase(&mut rgba, w, h, 92, 4, 40, 124);

        let mask = oval_mask(w, h, 64.0, 64.0, 13.0, 19.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        let p_erased = res.primary_erase.iter().filter(|&&v| v > 120).count();
        let s_erased = res.swapped_erase.iter().filter(|&&v| v > 120).count();
        assert_eq!(res.crossings_found, 4);
        assert!(res.can_swap);
        assert!(p_erased >= 2 && p_erased <= 24, "unexpected primary erase count={p_erased}");
        assert!(s_erased >= 2 && s_erased <= 24, "unexpected swapped erase count={s_erased}");
        for y in [56usize, 57, 58, 70, 71, 72] {
            for x in 46..82 {
                assert_eq!(res.primary_erase[y * w + x], 0, "primary eroded outer pixel ({x},{y})");
                assert_eq!(res.swapped_erase[y * w + x], 0, "swapped eroded outer pixel ({x},{y})");
            }
        }
    }

    #[test]
    fn thin_tight_3px_lattice_detects_all_4_crossings() {
        let (w, h) = (128usize, 128usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_staircase(&mut rgba, w, h, 38, 4, 90, 124);
        draw_line_staircase(&mut rgba, w, h, 41, 4, 93, 124);
        draw_line_staircase(&mut rgba, w, h, 87, 4, 35, 124);
        draw_line_staircase(&mut rgba, w, h, 90, 4, 38, 124);

        let mask = oval_mask(w, h, 64.0, 64.0, 14.0, 20.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        assert_eq!(res.crossings_found, 4, "tight 3px lattice must detect all 4 crossings");
        assert!(res.can_swap);
        let p_erased = res.primary_erase.iter().filter(|&&v| v > 120).count();
        let s_erased = res.swapped_erase.iter().filter(|&&v| v > 120).count();
        assert!(p_erased >= 2 && s_erased >= 2, "expected cuts on tight 3px lattice: p={p_erased} s={s_erased}");
    }

    #[test]
    fn thick_hair_ribbon_tight_spacing_clean_cut_and_swap() {
        let (w, h) = (128usize, 128usize);
        let mut rgba = vec![0u8; w * h * 4];
        // Mimics Screenshots 3 & 4: thick 2.6px lines spaced only 5px apart crossing at ~55 deg
        draw_line_aa(&mut rgba, w, h, 32.0, 4.0, 88.0, 124.0, 1.3);
        draw_line_aa(&mut rgba, w, h, 37.5, 4.0, 93.5, 124.0, 1.3);
        draw_line_aa(&mut rgba, w, h, 90.0, 4.0, 34.0, 124.0, 1.15);
        draw_line_aa(&mut rgba, w, h, 95.5, 4.0, 39.5, 124.0, 1.15);

        let mask = oval_mask(w, h, 64.0, 64.0, 22.0, 26.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        let p_erased = res.primary_erase.iter().filter(|&&v| v > 120).count();
        let s_erased = res.swapped_erase.iter().filter(|&&v| v > 120).count();
        assert_eq!(res.crossings_found, 4, "thick 5px-spaced lattice must find 4 crossings");
        assert!(res.can_swap);
        assert!(p_erased >= 4, "expected thick ribbon interior cut in primary, got {p_erased}");
        assert!(s_erased >= 4, "expected thick ribbon interior cut in swapped, got {s_erased}");
    }

    #[test]
    fn wide_hair_ribbon_overlap_clean_interior_zero_outer_cut() {
        let (w, h) = (128usize, 128usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_aa(&mut rgba, w, h, 26.0, 4.0, 86.0, 124.0, 1.0);
        draw_line_aa(&mut rgba, w, h, 38.0, 4.0, 98.0, 124.0, 1.0);
        draw_line_staircase(&mut rgba, w, h, 92, 4, 32, 124);
        draw_line_staircase(&mut rgba, w, h, 104, 4, 44, 124);

        let mask = oval_mask(w, h, 64.0, 64.0, 26.0, 30.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        let mut primary_img = rgba.clone();
        apply_erase_mask(&mut primary_img, &res.primary_erase);

        assert_eq!(res.crossings_found, 4);
        assert!(res.can_swap);

        let mut inside_leftover = 0usize;
        for y in 44..84 {
            let t = (y as f32 - 4.0) / 120.0;
            let ax_left = 26.0 + 60.0 * t;
            let ax_right = 38.0 + 60.0 * t;
            for x in 40..92 {
                let xf = x as f32;
                if xf > ax_left + 1.8 && xf < ax_right - 1.8 && primary_img[(y * w + x) * 4 + 3] > 60 {
                    inside_leftover += 1;
                }
            }
        }
        assert_eq!(inside_leftover, 0, "found {inside_leftover} stray losing pixels inside winning hair ribbon");

        for y in 44..52 {
            let t = (y as f32 - 4.0) / 120.0;
            let ax_right = 38.0 + 60.0 * t;
            for x in ((ax_right + 2.5).ceil() as usize)..90 {
                assert_eq!(res.primary_erase[y * w + x], 0, "erased outer hair line at ({x},{y})");
            }
        }
    }

    #[test]
    fn big_lasso_two_locks_no_offside_erase_in_gap() {
        let (w, h) = (140usize, 128usize);
        let mut rgba = vec![0u8; w * h * 4];
        // Two separate vertical hair locks (6px wide each) with an 18px empty gap between them (x=52..70).
        draw_line_aa(&mut rgba, w, h, 46.0, 8.0, 46.0, 120.0, 1.1);
        draw_line_aa(&mut rgba, w, h, 52.0, 8.0, 52.0, 120.0, 1.1);
        draw_line_aa(&mut rgba, w, h, 70.0, 8.0, 70.0, 120.0, 1.1);
        draw_line_aa(&mut rgba, w, h, 76.0, 8.0, 76.0, 120.0, 1.1);
        // One thinner horizontal losing strand crossing both locks.
        draw_line_aa(&mut rgba, w, h, 10.0, 64.0, 130.0, 64.0, 0.8);

        // Oversized lasso covering both locks AND the entire 18px empty space between them!
        let mask = oval_mask(w, h, 61.0, 64.0, 42.0, 34.0);
        let res = fix_overlaps(&rgba, &mask, w as u32, h as u32, OverlapParams::default());
        assert_eq!(res.crossings_found, 4);

        // Interior of Lock 1 (x=49) and Lock 2 (x=73) must be cleanly erased.
        assert!(res.primary_erase[64 * w + 49] > 180, "Lock 1 interior not erased");
        assert!(res.primary_erase[64 * w + 73] > 180, "Lock 2 interior not erased");

        // Empty gap between Lock 1 and Lock 2 (x=55..=67) must have ZERO erased pixels!
        for x in 55..=67 {
            assert_eq!(res.primary_erase[64 * w + x], 0, "offside erase in inter-lock gap at x={x}");
        }
    }

    #[test]
    fn t_junction_trims_overshoot_without_cutting_main() {
        let (w, h) = (96usize, 96usize);
        let mut rgba = vec![0u8; w * h * 4];
        draw_line_aa(&mut rgba, w, h, 6.0, 48.0, 90.0, 48.0, 1.8);
        draw_line_aa(&mut rgba, w, h, 48.0, 8.0, 48.0, 57.0, 1.3);
        let mask = oval_mask(w, h, 48.0, 48.0, 22.0, 22.0);
        let res = fix_overlaps(
            &rgba,
            &mask,
            w as u32,
            h as u32,
            OverlapParams { mode: OverlapMode::TrimOvershoot, gap_px: 0.0, feather_px: 0.4, max_overshoot_px: 20.0 },
        );
        assert!(res.crossings_found >= 1);
        let stub_cut = (52..=56).map(|y| res.primary_erase[y * w + 48]).max().unwrap_or(0);
        assert!(stub_cut > 150, "expected overshoot stub trimmed, got {stub_cut}");
        assert_eq!(res.primary_erase[48 * w + 48], 0);
        assert_eq!(res.primary_erase[48 * w + 32], 0);
        assert_eq!(res.primary_erase[30 * w + 48], 0);
    }
}
