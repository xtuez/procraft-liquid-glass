//! Dropping a colour on the canvas: the colour poured into the area joined to a point whose colour
//! is near the point's own, measured on the reference layer if there is one. While the finger stays
//! down the threshold can change and the pour is redone from the layer as it was; it ends as one
//! undo step. Recolor keeps a pour open while its point moves and its colour changes. A plugin on
//! the fill hook has its say as a pour is let go, on a thread of its own: the pour stays open, its
//! layer held, until it has.

use std::sync::{Arc, Condvar, Mutex};

use procraft_engine::document::LayerId;
use procraft_engine::fill::{self, Flood};
use procraft_engine::geom::{IRect, Vec2};
use procraft_engine::selection::Mask;

use crate::hooks::Hooks;
use crate::plugin_run::MOST_FILL;
use crate::reveal::{Reveal, Shake};
use crate::{CanvasSession, Shared, State, PourSource, SpecialPenMode, PenSample, PointerKind};
use procraft_engine::brush::{Brush, Taper};
use procraft_engine::stroke::StrokeBuilder;

#[derive(Clone)]
pub(crate) struct PourCache {
    pub layer: LayerId,
    pub canvas_version: u64,
    pub before: Vec<u8>,
    pub composite_version: u64,
    pub composite: Option<Vec<u8>>,
    pub reference_layer: Option<LayerId>,
    pub reference_version: u64,
    pub reference: Option<Vec<u8>>,
}

pub(crate) struct SpecialLassoState {
    pub mode: crate::SpecialPenMode,
    pub r: f32,
    pub g: f32,
    pub b: f32,
    pub threshold: f32,
    pub layer: LayerId,
    pub before: Vec<u8>,
    pub composite: Option<Vec<u8>>,
    pub points: Vec<procraft_engine::geom::Vec2>,
    pub last_preview: Option<std::time::Instant>,
    pub shown_region: Option<[u32; 4]>,
}

impl SpecialLassoState {
    pub fn all_points(&self) -> Vec<procraft_engine::geom::Vec2> {
        self.points.clone()
    }
}

fn rasterize_lasso_region(
    width: u32,
    height: u32,
    points: &[procraft_engine::geom::Vec2],
    selection: Option<&Mask>,
) -> Option<([u32; 4], Mask)> {
    if points.len() < 3 || width == 0 || height == 0 {
        return None;
    }
    let (mut min_x, mut min_y, mut max_x, mut max_y) = (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for p in points {
        if p.x.is_finite() && p.y.is_finite() {
            min_x = min_x.min(p.x);
            min_y = min_y.min(p.y);
            max_x = max_x.max(p.x);
            max_y = max_y.max(p.y);
        }
    }
    if min_x > max_x || min_y > max_y {
        return None;
    }
    let x0 = (min_x.floor() as i64).clamp(0, width as i64) as u32;
    let y0 = (min_y.floor() as i64).clamp(0, height as i64) as u32;
    let x1 = (max_x.ceil() as i64).clamp(0, width as i64) as u32;
    let y1 = (max_y.ceil() as i64).clamp(0, height as i64) as u32;
    if x1 <= x0 || y1 <= y0 {
        return None;
    }
    let rw = x1 - x0;
    let rh = y1 - y0;
    let shifted: Vec<procraft_engine::geom::Vec2> = points
        .iter()
        .map(|p| procraft_engine::geom::Vec2::new(p.x - x0 as f32, p.y - y0 as f32))
        .collect();
    let mut mask = Mask::polygon(rw, rh, &shifted);
    if let Some(sel) = selection {
        let stride = width as usize;
        for y in 0..rh as usize {
            let sy = y0 as usize + y;
            let src_row = &sel.data[sy * stride + x0 as usize..sy * stride + x0 as usize + rw as usize];
            let dst_row = &mut mask.data[y * rw as usize..(y + 1) * rw as usize];
            for (m, &s) in dst_row.iter_mut().zip(src_row) {
                *m = ((u16::from(*m) * u16::from(s) + 127) / 255) as u8;
            }
        }
    }
    Some(([x0, y0, rw, rh], mask))
}

fn apply_lasso_live(st: &mut State, lasso: &mut SpecialLassoState) {
    let width = st.doc.width();
    let height = st.doc.height();
    let selection = st.reach_selection();
    let now_mask = rasterize_lasso_region(width, height, &lasso.points, selection.as_ref());
    let now_rect = now_mask.as_ref().map(|(r, _)| *r);
    let upload_rect = match (now_rect, lasso.shown_region) {
        (Some(a), Some(b)) => Some(join(a, b)),
        (a, b) => a.or(b),
    };
    if let Some([ux, uy, uw, uh]) = upload_rect {
        let stride = width as usize;
        let mut pixels = Vec::with_capacity(uw as usize * uh as usize * 4);
        for y in uy..uy + uh {
            let start = (y as usize * stride + ux as usize) * 4;
            let end = start + uw as usize * 4;
            pixels.extend_from_slice(lasso.before.get(start..end).unwrap_or(&[]));
        }
        let mut data = vec![0u8; uw as usize * uh as usize];
        if let Some(([mx, my, mw, mh], mask)) = now_mask {
            let ox = (mx - ux) as usize;
            let oy = (my - uy) as usize;
            for y in 0..mh as usize {
                let src = &mask.data[y * mw as usize..(y + 1) * mw as usize];
                let dst = &mut data[(oy + y) * uw as usize + ox..(oy + y) * uw as usize + ox + mw as usize];
                dst.copy_from_slice(src);
            }
        }
        let part = Mask { width: uw, height: uh, data };
        let alpha_lock = st.doc.layer(lasso.layer).map_or(false, |l| l.alpha_lock);
        if lasso.mode == SpecialPenMode::LassoEraser {
            fill::erase(&mut pixels, &part, alpha_lock);
        } else {
            let color = [lasso.r.clamp(0.0, 1.0), lasso.g.clamp(0.0, 1.0), lasso.b.clamp(0.0, 1.0)];
            fill::pour_over(&mut pixels, &part, color, alpha_lock);
        }
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.put_layer_region(lasso.layer, ux, uy, uw, uh, pixels);
        }
    }
    lasso.shown_region = now_rect;
}

/// What is said of a fill with more in it than can go through a plugin.
const TOO_BIG: &str = crate::message!("This fill is too big for a plugin: it stays as it is.");

/// The side of the part of the canvas about its point a pour is measured on first: a small fill on
/// a large canvas reads, measures and pours only there. One that comes within [`POUR_MARGIN`] of
/// that part's edge (short of the canvas's own) is measured again on the whole canvas.
const POUR_AREA: u32 = 1024;

/// How near the edge of the part of the canvas read a fill's flood may come before the rest of the
/// canvas is read: what lies past that edge could join it, or shape its soft edge (followed
/// [`fill::EDGE_MOST`] pixels on).
const POUR_MARGIN: u32 = fill::EDGE_MOST as u32 + 2;

/// What a pour is measured on besides its own layer.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Measured {
    Own,
    Reference(LayerId),
    AllLayers,
}

/// A pour's flood came near the edge of the part of the canvas read for it (see [`POUR_AREA`]).
struct Outgrown;

/// A rectangle of a layer (x, y, width, height, canvas pixels) and its pixels, poured.
type Poured = ([u32; 4], Vec<u8>);

#[cfg(test)]
thread_local! {
    /// Pours on this thread read the whole canvas at once: a test checks the part read first
    /// changes nothing.
    pub(crate) static WHOLE_AT_ONCE: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
}

/// Whether a pour reads the whole canvas at once (see [`WHOLE_AT_ONCE`]).
fn whole_at_once() -> bool {
    #[cfg(test)]
    return WHOLE_AT_ONCE.with(std::cell::Cell::get);
    #[cfg(not(test))]
    false
}

/// A pour a plugin is finishing: when it has, and whoever is waiting for that.
#[derive(Default)]
pub(crate) struct Finishing {
    done: Mutex<bool>,
    ended: Condvar,
}

impl Finishing {
    fn wait(&self) {
        let mut done = self.done.lock().unwrap_or_else(|e| e.into_inner());
        while !*done {
            done = self.ended.wait(done).unwrap_or_else(|e| e.into_inner());
        }
    }

    fn end(&self) {
        *self.done.lock().unwrap_or_else(|e| e.into_inner()) = true;
        self.ended.notify_all();
    }
}

/// A pour under way.
pub(crate) struct Pour {
    layer: LayerId,
    /// The canvas's width and height, and the part of it the pour reads (x, y, width, height):
    /// `before`, `elsewhere`, the flood and the masks are that part's, until the pour outgrows it
    /// and reads the whole canvas (see [`State::widen_pour`]).
    canvas: (u32, u32),
    area: [u32; 4],
    /// The whole canvas couldn't be read: it pours within the part it has.
    kept_to_area: bool,
    /// What it is measured on.
    measured_on: Measured,
    /// The layer's pixels as the pour began.
    before: Vec<u8>,
    /// The area measured from the point; none while the point is off the canvas.
    flood: Option<Flood>,
    /// The reference layer's pixels when measured on it, so poured over this one.
    elsewhere: Option<Vec<u8>>,
    colour: [f32; 3],
    /// The selection it pours within, the whole canvas's.
    selection: Option<Mask>,
    alpha_lock: bool,
    /// The threshold last poured, in thousandths, and where the layer was last poured into (x, y,
    /// width, height): outside it the layer is as it was.
    shown: i32,
    shown_region: Option<[u32; 4]>,
    /// What it last poured, as the flood reached (within the selection).
    shown_mask: Option<Mask>,
    /// The flood as a plugin left it, once one has.
    closed: Option<Mask>,
    /// Being finished by a plugin: nothing more changes it.
    finishing: Option<Arc<Finishing>>,
    erase: bool,
    /// Active symmetry guide for this layer (copies seeds symmetrically when assisted).
    guide: procraft_engine::guide::Guide,
    /// Floods measured from the symmetric mirror/rotational copies of the seed.
    extra_floods: Vec<Flood>,
}

fn has_symmetry_guide(guide: &procraft_engine::guide::Guide) -> bool {
    !guide.copies(Vec2::ZERO).is_empty()
}

fn symmetry_seeds(guide: &procraft_engine::guide::Guide, seed: (u32, u32), (w, h): (u32, u32)) -> Vec<(u32, u32)> {
    let mut out = vec![seed];
    let p = Vec2::new(seed.0 as f32 + 0.5, seed.1 as f32 + 0.5);
    for (at, _, _) in guide.copies(p) {
        if at.x.is_finite() && at.y.is_finite() && at.x >= 0.0 && at.y >= 0.0 {
            let cx = at.x.floor() as i64;
            let cy = at.y.floor() as i64;
            if cx >= 0 && cy >= 0 && (cx as u32) < w && (cy as u32) < h {
                let pt = (cx as u32, cy as u32);
                if !out.contains(&pt) {
                    out.push(pt);
                }
            }
        }
    }
    out
}

fn build_single_flood_mask(
    flood: &Flood,
    before: &[u8],
    elsewhere: Option<&[u8]>,
    erase: bool,
    threshold: f32,
    expand_px: f32,
    gap_px: u32,
) -> (Mask, Option<[u32; 4]>) {
    let effective_threshold = if erase && threshold < 0.99 {
        (threshold.clamp(0.0, 1.0) * 0.28).clamp(0.0, 0.30)
    } else {
        threshold
    };
    let (mut m, mut within) = flood.mask_bounded_gap(effective_threshold, gap_px);
    if flood.colour[3] == 0 {
        let pixels = elsewhere.unwrap_or(before);
        match within {
            Some(bounds) => {
                fill::under_edges_within(&mut m, pixels, bounds);
                within = Some(grown(bounds, fill::EDGE_MOST as u32, m.width, m.height));
            }
            None => fill::under_edges(&mut m, pixels),
        }
    } else if erase && let Some(pixels) = elsewhere {
        if let Some(bounds) = within.or_else(|| m.bounds()) {
            fill::under_contrast_edges_within(&mut m, pixels, flood.colour, bounds);
            within = Some(grown(bounds, 4, m.width, m.height));
        }
    }
    if expand_px > 0.0 {
        fill::expand_mask(&mut m.data, m.width as usize, m.height as usize, expand_px);
        if let Some(bounds) = within {
            within = Some(grown(bounds, expand_px.ceil() as u32, m.width, m.height));
        }
    }
    (m, within)
}

fn apply_selection_to_mask(m: &mut Mask, within: Option<[u32; 4]>, area: [u32; 4], selection: Option<&Mask>) {
    if let Some(sel) = selection {
        let [x, y, w, h] = within.unwrap_or([0, 0, m.width, m.height]).map(|v| v as usize);
        let (ax, ay) = (area[0] as usize, area[1] as usize);
        let (stride, across) = (m.width as usize, sel.width as usize);
        for row in y..y + h {
            let (at, from) = (row * stride + x, (ay + row) * across + ax + x);
            let (Some(taken), Some(s)) = (m.data.get_mut(at..at + w), sel.data.get(from..from + w)) else {
                continue;
            };
            for (t, &s) in taken.iter_mut().zip(s) {
                *t = ((u16::from(*t) * u16::from(s) + 127) / 255) as u8;
            }
        }
    }
}

impl Pour {
    /// The colour poured at `threshold`, as the rectangle of the layer it changes now joined with
    /// the one it changed last (put back as it was where it no longer pours): that rectangle (x, y,
    /// width, height) and its pixels; none if neither changes anything. With `same_flood` (only
    /// the threshold changed since it was shown) only the rectangle where what it pours changed.
    /// Remembered as shown.
    /// Outgrown, and nothing changed, where its flood comes near the edge of the part of the canvas
    /// read for it.
    fn pour_region(&mut self, threshold: f32, same_flood: bool, expand_px: f32, gap_px: u32) -> Result<Option<Poured>, Outgrown> {
        // the mask, and a rectangle it takes nothing outside of where that is known (a small fill
        // on a large canvas is worked on there alone)
        let mut mask = None;
        let mut separate_extras: Vec<(Mask, [u8; 4])> = Vec::new();
        if let Some(flood) = self.flood.as_ref() {
            let (mut m, mut within) = match &self.closed {
                Some(closed) => (closed.clone(), None),
                None => {
                    let (m, within) = build_single_flood_mask(
                        flood,
                        &self.before,
                        self.elsewhere.as_deref(),
                        self.erase,
                        threshold,
                        expand_px,
                        gap_px,
                    );
                    if within.or_else(|| m.bounds()).is_some_and(|r| self.outgrows(r)) {
                        return Err(Outgrown);
                    }
                    (m, within)
                }
            };
            let need_separate_colour = !self.erase
                && self.elsewhere.is_none()
                && self.extra_floods.iter().any(|ef| ef.colour != flood.colour);
            if need_separate_colour {
                let mut primary_copy = m.clone();
                apply_selection_to_mask(&mut primary_copy, within, self.area, self.selection.as_ref());
                separate_extras.push((primary_copy, flood.colour));
            }
            if self.closed.is_none() && !self.extra_floods.is_empty() {
                let mw = m.width as usize;
                for ef in &self.extra_floods {
                    let (mut em, ew) = build_single_flood_mask(
                        ef,
                        &self.before,
                        self.elsewhere.as_deref(),
                        self.erase,
                        threshold,
                        expand_px,
                        gap_px,
                    );
                    if ew.or_else(|| em.bounds()).is_some_and(|r| self.outgrows(r)) {
                        return Err(Outgrown);
                    }
                    let [ex, ey, ew_w, ew_h] = ew.unwrap_or([0, 0, em.width, em.height]).map(|v| v as usize);
                    for row in ey..ey + ew_h {
                        let start = row * mw + ex;
                        if let (Some(dst), Some(src)) = (m.data.get_mut(start..start + ew_w), em.data.get(start..start + ew_w)) {
                            for (d, &s) in dst.iter_mut().zip(src) {
                                if s > *d {
                                    *d = s;
                                }
                            }
                        }
                    }
                    within = match (within, ew) {
                        (Some(a), Some(b)) => Some(join(a, b)),
                        _ => None,
                    };
                    if need_separate_colour {
                        apply_selection_to_mask(&mut em, ew, self.area, self.selection.as_ref());
                        separate_extras.push((em, ef.colour));
                    }
                }
            }
            apply_selection_to_mask(&mut m, within, self.area, self.selection.as_ref());
            mask = Some((m, within));
        }
        let (mask, within) = match mask {
            Some((mask, within)) => (Some(mask), within),
            None => (None, None),
        };
        let now = mask.as_ref().and_then(|m| match within {
            Some(within) => m.bounds_within(within),
            None => m.bounds(),
        });
        // the same colour poured from the same seed colour: the pixels change only where the
        // flood reaches differently (a threshold dragged over a large fill changes its edges);
        // looked for only where either takes anything, when both are known
        let changed = match (&mask, &self.shown_mask) {
            (Some(m), Some(old)) if same_flood && m.data.len() == old.data.len() => {
                // (what was shown takes nothing outside where it was shown)
                let both = within.map(|a| self.shown_region.map_or(a, |b| join(a, b)));
                Some(differ(m, old, both))
            }
            _ => None,
        };
        let region = match (changed, now, self.shown_region) {
            (Some(Some(r)), ..) => r,
            (Some(None), ..) => {
                self.shown_region = now;
                self.shown_mask = mask;
                return Ok(None);
            }
            (None, Some(a), Some(b)) => join(a, b),
            (None, a, b) => match a.or(b) {
                Some(r) => r,
                None => return Ok(None),
            },
        };
        self.shown_region = now;
        let [x, y, w, h] = region.map(|v| v as usize);
        let stride = self.area[2] as usize;
        // the layer as it was there, and what of the flood falls there (a row at a time)
        let cut = |all: &[u8], px: usize| -> Vec<u8> {
            let mut out = Vec::with_capacity(w * h * px);
            for r in y..y + h {
                out.extend_from_slice(all.get((r * stride + x) * px..(r * stride + x + w) * px).unwrap_or(&[]));
            }
            out
        };
        let mut pixels = cut(&self.before, 4);
        if let (Some(mask), Some(flood)) = (&mask, &self.flood) {
            if !separate_extras.is_empty() {
                for (sm, scolour) in &separate_extras {
                    let data = cut(&sm.data, 1);
                    let part = Mask { width: region[2], height: region[3], data };
                    fill::pour(&mut pixels, &part, *scolour, self.colour, self.alpha_lock);
                }
            } else {
                let data = cut(&mask.data, 1);
                let part = Mask { width: region[2], height: region[3], data };
                if self.erase {
                    fill::erase(&mut pixels, &part, self.alpha_lock);
                } else if self.elsewhere.is_some() {
                    fill::pour_over(&mut pixels, &part, self.colour, self.alpha_lock);
                } else {
                    fill::pour(&mut pixels, &part, flood.colour, self.colour, self.alpha_lock);
                }
            }
        }
        self.shown_mask = mask;
        let [ax, ay, ..] = self.area;
        Ok(Some(([region[0] + ax, region[1] + ay, region[2], region[3]], pixels)))
    }

    /// Whether a flood reaching `r` (x, y, width, height, in the part read) comes within
    /// [`POUR_MARGIN`] of an edge of the part of the canvas read that isn't the canvas's own.
    fn outgrows(&self, r: [u32; 4]) -> bool {
        let ([x, y, w, h], [ax, ay, aw, ah], (cw, ch)) = (r, self.area, self.canvas);
        let m = POUR_MARGIN;
        !self.kept_to_area
            && ((ax > 0 && x < m)
                || (ay > 0 && y < m)
                || (ax + aw < cw && x + w + m > aw)
                || (ay + ah < ch && y + h + m > ah))
    }

    /// Whether canvas point `seed` is in the part of the canvas read.
    fn covers(&self, seed: (u32, u32)) -> bool {
        let [ax, ay, aw, ah] = self.area;
        (ax..ax + aw).contains(&seed.0) && (ay..ay + ah).contains(&seed.1)
    }

    /// Where the layer was last poured into, on the canvas (x, y, width, height).
    fn shown_on_canvas(&self) -> Option<[u32; 4]> {
        let [ax, ay, ..] = self.area;
        self.shown_region.map(|[x, y, w, h]| [x + ax, y + ay, w, h])
    }

    /// The area measured again from canvas point `seed` (in the part read), on the reference
    /// layer or the layer as it was.
    fn measure(&mut self, seed: (u32, u32)) {
        let [ax, ay, aw, ah] = self.area;
        let sample = self.elsewhere.as_deref().unwrap_or(&self.before);
        self.flood = match (seed.0.checked_sub(ax), seed.1.checked_sub(ay)) {
            (Some(x), Some(y)) => Flood::new(aw, ah, sample, (x, y)),
            _ => None,
        };
        self.extra_floods.clear();
        if self.flood.is_some() && has_symmetry_guide(&self.guide) {
            for extra_seed in symmetry_seeds(&self.guide, seed, self.canvas).into_iter().skip(1) {
                if let (Some(x), Some(y)) = (extra_seed.0.checked_sub(ax), extra_seed.1.checked_sub(ay))
                    && x < aw
                    && y < ah
                    && let Some(ef) = Flood::new(aw, ah, sample, (x, y))
                {
                    self.extra_floods.push(ef);
                }
            }
        }
    }

    /// The point moved to canvas point `seed` (in the part read): true if the pour stays as it
    /// is, the new point being of the same colour inside what it poured (the area joined to it
    /// then the same), so only the seed moves; otherwise measured again from it, and false.
    fn moved(&mut self, seed: (u32, u32)) -> bool {
        if has_symmetry_guide(&self.guide) {
            self.measure(seed);
            return false;
        }
        let [ax, ay, aw, _] = self.area;
        let (x, y) = (seed.0.saturating_sub(ax), seed.1.saturating_sub(ay));
        let sample = self.elsewhere.as_deref().unwrap_or(&self.before);
        let i = y as usize * aw as usize + x as usize;
        let colour: Option<[u8; 4]> = sample.get(i * 4..i * 4 + 4).and_then(|c| c.try_into().ok());
        let inside = self.shown_mask.as_ref().and_then(|m| m.data.get(i)).is_some_and(|&v| v > 0);
        if let Some(flood) = self.flood.as_mut()
            && inside
            && colour == Some(flood.colour)
            && flood.reseed((x, y))
        {
            return true;
        }
        self.measure(seed);
        false
    }

    /// The pour as it now is, put on its layer in `canvas` where it changed (`same_flood`: only
    /// its threshold changed since it was last shown). Outgrown, and nothing shown, where its
    /// flood comes near the edge of the part of the canvas read.
    fn show(&mut self, canvas: Option<&mut procraft_gpu::Canvas>, same_flood: bool, expand_px: f32, gap_px: u32) -> Result<(), Outgrown> {
        let threshold = self.shown as f32 / 1000.0;
        let Some(([x, y, w, h], pixels)) = self.pour_region(threshold, same_flood, expand_px, gap_px)? else { return Ok(()) };
        if let Some(canvas) = canvas {
            canvas.put_layer_region(self.layer, x, y, w, h, pixels);
        }
        Ok(())
    }

    /// The pour measured on the whole canvas from now on, from the point it has: `before` the
    /// whole layer as the pour began, `elsewhere` the whole of what it is measured on besides.
    /// Where it poured stays known, to be put back where it no longer pours.
    fn widen(&mut self, before: Vec<u8>, elsewhere: Option<Vec<u8>>) {
        let [ax, ay, ..] = self.area;
        let seed = self.flood.as_ref().map(|f| (f.seed().0 + ax, f.seed().1 + ay));
        self.shown_region = self.shown_on_canvas();
        self.shown_mask = None;
        self.area = [0, 0, self.canvas.0, self.canvas.1];
        self.before = before;
        self.elsewhere = elsewhere;
        match seed {
            Some(seed) => self.measure(seed),
            None => self.flood = None,
        }
    }
}

/// The part of a `width` x `height` canvas a pour from `seed` reads first (x, y, width, height):
/// [`POUR_AREA`] square about it, within the canvas.
fn pour_area(seed: (u32, u32), (width, height): (u32, u32)) -> [u32; 4] {
    let side = |at: u32, of: u32| {
        let size = POUR_AREA.min(of);
        (at.saturating_sub(POUR_AREA / 2).min(of - size), size)
    };
    let ((x, w), (y, h)) = (side(seed.0, width), side(seed.1, height));
    [x, y, w, h]
}

/// The canvas rectangle of `area` (x, y, width, height).
fn area_rect([x, y, w, h]: [u32; 4]) -> IRect {
    let n = |v: u32| i32::try_from(v).unwrap_or(i32::MAX);
    IRect::new(n(x), n(y), n(x.saturating_add(w)), n(y.saturating_add(h)))
}

/// `mask`, a fill from `seed`, as the plugins on the fill hook leave it: its box goes through with
/// a pixel round it, which, in the picture, is a pixel of no fill, and past the picture's edge
/// nothing. None if they change nothing, or it is too big to go through. Takes a while: nothing
/// is held while it does.
pub(crate) fn closed_by(hooks: &Hooks, mut mask: Mask, seed: (u32, u32)) -> Option<Mask> {
    let [x, y, w, h] = mask.bounds()?;
    let (left, top) = (x.saturating_sub(1), y.saturating_sub(1));
    let (right, bottom) = ((x + w + 1).min(mask.width), (y + h + 1).min(mask.height));
    let (width, height) = ((right - left) as usize, (bottom - top) as usize);
    if (width * height) as u64 > MOST_FILL {
        hooks.say(crate::tr(TOO_BIG));
        return None;
    }
    let (stride, words) = (mask.width as usize, width.div_ceil(64));
    let mut rows = vec![0_u64; words * height];
    for (from, to) in mask.data.chunks_exact(stride).skip(top as usize).zip(rows.chunks_exact_mut(words)) {
        for (i, &v) in from.iter().skip(left as usize).take(width).enumerate() {
            if let Some(word) = to.get_mut(i / 64).filter(|_| v > 0) {
                *word |= 1 << (i % 64);
            }
        }
    }
    let from = (seed.0.checked_sub(left)? as usize, seed.1.checked_sub(top)? as usize);
    if !hooks.fill_rows(&mut rows, width, height, from) {
        return None;
    }
    for (to, left_of) in mask.data.chunks_exact_mut(stride).skip(top as usize).zip(rows.chunks_exact(words)) {
        for (i, v) in to.iter_mut().skip(left as usize).take(width).enumerate() {
            if left_of.get(i / 64).is_some_and(|word| word >> (i % 64) & 1 == 0) {
                *v = 0;
            }
        }
    }
    Some(mask)
}

/// Ends the open pour: `keep` makes it one undo step, called `name` if given (else "ColorDrop");
/// otherwise (or with nothing poured) the layer goes back to how it was.
fn end_pour(shared: &Shared, st: &mut State, keep: bool, name: Option<&str>) {
    let Some(pour) = st.pour.take() else { return };
    let keep = keep && pour.flood.is_some();
    if let Some(canvas) = st.canvas.as_mut() {
        if keep {
            let default_name = if pour.erase { "Bucket Eraser" } else { "ColorDrop" };
            canvas.name_next_step(name.unwrap_or(default_name));
        }
        canvas.release_layer(keep, None);
    }
    st.revision += 1;
    shared.frame(st);
}

impl State {
    /// The open pour shown as it now is (see [`Pour::show`]); measured again on the whole canvas
    /// first if it outgrew the part read for it.
    fn show_pour(&mut self, same_flood: bool, expand_px: f32, gap_px: f32) {
        let gap = if gap_px.is_finite() && gap_px >= 10.5 { fill::SMART_GAP } else if gap_px.is_finite() { gap_px.clamp(0.0, 10.0).round() as u32 } else { 0 };
        let Some(pour) = self.pour.as_mut() else { return };
        if pour.show(self.canvas.as_deref_mut(), same_flood, expand_px, gap).is_ok() {
            return;
        }
        self.widen_pour();
        if let Some(pour) = self.pour.as_mut() {
            let _ = pour.show(self.canvas.as_deref_mut(), false, expand_px, gap);
        }
    }

    /// The open pour measured on the whole canvas from now on (see [`Pour::widen`]): the whole
    /// layer read, as it was where the pour has poured. Kept to the part it has if the canvas
    /// can't be read.
    fn read_reference_full(&mut self, r: LayerId) -> Option<Vec<u8>> {
        if self.doc.layer(r).is_some_and(|l| l.kind == procraft_engine::document::LayerKind::Group) {
            let left_out: Vec<_> = self
                .doc
                .layers()
                .iter()
                .map(|l| l.id)
                .filter(|&id| id != r && !self.doc.is_inside(id, r))
                .collect();
            let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) else { return None };
            canvas.read_composite_without(gpu, &mut self.doc, &left_out).ok()
        } else {
            self.layer_pixels(r)
        }
    }

    fn widen_pour(&mut self) {
        let Some((layer, area, measured, (cw, ch))) =
            self.pour.as_ref().map(|p| (p.layer, p.area, p.measured_on, p.canvas))
        else {
            return;
        };
        if area == [0, 0, cw, ch] {
            return;
        }
        // (the pour's work so far run first: read, the layer has it)
        self.flush();
        let read = |st: &mut State, id: LayerId| {
            let (Some(canvas), Some(gpu)) = (st.canvas.as_mut(), st.gpu.as_ref()) else { return None };
            canvas.read_layer(gpu, id).ok()
        };
        let before = read(self, layer);
        let elsewhere = match measured {
            Measured::Reference(r) => self.read_reference_full(r).map(Some),
            Measured::Own => Some(None),
            Measured::AllLayers => None,
        };
        let Some(pour) = self.pour.as_mut() else { return };
        let (Some(mut before), Some(elsewhere)) = (before, elsewhere) else {
            pour.kept_to_area = true;
            return;
        };
        // the part read, as it was before the pour (it has poured there since)
        let [ax, ay, aw, _] = area.map(|v| v as usize);
        let row = aw * 4;
        for (j, part) in pour.before.chunks_exact(row.max(1)).enumerate() {
            let at = ((ay + j) * cw as usize + ax) * 4;
            if let Some(to) = before.get_mut(at..at + row) {
                to.copy_from_slice(part);
            }
        }
        pour.widen(before, elsewhere);
    }

    /// A dropped colour's fill over `region` (x, y, width, height, canvas pixels), the colour
    /// landed on window point `point`, starts spreading in: the canvas as it was is kept to show
    /// over the fill but for a hole that grows. Not with Reduce Motion, nor on a model.
    fn start_reveal(&mut self, point: Vec2, region: [u32; 4]) {
        self.end_reveal();
        if self.reduce_motion || self.scene_shown() || self.sphere.is_some() {
            return;
        }
        let Some(view) = self.view else { return };
        let [x, y, w, h] = region.map(|v| i32::try_from(v).unwrap_or(i32::MAX));
        let rect = IRect::new(x, y, x.saturating_add(w), y.saturating_add(h));
        let mut shake = Shake::from_clock();
        let Some(reveal) = Reveal::new(point, rect, &view, self.window_size, self.display_scale, &mut shake) else {
            return;
        };
        // only what the window shows of it is veiled, at no more pixels than it is shown with
        let (ww, wh) = (self.window_size.0 as f32, self.window_size.1 as f32);
        let seen = [(0.0, 0.0), (ww, 0.0), (0.0, wh), (ww, wh)].map(|(x, y)| view.screen_to_canvas(Vec2::new(x, y)));
        let seen = seen.iter().flatten().fold(None, |b: Option<(Vec2, Vec2)>, &q| {
            let (lo, hi) = b.unwrap_or((q, q));
            Some((Vec2::new(lo.x.min(q.x), lo.y.min(q.y)), Vec2::new(hi.x.max(q.x), hi.y.max(q.y))))
        });
        let Some((lo, hi)) = seen.filter(|(lo, hi)| lo.is_finite() && hi.is_finite()) else { return };
        let seen = IRect::new(
            lo.x.floor() as i32 - 2,
            lo.y.floor() as i32 - 2,
            hi.x.ceil() as i32 + 2,
            hi.y.ceil() as i32 + 2,
        );
        let scale = view.to_screen().scale_factor();
        if let (Some(canvas), Some(gpu)) = (self.canvas.as_mut(), self.gpu.as_ref()) {
            canvas.veil_begin(gpu, rect.intersect(seen), scale);
            if canvas.veil_rect().is_some() {
                self.reveal = Some(reveal);
            }
        }
    }

    /// A fill spreading in shows all of itself now.
    pub(crate) fn end_reveal(&mut self) {
        if self.reveal.take().is_some() {
            if let Some(canvas) = self.canvas.as_mut() {
                canvas.veil_end();
            }
            self.needs_frame = true;
        }
    }
}

/// The smallest rectangle (x, y, width, height) holding every pixel where masks `a` and `b` (of
/// the same size) differ; none where they don't. Looked for only `within` a rectangle (x, y,
/// width, height) outside which neither takes anything, if one is given.
fn differ(a: &Mask, b: &Mask, within: Option<[u32; 4]>) -> Option<[u32; 4]> {
    let w = (a.width as usize).max(1);
    let [x, y, bw, bh] = within.unwrap_or([0, 0, a.width, a.height]).map(|v| v as usize);
    let (x0, x1) = (x.min(w), x.saturating_add(bw).min(w));
    let (mut top, mut bottom, mut left, mut right) = (None, 0, usize::MAX, 0);
    let rows = a.data.chunks(w).zip(b.data.chunks(w)).enumerate().skip(y).take(bh);
    for (y, (p, q)) in rows {
        let (p, q) = (p.get(x0..x1).unwrap_or_default(), q.get(x0..x1).unwrap_or_default());
        if p == q {
            continue;
        }
        let Some(first) = p.iter().zip(q).position(|(u, v)| u != v) else { continue };
        let last = p.iter().zip(q).rposition(|(u, v)| u != v).unwrap_or(first);
        top.get_or_insert(y);
        bottom = y;
        left = left.min(x0 + first);
        right = right.max(x0 + last);
    }
    let top = top?;
    let n = |v: usize| u32::try_from(v).unwrap_or(u32::MAX);
    Some([n(left), n(top), n(right - left + 1), n(bottom - top + 1)])
}

/// Rectangle `r` (x, y, width, height) grown by `by` each way, kept to a `width` x `height` picture.
fn grown(r: [u32; 4], by: u32, width: u32, height: u32) -> [u32; 4] {
    let [x, y, w, h] = r;
    let (x0, y0) = (x.saturating_sub(by), y.saturating_sub(by));
    let (x1, y1) =
        (x.saturating_add(w).saturating_add(by).min(width), y.saturating_add(h).saturating_add(by).min(height));
    [x0, y0, x1.saturating_sub(x0), y1.saturating_sub(y0)]
}

/// The smallest rectangle (x, y, width, height) holding both `a` and `b`.
fn join(a: [u32; 4], b: [u32; 4]) -> [u32; 4] {
    let [ax, ay, aw, ah] = a;
    let [bx, by, bw, bh] = b;
    let (x, y) = (ax.min(bx), ay.min(by));
    [x, y, (ax + aw).max(bx + bw) - x, (ay + ah).max(by + bh) - y]
}

fn thousandths(threshold: f32) -> i32 {
    (threshold.clamp(0.0, 1.0) * 1000.0).round() as i32
}

fn unit(c: f32) -> f32 {
    if c.is_finite() { c.clamp(0.0, 1.0) } else { 0.0 }
}

/// The canvas pixel under window point (`x`, `y`), if it is on the canvas.
/// What a pour goes by, read with the lock let go (see [`CanvasSession::read_ahead`]): the point,
/// the layer, the part of the canvas and the reference layer it was read for, the artwork's edits
/// and those layers' versions then, their pixels there, and the pour measured on them.
struct ReadAhead {
    seed: (u32, u32),
    current: LayerId,
    area: [u32; 4],
    reference: Option<LayerId>,
    seen: (u64, u64, Option<u64>),
    before: Vec<u8>,
    elsewhere: Option<Vec<u8>>,
    flood: Option<Flood>,
}

impl ReadAhead {
    /// The artwork's edits and the versions of `current` and `reference` as they are now.
    fn seen(st: &State, current: LayerId, reference: Option<LayerId>) -> Option<(u64, u64, Option<u64>)> {
        let canvas = st.canvas.as_ref()?;
        Some((st.edits(), canvas.layer_version(current), reference.map(|r| canvas.layer_version(r))))
    }

    /// Whether what was read is as the canvas is now (nothing laid or undone since).
    fn still(&self, st: &State) -> bool {
        Self::seen(st, self.current, self.reference) == Some(self.seen)
    }
}

fn seed_at(st: &crate::State, x: f32, y: f32) -> Option<(u32, u32)> {
    st.window_texel(x, y)
}

/// What a fill at a window point lands on: nothing it fills (off the artwork, or a layer that takes
/// none), text (which takes none until it is rasterized), a plugin's layer (which makes of it what
/// it will, as one step), or a layer it pours into.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum PourTarget {
    Nothing,
    Text,
    Plugin,
    Layer,
}

/// What a fill at window point (`x`, `y`) lands on, as [`CanvasSession::pour_begin`] goes by it
/// (whether a plugin's layer takes it is for its plugin to say).
pub(crate) fn pour_target(st: &State, x: f32, y: f32) -> PourTarget {
    match layer_target(st) {
        PourTarget::Text => PourTarget::Text,
        _ if seed_at(st, x, y).is_none() => PourTarget::Nothing,
        target => target,
    }
}

/// What the current layer is to a fill (see [`PourTarget`]); a plugin's layer whatever its plugin
/// would say.
fn layer_target(st: &State) -> PourTarget {
    let current = st.doc.current();
    let Some(layer) = st.doc.layer(current) else { return PourTarget::Nothing };
    if layer.text.is_some() {
        PourTarget::Text
    } else if st.doc.is_locked(current) {
        PourTarget::Nothing
    } else if layer.plugin.is_some() {
        PourTarget::Plugin
    } else {
        PourTarget::Layer
    }
}

/// Where the artwork is on the screen as last seen (its view and its size; none while a model is
/// shown, whose surface goes by more than that), and what its current layer is to a fill: whether
/// a dragged colour lands on it, and what Continue filling's touch fills, are told from this while
/// a pour holds the canvas, which a whole layer's does for a while.
#[derive(Default)]
pub(crate) struct LandsOn(parking_lot::Mutex<Option<Seen>>);

/// The view the artwork was last seen through, its size, and what its current layer is to a fill.
type Seen = (procraft_engine::view::View, (u32, u32), PourTarget);

impl LandsOn {
    /// Notes where the artwork is as `st` has it.
    pub(crate) fn note(&self, st: &State) {
        let seen =
            st.view.filter(|_| !st.scene_shown()).map(|v| (v, (st.doc.width(), st.doc.height()), layer_target(st)));
        *self.0.lock() = seen;
    }

    /// Whether window point (`x`, `y`) is on the artwork as last noted; none if that isn't known.
    fn lands(&self, x: f32, y: f32) -> Option<bool> {
        let (view, (w, h), _) = (*self.0.lock())?;
        let p = view.screen_to_canvas(Vec2::new(x, y))?;
        Some(p.x >= 0.0 && p.y >= 0.0 && p.x < w as f32 && p.y < h as f32)
    }

    /// What a fill at window point (`x`, `y`) lands on as last noted (see [`pour_target`]); none if
    /// that isn't known.
    pub(crate) fn target(&self, x: f32, y: f32) -> Option<PourTarget> {
        let target = self.0.lock().map(|(.., target)| target)?;
        Some(match target {
            PourTarget::Text => PourTarget::Text,
            _ if !self.lands(x, y)? => PourTarget::Nothing,
            target => target,
        })
    }
}

#[uniffi::export]
impl CanvasSession {
    /// Whether window point (`x`, `y`) is on the artwork, where a dragged colour can come to rest.
    /// Asked while the colour is dragged, it never waits on a pour holding the canvas (an earlier
    /// drop's still being made): it goes by where the artwork was last seen.
    pub fn pour_lands(&self, x: f32, y: f32) -> bool {
        if let Some(st) = self.shared.try_lock() {
            self.shared.lands_on.note(&st);
            return seed_at(&st, x, y).is_some();
        }
        match self.shared.lands_on.lands(x, y) {
            Some(lands) => lands,
            None => seed_at(&self.shared.lock(), x, y).is_some(),
        }
    }

    /// Pours colour (`r`, `g`, `b`, 0..1) at window point (`x`, `y`) with `threshold` (0..1) on
    /// the current layer, within the selection if there is one. False if nothing was poured (off
    /// the canvas, or the layer locked or text). The pour stays open for
    /// [`CanvasSession::pour_threshold`] until [`CanvasSession::pour_end`].
    pub fn pour_begin(&self, x: f32, y: f32, r: f32, g: f32, b: f32, threshold: f32) -> bool {
        self.begin_pour(x, y, [r, g, b], threshold, false, false)
    }

    pub fn pour_begin_erase(&self, x: f32, y: f32, threshold: f32) -> bool {
        self.begin_pour(x, y, [0.0, 0.0, 0.0], threshold, false, true)
    }

    /// Pours as [`CanvasSession::pour_begin`] does a colour dragged out and let go, or come to
    /// rest, at window point (`x`, `y`): the fill is made at once, and shows spreading in from the
    /// point over a moment (at once with Reduce Motion).
    pub fn pour_drop(&self, x: f32, y: f32, r: f32, g: f32, b: f32, threshold: f32) -> bool {
        self.begin_pour(x, y, [r, g, b], threshold, true, false)
    }

    /// The open pour redone from window point (`x`, `y`) instead, from the layer as it was: off
    /// the canvas it pours nothing until it comes back. False if no pour is open.
    pub fn pour_move(&self, x: f32, y: f32) -> bool {
        self.frames_laid_first();
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let seed = seed_at(st, x, y);
        let Some(pour) = st.pour.as_ref().filter(|p| p.finishing.is_none()) else { return false };
        // moved off the part of the canvas read: all of it read
        if seed.is_some_and(|seed| !pour.covers(seed)) {
            st.widen_pour();
        }
        let Some(pour) = st.pour.as_mut() else { return false };
        let same = match seed {
            Some(seed) if pour.covers(seed) => pour.moved(seed),
            _ => {
                pour.flood = None;
                false
            }
        };
        // moved within what it filled, from the same colour: nothing changes
        if !same {
            st.show_pour(false, st.pour_expand, st.pour_gap);
            self.shared.frame(st);
        }
        true
    }

    /// The open pour redone with colour (`r`, `g`, `b`, 0..1).
    
    pub fn set_pour_source(&self, source: PourSource) {
        self.shared.lock().pour_source = source;
    }

    pub fn set_pour_expand(&self, pixels: f32) {
        self.shared.lock().pour_expand = pixels.clamp(0.0, 10.0);
    }

    pub fn pour_expand(&self) -> f32 {
        self.shared.lock().pour_expand
    }

    pub fn set_pour_gap(&self, pixels: f32) {
        let p = if pixels.is_finite() { pixels.clamp(0.0, 11.0) } else { 0.0 };
        self.shared.lock().pour_gap = p;
    }

    pub fn pour_gap(&self) -> f32 {
        self.shared.lock().pour_gap
    }

    pub fn pour_source(&self) -> PourSource {
        self.shared.lock().pour_source
    }

    pub fn special_lasso_begin(
        &self,
        mode: SpecialPenMode,
        _pointer: PointerKind,
        r: f32,
        g: f32,
        b: f32,
        threshold: f32,
    ) -> bool {
        self.pour_end(true, None);
        self.await_pour();
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let current = st.doc.current();
        let Some(layer) = st.doc.layer(current).cloned() else { return false };
        if st.doc.is_locked(current) || layer.text.is_some() {
            return false;
        }
        let Some(before) = st.layer_pixels(current) else { return false };
        let elsewhere = match mode {
            SpecialPenMode::LassoBucket => match st.pour_source {
                PourSource::Canvas => st.seen_layers_pixels(),
                PourSource::CurrentLayer => None,
                PourSource::ReferenceLayer => st.doc.reference().filter(|&r| r != current).and_then(|r| {
                    if st.doc.layer(r).is_some_and(|l| l.kind == procraft_engine::document::LayerKind::Group) {
                        let left_out: Vec<_> = st
                            .doc
                            .layers()
                            .iter()
                            .map(|l| l.id)
                            .filter(|&id| id != r && !st.doc.is_inside(id, r))
                            .collect();
                        if let (Some(canvas), Some(gpu)) = (st.canvas.as_mut(), st.gpu.as_ref()) {
                            canvas.read_composite_without(gpu, &mut st.doc, &left_out).ok()
                        } else {
                            None
                        }
                    } else {
                        st.layer_pixels(r)
                    }
                }),
            },
            _ => None,
        };
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.hold_layer(current);
        }
        st.special_lasso = Some(SpecialLassoState {
            mode,
            r,
            g,
            b,
            threshold,
            layer: current,
            before,
            composite: elsewhere,
            points: Vec::with_capacity(256),
            last_preview: None,
            shown_region: None,
        });
        true
    }

    pub fn special_lasso_move(&self, samples: Vec<PenSample>) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(mut lasso) = st.special_lasso.take() else { return };

        if let Some(view) = st.view {
            let to_scr = view.to_screen();
            let p0 = to_scr.apply(procraft_engine::geom::Vec2::new(0.0, 0.0));
            let p1 = to_scr.apply(procraft_engine::geom::Vec2::new(1.0, 0.0));
            let scale = (p1.x - p0.x).hypot(p1.y - p0.y).max(0.01_f32);
            let min_dist = (1.25_f32 / scale).clamp(0.5_f32, 4.0_f32);
            for s in &samples {
                if let Some(pt) = view.screen_to_canvas(procraft_engine::geom::Vec2::new(s.x, s.y)) {
                    if !pt.x.is_finite() || !pt.y.is_finite() {
                        continue;
                    }
                    let keep = match lasso.points.last() {
                        Some(&last) => last.distance(pt) >= min_dist,
                        None => true,
                    };
                    if keep {
                        lasso.points.push(pt);
                    }
                }
            }
        }

        let mut drew_frame = false;
        if lasso.points.len() >= 3
            && (lasso.mode == SpecialPenMode::LassoFill || lasso.mode == SpecialPenMode::LassoEraser)
        {
            let now = std::time::Instant::now();
            let due = lasso
                .last_preview
                .is_none_or(|t| now.duration_since(t) >= std::time::Duration::from_millis(16));
            if due {
                lasso.last_preview = Some(now);
                apply_lasso_live(st, &mut lasso);
                drew_frame = true;
            }
        }

        st.special_lasso = Some(lasso);
        if drew_frame {
            self.shared.frame(st);
        }
    }

    pub fn special_lasso_end(&self, keep: bool) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(mut lasso) = st.special_lasso.take() else { return };

        let width = st.doc.width();
        let height = st.doc.height();
        let mut commit_step = keep && lasso.points.len() >= 3;
        if keep && lasso.points.len() >= 3 {
            if lasso.mode == SpecialPenMode::LassoFill || lasso.mode == SpecialPenMode::LassoEraser {
                st.last_overlap = None;
                apply_lasso_live(st, &mut lasso);
            } else if lasso.mode == SpecialPenMode::LassoBucket {
                commit_step = false;
                let poly = Mask::polygon(width, height, &lasso.points);
                let source = lasso.composite.as_deref().unwrap_or(&lasso.before);
                let gap_px = if st.pour_gap >= 10.5 { fill::SMART_GAP } else if st.pour_gap > 0.01 { (st.pour_gap.round() as u32).clamp(1, 20) } else { 2 };
                let (mut mask, bg_color) = fill::lasso_bucket_mask_gap(&poly, source, width, height, lasso.threshold, gap_px);
                if st.pour_expand > 0.0 {
                    fill::expand_mask(&mut mask.data, width as usize, height as usize, st.pour_expand);
                }
                if let Some(sel) = st.reach_selection() {
                    for (m, &s) in mask.data.iter_mut().zip(&sel.data) {
                        *m = ((u16::from(*m) * u16::from(s) + 127) / 255) as u8;
                    }
                }
                if let Some([rx, ry, rw, rh]) = mask.bounds() {
                    let stride = width as usize;
                    let mut pixels = Vec::with_capacity(rw as usize * rh as usize * 4);
                    for y in ry..ry + rh {
                        pixels.extend_from_slice(
                            lasso
                                .before
                                .get((y as usize * stride + rx as usize) * 4..((y as usize * stride + rx as usize + rw as usize) * 4))
                                .unwrap_or(&[]),
                        );
                    }
                    let mut data = Vec::with_capacity(rw as usize * rh as usize);
                    for y in ry..ry + rh {
                        data.extend_from_slice(
                            mask.data
                                .get((y as usize * stride + rx as usize)..((y as usize * stride + rx as usize + rw as usize)))
                                .unwrap_or(&[]),
                        );
                    }
                    let part = Mask { width: rw, height: rh, data };
                    let alpha_lock = st.doc.layer(lasso.layer).map_or(false, |l| l.alpha_lock);
                    let color = [lasso.r.clamp(0.0, 1.0), lasso.g.clamp(0.0, 1.0), lasso.b.clamp(0.0, 1.0)];
                    if lasso.composite.is_some() {
                        fill::pour_over(&mut pixels, &part, color, alpha_lock);
                    } else {
                        fill::pour(&mut pixels, &part, bg_color, color, alpha_lock);
                    }
                    if let Some(canvas) = st.canvas.as_mut() {
                        canvas.put_layer_region(lasso.layer, rx, ry, rw, rh, pixels);
                    }
                    commit_step = true;
                }
                st.last_overlap = None;
            } else if lasso.mode == SpecialPenMode::OverlapFix
                || lasso.mode == SpecialPenMode::TrimOvershoot
            {
                commit_step = false;
                st.last_overlap = None;
                let (mut min_x, mut min_y, mut max_x, mut max_y) =
                    (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
                for p in &lasso.points {
                    if p.x.is_finite() && p.y.is_finite() {
                        min_x = min_x.min(p.x);
                        min_y = min_y.min(p.y);
                        max_x = max_x.max(p.x);
                        max_y = max_y.max(p.y);
                    }
                }
                if min_x <= max_x && min_y <= max_y && width > 0 && height > 0 {
                    let lasso_w = (max_x.ceil() - min_x.floor()).max(1.0) as u64;
                    let lasso_h = (max_y.ceil() - min_y.floor()).max(1.0) as u64;
                    let margin = if (lasso_w + 128).saturating_mul(lasso_h + 128) <= 1_200_000 { 64i64 } else { 20i64 };
                    let rx = (min_x.floor() as i64 - margin).clamp(0, width as i64) as u32;
                    let ry = (min_y.floor() as i64 - margin).clamp(0, height as i64) as u32;
                    let x1 = (max_x.ceil() as i64 + margin).clamp(0, width as i64) as u32;
                    let y1 = (max_y.ceil() as i64 + margin).clamp(0, height as i64) as u32;
                    let rw = x1.saturating_sub(rx);
                    let rh = y1.saturating_sub(ry);
                    if rw >= 5 && rh >= 5 && (rw as u64).saturating_mul(rh as u64) <= 1_000_000 {
                        let shifted: Vec<Vec2> = lasso
                            .points
                            .iter()
                            .map(|p| Vec2::new(p.x - rx as f32, p.y - ry as f32))
                            .collect();
                        let mut mask = Mask::polygon(rw, rh, &shifted);
                        if let Some(sel) = st.reach_selection() {
                            let stride = width as usize;
                            for y in 0..rh as usize {
                                let sy = ry as usize + y;
                                let src_row = &sel.data[sy * stride + rx as usize..sy * stride + rx as usize + rw as usize];
                                let dst_row = &mut mask.data[y * rw as usize..(y + 1) * rw as usize];
                                for (m, &s) in dst_row.iter_mut().zip(src_row) {
                                    *m = ((u16::from(*m) * u16::from(s) + 127) / 255) as u8;
                                }
                            }
                        }
                        let stride = width as usize;
                        let expected = rw as usize * rh as usize * 4;
                        let mut orig_roi = Vec::with_capacity(expected);
                        for y in ry..ry + rh {
                            let start = (y as usize * stride + rx as usize) * 4;
                            let end = start + rw as usize * 4;
                            if let Some(slice) = lasso.before.get(start..end) {
                                orig_roi.extend_from_slice(slice);
                            }
                        }
                        if orig_roi.len() == expected {
                            let mode = if lasso.mode == SpecialPenMode::TrimOvershoot {
                                procraft_engine::overlap::OverlapMode::TrimOvershoot
                            } else {
                                procraft_engine::overlap::OverlapMode::CutOverlap
                            };
                            let params = procraft_engine::overlap::OverlapParams {
                                mode,
                                gap_px: -1.0,
                                ..procraft_engine::overlap::OverlapParams::default()
                            };
                            let res = procraft_engine::overlap::fix_overlaps(
                                &orig_roi,
                                &mask.data,
                                rw,
                                rh,
                                params,
                            );
                            if res.crossings_found > 0 && res.primary_erase.iter().any(|&v| v > 0) {
                                let mut pixels = orig_roi.clone();
                                procraft_engine::overlap::apply_erase_mask(&mut pixels, &res.primary_erase);
                                if let Some(canvas) = st.canvas.as_mut() {
                                    canvas.put_layer_region(lasso.layer, rx, ry, rw, rh, pixels);
                                }
                                st.last_overlap = Some(LastOverlapFix {
                                    layer: lasso.layer,
                                    revision: 0,
                                    rx,
                                    ry,
                                    rw,
                                    rh,
                                    orig_roi,
                                    primary_erase: res.primary_erase,
                                    swapped_erase: res.swapped_erase,
                                    is_swapped: false,
                                    can_swap: res.can_swap,
                                    crossings: u32::try_from(res.crossings_found).unwrap_or(u32::MAX),
                                    anchor: [(min_x + max_x) * 0.5, min_y.max(0.0)],
                                });
                                commit_step = true;
                            }
                        }
                    } else if (rw as u64).saturating_mul(rh as u64) > 1_000_000 {
                        log::warn!("special_pen overlap ROI too large ({rw}x{rh}); skipped");
                    }
                }
            }
        } else if lasso.mode == SpecialPenMode::OverlapFix
            || lasso.mode == SpecialPenMode::TrimOvershoot
        {
            st.last_overlap = None;
        }
        if let Some(canvas) = st.canvas.as_mut() {
            if commit_step {
                let name = match lasso.mode {
                    SpecialPenMode::LassoFill => "Lasso Fill",
                    SpecialPenMode::LassoBucket => "Lasso Bucket",
                    SpecialPenMode::LassoEraser => "Lasso Eraser",
                    SpecialPenMode::BucketEraser => "Bucket Eraser",
                    SpecialPenMode::OverlapFix => "Fix Overlap",
                    SpecialPenMode::TrimOvershoot => "Trim Overshoot",
                };
                canvas.name_next_step(name);
                canvas.release_layer(true, None);
            } else {
                canvas.release_layer(false, None);
            }
        }
        st.revision += 1;
        if commit_step
            && (lasso.mode == SpecialPenMode::OverlapFix || lasso.mode == SpecialPenMode::TrimOvershoot)
        {
            if let Some(ov) = st.last_overlap.as_mut() {
                ov.revision = st.revision;
            }
        }
        self.shared.frame(st);
    }

    pub fn special_lasso_path(&self) -> Vec<f32> {
        let st = self.shared.lock();
        let Some(view) = st.view else { return Vec::new() };
        let Some(lasso) = st.special_lasso.as_ref() else { return Vec::new() };
        let to_screen = view.to_screen();
        let mut out = Vec::with_capacity(lasso.points.len() * 2);
        for &pt in &lasso.points {
            let p = to_screen.apply(pt);
            out.push(p.x);
            out.push(p.y);
        }
        out
    }

    pub fn pour_colour(&self, r: f32, g: f32, b: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(pour) = st.pour.as_mut().filter(|p| p.finishing.is_none()) else { return };
        let colour = [r, g, b].map(unit);
        if colour == pour.colour {
            return;
        }
        pour.colour = colour;
        st.show_pour(false, st.pour_expand, st.pour_gap);
        self.shared.frame(st);
    }

    /// The open pour redone at `threshold` (0..1).
    pub fn pour_threshold(&self, threshold: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(pour) = st.pour.as_mut().filter(|p| p.finishing.is_none()) else { return };
        let t = thousandths(threshold);
        if t == pour.shown {
            return;
        }
        pour.shown = t;
        st.show_pour(true, st.pour_expand, st.pour_gap);
        self.shared.frame(st);
    }

    /// Ends the open pour: `keep` makes it one undo step, called `name` if given (else
    /// "ColorDrop"); otherwise (or with nothing poured) the layer goes back to how it was. Kept,
    /// with a plugin on the fill hook, it ends when that has had its say, on a thread of its own:
    /// [`CanvasSession::pour_finishing`] until then.
    pub fn pour_end(&self, keep: bool, name: Option<String>) {
        self.await_pour();
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if keep && self.finish_pour(st, &name) {
            return;
        }
        end_pour(&self.shared, st, keep, name.as_deref());
    }

    /// Whether a fill let go is still being finished by a plugin: nothing should be started until
    /// it is. The pour's own calls wait for it.
    pub fn pour_finishing(&self) -> bool {
        self.shared.lock().pour.as_ref().is_some_and(|pour| pour.finishing.is_some())
    }
}

impl CanvasSession {
    /// Pours `colour` at window point (`x`, `y`) with `threshold` (see
    /// [`CanvasSession::pour_begin`]); `spread`: shown spreading in from the point.
    fn begin_pour(&self, x: f32, y: f32, colour: [f32; 3], threshold: f32, spread: bool, erase: bool) -> bool {
        self.pour_end(true, None);
        self.await_pour();
        // (the layer read once the frames have laid a stroke's end: not laid at once for the read)
        self.frames_laid_first();
        let ahead = self.read_ahead(x, y);
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        // a fill still spreading in shows all of itself
        st.end_reveal();
        let [r, g, b] = colour;
        let Some(seed) = seed_at(st, x, y) else { return false };
        let (w, h) = (st.doc.width(), st.doc.height());
        let current = st.doc.current();
        let Some(layer) = st.doc.layer(current).cloned() else { return false };
        // a plugin's layer that takes a dropped colour makes of it what it will, as one step
        if layer.plugin.is_some() && !st.doc.is_locked(current) && st.plugin_layer_fills(current) {
            let at = Vec2::new(seed.0 as f32 + 0.5, seed.1 as f32 + 0.5);
            let done = st.fill_plugin_layer(current, at, [r, g, b], threshold);
            if done {
                self.shared.frame(st);
            }
            return done;
        }
        if st.doc.is_locked(current) || layer.drawn_from_data() {
            return false;
        }
        // measured on every layer seen while a plugin says so (as they are over no background, as
        // a layer's own pixels are, so a faint line stops it there as it does on its own layer),
        // else on the reference layer when another layer is it
        let all_layers = st.pour_source == PourSource::Canvas;
        let reference = if st.pour_source == PourSource::ReferenceLayer { st.doc.reference().filter(|&r| r != current) } else { None };
        let ref_is_group = reference.is_some_and(|r| {
            st.doc.layer(r).is_some_and(|l| l.kind == procraft_engine::document::LayerKind::Group)
        });
        let guide = st.doc.stroke_guide().into_owned();
        let sym = has_symmetry_guide(&guide);
        // first only the part of the canvas about the point (a fill that comes near its edge reads
        // the rest); symmetry fills span across the canvas so read whole at once
        let full = [0, 0, w, h];
        let area = if all_layers || ref_is_group || sym || whole_at_once() { full } else { pour_area(seed, (w, h)) };
        let read = |st: &mut State, id: LayerId| {
            if area == full { st.layer_pixels(id) } else { st.layer_part(id, area_rect(area)) }
        };
        // read (and measured) with the lock let go, if nothing changed meanwhile; else now
        let ahead = ahead
            .filter(|a| (a.seed, a.current, a.area, a.reference) == (seed, current, area, reference) && a.still(st));
        let (before, elsewhere, flood) = match ahead {
            Some(a) => (a.before, a.elsewhere, Some(a.flood)),
            None => {
                let Some(before) = read(st, current) else { return false };
                (before, None, None)
            }
        };
        let within = st.reach_selection();
        let elsewhere = match (all_layers, elsewhere) {
            (true, _) => st.seen_layers_pixels(),
            (false, Some(read_ahead)) => Some(read_ahead),
            (false, None) => reference.and_then(|r| if ref_is_group { st.read_reference_full(r) } else { read(st, r) }),
        };
        let measured_on = match (&elsewhere, reference) {
            (None, _) => Measured::Own,
            (Some(_), _) if all_layers => Measured::AllLayers,
            (Some(_), Some(r)) => Measured::Reference(r),
            (Some(_), None) => Measured::Own,
        };
        let mut pour = Pour {
            layer: current,
            canvas: (w, h),
            area,
            kept_to_area: false,
            measured_on,
            before,
            flood: None,
            elsewhere,
            colour: [r, g, b].map(unit),
            selection: within,
            alpha_lock: layer.alpha_lock,
            shown: thousandths(threshold),
            shown_region: None,
            shown_mask: None,
            closed: None,
            finishing: None,
            erase,
            guide,
            extra_floods: Vec::new(),
        };
        match flood {
            Some(flood) if !all_layers && !sym => pour.flood = flood,
            _ => pour.measure(seed),
        }
        if pour.flood.is_none() {
            return false;
        }
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.hold_layer(current);
        }
        st.pour = Some(pour);
        st.show_pour(false, st.pour_expand, st.pour_gap);
        let region = st.pour.as_ref().and_then(Pour::shown_on_canvas);
        if let Some(region) = region.filter(|_| spread) {
            st.start_reveal(Vec2::new(x, y), region);
        }
        self.shared.frame(st);
        true
    }

    /// The pixels a pour at window point (`x`, `y`) goes by, read as [`CanvasSession::begin_pour`]
    /// would read them but with the lock let go while the GPU copies them back: frames and touches
    /// waited on that copy, and on all the work queued before it, a fifth of a second or more on a
    /// large canvas. None where it reads otherwise (on every layer seen, or not at all).
    fn read_ahead(&self, x: f32, y: f32) -> Option<ReadAhead> {
        let (mut ahead, reads) = {
            let mut guard = self.shared.lock();
            let st = &mut *guard;
            let seed = seed_at(st, x, y)?;
            let (w, h) = (st.doc.width(), st.doc.height());
            let current = st.doc.current();
            let layer = st.doc.layer(current)?;
            if layer.plugin.is_some() || st.doc.is_locked(current) || layer.drawn_from_data() {
                return None;
            }
            if st.pour_source == PourSource::Canvas || st.hooks.as_ref().is_some_and(|hooks| hooks.fill_all_layers()) {
                return None;
            }
            let reference = if st.pour_source == PourSource::ReferenceLayer {
                st.doc.reference().filter(|&r| r != current)
            } else {
                None
            };
            if reference.is_some_and(|r| st.doc.layer(r).is_some_and(|l| l.kind == procraft_engine::document::LayerKind::Group)) {
                return None;
            }
            let sym = has_symmetry_guide(&st.doc.stroke_guide());
            let area = if sym || whole_at_once() { [0, 0, w, h] } else { pour_area(seed, (w, h)) };
            let before = st.start_layer_part(current, area_rect(area))?;
            let other = match reference {
                Some(r) => Some(st.start_layer_part(r, area_rect(area))?),
                None => None,
            };
            let ahead = ReadAhead {
                seed,
                current,
                area,
                reference,
                seen: ReadAhead::seen(st, current, reference)?,
                before: Vec::new(),
                elsewhere: None,
                flood: None,
            };
            (ahead, (before, other))
        };
        ahead.before = reads.0.pixels().ok()?;
        ahead.elsewhere = match reads.1 {
            Some(read) => Some(read.pixels().ok()?),
            None => None,
        };
        // and measured, as the pour measures it
        let [ax, ay, aw, ah] = ahead.area;
        let sample = ahead.elsewhere.as_deref().unwrap_or(&ahead.before);
        ahead.flood = match (ahead.seed.0.checked_sub(ax), ahead.seed.1.checked_sub(ay)) {
            (Some(x), Some(y)) => Flood::new(aw, ah, sample, (x, y)),
            _ => None,
        };
        Some(ahead)
    }

    /// Waits for a fill a plugin is finishing, if there is one.
    pub(crate) fn await_pour(&self) {
        let finishing = self.shared.lock().pour.as_ref().and_then(|pour| pour.finishing.clone());
        if let Some(finishing) = finishing {
            finishing.wait();
        }
    }

    /// Hands the open pour to a thread of its own, to end when the plugins on the fill hook have
    /// had their say; false if none wants to, and it is to end now.
    fn finish_pour(&self, st: &mut State, name: &Option<String>) -> bool {
        let Some(hooks) = st.hooks.clone().filter(|hooks| hooks.fill_mask()) else { return false };
        let Some(pour) = st.pour.as_mut() else { return false };
        let threshold = pour.shown as f32 / 1000.0;
        let Some(flood) = pour.flood.as_ref() else { return false };
        let (mask, seed) = (flood.mask(threshold), flood.seed());
        let finishing = Arc::new(Finishing::default());
        let (shared, ended, name) = (Arc::clone(&self.shared), Arc::clone(&finishing), name.clone());
        let work = move || {
            let closed = closed_by(&hooks, mask, seed);
            let mut guard = shared.lock();
            let st = &mut *guard;
            if let (Some(pour), Some(closed)) = (st.pour.as_mut(), closed) {
                pour.closed = Some(closed);
                let expand = st.pour_expand;
                let gap_px = if st.pour_gap.is_finite() && st.pour_gap >= 10.5 { fill::SMART_GAP } else if st.pour_gap.is_finite() { st.pour_gap.clamp(0.0, 10.0).round() as u32 } else { 0 };
                let _ = pour.show(st.canvas.as_deref_mut(), false, expand, gap_px);
            }
            end_pour(&shared, st, true, name.as_deref());
            drop(guard);
            ended.end();
        };
        if std::thread::Builder::new().name("fill".to_owned()).spawn(work).is_err() {
            return false;
        }
        pour.finishing = Some(finishing);
        true
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// A mask filled all over.
    pub(crate) fn mask_of_box(width: u32, height: u32) -> Mask {
        Mask { width, height, data: vec![255; width as usize * height as usize] }
    }

    #[test]
    fn a_fill_goes_through_a_row_of_bits_and_comes_back_by_where_it_was() {
        use crate::plugin_run::tests::{FILL_AT, fill_module};
        use crate::plugin_run::{Hook, Running};
        // takes out the fifth pixel of every row it is handed
        let out = "(i64.store (i32.const 65536) (i64.const 16))";
        let hooks = Hooks::default();
        let module = fill_module(FILL_AT, "(i32.const 1)", out);
        hooks.put_on("fill".to_owned(), Running::start(&module, &[]).unwrap(), &[Hook::FillMask]);
        // a block of 10 x 3 at (20, 5) in a mask of 100 x 50, with soft values
        let mut mask = Mask { width: 100, height: 50, data: vec![0; 100 * 50] };
        for y in 5..8 {
            mask.data[y * 100 + 20..y * 100 + 30].fill(90);
        }
        let closed = closed_by(&hooks, mask.clone(), (22, 6)).unwrap();
        // its box and a pixel round it start at (19, 4): the fifth pixel is at 23
        for y in 5..8 {
            assert_eq!(closed.data[y * 100 + 23], 0, "{y}");
            assert_eq!(closed.data[y * 100 + 22], 90, "what stays keeps its value");
            assert_eq!(closed.data[y * 100 + 24], 90);
        }
        assert_eq!(closed.data.iter().filter(|&&v| v > 0).count(), 27);
    }

    #[test]
    fn a_box_at_the_picture_s_edge_has_nothing_past_it() {
        use crate::plugin_run::tests::fill_module;
        use crate::plugin_run::{Hook, Running};
        // it must be told 3 wide and 2 tall (nothing left or above, a pixel right and below) and
        // the seed at (1, 0), or it crashes
        let begin = "(if (i32.or (i32.ne (local.get 0) (i32.const 3)) (i32.or (i32.ne (local.get 1) (i32.const 2))
                (i32.or (i32.ne (local.get 2) (i32.const 1)) (i32.ne (local.get 3) (i32.const 0)))))
                (then (unreachable)))
             (i32.const 65536)";
        let hooks = Hooks::default();
        let module = fill_module(begin, "(i32.const 0)", "");
        hooks.put_on("fill".to_owned(), Running::start(&module, &[]).unwrap(), &[Hook::FillMask]);
        let mut mask = Mask { width: 100, height: 50, data: vec![0; 100 * 50] };
        mask.data[0..2].fill(255);
        assert!(closed_by(&hooks, mask, (1, 0)).is_none());
        assert_eq!(hooks.take_said(), None);
    }
}


pub(crate) struct LastOverlapFix {
    pub layer: LayerId,
    pub revision: u64,
    pub rx: u32,
    pub ry: u32,
    pub rw: u32,
    pub rh: u32,
    pub orig_roi: Vec<u8>,
    pub primary_erase: Vec<u8>,
    pub swapped_erase: Vec<u8>,
    pub is_swapped: bool,
    pub can_swap: bool,
    pub crossings: u32,
    pub anchor: [f32; 2],
}

#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct LastOverlapInfo {
    pub can_swap: bool,
    pub is_swapped: bool,
    pub crossings: u32,
    pub screen_x: f32,
    pub screen_y: f32,
}

#[uniffi::export]
impl CanvasSession {
    /// Info about the most recent overlap fix (returns `None` once invalidated by edits/layer switch).
    pub fn last_overlap_info(&self) -> Option<LastOverlapInfo> {
        let st = self.shared.lock();
        let ov = st.last_overlap.as_ref()?;
        if ov.layer != st.doc.current() || ov.revision != st.revision {
            return None;
        }
        let pos = st
            .view
            .map(|v| v.to_screen().apply(Vec2::new(ov.anchor[0], ov.anchor[1])))
            .unwrap_or(Vec2::new(240.0, 200.0));
        Some(LastOverlapInfo {
            can_swap: ov.can_swap,
            is_swapped: ov.is_swapped,
            crossings: ov.crossings,
            screen_x: pos.x,
            screen_y: pos.y,
        })
    }

    /// Swaps winning/losing strands for the most recent overlap fix (undoable).
    pub fn swap_last_overlap(&self) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let (layer, rx, ry, rw, rh, next_swapped, pixels) = {
            let Some(ov) = st.last_overlap.as_ref() else { return false };
            if !ov.can_swap || ov.layer != st.doc.current() || ov.revision != st.revision || st.doc.is_locked(ov.layer) {
                st.last_overlap = None;
                return false;
            }
            let next_swapped = !ov.is_swapped;
            let mask = if next_swapped { &ov.swapped_erase } else { &ov.primary_erase };
            let mut pixels = ov.orig_roi.clone();
            procraft_engine::overlap::apply_erase_mask(&mut pixels, mask);
            (ov.layer, ov.rx, ov.ry, ov.rw, ov.rh, next_swapped, pixels)
        };
        let Some(canvas) = st.canvas.as_mut() else { return false };
        canvas.hold_layer(layer);
        canvas.put_layer_region(layer, rx, ry, rw, rh, pixels);
        canvas.name_next_step("Swap Overlap");
        canvas.release_layer(true, None);
        st.revision += 1;
        if let Some(ov) = st.last_overlap.as_mut() {
            ov.is_swapped = next_swapped;
            ov.revision = st.revision;
        }
        self.shared.frame(st);
        true
    }

    /// Clears cached swap data for the most recent overlap fix.
    pub fn clear_last_overlap(&self) {
        let mut st = self.shared.lock();
        st.last_overlap = None;
    }
}
