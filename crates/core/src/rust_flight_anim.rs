//! Pure Rust project open/close flight animation engine:
//! - Unified critically-damped background spring (`RustFlightBgSpring`)
//! - Monotonic hitch-compensated open/close clock & reveal handoff (`RustFlightEngine`)
//! - 3D tilt, elastic close dip, AGSL wipe rect, and multi-artboard HyperOS folder <-> world-space trajectories

use std::f32::consts::{PI, TAU};
use std::sync::{Arc, Mutex};

const BG_RECESSED_SCALE: f32 = 0.935;
const BG_DIM_LIGHT: f32 = 0.10;
const BG_DIM_DARK: f32 = 0.24;

const OPEN_DURATION_SEC: f32 = 0.48;
const CLOSE_DURATION_SEC: f32 = 0.72;
const CLOSE_ELASTIC_DIP: f32 = 0.20;
const CLOSE_MOVE_END_T: f32 = 0.55;
const REVEAL_START_T: f32 = 0.26;
const REVEAL_DURATION_SEC: f32 = 0.22;
const REVEAL_LATE_DURATION_SEC: f32 = 0.11;

const TILT_PEAK_T: f32 = 0.24;
const OPEN_TILT_X_DEG: f32 = 30.0;
const OPEN_TILT_Y_DEG: f32 = 12.0;
const OPEN_INTERRUPT_TILT_X_DEG: f32 = 22.0;
const OPEN_INTERRUPT_TILT_Y_DEG: f32 = 11.0;
const CLOSE_TILT_X_DEG: f32 = 26.0;
const CLOSE_TILT_Y_DEG: f32 = 11.0;
const CLOSE_INTERRUPT_TILT_X_DEG: f32 = 18.0;
const CLOSE_INTERRUPT_TILT_Y_DEG: f32 = 10.0;

#[inline]
fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

#[inline]
fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    let t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

#[inline]
fn bg_scale_for(bg_p: f32) -> f32 {
    lerp(1.0, BG_RECESSED_SCALE, bg_p.clamp(0.0, 1.0))
}

#[derive(Clone, Copy)]
struct CubicBezier {
    x1: f32,
    y1: f32,
    x2: f32,
    y2: f32,
}

impl CubicBezier {
    const fn new(x1: f32, y1: f32, x2: f32, y2: f32) -> Self {
        Self { x1, y1, x2, y2 }
    }

    #[inline]
    fn sample_x(&self, u: f32) -> f32 {
        let inv = 1.0 - u;
        3.0 * inv * inv * u * self.x1 + 3.0 * inv * u * u * self.x2 + u * u * u
    }

    #[inline]
    fn sample_dx(&self, u: f32) -> f32 {
        let inv = 1.0 - u;
        3.0 * inv * inv * self.x1
            + 6.0 * inv * u * (self.x2 - self.x1)
            + 3.0 * u * u * (1.0 - self.x2)
    }

    #[inline]
    fn sample_y(&self, u: f32) -> f32 {
        let inv = 1.0 - u;
        3.0 * inv * inv * u * self.y1 + 3.0 * inv * u * u * self.y2 + u * u * u
    }

    fn transform(&self, x: f32) -> f32 {
        if x <= 0.0 {
            return 0.0;
        }
        if x >= 1.0 {
            return 1.0;
        }
        let mut lo = 0.0_f32;
        let mut hi = 1.0_f32;
        let mut u = x;
        for _ in 0..6 {
            let err = self.sample_x(u) - x;
            if err.abs() < 1e-5 {
                return self.sample_y(u);
            }
            if err < 0.0 {
                lo = u;
            } else {
                hi = u;
            }
            let dx = self.sample_dx(u);
            if dx.abs() > 1e-5 {
                let next = u - err / dx;
                u = if next > lo && next < hi {
                    next
                } else {
                    0.5 * (lo + hi)
                };
            } else {
                u = 0.5 * (lo + hi);
            }
        }
        for _ in 0..8 {
            let err = self.sample_x(u) - x;
            if err.abs() < 1e-5 {
                break;
            }
            if err < 0.0 {
                lo = u;
            } else {
                hi = u;
            }
            u = 0.5 * (lo + hi);
        }
        self.sample_y(u)
    }
}

const OPEN_SIZE_GRAPH: CubicBezier = CubicBezier::new(0.38, 0.00, 0.42, 1.00);
const OPEN_POS_GRAPH: CubicBezier = CubicBezier::new(0.38, 0.00, 0.42, 1.00);
const REVEAL_MASK_GRAPH: CubicBezier = CubicBezier::new(0.42, 0.00, 0.58, 1.00);
const UI_EMERGE_GRAPH: CubicBezier = CubicBezier::new(0.35, 0.00, 0.25, 1.00);
const TILT_RISE_GRAPH: CubicBezier = CubicBezier::new(0.02, 0.00, 0.23, 1.00);
const TILT_FALL_GRAPH: CubicBezier = CubicBezier::new(0.32, 0.00, 0.72, 1.00);

#[inline]
fn close_elastic_progress(t: f32) -> f32 {
    let c = (t / CLOSE_MOVE_END_T).clamp(0.0, 1.0);
    let inv = 1.0 - c;
    1.0 - inv * inv * inv
}

#[inline]
fn close_elastic_dip_wave(t: f32) -> f32 {
    let c = t.clamp(0.0, 1.0);
    let inv = 1.0 - c;
    (c * c * inv * inv * inv) / 0.03456
}

#[inline]
fn close_elastic_depth(from_w: f32, from_h: f32, cell_w: f32, cell_h: f32, is_interrupt: bool) -> f32 {
    let ref_s = cell_w.min(cell_h).max(1.0);
    let excess = (from_w - cell_w).max(from_h - cell_h);
    if excess <= 0.0 {
        return 0.0;
    }
    let span = if is_interrupt { ref_s * 2.5 } else { ref_s };
    (excess / span).clamp(0.0, 1.0)
}

#[inline]
fn close_elastic_size(
    t: f32,
    from_w: f32,
    from_h: f32,
    cell_w: f32,
    cell_h: f32,
    depth: f32,
) -> (f32, f32) {
    let c = t.clamp(0.0, 1.0);
    let e = close_elastic_progress(c);
    let w = close_elastic_dip_wave(c) * CLOSE_ELASTIC_DIP * depth;
    let min_w = from_w.min(cell_w * 0.60).max(1.0);
    let min_h = from_h.min(cell_h * 0.60).max(1.0);
    let cur_w = (lerp(from_w, cell_w, e) - cell_w * w).max(min_w);
    let cur_h = (lerp(from_h, cell_h, e) - cell_h * w).max(min_h);
    (cur_w, cur_h)
}

#[inline]
fn smooth_three_key_bell(t: f32, peak_t: f32) -> f32 {
    let c = t.clamp(0.0, 1.0);
    let p = peak_t.clamp(0.05, 0.95);
    if c <= p {
        TILT_RISE_GRAPH.transform(c / p)
    } else {
        1.0 - TILT_FALL_GRAPH.transform((c - p) / (1.0 - p))
    }
}

#[inline]
fn hyper_os_folder_tile_rect(
    folder_l: f32,
    folder_t: f32,
    folder_r: f32,
    folder_b: f32,
    total_count: i32,
    tile_index: i32,
    density: f32,
) -> (f32, f32, f32, f32, f32) {
    let cols = if total_count <= 4 { 2 } else { 3 };
    let pad = (if cols == 2 { 9.0 } else { 7.0 }) * density;
    let gap = (if cols == 2 { 7.0 } else { 4.5 }) * density;
    let corner = (if cols == 2 { 10.0 } else { 6.5 }) * density;
    let fw = (folder_r - folder_l).max(1.0);
    let fh = (folder_b - folder_t).max(1.0);
    let inner_w = (fw - pad * 2.0 - gap * (cols - 1) as f32).max(1.0);
    let inner_h = (fh - pad * 2.0 - gap * (cols - 1) as f32).max(1.0);
    let tile_w = inner_w / cols as f32;
    let tile_h = inner_h / cols as f32;
    let safe_idx = tile_index.clamp(0, cols * cols - 1);
    let row = safe_idx / cols;
    let col = safe_idx % cols;
    let l = folder_l + pad + col as f32 * (tile_w + gap);
    let t = folder_t + pad + row as f32 * (tile_h + gap);
    (l, t, l + tile_w, t + tile_h, corner)
}

#[inline]
fn artboard_world_rect(
    item_x: f32,
    item_y: f32,
    item_w: f32,
    item_h: f32,
    active_x: f32,
    active_y: f32,
    active_w: f32,
    active_h: f32,
    place_cx: f32,
    place_cy: f32,
    place_w: f32,
    place_angle: f32,
    place_mirrored: bool,
) -> (f32, f32, f32, f32) {
    let aw = active_w.max(1.0);
    let zoom = (place_w / aw).max(1e-4);
    let m_sign = if place_mirrored { -1.0 } else { 1.0 };
    let (sin_a, cos_a) = place_angle.sin_cos();
    let dx = (item_x + item_w * 0.5) - (active_x + aw * 0.5);
    let dy = (item_y + item_h * 0.5) - (active_y + active_h * 0.5);
    let cx = place_cx + (cos_a * m_sign * dx - sin_a * dy) * zoom;
    let cy = place_cy + (sin_a * m_sign * dx + cos_a * dy) * zoom;
    (cx, cy, (item_w * zoom).max(1.0), (item_h * zoom).max(1.0))
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustBgSpringStep {
    pub pos: f32,
    pub settled: bool,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustCloseTiming {
    pub duration_sec: f32,
    pub rem_frac: f32,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustFlightTick {
    pub raw_t: f32,
    pub reveal_p: f32,
    pub backdrop_fade: f32,
    pub card_handoff: f32,
    pub ui_reveal: f32,
    pub live_ready: bool,
    pub dismiss_alpha: f32,
    pub done: bool,
    pub max_gap_ms: i64,
    pub max_gap_t: f32,
    pub shifted_ms: i64,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustFlightCardFrame {
    pub center_x: f32,
    pub center_y: f32,
    pub width: f32,
    pub height: f32,
    pub rot_x: f32,
    pub rot_y: f32,
    pub rot_z: f32,
    pub screen_corner_px: f32,
    pub mirror_x: f32,
    pub alpha: f32,
    pub blur_px: f32,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustFlightWipeFrame {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
    pub corner_px: f32,
    pub feather_px: f32,
    pub wipe_strength: f32,
    pub active: bool,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustFolderShellFrame {
    pub center_x: f32,
    pub center_y: f32,
    pub width: f32,
    pub height: f32,
    pub alpha: f32,
}

#[uniffi::export]
pub fn rust_flight_bg_scale(bg_p: f32) -> f32 {
    bg_scale_for(bg_p)
}

#[uniffi::export]
pub fn rust_flight_bg_dim(bg_p: f32, is_light: bool) -> f32 {
    (if is_light { BG_DIM_LIGHT } else { BG_DIM_DARK }) * bg_p.clamp(0.0, 1.0)
}

#[allow(clippy::too_many_arguments)]
#[uniffi::export]
pub fn rust_flight_close_timing(
    has_start_pose: bool,
    start_bg_progress: f32,
    sp_cx: f32,
    sp_cy: f32,
    sp_w: f32,
    sp_h: f32,
    cell_l: f32,
    cell_t: f32,
    cell_r: f32,
    cell_b: f32,
    win_w: f32,
    win_h: f32,
    odd_turns: bool,
    picture_pre_turned: bool,
) -> RustCloseTiming {
    if !has_start_pose {
        return RustCloseTiming {
            duration_sec: CLOSE_DURATION_SEC,
            rem_frac: 1.0,
        };
    }
    let s_scale = bg_scale_for(start_bg_progress);
    let raw_w = (cell_r - cell_l).max(1.0);
    let raw_h = (cell_b - cell_t).max(1.0);
    let cell_w0 = (if !picture_pre_turned && odd_turns { raw_h } else { raw_w }).max(1.0) * s_scale;
    let cell_h0 = (if !picture_pre_turned && odd_turns { raw_w } else { raw_h }).max(1.0) * s_scale;
    let win_cx = win_w * 0.5;
    let win_cy = win_h * 0.5;
    let c_cx = (cell_l + cell_r) * 0.5;
    let c_cy = (cell_t + cell_b) * 0.5;
    let cell_c0x = win_cx + (c_cx - win_cx) * s_scale;
    let cell_c0y = win_cy + (c_cy - win_cy) * s_scale;
    let size_diff = ((sp_w - cell_w0).abs() / win_w.max(1.0))
        .max((sp_h - cell_h0).abs() / win_h.max(1.0));
    let win_diag = win_w.hypot(win_h).max(1.0);
    let pos_diff = (sp_cx - cell_c0x).hypot(sp_cy - cell_c0y) / win_diag;
    let rem_frac = (size_diff.max(pos_diff * 1.4) / 0.65).clamp(0.18, 1.0);
    RustCloseTiming {
        duration_sec: lerp(0.46, 0.64, rem_frac),
        rem_frac,
    }
}

#[derive(Debug)]
struct BgSpringInner {
    pos: f32,
    vel: f32,
}

/// Pure-Rust critically-damped background spring for gallery recess/blur/dim.
#[derive(uniffi::Object)]
pub struct RustFlightBgSpring {
    inner: Mutex<BgSpringInner>,
}

#[uniffi::export]
impl RustFlightBgSpring {
    #[uniffi::constructor]
    pub fn new(initial: f32) -> Arc<Self> {
        Arc::new(Self {
            inner: Mutex::new(BgSpringInner {
                pos: initial.clamp(0.0, 1.0),
                vel: 0.0,
            }),
        })
    }

    pub fn value(&self) -> f32 {
        self.inner.lock().unwrap().pos
    }

    pub fn snap(&self, target: f32) -> f32 {
        let mut s = self.inner.lock().unwrap();
        s.pos = target.clamp(0.0, 1.0);
        s.vel = 0.0;
        s.pos
    }

    pub fn step(&self, target: f32, dt_sec: f32) -> RustBgSpringStep {
        let mut s = self.inner.lock().unwrap();
        let goal = target.clamp(0.0, 1.0);
        let dt = dt_sec.clamp(0.001, 0.033);
        let omega = if goal > s.pos { 13.5 } else { 11.5 };
        // Closed-form critically damped oscillator (unconditionally stable at any frame rate)
        let x0 = s.pos - goal;
        let v0 = s.vel;
        let c = v0 + omega * x0;
        let e = (-omega * dt).exp();
        let next = goal + (x0 + c * dt) * e;
        let mut vel = (v0 - omega * c * dt) * e;
        let pos = if next <= 0.0 {
            if vel < 0.0 {
                vel = 0.0;
            }
            0.0
        } else if next >= 1.0 {
            if vel > 0.0 {
                vel = 0.0;
            }
            1.0
        } else {
            next
        };
        if (goal - pos).abs() < 0.001 && vel.abs() < 0.008 {
            s.pos = goal;
            s.vel = 0.0;
            return RustBgSpringStep {
                pos: goal,
                settled: true,
            };
        }
        s.pos = pos;
        s.vel = vel;
        RustBgSpringStep {
            pos,
            settled: false,
        }
    }
}

#[derive(Debug, Default)]
struct TargetBlend {
    initialized: bool,
    cx: f32,
    cy: f32,
    w: f32,
    h: f32,
    angle: f32,
    mirrored: bool,
    off_cx: f32,
    off_cy: f32,
    off_w: f32,
    off_h: f32,
    off_angle: f32,
    blend_start_t: f32,
}

impl TargetBlend {
    fn sample(&mut self, t_now: f32) -> (f32, f32, f32, f32, f32, bool) {
        if self.off_cx == 0.0
            && self.off_cy == 0.0
            && self.off_w == 0.0
            && self.off_h == 0.0
            && self.off_angle == 0.0
        {
            return (self.cx, self.cy, self.w, self.h, self.angle, self.mirrored);
        }
        let end_t = (self.blend_start_t + 0.22).max(0.92).min(0.98);
        let rem = 1.0 - smoothstep(self.blend_start_t, end_t, t_now);
        if rem <= 0.001 {
            self.off_cx = 0.0;
            self.off_cy = 0.0;
            self.off_w = 0.0;
            self.off_h = 0.0;
            self.off_angle = 0.0;
            return (self.cx, self.cy, self.w, self.h, self.angle, self.mirrored);
        }
        (
            self.cx + self.off_cx * rem,
            self.cy + self.off_cy * rem,
            (self.w + self.off_w * rem).max(1.0),
            (self.h + self.off_h * rem).max(1.0),
            self.angle + self.off_angle * rem,
            self.mirrored,
        )
    }

    fn resolve(
        &mut self,
        cx: f32,
        cy: f32,
        w: f32,
        h: f32,
        angle: f32,
        mirrored: bool,
        t_now: f32,
    ) -> (f32, f32, f32, f32, f32, bool) {
        if !self.initialized {
            self.initialized = true;
            self.cx = cx;
            self.cy = cy;
            self.w = w;
            self.h = h;
            self.angle = angle;
            self.mirrored = mirrored;
            return (cx, cy, w, h, angle, mirrored);
        }
        let changed = (cx - self.cx).abs() > 0.25
            || (cy - self.cy).abs() > 0.25
            || (w - self.w).abs() > 0.25
            || (h - self.h).abs() > 0.25
            || (angle - self.angle).abs() > 1e-4
            || mirrored != self.mirrored;
        if changed {
            let (cur_cx, cur_cy, cur_w, cur_h, cur_a, _) = self.sample(t_now);
            self.off_cx = cur_cx - cx;
            self.off_cy = cur_cy - cy;
            self.off_w = cur_w - w;
            self.off_h = cur_h - h;
            let mut da = cur_a - angle;
            while da > PI {
                da -= TAU;
            }
            while da < -PI {
                da += TAU;
            }
            self.off_angle = da;
            self.blend_start_t = t_now;
            self.cx = cx;
            self.cy = cy;
            self.w = w;
            self.h = h;
            self.angle = angle;
            self.mirrored = mirrored;
        }
        self.sample(t_now)
    }
}

#[derive(Debug)]
struct FlightInner {
    _opening: bool,
    duration_sec: f32,
    close_rem_frac: f32,
    start_ns: i64,
    prev_frame_ns: i64,
    reveal_start_ns: i64,
    reveal_dur_sec: f32,
    dismiss_start_ns: i64,
    shifted_ns: i64,
    max_gap_ns: i64,
    max_gap_t: f32,
    raw_t: f32,
    reveal_p: f32,
    backdrop_fade: f32,
    card_handoff: f32,
    ui_reveal: f32,
    live_ready: bool,
    dismiss_alpha: f32,
    min_parallel_fade: f32,
    blend: TargetBlend,
}

impl FlightInner {
    fn tick(&self, done: bool) -> RustFlightTick {
        RustFlightTick {
            raw_t: self.raw_t,
            reveal_p: self.reveal_p,
            backdrop_fade: self.backdrop_fade,
            card_handoff: self.card_handoff,
            ui_reveal: self.ui_reveal,
            live_ready: self.live_ready,
            dismiss_alpha: self.dismiss_alpha,
            done,
            max_gap_ms: self.max_gap_ns / 1_000_000,
            max_gap_t: self.max_gap_t,
            shifted_ms: self.shifted_ns / 1_000_000,
        }
    }

    fn update_parallel_fade(&mut self, open_owner_active: bool, open_backdrop_fade: f32) -> f32 {
        let raw_pf = if open_owner_active {
            (1.0 - smoothstep(0.28, 0.98, open_backdrop_fade)).clamp(0.0, 1.0)
        } else {
            self.min_parallel_fade
        };
        let pf = self.min_parallel_fade.min(raw_pf);
        self.min_parallel_fade = pf;
        pf
    }
}

/// Stateful pure-Rust project flight controller (1 instance per open/close flight).
#[derive(uniffi::Object)]
pub struct RustFlightEngine {
    inner: Mutex<FlightInner>,
}

#[uniffi::export]
impl RustFlightEngine {
    #[uniffi::constructor]
    pub fn new(
        opening: bool,
        start_bg_progress: f32,
        has_start_pose: bool,
        close_duration_sec: f32,
        close_rem_frac: f32,
        initial_raw_t: f32,
        initial_min_parallel_fade: f32,
    ) -> Arc<Self> {
        let duration_sec = if opening {
            if has_start_pose {
                lerp(0.38, OPEN_DURATION_SEC, 1.0 - start_bg_progress.clamp(0.0, 0.7))
            } else {
                OPEN_DURATION_SEC
            }
        } else if close_duration_sec > 0.01 {
            close_duration_sec
        } else {
            CLOSE_DURATION_SEC
        };
        Arc::new(Self {
            inner: Mutex::new(FlightInner {
                _opening: opening,
                duration_sec,
                close_rem_frac: close_rem_frac.clamp(0.18, 1.0),
                start_ns: 0,
                prev_frame_ns: 0,
                reveal_start_ns: 0,
                reveal_dur_sec: REVEAL_DURATION_SEC,
                dismiss_start_ns: 0,
                shifted_ns: 0,
                max_gap_ns: 0,
                max_gap_t: 0.0,
                raw_t: initial_raw_t.clamp(0.0, 1.0),
                reveal_p: 0.0,
                backdrop_fade: 0.0,
                card_handoff: 0.0,
                ui_reveal: 0.0,
                live_ready: false,
                dismiss_alpha: 1.0,
                min_parallel_fade: initial_min_parallel_fade.clamp(0.0, 1.0),
                blend: TargetBlend::default(),
            }),
        })
    }

    pub fn min_parallel_fade(&self) -> f32 {
        self.inner.lock().unwrap().min_parallel_fade
    }

    pub fn snap_open(&self) -> RustFlightTick {
        let mut s = self.inner.lock().unwrap();
        s.raw_t = 1.0;
        s.reveal_p = 1.0;
        s.backdrop_fade = 1.0;
        s.card_handoff = 1.0;
        s.ui_reveal = 1.0;
        s.live_ready = true;
        s.tick(true)
    }

    pub fn snap_close(&self) -> RustFlightTick {
        let mut s = self.inner.lock().unwrap();
        s.raw_t = 1.0;
        s.tick(true)
    }

    pub fn step_open(
        &self,
        now_ns: i64,
        pace_div: f32,
        drawn: bool,
        canvas_alive: bool,
    ) -> RustFlightTick {
        let mut s = self.inner.lock().unwrap();
        let pd = pace_div.clamp(0.25, 4.0);
        if s.start_ns == 0 {
            let back_ns = (s.raw_t * s.duration_sec * pd * 1_000_000_000.0) as i64;
            s.start_ns = now_ns - back_ns;
            s.prev_frame_ns = now_ns;
        }
        let gap_ns = (now_ns - s.prev_frame_ns).max(0);
        s.prev_frame_ns = now_ns;
        if gap_ns > s.max_gap_ns {
            s.max_gap_ns = gap_ns;
            s.max_gap_t = s.raw_t;
        }
        if gap_ns > 28_000_000 && s.raw_t < 0.72 && s.shifted_ns < 120_000_000 {
            let shift = (gap_ns - 8_333_333).min(24_000_000).min(120_000_000 - s.shifted_ns);
            s.start_ns += shift;
            s.shifted_ns += shift;
        }
        let elapsed = ((now_ns - s.start_ns).max(0) as f32 / 1_000_000_000.0) / pd;
        let t = (elapsed / s.duration_sec.max(0.01)).clamp(0.0, 1.0);
        s.raw_t = t;

        if !canvas_alive {
            s.reveal_p = 0.0;
            s.backdrop_fade = 0.0;
        } else if drawn && t >= REVEAL_START_T {
            if s.reveal_start_ns == 0 {
                s.reveal_start_ns = now_ns;
                let late = ((t - 0.52) / 0.48).clamp(0.0, 1.0);
                s.reveal_dur_sec = lerp(REVEAL_DURATION_SEC, REVEAL_LATE_DURATION_SEC, late);
            }
            let rev_elapsed = ((now_ns - s.reveal_start_ns).max(0) as f32 / 1_000_000_000.0) / pd;
            let rev = (rev_elapsed / s.reveal_dur_sec.max(0.05)).clamp(0.0, 1.0);
            s.reveal_p = rev;
            s.backdrop_fade = smoothstep(0.10, 0.92, rev);
            s.card_handoff = smoothstep(0.75, 1.00, rev) * smoothstep(0.88, 1.00, t);
            s.ui_reveal = UI_EMERGE_GRAPH.transform(rev);
            if rev >= 0.78 {
                s.live_ready = true;
            }
        }
        let done = t >= 1.0 && s.reveal_p >= 0.999;
        s.tick(done)
    }

    pub fn step_close(&self, now_ns: i64, pace_div: f32, should_dismiss: bool) -> RustFlightTick {
        let mut s = self.inner.lock().unwrap();
        let pd = pace_div.clamp(0.25, 4.0);
        if s.start_ns == 0 {
            let back_ns = (s.raw_t * s.duration_sec * pd * 1_000_000_000.0) as i64;
            s.start_ns = now_ns - back_ns;
            s.prev_frame_ns = now_ns;
        }
        let gap_ns = (now_ns - s.prev_frame_ns).max(0);
        s.prev_frame_ns = now_ns;
        if gap_ns > s.max_gap_ns {
            s.max_gap_ns = gap_ns;
            s.max_gap_t = s.raw_t;
        }
        if gap_ns > 28_000_000 && s.raw_t < 0.72 {
            let (max_step_shift, max_total_shift) = if s.raw_t < 0.15 {
                (750_000_000_i64, 900_000_000_i64)
            } else {
                (90_000_000_i64, 300_000_000_i64)
            };
            if s.shifted_ns < max_total_shift {
                let shift = (gap_ns - 8_333_333)
                    .min(max_step_shift)
                    .min(max_total_shift - s.shifted_ns);
                s.start_ns += shift;
                s.shifted_ns += shift;
            }
        }
        let elapsed = ((now_ns - s.start_ns).max(0) as f32 / 1_000_000_000.0) / pd;
        let t = (elapsed / s.duration_sec.max(0.01)).clamp(0.0, 1.0);
        s.raw_t = t;

        if should_dismiss {
            if s.dismiss_start_ns == 0 {
                s.dismiss_start_ns = now_ns;
            }
        } else if s.dismiss_start_ns != 0 {
            s.dismiss_start_ns = 0;
            s.dismiss_alpha = 1.0;
        }

        let mut dismissed_out = false;
        if s.dismiss_start_ns != 0 {
            let d_elapsed = ((now_ns - s.dismiss_start_ns).max(0) as f32 / 1_000_000_000.0) / pd;
            s.dismiss_alpha = (1.0 - d_elapsed / 0.16).clamp(0.0, 1.0);
            if s.dismiss_alpha <= 0.004 {
                s.dismiss_alpha = 0.0;
                dismissed_out = true;
            }
        }
        let done = t >= 1.0 || dismissed_out;
        s.tick(done)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_open_card(
        &self,
        raw_t: f32,
        card_handoff: f32,
        win_w: f32,
        win_h: f32,
        density: f32,
        cell_l: f32,
        cell_t: f32,
        cell_r: f32,
        cell_b: f32,
        canvas_cx: f32,
        canvas_cy: f32,
        canvas_w: f32,
        canvas_h: f32,
        canvas_angle_rad: f32,
        canvas_mirrored: bool,
        turns: i32,
        picture_pre_turned: bool,
        start_bg_progress: f32,
        has_start_pose: bool,
        sp_cx: f32,
        sp_cy: f32,
        sp_w: f32,
        sp_h: f32,
        sp_rot_x: f32,
        sp_rot_y: f32,
        sp_rot_z: f32,
        sp_corner_px: f32,
        sp_mirror_x: f32,
    ) -> RustFlightCardFrame {
        let t = raw_t.clamp(0.0, 1.0);
        let u_size = OPEN_SIZE_GRAPH.transform(t);
        let odd = turns.rem_euclid(2) == 1;
        let base_turn = turns.rem_euclid(4) as f32 * (PI * 0.5);
        let mut delta_angle = canvas_angle_rad - base_turn;
        while delta_angle > PI {
            delta_angle -= TAU;
        }
        while delta_angle < -PI {
            delta_angle += TAU;
        }
        let target_angle_deg = if picture_pre_turned {
            delta_angle
        } else {
            base_turn + delta_angle
        }
        .to_degrees();
        let start_cell_angle_deg = if picture_pre_turned { 0.0 } else { base_turn.to_degrees() };
        let target_mirror_x = if canvas_mirrored { -1.0 } else { 1.0 };

        let start_bg_scale = bg_scale_for(start_bg_progress);
        let raw_cw = (cell_r - cell_l).max(1.0);
        let raw_ch = (cell_b - cell_t).max(1.0);
        let cell_cx = (cell_l + cell_r) * 0.5;
        let cell_cy = (cell_t + cell_b) * 0.5;
        let base_start_w = (if !picture_pre_turned && odd { raw_ch } else { raw_cw }).max(1.0) * start_bg_scale;
        let base_start_h = (if !picture_pre_turned && odd { raw_cw } else { raw_ch }).max(1.0) * start_bg_scale;
        let start_w = if has_start_pose { sp_w } else { base_start_w }.max(1.0);
        let start_h = if has_start_pose { sp_h } else { base_start_h }.max(1.0);
        let end_w = (if picture_pre_turned && odd { canvas_h } else { canvas_w }).max(1.0);
        let end_h = (if picture_pre_turned && odd { canvas_w } else { canvas_h }).max(1.0);
        let card_w = lerp(start_w, end_w, u_size).max(1.0);
        let card_h = lerp(start_h, end_h, u_size).max(1.0);

        let is_zoomed_open = !has_start_pose && (end_w > win_w * 1.02 || end_h > win_h * 1.02);
        let u_pos = if is_zoomed_open {
            u_size
        } else {
            OPEN_POS_GRAPH.transform(t)
        };
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;
        let start_cx = if has_start_pose {
            sp_cx
        } else {
            win_cx + (cell_cx - win_cx) * start_bg_scale
        };
        let start_cy = if has_start_pose {
            sp_cy
        } else {
            win_cy + (cell_cy - win_cy) * start_bg_scale
        };
        let cur_cx = lerp(start_cx, canvas_cx, u_pos);
        let cur_cy = lerp(start_cy, canvas_cy, u_pos);

        let vis_ratio = (card_w / win_w.max(1.0)).max(card_h / win_h.max(1.0));
        let round_gate = 1.0 - smoothstep(0.85, 1.12, vis_ratio);
        let nx = ((cell_cx - win_cx) / win_cx.max(1.0)).clamp(-1.0, 1.0);
        let ny = ((cell_cy - win_cy) / win_cy.max(1.0)).clamp(-1.0, 1.0);
        let tilt_bell = smooth_three_key_bell(t, TILT_PEAK_T);
        let round_env = (tilt_bell * round_gate).clamp(0.0, 1.0);

        let (rot_x, rot_y, rot_z, screen_corner_px, mirror_x) = if has_start_pose {
            let tf = TILT_FALL_GRAPH.transform(t);
            let decay = 1.0 - tf;
            (
                sp_rot_x * decay + ny * OPEN_INTERRUPT_TILT_X_DEG * tilt_bell,
                sp_rot_y * decay - nx * OPEN_INTERRUPT_TILT_Y_DEG * tilt_bell,
                lerp(sp_rot_z, target_angle_deg, u_size),
                lerp(sp_corner_px, 0.0, tf),
                lerp(sp_mirror_x, target_mirror_x, u_size),
            )
        } else {
            let tilt_gate = 1.0 - smoothstep(1.25, 1.85, vis_ratio);
            let tilt_env = (tilt_bell * tilt_gate).clamp(0.0, 1.0);
            let base_corner_dp = lerp(8.0 * start_bg_scale, 0.0, smoothstep(0.55, 1.0, t)) * round_gate;
            let max_corner_dp = (card_w.min(card_h) * 0.44 / density.max(0.5)).max(0.0);
            (
                ny * OPEN_TILT_X_DEG * tilt_env,
                -nx * OPEN_TILT_Y_DEG * tilt_env,
                lerp(start_cell_angle_deg, target_angle_deg, u_size),
                (base_corner_dp + 26.0 * round_env).clamp(0.0, max_corner_dp) * density,
                if canvas_mirrored { 1.0 - 2.0 * u_size } else { 1.0 },
            )
        };

        RustFlightCardFrame {
            center_x: cur_cx,
            center_y: cur_cy,
            width: card_w,
            height: card_h,
            rot_x,
            rot_y,
            rot_z,
            screen_corner_px,
            mirror_x,
            alpha: (1.0 - card_handoff).clamp(0.0, 1.0),
            blur_px: 0.0,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_open_wipe(
        &self,
        raw_t: f32,
        reveal_p: f32,
        live_valid: bool,
        use_agsl: bool,
        win_w: f32,
        win_h: f32,
        density: f32,
        cell_l: f32,
        cell_t: f32,
        cell_r: f32,
        cell_b: f32,
        canvas_cx: f32,
        canvas_cy: f32,
        canvas_w: f32,
        canvas_h: f32,
        odd_turns: bool,
        picture_pre_turned: bool,
        start_bg_progress: f32,
        has_start_pose: bool,
        sp_cx: f32,
        sp_cy: f32,
        sp_w: f32,
        sp_h: f32,
    ) -> RustFlightWipeFrame {
        let t = raw_t.clamp(0.0, 1.0);
        let rev = reveal_p.clamp(0.0, 1.0);
        let u_size = OPEN_SIZE_GRAPH.transform(t);
        let start_scale = bg_scale_for(start_bg_progress);
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;
        let raw_cw = (cell_r - cell_l).max(1.0);
        let raw_ch = (cell_b - cell_t).max(1.0);
        let cell_cx = (cell_l + cell_r) * 0.5;
        let cell_cy = (cell_t + cell_b) * 0.5;
        let base_start_w = (if !picture_pre_turned && odd_turns { raw_ch } else { raw_cw }).max(1.0) * start_scale;
        let base_start_h = (if !picture_pre_turned && odd_turns { raw_cw } else { raw_ch }).max(1.0) * start_scale;
        let start_w = if has_start_pose { sp_w } else { base_start_w }.max(1.0);
        let start_h = if has_start_pose { sp_h } else { base_start_h }.max(1.0);
        let end_w = (if picture_pre_turned && odd_turns { canvas_h } else { canvas_w }).max(1.0);
        let end_h = (if picture_pre_turned && odd_turns { canvas_w } else { canvas_h }).max(1.0);
        let is_zoomed_open = !has_start_pose && (end_w > win_w * 1.02 || end_h > win_h * 1.02);
        let u_pos = if is_zoomed_open {
            u_size
        } else {
            OPEN_POS_GRAPH.transform(t)
        };
        let card_w = lerp(start_w, end_w, u_size).max(1.0);
        let card_h = lerp(start_h, end_h, u_size).max(1.0);
        let start_cx = if has_start_pose {
            sp_cx
        } else {
            win_cx + (cell_cx - win_cx) * start_scale
        };
        let start_cy = if has_start_pose {
            sp_cy
        } else {
            win_cy + (cell_cy - win_cy) * start_scale
        };
        let cur_cx = lerp(start_cx, canvas_cx, u_pos);
        let cur_cy = lerp(start_cy, canvas_cy, u_pos);

        let mask_e = REVEAL_MASK_GRAPH.transform(rev);
        let wipe_strength = if !live_valid || rev <= 0.004 {
            0.0
        } else {
            smoothstep(0.0, 0.45, rev)
        };

        if use_agsl {
            let feather_px = lerp(76.0, 118.0, mask_e) * density;
            let inset = card_w.min(card_h) * 0.10;
            let c_left = cur_cx - card_w * 0.5 + inset;
            let c_top = cur_cy - card_h * 0.5 + inset;
            let c_right = cur_cx + card_w * 0.5 - inset;
            let c_bottom = cur_cy + card_h * 0.5 - inset;
            RustFlightWipeFrame {
                left: lerp(c_left, -feather_px, mask_e),
                top: lerp(c_top, -feather_px, mask_e),
                right: lerp(c_right, win_w + feather_px, mask_e),
                bottom: lerp(c_bottom, win_h + feather_px, mask_e),
                corner_px: lerp(44.0, 16.0, mask_e) * density,
                feather_px: feather_px.max(1.0),
                wipe_strength,
                active: true,
            }
        } else {
            let pad = 72.0 * density;
            RustFlightWipeFrame {
                left: lerp(cur_cx - card_w * 0.45, -pad, mask_e),
                top: lerp(cur_cy - card_h * 0.45, -pad, mask_e),
                right: lerp(cur_cx + card_w * 0.45, win_w + pad, mask_e),
                bottom: lerp(cur_cy + card_h * 0.45, win_h + pad, mask_e),
                corner_px: lerp(40.0, 16.0, mask_e) * density,
                feather_px: pad,
                wipe_strength,
                active: live_valid && rev > 0.004,
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_close_card(
        &self,
        raw_t: f32,
        dismiss_alpha: f32,
        open_owner_active: bool,
        open_backdrop_fade: f32,
        live_bg_progress: f32,
        win_w: f32,
        win_h: f32,
        density: f32,
        cell_l: f32,
        cell_t: f32,
        cell_r: f32,
        cell_b: f32,
        canvas_cx: f32,
        canvas_cy: f32,
        canvas_w: f32,
        canvas_h: f32,
        canvas_angle_rad: f32,
        canvas_mirrored: bool,
        turns: i32,
        picture_pre_turned: bool,
        has_start_pose: bool,
        sp_cx: f32,
        sp_cy: f32,
        sp_w: f32,
        sp_h: f32,
        sp_rot_x: f32,
        sp_rot_y: f32,
        sp_rot_z: f32,
        sp_corner_px: f32,
        sp_mirror_x: f32,
    ) -> RustFlightCardFrame {
        let (parallel_fade, rem_frac) = {
            let mut s = self.inner.lock().unwrap();
            let pf = s.update_parallel_fade(open_owner_active, open_backdrop_fade);
            (pf, s.close_rem_frac)
        };
        let t = raw_t.clamp(0.0, 1.0);
        let e_phase = close_elastic_progress(t);
        let u_size = 1.0 - e_phase;
        let alpha_now = (parallel_fade * dismiss_alpha).clamp(0.0, 1.0);

        let odd = turns.rem_euclid(2) == 1;
        let base_turn = turns.rem_euclid(4) as f32 * (PI * 0.5);
        let mut delta_angle = canvas_angle_rad - base_turn;
        while delta_angle > PI {
            delta_angle -= TAU;
        }
        while delta_angle < -PI {
            delta_angle += TAU;
        }
        let target_cell_angle_deg = if picture_pre_turned { 0.0 } else { base_turn.to_degrees() };
        let start_canvas_angle_deg = if picture_pre_turned {
            delta_angle
        } else {
            base_turn + delta_angle
        }
        .to_degrees();

        let live_bg_scale = bg_scale_for(live_bg_progress);
        let raw_cw = (cell_r - cell_l).max(1.0);
        let raw_ch = (cell_b - cell_t).max(1.0);
        let cell_cx = (cell_l + cell_r) * 0.5;
        let cell_cy = (cell_t + cell_b) * 0.5;
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;
        let cell_w = (if !picture_pre_turned && odd { raw_ch } else { raw_cw }).max(1.0) * live_bg_scale;
        let cell_h = (if !picture_pre_turned && odd { raw_cw } else { raw_ch }).max(1.0) * live_bg_scale;
        let cell_center_x = win_cx + (cell_cx - win_cx) * live_bg_scale;
        let cell_center_y = win_cy + (cell_cy - win_cy) * live_bg_scale;
        let full_w = (if picture_pre_turned && odd { canvas_h } else { canvas_w }).max(1.0);
        let full_h = (if picture_pre_turned && odd { canvas_w } else { canvas_h }).max(1.0);
        let from_w = if has_start_pose { sp_w } else { full_w };
        let from_h = if has_start_pose { sp_h } else { full_h };
        let depth = close_elastic_depth(from_w, from_h, cell_w, cell_h, has_start_pose);
        let (card_w, card_h) = close_elastic_size(t, from_w, from_h, cell_w, cell_h, depth);
        let size_ratio = (card_w / cell_w.max(1.0)).clamp(0.40, 1.0);

        let (cur_cx, cur_cy) = if has_start_pose {
            (lerp(sp_cx, cell_center_x, e_phase), lerp(sp_cy, cell_center_y, e_phase))
        } else {
            (
                lerp(cell_center_x, canvas_cx, 1.0 - e_phase),
                lerp(cell_center_y, canvas_cy, 1.0 - e_phase),
            )
        };

        let vis_ratio = (card_w / win_w.max(1.0)).max(card_h / win_h.max(1.0));
        let round_gate = 1.0 - smoothstep(0.85, 1.12, vis_ratio);
        let nx = ((cell_cx - win_cx) / win_cx.max(1.0)).clamp(-1.0, 1.0);
        let ny = ((cell_cy - win_cy) / win_cy.max(1.0)).clamp(-1.0, 1.0);
        let tilt_bell = smooth_three_key_bell(t, TILT_PEAK_T);

        let (rot_x, rot_y, rot_z, screen_corner_px, mirror_x) = if has_start_pose {
            let tf = TILT_FALL_GRAPH.transform(t);
            let decay = 1.0 - tf;
            (
                sp_rot_x * decay - ny * CLOSE_INTERRUPT_TILT_X_DEG * rem_frac * tilt_bell,
                sp_rot_y * decay + nx * CLOSE_INTERRUPT_TILT_Y_DEG * rem_frac * tilt_bell,
                lerp(sp_rot_z, target_cell_angle_deg, e_phase),
                lerp(sp_corner_px, 8.0 * density * live_bg_scale, tf) * size_ratio,
                lerp(sp_mirror_x, 1.0, e_phase),
            )
        } else {
            let tilt_gate = 1.0 - smoothstep(1.25, 1.85, vis_ratio);
            let tilt_env = (tilt_bell * tilt_gate).clamp(0.0, 1.0);
            let round_env = (tilt_bell * round_gate).clamp(0.0, 1.0);
            let base_corner_dp = lerp(0.0, 8.0 * live_bg_scale, smoothstep(0.0, 0.45, t)) * round_gate * size_ratio;
            let max_corner_dp = (card_w.min(card_h) * 0.44 / density.max(0.5)).max(0.0);
            (
                -ny * CLOSE_TILT_X_DEG * tilt_env,
                nx * CLOSE_TILT_Y_DEG * tilt_env,
                lerp(target_cell_angle_deg, start_canvas_angle_deg, u_size),
                (base_corner_dp + 26.0 * round_env * size_ratio).clamp(0.0, max_corner_dp) * density,
                if canvas_mirrored { 1.0 - 2.0 * u_size } else { 1.0 },
            )
        };

        RustFlightCardFrame {
            center_x: cur_cx,
            center_y: cur_cy,
            width: card_w,
            height: card_h,
            rot_x,
            rot_y,
            rot_z,
            screen_corner_px,
            mirror_x,
            alpha: alpha_now,
            blur_px: 0.0,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_multi_open_shell(
        &self,
        raw_t: f32,
        card_handoff: f32,
        start_bg_progress: f32,
        win_w: f32,
        win_h: f32,
        cell_l: f32,
        cell_t: f32,
        cell_r: f32,
        cell_b: f32,
    ) -> RustFolderShellFrame {
        let t = raw_t.clamp(0.0, 1.0);
        let u = OPEN_SIZE_GRAPH.transform(t);
        let card_alpha = (1.0 - card_handoff).clamp(0.0, 1.0);
        let shell_fade = (1.0 - smoothstep(0.03, 0.34, t)) * card_alpha;
        let start_bg_scale = bg_scale_for(start_bg_progress);
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;
        let cell_cx = (cell_l + cell_r) * 0.5;
        let cell_cy = (cell_t + cell_b) * 0.5;
        let start_cx = win_cx + (cell_cx - win_cx) * start_bg_scale;
        let start_cy = win_cy + (cell_cy - win_cy) * start_bg_scale;
        let cur_scale = start_bg_scale * lerp(1.0, 1.42, u);
        RustFolderShellFrame {
            center_x: start_cx,
            center_y: start_cy,
            width: (cell_r - cell_l).max(1.0) * cur_scale,
            height: (cell_b - cell_t).max(1.0) * cur_scale,
            alpha: shell_fade,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_multi_open_tile(
        &self,
        raw_t: f32,
        card_handoff: f32,
        start_bg_progress: f32,
        win_w: f32,
        win_h: f32,
        density: f32,
        orig_x: f32,
        orig_y: f32,
        folder_l: f32,
        folder_t: f32,
        folder_r: f32,
        folder_b: f32,
        total_count: i32,
        tile_index: i32,
        in_folder_grid: bool,
        is_active: bool,
        item_x: f32,
        item_y: f32,
        item_w: f32,
        item_h: f32,
        active_x: f32,
        active_y: f32,
        active_w: f32,
        active_h: f32,
        canvas_cx: f32,
        canvas_cy: f32,
        canvas_w: f32,
        canvas_h: f32,
        canvas_angle_rad: f32,
        canvas_mirrored: bool,
    ) -> RustFlightCardFrame {
        let t = raw_t.clamp(0.0, 1.0);
        let (res_cx, res_cy, res_w, res_h, res_angle, res_mirrored) = {
            let mut s = self.inner.lock().unwrap();
            s.blend.resolve(canvas_cx, canvas_cy, canvas_w, canvas_h, canvas_angle_rad, canvas_mirrored, t)
        };
        let u_size = OPEN_SIZE_GRAPH.transform(t);
        let u_pos = OPEN_POS_GRAPH.transform(t);
        let card_alpha = (1.0 - card_handoff).clamp(0.0, 1.0);
        let start_bg_scale = bg_scale_for(start_bg_progress);
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;

        let (tl, tt, tr, tb, tile_corner) = hyper_os_folder_tile_rect(
            folder_l, folder_t, folder_r, folder_b, total_count, tile_index, density,
        );
        let tile_cx = (tl + tr) * 0.5;
        let tile_cy = (tt + tb) * 0.5;
        let start_w = ((tr - tl) * start_bg_scale).max(1.0);
        let start_h = ((tb - tt) * start_bg_scale).max(1.0);
        let start_cx = win_cx + (tile_cx - win_cx) * start_bg_scale;
        let start_cy = win_cy + (tile_cy - win_cy) * start_bg_scale;

        let (raw_end_cx, raw_end_cy, end_w, end_h) = artboard_world_rect(
            item_x, item_y, item_w, item_h,
            active_x, active_y, active_w, active_h,
            res_cx, res_cy, res_w, res_angle, res_mirrored,
        );
        let end_cx = raw_end_cx - orig_x;
        let end_cy = raw_end_cy - orig_y;
        let end_angle_deg = res_angle.to_degrees();
        let end_mirror_x = if res_mirrored { -1.0 } else { 1.0 };

        let target_fill_ratio = (res_w / win_w.max(1.0)).max(res_h / win_h.max(1.0));
        let target_blur_factor = ((target_fill_ratio - 0.58) / 0.16).clamp(0.0, 1.0);
        let cur_blur_factor = if !is_active && target_blur_factor > 0.01 {
            target_blur_factor * lerp(0.55, 1.0, smoothstep(0.0, 0.28, t))
        } else {
            0.0
        };
        let focus_alpha_mul = 1.0 - 0.75 * cur_blur_factor;
        let tile_alpha = (if in_folder_grid {
            card_alpha
        } else {
            card_alpha * smoothstep(0.12, 0.52, t)
        }) * focus_alpha_mul;

        let card_w = lerp(start_w, end_w, u_size).max(1.0);
        let card_h = lerp(start_h, end_h, u_size).max(1.0);
        let cur_cx = lerp(start_cx, end_cx, u_pos);
        let cur_cy = lerp(start_cy, end_cy, u_pos);

        let tilt_bell = smooth_three_key_bell(t, TILT_PEAK_T);
        let nx = ((tile_cx - win_cx) / win_cx.max(1.0)).clamp(-1.0, 1.0);
        let ny = ((tile_cy - win_cy) / win_cy.max(1.0)).clamp(-1.0, 1.0);
        let rot_x = ny * (OPEN_TILT_X_DEG * 0.45) * tilt_bell;
        let rot_y = -nx * (OPEN_TILT_Y_DEG * 0.45) * tilt_bell;
        let rot_z = lerp(0.0, end_angle_deg, u_size);
        let mirror_x = lerp(1.0, end_mirror_x, u_size);
        let screen_corner_px = lerp(tile_corner * start_bg_scale, 0.0, smoothstep(0.20, 0.90, t));

        RustFlightCardFrame {
            center_x: cur_cx,
            center_y: cur_cy,
            width: card_w,
            height: card_h,
            rot_x,
            rot_y,
            rot_z,
            screen_corner_px,
            mirror_x,
            alpha: tile_alpha,
            blur_px: cur_blur_factor * 12.0 * density,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_multi_close_shell(
        &self,
        raw_t: f32,
        dismiss_alpha: f32,
        open_owner_active: bool,
        open_backdrop_fade: f32,
        live_bg_progress: f32,
        interrupted: bool,
        win_w: f32,
        win_h: f32,
        folder_l: f32,
        folder_t: f32,
        folder_r: f32,
        folder_b: f32,
    ) -> RustFolderShellFrame {
        let parallel_fade = {
            let mut s = self.inner.lock().unwrap();
            s.update_parallel_fade(open_owner_active, open_backdrop_fade)
        };
        let t = raw_t.clamp(0.0, 1.0);
        let alpha_now = (parallel_fade * dismiss_alpha).clamp(0.0, 1.0);
        let shell_fade = smoothstep(0.14, 0.56, t) * alpha_now;
        let live_bg_scale = bg_scale_for(live_bg_progress);
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;
        let cell_w = ((folder_r - folder_l) * live_bg_scale).max(1.0);
        let cell_h = ((folder_b - folder_t) * live_bg_scale).max(1.0);
        let f_cx = (folder_l + folder_r) * 0.5;
        let f_cy = (folder_t + folder_b) * 0.5;
        let cell_cx = win_cx + (f_cx - win_cx) * live_bg_scale;
        let cell_cy = win_cy + (f_cy - win_cy) * live_bg_scale;
        let from_w = cell_w * 1.38;
        let from_h = cell_h * 1.38;
        let depth = close_elastic_depth(from_w, from_h, cell_w, cell_h, interrupted);
        let (cur_w, cur_h) = close_elastic_size(t, from_w, from_h, cell_w, cell_h, depth);
        RustFolderShellFrame {
            center_x: cell_cx,
            center_y: cell_cy,
            width: cur_w,
            height: cur_h,
            alpha: shell_fade,
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn eval_multi_close_tile(
        &self,
        raw_t: f32,
        dismiss_alpha: f32,
        open_owner_active: bool,
        open_backdrop_fade: f32,
        live_bg_progress: f32,
        start_bg_progress: f32,
        interrupted_t: f32,
        win_w: f32,
        win_h: f32,
        density: f32,
        orig_x: f32,
        orig_y: f32,
        folder_l: f32,
        folder_t: f32,
        folder_r: f32,
        folder_b: f32,
        init_folder_l: f32,
        init_folder_t: f32,
        init_folder_r: f32,
        init_folder_b: f32,
        total_count: i32,
        tile_index: i32,
        in_folder_grid: bool,
        is_active: bool,
        item_x: f32,
        item_y: f32,
        item_w: f32,
        item_h: f32,
        active_x: f32,
        active_y: f32,
        active_w: f32,
        active_h: f32,
        canvas_cx: f32,
        canvas_cy: f32,
        canvas_w: f32,
        canvas_h: f32,
        canvas_angle_rad: f32,
        canvas_mirrored: bool,
    ) -> RustFlightCardFrame {
        let (parallel_fade, rem_frac) = {
            let mut s = self.inner.lock().unwrap();
            let pf = s.update_parallel_fade(open_owner_active, open_backdrop_fade);
            (pf, s.close_rem_frac)
        };
        let t = raw_t.clamp(0.0, 1.0);
        let e_phase = close_elastic_progress(t);
        let u_size = 1.0 - e_phase;
        let base_alpha = (parallel_fade * dismiss_alpha).clamp(0.0, 1.0);
        let win_cx = win_w * 0.5;
        let win_cy = win_h * 0.5;

        let start_fill_ratio = (canvas_w / win_w.max(1.0)).max(canvas_h / win_h.max(1.0));
        let base_start_blur = ((start_fill_ratio - 0.58) / 0.16).clamp(0.0, 1.0);
        let cur_blur_factor = if !is_active && base_start_blur > 0.01 {
            let init_mul = if interrupted_t >= 0.0 {
                lerp(0.55, 1.0, smoothstep(0.0, 0.28, interrupted_t))
            } else {
                1.0
            };
            base_start_blur * init_mul * (1.0 - smoothstep(0.08, 0.52, t))
        } else {
            0.0
        };
        let focus_alpha_mul = 1.0 - 0.75 * cur_blur_factor;
        let alpha_now = (if in_folder_grid {
            base_alpha
        } else {
            base_alpha * (1.0 - smoothstep(0.10, 0.50, t))
        }) * focus_alpha_mul;

        let (tl, tt, tr, tb, tile_corner) = hyper_os_folder_tile_rect(
            folder_l, folder_t, folder_r, folder_b, total_count, tile_index, density,
        );
        let tile_cx = (tl + tr) * 0.5;
        let tile_cy = (tt + tb) * 0.5;
        let live_bg_scale = bg_scale_for(live_bg_progress);
        let cell_w = ((tr - tl) * live_bg_scale).max(1.0);
        let cell_h = ((tb - tt) * live_bg_scale).max(1.0);
        let cell_cx = win_cx + (tile_cx - win_cx) * live_bg_scale;
        let cell_cy = win_cy + (tile_cy - win_cy) * live_bg_scale;

        let (raw_world_cx, raw_world_cy, world_w, world_h) = artboard_world_rect(
            item_x, item_y, item_w, item_h,
            active_x, active_y, active_w, active_h,
            canvas_cx, canvas_cy, canvas_w, canvas_angle_rad, canvas_mirrored,
        );
        let world_cx = raw_world_cx - orig_x;
        let world_cy = raw_world_cy - orig_y;
        let start_canvas_angle_deg = canvas_angle_rad.to_degrees();
        let start_mirror_x = if canvas_mirrored { -1.0 } else { 1.0 };

        let (from_cx, from_cy, from_w, from_h, from_angle_deg, from_corner_px, from_mirror_x) =
            if interrupted_t >= 0.0 {
                let it = interrupted_t.clamp(0.0, 1.0);
                let open_u_size = OPEN_SIZE_GRAPH.transform(it);
                let open_u_pos = OPEN_POS_GRAPH.transform(it);
                let start_bg_scale = bg_scale_for(start_bg_progress);
                let (itl, itt, itr, itb, init_tile_corner) = hyper_os_folder_tile_rect(
                    init_folder_l, init_folder_t, init_folder_r, init_folder_b, total_count, tile_index, density,
                );
                let it_cx = (itl + itr) * 0.5;
                let it_cy = (itt + itb) * 0.5;
                let init_start_cx = win_cx + (it_cx - win_cx) * start_bg_scale;
                let init_start_cy = win_cy + (it_cy - win_cy) * start_bg_scale;
                (
                    lerp(init_start_cx, world_cx, open_u_pos),
                    lerp(init_start_cy, world_cy, open_u_pos),
                    lerp((itr - itl) * start_bg_scale, world_w, open_u_size).max(1.0),
                    lerp((itb - itt) * start_bg_scale, world_h, open_u_size).max(1.0),
                    lerp(0.0, start_canvas_angle_deg, open_u_size),
                    lerp(init_tile_corner * start_bg_scale, 0.0, smoothstep(0.20, 0.90, it)),
                    lerp(1.0, start_mirror_x, open_u_size),
                )
            } else {
                (world_cx, world_cy, world_w, world_h, start_canvas_angle_deg, 0.0, start_mirror_x)
            };

        let depth = close_elastic_depth(from_w, from_h, cell_w, cell_h, interrupted_t >= 0.0);
        let (card_w, card_h) = close_elastic_size(t, from_w, from_h, cell_w, cell_h, depth);
        let cur_cx = lerp(from_cx, cell_cx, e_phase);
        let cur_cy = lerp(from_cy, cell_cy, e_phase);
        let size_ratio = (card_w / cell_w.max(1.0)).clamp(0.45, 1.0);

        let tilt_bell = smooth_three_key_bell(t, TILT_PEAK_T);
        let nx = ((tile_cx - win_cx) / win_cx.max(1.0)).clamp(-1.0, 1.0);
        let ny = ((tile_cy - win_cy) / win_cy.max(1.0)).clamp(-1.0, 1.0);
        let tilt_mul = if interrupted_t >= 0.0 { 0.35 * rem_frac } else { 0.45 };
        let rot_x = -ny * (CLOSE_TILT_X_DEG * tilt_mul) * tilt_bell;
        let rot_y = nx * (CLOSE_TILT_Y_DEG * tilt_mul) * tilt_bell;
        let rot_z = lerp(0.0, from_angle_deg, u_size);
        let mirror_x = lerp(1.0, from_mirror_x, u_size);
        let screen_corner_px = lerp(from_corner_px, tile_corner * live_bg_scale, smoothstep(0.05, 0.55, t)) * size_ratio;

        RustFlightCardFrame {
            center_x: cur_cx,
            center_y: cur_cy,
            width: card_w,
            height: card_h,
            rot_x,
            rot_y,
            rot_z,
            screen_corner_px,
            mirror_x,
            alpha: alpha_now,
            blur_px: cur_blur_factor * 12.0 * density,
        }
    }
}
const STACK_PUSH_DURATION_SEC: f32 = 0.42;

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustStackFlyFrame {
    pub tx: f32,
    pub ty: f32,
    pub scale: f32,
    pub alpha: f32,
    pub done: bool,
}

#[inline]
fn stack_spring_unit(t: f32, duration: f32, zeta: f32, omega: f32) -> f32 {
    if t <= 0.0 {
        return 0.0;
    }
    if t >= duration {
        return 1.0;
    }
    let wd = omega * (1.0 - zeta * zeta).sqrt();
    let c2 = (zeta * omega) / wd;
    let raw = |sec: f32| -> f32 {
        let e = (-zeta * omega * sec).exp();
        1.0 - e * ((wd * sec).cos() + c2 * (wd * sec).sin())
    };
    let end_val = raw(duration).max(0.001);
    (raw(t) / end_val).clamp(0.0, 1.05)
}

#[uniffi::export]
pub fn rust_stack_push_eval(elapsed_sec: f32, dx: f32, dy: f32) -> RustStackFlyFrame {
    let t = elapsed_sec.max(0.0);
    let p = stack_spring_unit(t, STACK_PUSH_DURATION_SEC, 0.82, 16.5);
    let rem = 1.0 - p;
    RustStackFlyFrame {
        tx: dx * rem,
        ty: dy * rem,
        scale: lerp(0.88, 1.0, p.clamp(0.0, 1.0)),
        alpha: 1.0,
        done: t >= STACK_PUSH_DURATION_SEC,
    }
}

#[uniffi::export]
pub fn rust_stack_pop_eval(progress: f32, dx: f32, dy: f32) -> RustStackFlyFrame {
    let p = progress.clamp(0.0, 1.0);
    RustStackFlyFrame {
        tx: dx * p,
        ty: dy * p,
        scale: 1.0 - 0.14 * p,
        alpha: 1.0 - ((p - 0.68) / 0.32).clamp(0.0, 1.0),
        done: p >= 0.999,
    }
}
#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustSidebarStep {
    pub pos: f32,
    pub settled: bool,
}

#[derive(Debug)]
struct SidebarSpringInner {
    pos: f32,
    vel: f32,
}

/// Pure-Rust critically-damped spring for the gallery sidebar show/hide transition.
#[derive(uniffi::Object)]
pub struct RustSidebarSpring {
    inner: Mutex<SidebarSpringInner>,
}

#[uniffi::export]
impl RustSidebarSpring {
    #[uniffi::constructor]
    pub fn new(initial: f32) -> Arc<Self> {
        Arc::new(Self {
            inner: Mutex::new(SidebarSpringInner {
                pos: initial.clamp(0.0, 1.0),
                vel: 0.0,
            }),
        })
    }

    pub fn value(&self) -> f32 {
        self.inner.lock().unwrap().pos
    }

    pub fn snap(&self, target: f32) -> f32 {
        let mut s = self.inner.lock().unwrap();
        s.pos = target.clamp(0.0, 1.0);
        s.vel = 0.0;
        s.pos
    }

    pub fn step(&self, target: f32, dt_sec: f32) -> RustSidebarStep {
        let mut s = self.inner.lock().unwrap();
        let goal = target.clamp(0.0, 1.0);
        let dt = dt_sec.clamp(0.001, 0.033);
        let omega = if goal > s.pos { 26.0 } else { 28.0 };
        let x0 = s.pos - goal;
        let v0 = s.vel;
        let c = v0 + omega * x0;
        let e = (-omega * dt).exp();
        let next = goal + (x0 + c * dt) * e;
        let mut vel = (v0 - omega * c * dt) * e;
        let pos = if next <= 0.0 {
            if vel < 0.0 {
                vel = 0.0;
            }
            0.0
        } else if next >= 1.0 {
            if vel > 0.0 {
                vel = 0.0;
            }
            1.0
        } else {
            next
        };
        if (goal - pos).abs() < 0.002 && vel.abs() < 0.015 {
            s.pos = goal;
            s.vel = 0.0;
            return RustSidebarStep {
                pos: goal,
                settled: true,
            };
        }
        s.pos = pos;
        s.vel = vel;
        RustSidebarStep {
            pos,
            settled: false,
        }
    }
}
