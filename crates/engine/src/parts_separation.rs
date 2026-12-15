use crate::geom::IRect;
use std::collections::{HashMap, VecDeque};

#[derive(Clone, Debug)]
pub struct PartsConfig {
    pub sensitivity: f32,
    pub inpaint_radius: u32,
}

impl Default for PartsConfig {
    fn default() -> Self {
        Self { sensitivity: 0.25, inpaint_radius: 16 }
    }
}

#[derive(Clone, Debug)]
pub struct SeparatedPart {
    pub name: String,
    pub bounds: IRect,
    pub rgba: Vec<u8>,
}

const MAX_WORK_DIM: u32 = 512;
const MAX_OUTPUT_PARTS: usize = 32;
const ALPHA_THRESHOLD: u8 = 10;

fn unpremul(px: [u8; 4]) -> [f32; 3] {
    let a = px[3] as f32;
    if a <= 1.0 {
        return [0.0, 0.0, 0.0];
    }
    let inv = 255.0 / a;
    [(px[0] as f32 * inv).min(255.0), (px[1] as f32 * inv).min(255.0), (px[2] as f32 * inv).min(255.0)]
}

fn dist_sq(a: [f32; 3], b: [f32; 3]) -> f32 {
    let dr = a[0] - b[0];
    let dg = a[1] - b[1];
    let db = a[2] - b[2];
    let rm = 0.5 * (a[0] + b[0]);
    let wr = 2.0 + rm / 256.0;
    let wg = 4.0;
    let wb = 2.0 + (255.0 - rm) / 256.0;
    (wr * dr * dr + wg * dg * dg + wb * db * db) / (9.0 * 255.0 * 255.0)
}

fn luma(c: [f32; 3]) -> f32 {
    (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]) / 255.0
}

struct WorkGrid {
    w: usize,
    h: usize,
    rgb: Vec<[f32; 3]>,
    alpha: Vec<u8>,
}

fn build_work_grid(rgba: &[u8], width: u32, height: u32) -> WorkGrid {
    let fw = width.max(1) as usize;
    let fh = height.max(1) as usize;
    let max_dim = width.max(height).max(1);
    let (ww, wh) = if max_dim > MAX_WORK_DIM {
        let s = MAX_WORK_DIM as f32 / max_dim as f32;
        (((width as f32 * s).round() as usize).max(1), ((height as f32 * s).round() as usize).max(1))
    } else {
        (fw, fh)
    };
    let mut rgb = vec![[0.0f32; 3]; ww * wh];
    let mut alpha = vec![0u8; ww * wh];
    for wy in 0..wh {
        let fy0 = (wy * fh) / wh;
        let fy1 = (((wy + 1) * fh) / wh).max(fy0 + 1).min(fh);
        for wx in 0..ww {
            let fx0 = (wx * fw) / ww;
            let fx1 = (((wx + 1) * fw) / ww).max(fx0 + 1).min(fw);
            let (mut sr, mut sg, mut sb, mut sa, mut cnt) = (0.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32);
            for fy in fy0..fy1 {
                for fx in fx0..fx1 {
                    let i = (fy * fw + fx) * 4;
                    if i + 3 < rgba.len() && rgba[i + 3] >= ALPHA_THRESHOLD {
                        let c = unpremul([rgba[i], rgba[i + 1], rgba[i + 2], rgba[i + 3]]);
                        sr += c[0];
                        sg += c[1];
                        sb += c[2];
                        sa += rgba[i + 3] as f32;
                        cnt += 1.0;
                    }
                }
            }
            if cnt > 0.0 {
                let idx = wy * ww + wx;
                rgb[idx] = [sr / cnt, sg / cnt, sb / cnt];
                alpha[idx] = (sa / cnt).round().clamp(0.0, 255.0) as u8;
            }
        }
    }
    WorkGrid { w: ww, h: wh, rgb, alpha }
}

fn bilateral_smooth(g: &WorkGrid) -> Vec<[f32; 3]> {
    let mut out = g.rgb.clone();
    for y in 0..g.h {
        let y0 = y.saturating_sub(1);
        let y1 = (y + 1).min(g.h - 1);
        for x in 0..g.w {
            let idx = y * g.w + x;
            if g.alpha[idx] < ALPHA_THRESHOLD {
                continue;
            }
            let c0 = g.rgb[idx];
            let (mut sr, mut sg, mut sb, mut sw) = (0.0f32, 0.0f32, 0.0f32, 0.0f32);
            let x0 = x.saturating_sub(1);
            let x1 = (x + 1).min(g.w - 1);
            for ny in y0..=y1 {
                for nx in x0..=x1 {
                    let ni = ny * g.w + nx;
                    if g.alpha[ni] < ALPHA_THRESHOLD {
                        continue;
                    }
                    let nc = g.rgb[ni];
                    let w = (-dist_sq(c0, nc) / 0.018).exp();
                    sr += nc[0] * w;
                    sg += nc[1] * w;
                    sb += nc[2] * w;
                    sw += w;
                }
            }
            if sw > 0.0 {
                out[idx] = [sr / sw, sg / sw, sb / sw];
            }
        }
    }
    out
}

fn draw_line(mask: &mut [bool], w: usize, h: usize, mut x0: i32, mut y0: i32, x1: i32, y1: i32) {
    let dx = (x1 - x0).abs();
    let sx = if x0 < x1 { 1 } else { -1 };
    let dy = -(y1 - y0).abs();
    let sy = if y0 < y1 { 1 } else { -1 };
    let mut err = dx + dy;
    for _ in 0..256 {
        if x0 >= 0 && y0 >= 0 && (x0 as usize) < w && (y0 as usize) < h {
            mask[y0 as usize * w + x0 as usize] = true;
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

fn detect_barriers(g: &WorkGrid, smooth: &[[f32; 3]], sens: f32) -> Vec<bool> {
    let n = g.w * g.h;
    let mut outline = vec![false; n];
    let s = sens.clamp(0.05, 1.0);
    let grad_th = (0.28 - s * 0.21).clamp(0.04, 0.28);
    let val_th = (0.14 - s * 0.09).clamp(0.03, 0.15);
    let lum: Vec<f32> = (0..n).map(|i| if g.alpha[i] >= ALPHA_THRESHOLD { luma(g.rgb[i]) } else { 0.0 }).collect();
    for y in 1..g.h.saturating_sub(1) {
        for x in 1..g.w.saturating_sub(1) {
            let i = y * g.w + x;
            if g.alpha[i] < ALPHA_THRESHOLD {
                continue;
            }
            let gx = dist_sq(smooth[i - 1], smooth[i + 1]).sqrt();
            let gy = dist_sq(smooth[i - g.w], smooth[i + g.w]).sqrt();
            let grad = (gx * gx + gy * gy).sqrt();
            let (mut mx, mut sum, mut cnt) = (lum[i], 0.0f32, 0.0f32);
            for dy in -2i32..=2 {
                let ny = (y as i32 + dy).clamp(0, g.h as i32 - 1) as usize;
                for dx in -2i32..=2 {
                    if dx == 0 && dy == 0 {
                        continue;
                    }
                    let nx = (x as i32 + dx).clamp(0, g.w as i32 - 1) as usize;
                    let ni = ny * g.w + nx;
                    if g.alpha[ni] >= ALPHA_THRESHOLD {
                        let v = lum[ni];
                        if v > mx {
                            mx = v;
                        }
                        sum += v;
                        cnt += 1.0;
                    }
                }
            }
            let avg = if cnt > 0.0 { sum / cnt } else { lum[i] };
            let valley = (avg - lum[i]) > val_th && (mx - lum[i]) > val_th * 1.35;
            if grad > grad_th || valley {
                outline[i] = true;
            }
        }
    }
    let mut eps: Vec<(i32, i32, f32, f32)> = Vec::new();
    for y in 2..g.h.saturating_sub(2) {
        for x in 2..g.w.saturating_sub(2) {
            let i = y * g.w + x;
            if !outline[i] {
                continue;
            }
            let (mut nbs, mut bx, mut by) = (0u8, 0.0f32, 0.0f32);
            for dy in -1i32..=1 {
                for dx in -1i32..=1 {
                    if dx == 0 && dy == 0 {
                        continue;
                    }
                    let ni = ((y as i32 + dy) as usize) * g.w + ((x as i32 + dx) as usize);
                    if outline[ni] {
                        nbs += 1;
                        bx += dx as f32;
                        by += dy as f32;
                    }
                }
            }
            if nbs == 1 {
                let l = (bx * bx + by * by).sqrt().max(1e-5);
                eps.push((x as i32, y as i32, -bx / l, -by / l));
            }
        }
    }
    let max_b = (6.0 + s * 10.0).round() as i32;
    let max_b2 = (max_b * max_b) as f32;
    let mut barrier = outline.clone();
    let cap = eps.len().min(600);
    for i in 0..cap {
        let (x1, y1, tx1, ty1) = eps[i];
        let mut best = None;
        let mut best_d2 = max_b2;
        for j in (i + 1)..cap {
            let (x2, y2, tx2, ty2) = eps[j];
            let (dx, dy) = ((x2 - x1) as f32, (y2 - y1) as f32);
            let d2 = dx * dx + dy * dy;
            if d2 < 4.0 || d2 > best_d2 {
                continue;
            }
            let d = d2.sqrt();
            let (ux, uy) = (dx / d, dy / d);
            if tx1 * ux + ty1 * uy > 0.55 && tx2 * (-ux) + ty2 * (-uy) > 0.55 {
                best_d2 = d2;
                best = Some(j);
            }
        }
        if let Some(j) = best {
            draw_line(&mut barrier, g.w, g.h, x1, y1, eps[j].0, eps[j].1);
        } else {
            let rlen = (max_b / 2).max(3);
            for step in 2..=rlen {
                let rx = (x1 as f32 + tx1 * step as f32).round() as i32;
                let ry = (y1 as f32 + ty1 * step as f32).round() as i32;
                if rx < 0 || ry < 0 || rx >= g.w as i32 || ry >= g.h as i32 {
                    break;
                }
                if outline[ry as usize * g.w + rx as usize] {
                    draw_line(&mut barrier, g.w, g.h, x1, y1, rx, ry);
                    break;
                }
            }
        }
    }
    barrier
}

struct SegResult {
    labels: Vec<i32>,
    means: Vec<[f32; 3]>,
    part_count: usize,
}

fn segment_work_grid(g: &WorkGrid, config: &PartsConfig) -> SegResult {
    let n = g.w * g.h;
    let smooth = bilateral_smooth(g);
    let barrier = detect_barriers(g, &smooth, config.sensitivity);
    let s = config.sensitivity.clamp(0.05, 1.0);
    let col_th_sq = ((0.22 - s * 0.16).clamp(0.03, 0.22)).powi(2);
    let mut labels = vec![-1i32; n];
    let mut next_id = 0i32;
    let mut q = VecDeque::new();
    let mut painted_total = 0usize;
    for i in 0..n {
        if g.alpha[i] >= ALPHA_THRESHOLD {
            painted_total += 1;
        }
    }
    if painted_total == 0 {
        return SegResult { labels, means: Vec::new(), part_count: 0 };
    }
    for start in 0..n {
        if g.alpha[start] < ALPHA_THRESHOLD || barrier[start] || labels[start] >= 0 {
            continue;
        }
        let id = next_id;
        next_id += 1;
        labels[start] = id;
        let mut mean = smooth[start];
        let mut cnt = 1.0f32;
        q.clear();
        q.push_back(start);
        while let Some(u) = q.pop_front() {
            let (ux, uy) = (u % g.w, u / g.w);
            let nbs = [
                if ux > 0 { Some(u - 1) } else { None },
                if ux + 1 < g.w { Some(u + 1) } else { None },
                if uy > 0 { Some(u - g.w) } else { None },
                if uy + 1 < g.h { Some(u + g.w) } else { None },
            ];
            for nb in nbs.into_iter().flatten() {
                if g.alpha[nb] < ALPHA_THRESHOLD || barrier[nb] || labels[nb] >= 0 {
                    continue;
                }
                if dist_sq(smooth[nb], mean) <= col_th_sq && dist_sq(smooth[nb], smooth[u]) <= col_th_sq * 1.2 {
                    labels[nb] = id;
                    cnt += 1.0;
                    let k = 1.0 / cnt;
                    mean[0] += (smooth[nb][0] - mean[0]) * k;
                    mean[1] += (smooth[nb][1] - mean[1]) * k;
                    mean[2] += (smooth[nb][2] - mean[2]) * k;
                    q.push_back(nb);
                }
            }
        }
    }
    if next_id == 0 {
        for i in 0..n {
            if g.alpha[i] >= ALPHA_THRESHOLD {
                labels[i] = 0;
            }
        }
        next_id = 1;
    }
    // Assign every remaining barrier/outline pixel to its nearest labeled region (lossless!)
    q.clear();
    for i in 0..n {
        if labels[i] >= 0 {
            q.push_back(i);
        }
    }
    while let Some(u) = q.pop_front() {
        let (ux, uy) = (u % g.w, u / g.w);
        let lid = labels[u];
        let nbs = [
            if ux > 0 { Some(u - 1) } else { None },
            if ux + 1 < g.w { Some(u + 1) } else { None },
            if uy > 0 { Some(u - g.w) } else { None },
            if uy + 1 < g.h { Some(u + g.w) } else { None },
        ];
        for nb in nbs.into_iter().flatten() {
            if g.alpha[nb] >= ALPHA_THRESHOLD && labels[nb] < 0 {
                labels[nb] = lid;
                q.push_back(nb);
            }
        }
    }
    // Any isolated barrier island becomes its own region so zero painted pixels are lost
    for i in 0..n {
        if g.alpha[i] >= ALPHA_THRESHOLD && labels[i] < 0 {
            labels[i] = 0;
        }
    }
    let num_raw = next_id as usize;
    let mut parent: Vec<usize> = (0..num_raw).collect();
    let mut areas = vec![0usize; num_raw];
    let mut sum_rgb = vec![[0.0f64; 3]; num_raw];
    for i in 0..n {
        let l = labels[i];
        if l >= 0 {
            let lu = l as usize;
            areas[lu] += 1;
            sum_rgb[lu][0] += g.rgb[i][0] as f64;
            sum_rgb[lu][1] += g.rgb[i][1] as f64;
            sum_rgb[lu][2] += g.rgb[i][2] as f64;
        }
    }
    let mut adj: Vec<HashMap<usize, usize>> = vec![HashMap::new(); num_raw];
    for y in 0..g.h {
        for x in 0..g.w {
            let i = y * g.w + x;
            let a = labels[i];
            if a < 0 {
                continue;
            }
            if x + 1 < g.w && labels[i + 1] >= 0 && labels[i + 1] != a {
                let (u, v) = (a as usize, labels[i + 1] as usize);
                *adj[u].entry(v).or_insert(0) += 1;
                *adj[v].entry(u).or_insert(0) += 1;
            }
            if y + 1 < g.h && labels[i + g.w] >= 0 && labels[i + g.w] != a {
                let (u, v) = (a as usize, labels[i + g.w] as usize);
                *adj[u].entry(v).or_insert(0) += 1;
                *adj[v].entry(u).or_insert(0) += 1;
            }
        }
    }
    fn find(p: &mut [usize], mut x: usize) -> usize {
        while p[x] != x {
            p[x] = p[p[x]];
            x = p[x];
        }
        x
    }
    let mean_of = |r: usize, areas: &[usize], sum_rgb: &[[f64; 3]]| -> [f32; 3] {
        let a = areas[r].max(1) as f64;
        [(sum_rgb[r][0] / a) as f32, (sum_rgb[r][1] / a) as f32, (sum_rgb[r][2] / a) as f32]
    };
    let min_area = ((painted_total as f32 * 0.002).round() as usize).max(12);
    // Pass 1: merge tiny noise fragments ONLY into spatially adjacent neighbors
    for _ in 0..num_raw {
        let mut small = None;
        let mut smallest_a = min_area;
        for r in 0..num_raw {
            if parent[r] == r && areas[r] > 0 && areas[r] < smallest_a && !adj[r].is_empty() {
                smallest_a = areas[r];
                small = Some(r);
            }
        }
        let Some(u) = small else { break };
        let cu = mean_of(u, &areas, &sum_rgb);
        let mut best_v = None;
        let mut best_score = f32::MAX;
        for (&raw_v, &border) in &adj[u] {
            let v = find(&mut parent, raw_v);
            if v == u || areas[v] == 0 {
                continue;
            }
            let cv = mean_of(v, &areas, &sum_rgb);
            let score = dist_sq(cu, cv) / (1.0 + (border as f32).ln_1p() * 0.25);
            if score < best_score {
                best_score = score;
                best_v = Some(v);
            }
        }
        let Some(v) = best_v else {
            adj[u].clear();
            continue;
        };
        parent[u] = v;
        areas[v] += areas[u];
        areas[u] = 0;
        for c in 0..3 {
            sum_rgb[v][c] += sum_rgb[u][c];
        }
        let u_adj = std::mem::take(&mut adj[u]);
        for (k, b) in u_adj {
            let rk = find(&mut parent, k);
            if rk != v {
                *adj[v].entry(rk).or_insert(0) += b;
                *adj[rk].entry(v).or_insert(0) += b;
            }
        }
    }
    // Pass 2: if still above MAX_OUTPUT_PARTS, merge closest-color adjacent pairs only
    for _ in 0..num_raw {
        let active: Vec<usize> = (0..num_raw).filter(|&r| parent[r] == r && areas[r] > 0).collect();
        if active.len() <= MAX_OUTPUT_PARTS {
            break;
        }
        let mut best_pair = None;
        let mut best_cost = f32::MAX;
        for &u in &active {
            let cu = mean_of(u, &areas, &sum_rgb);
            for (&raw_v, _) in &adj[u] {
                let v = find(&mut parent, raw_v);
                if v <= u || areas[v] == 0 {
                    continue;
                }
                let cv = mean_of(v, &areas, &sum_rgb);
                let size_w = (areas[u].min(areas[v]) as f32 / painted_total as f32).sqrt();
                let cost = dist_sq(cu, cv) * (0.3 + size_w);
                if cost < best_cost {
                    best_cost = cost;
                    best_pair = Some((u, v));
                }
            }
        }
        let Some((u, v)) = best_pair else { break };
        let (keep, drop) = if areas[u] >= areas[v] { (u, v) } else { (v, u) };
        parent[drop] = keep;
        areas[keep] += areas[drop];
        areas[drop] = 0;
        for c in 0..3 {
            sum_rgb[keep][c] += sum_rgb[drop][c];
        }
        let d_adj = std::mem::take(&mut adj[drop]);
        for (k, b) in d_adj {
            let rk = find(&mut parent, k);
            if rk != keep {
                *adj[keep].entry(rk).or_insert(0) += b;
                *adj[rk].entry(keep).or_insert(0) += b;
            }
        }
    }
    // Compact remaining active roots and sort by depth (back-to-front)
    let mut active: Vec<usize> = (0..num_raw).filter(|&r| parent[r] == r && areas[r] > 0).collect();
    if active.len() > MAX_OUTPUT_PARTS {
        active.sort_by(|&a, &b| areas[b].cmp(&areas[a]));
        let base = active[0];
        for &extra in &active[MAX_OUTPUT_PARTS..] {
            parent[extra] = base;
            areas[base] += areas[extra];
            areas[extra] = 0;
            for c in 0..3 {
                sum_rgb[base][c] += sum_rgb[extra][c];
            }
        }
        active.truncate(MAX_OUTPUT_PARTS);
    }
    let mut root_to_idx: HashMap<usize, usize> = HashMap::new();
    for (idx, &r) in active.iter().enumerate() {
        root_to_idx.insert(r, idx);
    }
    let m = active.len();
    for l in &mut labels {
        if *l >= 0 {
            let r = find(&mut parent, *l as usize);
            *l = *root_to_idx.get(&r).unwrap_or(&0) as i32;
        }
    }
    // Depth estimation: enclosed regions (high boundary contact with a larger neighbor) go in front
    let mut bboxes = vec![(g.w, g.h, 0usize, 0usize); m];
    let mut m_areas = vec![0usize; m];
    let mut contacts: Vec<HashMap<usize, usize>> = vec![HashMap::new(); m];
    let mut perim = vec![0usize; m];
    for y in 0..g.h {
        for x in 0..g.w {
            let i = y * g.w + x;
            let a = labels[i];
            if a < 0 {
                continue;
            }
            let au = a as usize;
            m_areas[au] += 1;
            let bb = &mut bboxes[au];
            if x < bb.0 {
                bb.0 = x;
            }
            if y < bb.1 {
                bb.1 = y;
            }
            if x > bb.2 {
                bb.2 = x;
            }
            if y > bb.3 {
                bb.3 = y;
            }
            let nbs = [
                if x > 0 { labels[i - 1] } else { -1 },
                if x + 1 < g.w { labels[i + 1] } else { -1 },
                if y > 0 { labels[i - g.w] } else { -1 },
                if y + 1 < g.h { labels[i + g.w] } else { -1 },
            ];
            for nb in nbs {
                if nb != a {
                    perim[au] += 1;
                    if nb >= 0 {
                        *contacts[au].entry(nb as usize).or_insert(0) += 1;
                    }
                }
            }
        }
    }
    let mut depth_score = vec![0.0f32; m];
    for i in 0..m {
        // Smaller regions default slightly higher than large background/base regions
        depth_score[i] = -(m_areas[i] as f32 / painted_total.max(1) as f32);
        let p = perim[i].max(1) as f32;
        for (&j, &c) in &contacts[i] {
            let frac = c as f32 / p;
            let inside_bb = bboxes[i].0 >= bboxes[j].0
                && bboxes[i].1 >= bboxes[j].1
                && bboxes[i].2 <= bboxes[j].2
                && bboxes[i].3 <= bboxes[j].3;
            if (frac > 0.60 || inside_bb) && m_areas[i] < m_areas[j] {
                depth_score[i] += 2.0 + frac;
            }
        }
    }
    let mut order: Vec<usize> = (0..m).collect();
    order.sort_by(|&a, &b| depth_score[a].partial_cmp(&depth_score[b]).unwrap_or(std::cmp::Ordering::Equal));
    let mut old_to_new = vec![0i32; m];
    for (new_i, &old_i) in order.iter().enumerate() {
        old_to_new[old_i] = new_i as i32;
    }
    for l in &mut labels {
        if *l >= 0 {
            *l = old_to_new[*l as usize];
        }
    }
    let mut means = vec![[0.0f32; 3]; m];
    let mut counts = vec![0.0f32; m];
    for i in 0..n {
        let l = labels[i];
        if l >= 0 {
            let lu = l as usize;
            means[lu][0] += g.rgb[i][0];
            means[lu][1] += g.rgb[i][1];
            means[lu][2] += g.rgb[i][2];
            counts[lu] += 1.0;
        }
    }
    for i in 0..m {
        let c = counts[i].max(1.0);
        means[i] = [means[i][0] / c, means[i][1] / c, means[i][2] / c];
    }
    SegResult { labels, means, part_count: m }
}

fn hsv_to_rgb(h: f32, s: f32, v: f32) -> [u8; 3] {
    let h6 = (h.fract() + 1.0).fract() * 6.0;
    let i = h6.floor() as i32;
    let f = h6 - i as f32;
    let p = v * (1.0 - s);
    let q = v * (1.0 - f * s);
    let t = v * (1.0 - (1.0 - f) * s);
    let (r, g, b) = match i % 6 {
        0 => (v, t, p),
        1 => (q, v, p),
        2 => (p, v, t),
        3 => (p, q, v),
        4 => (t, p, v),
        _ => (v, p, q),
    };
    [(r * 255.0) as u8, (g * 255.0) as u8, (b * 255.0) as u8]
}

pub fn preview_parts_colors(rgba: &[u8], width: u32, height: u32, config: &PartsConfig) -> (u32, u32, Vec<u8>, u32) {
    if width == 0 || height == 0 || rgba.len() < (width as usize * height as usize * 4) {
        return (1, 1, vec![0, 0, 0, 0], 0);
    }
    let g = build_work_grid(rgba, width, height);
    let seg = segment_work_grid(&g, config);
    let mut out = vec![0u8; g.w * g.h * 4];
    let alpha = 175u8;
    let af = alpha as f32 / 255.0;
    for i in 0..(g.w * g.h) {
        let l = seg.labels[i];
        if l >= 0 {
            let hue = (l as f32 * 0.61803398875).fract();
            let c = hsv_to_rgb(hue, 0.72, 0.95);
            let o = i * 4;
            out[o] = (c[0] as f32 * af) as u8;
            out[o + 1] = (c[1] as f32 * af) as u8;
            out[o + 2] = (c[2] as f32 * af) as u8;
            out[o + 3] = alpha;
        }
    }
    (g.w as u32, g.h as u32, out, seg.part_count as u32)
}

fn build_inpaint_map(g: &WorkGrid, labels: &[i32], part_idx: i32, radius: usize) -> HashMap<usize, [u8; 4]> {
    let mut filled = HashMap::new();
    if radius == 0 {
        return filled;
    }
    let n = g.w * g.h;
    let mut dist = vec![u16::MAX; n];
    let mut q = VecDeque::new();
    for i in 0..n {
        if labels[i] == part_idx {
            dist[i] = 0;
            q.push_back(i);
        }
    }
    let max_r = radius.min(28) as u16;
    let mut hole_pixels = Vec::new();
    while let Some(u) = q.pop_front() {
        let d = dist[u];
        if d >= max_r {
            continue;
        }
        let (ux, uy) = (u % g.w, u / g.w);
        let nbs = [
            if ux > 0 { Some(u - 1) } else { None },
            if ux + 1 < g.w { Some(u + 1) } else { None },
            if uy > 0 { Some(u - g.w) } else { None },
            if uy + 1 < g.h { Some(u + g.w) } else { None },
        ];
        for nb in nbs.into_iter().flatten() {
            if dist[nb] == u16::MAX && labels[nb] > part_idx {
                dist[nb] = d + 1;
                hole_pixels.push(nb);
                q.push_back(nb);
            }
        }
    }
    if hole_pixels.is_empty() {
        return filled;
    }
    let mut col = vec![[0.0f32; 3]; n];
    let mut valid = vec![false; n];
    for i in 0..n {
        if labels[i] == part_idx {
            col[i] = g.rgb[i];
            valid[i] = true;
        }
    }
    let passes = (max_r as usize).min(24);
    for _ in 0..passes {
        let mut next_col = col.clone();
        let mut next_valid = valid.clone();
        for &h in &hole_pixels {
            let (hx, hy) = (h % g.w, h / g.w);
            let nbs = [
                if hx > 0 { Some(h - 1) } else { None },
                if hx + 1 < g.w { Some(h + 1) } else { None },
                if hy > 0 { Some(h - g.w) } else { None },
                if hy + 1 < g.h { Some(h + g.w) } else { None },
            ];
            let (mut sr, mut sg, mut sb, mut cnt) = (0.0f32, 0.0f32, 0.0f32, 0.0f32);
            for nb in nbs.into_iter().flatten() {
                if valid[nb] {
                    sr += col[nb][0];
                    sg += col[nb][1];
                    sb += col[nb][2];
                    cnt += 1.0;
                }
            }
            if cnt > 0.0 {
                next_col[h] = [sr / cnt, sg / cnt, sb / cnt];
                next_valid[h] = true;
            }
        }
        col = next_col;
        valid = next_valid;
    }
    for &h in &hole_pixels {
        if valid[h] {
            let c = col[h];
            filled.insert(
                h,
                [
                    c[0].round().clamp(0.0, 255.0) as u8,
                    c[1].round().clamp(0.0, 255.0) as u8,
                    c[2].round().clamp(0.0, 255.0) as u8,
                    255,
                ],
            );
        }
    }
    filled
}

pub fn separate_parts(rgba: &[u8], width: u32, height: u32, config: &PartsConfig) -> Vec<SeparatedPart> {
    if width == 0 || height == 0 || rgba.len() < (width as usize * height as usize * 4) {
        return Vec::new();
    }
    let fw = width as usize;
    let fh = height as usize;
    let g = build_work_grid(rgba, width, height);
    let seg = segment_work_grid(&g, config);
    let m = seg.part_count;
    if m == 0 {
        return Vec::new();
    }
    // Full-resolution edge-snapped label assignment (eliminates blocky upscaling!)
    let mut full_labels = vec![-1i32; fw * fh];
    let mut bboxes = vec![(fw, fh, 0usize, 0usize); m];
    let mut has_px = vec![false; m];
    for fy in 0..fh {
        let wy_f = (fy as f32 + 0.5) * g.h as f32 / fh as f32 - 0.5;
        let wy0 = (wy_f.floor() as i32).clamp(0, g.h as i32 - 1) as usize;
        let wy1 = (wy0 + 1).min(g.h - 1);
        for fx in 0..fw {
            let fi = fy * fw + fx;
            let pi = fi * 4;
            if rgba[pi + 3] < ALPHA_THRESHOLD {
                continue;
            }
            let wx_f = (fx as f32 + 0.5) * g.w as f32 / fw as f32 - 0.5;
            let wx0 = (wx_f.floor() as i32).clamp(0, g.w as i32 - 1) as usize;
            let wx1 = (wx0 + 1).min(g.w - 1);
            let cands = [
                seg.labels[wy0 * g.w + wx0],
                seg.labels[wy0 * g.w + wx1],
                seg.labels[wy1 * g.w + wx0],
                seg.labels[wy1 * g.w + wx1],
            ];
            let first = cands[0];
            let chosen = if cands[1] == first && cands[2] == first && cands[3] == first && first >= 0 {
                first
            } else {
                let px_rgb = unpremul([rgba[pi], rgba[pi + 1], rgba[pi + 2], rgba[pi + 3]]);
                let mut best_l = -1i32;
                let mut best_d = f32::MAX;
                for &cl in &cands {
                    if cl >= 0 {
                        let d = dist_sq(px_rgb, seg.means[cl as usize]);
                        if d < best_d {
                            best_d = d;
                            best_l = cl;
                        }
                    }
                }
                if best_l >= 0 { best_l } else { 0 }
            };
            full_labels[fi] = chosen;
            let cu = chosen as usize;
            has_px[cu] = true;
            let bb = &mut bboxes[cu];
            if fx < bb.0 {
                bb.0 = fx;
            }
            if fy < bb.1 {
                bb.1 = fy;
            }
            if fx > bb.2 {
                bb.2 = fx;
            }
            if fy > bb.3 {
                bb.3 = fy;
            }
        }
    }
    let scale_w = g.w as f32 / fw as f32;
    let work_radius = ((config.inpaint_radius as f32 * scale_w).round() as usize).clamp(0, 28);
    let mut parts = Vec::with_capacity(m);
    for idx in 0..m {
        if !has_px[idx] {
            continue;
        }
        let inpaint = build_inpaint_map(&g, &seg.labels, idx as i32, work_radius);
        let (mut x0, mut y0, mut x1, mut y1) = bboxes[idx];
        if !inpaint.is_empty() {
            let pad = config.inpaint_radius as usize;
            x0 = x0.saturating_sub(pad);
            y0 = y0.saturating_sub(pad);
            x1 = (x1 + pad).min(fw - 1);
            y1 = (y1 + pad).min(fh - 1);
        }
        let bw = x1 - x0 + 1;
        let bh = y1 - y0 + 1;
        let mut buf = vec![0u8; bw * bh * 4];
        let mut any = false;
        for fy in y0..=y1 {
            let wy = ((fy * g.h) / fh).min(g.h - 1);
            for fx in x0..=x1 {
                let fi = fy * fw + fx;
                let bi = ((fy - y0) * bw + (fx - x0)) * 4;
                if full_labels[fi] == idx as i32 {
                    let pi = fi * 4;
                    buf[bi..bi + 4].copy_from_slice(&rgba[pi..pi + 4]);
                    any = true;
                } else if full_labels[fi] > idx as i32 {
                    let wx = ((fx * g.w) / fw).min(g.w - 1);
                    if let Some(&ic) = inpaint.get(&(wy * g.w + wx)) {
                        buf[bi..bi + 4].copy_from_slice(&ic);
                        any = true;
                    }
                }
            }
        }
        if any {
            parts.push(SeparatedPart {
                name: format!("Part {}", parts.len() + 1),
                bounds: IRect::new(x0 as i32, y0 as i32, (x1 + 1) as i32, (y1 + 1) as i32),
                rgba: buf,
            });
        }
    }
    parts
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn preserves_disconnected_same_color_parts_and_inpaints_hole() {
        let (w, h) = (64u32, 64u32);
        let mut rgba = vec![0u8; (w * h * 4) as usize];
        for y in 0..h {
            for x in 0..w {
                let i = ((y * w + x) * 4) as usize;
                // Skin background
                rgba[i..i + 4].copy_from_slice(&[245, 210, 190, 255]);
                // Two separate dark eyes
                let in_left = x >= 12 && x <= 22 && y >= 24 && y <= 34;
                let in_right = x >= 42 && x <= 52 && y >= 24 && y <= 34;
                if in_left || in_right {
                    rgba[i..i + 4].copy_from_slice(&[40, 30, 30, 255]);
                }
            }
        }
        let parts = separate_parts(&rgba, w, h, &PartsConfig { sensitivity: 0.3, inpaint_radius: 12 });
        assert!(parts.len() >= 3, "expected base + 2 separate eyes, got {}", parts.len());
        // Base layer (index 0) should have inpainted skin color where the eyes were
        let base = &parts[0];
        assert_eq!(base.bounds.width(), w);
        let eye_center = ((29 * w + 17) * 4) as usize;
        assert!(base.rgba[eye_center] > 200 && base.rgba[eye_center + 3] == 255);
    }
}
