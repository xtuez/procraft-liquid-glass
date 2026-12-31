//! Pure Rust Liquid Glass animation engine (v2 — continuous fluid orb trajectory):
//! - Closed-form damped harmonic oscillator ported from MasterKPG/rust-glass (`animation.rs`)
//! - IN: fast underdamped `pos_spring` glides the round orb to the menu's center with soft
//!   directional elastic overshoot/rebound while `size_spring` seamlessly blooms into the menu
//! - OUT: same geometry curve with inverted lead (`size_spring` leads `pos_spring`) so the menu
//!   collapses into a crisp round orb first, then flows smoothly back into the source button
//! - 100% interruptible mid-flight with continuous position & velocity preservation

use std::f32::consts::{E, PI, TAU};
use std::sync::{Arc, Mutex};

const BLUR_WHILE_FORMING: f32 = 10.0;

#[inline]
fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

#[inline]
fn smoothstep(edge0: f32, edge1: f32, x: f32) -> f32 {
    let t = ((x - edge0) / (edge1 - edge0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
struct Vec2 {
    x: f32,
    y: f32,
}

impl Vec2 {
    const ZERO: Self = Self { x: 0.0, y: 0.0 };
    #[inline]
    const fn new(x: f32, y: f32) -> Self {
        Self { x, y }
    }
    #[inline]
    const fn splat(v: f32) -> Self {
        Self { x: v, y: v }
    }
    #[inline]
    fn length(self) -> f32 {
        self.x.hypot(self.y)
    }
    #[inline]
    fn normalized(self) -> Self {
        let l = self.length();
        if l > 1e-5 { Self::new(self.x / l, self.y / l) } else { Self::ZERO }
    }
}

impl std::ops::Add for Vec2 {
    type Output = Self;
    fn add(self, r: Self) -> Self {
        Self::new(self.x + r.x, self.y + r.y)
    }
}
impl std::ops::Sub for Vec2 {
    type Output = Self;
    fn sub(self, r: Self) -> Self {
        Self::new(self.x - r.x, self.y - r.y)
    }
}
impl std::ops::Mul<f32> for Vec2 {
    type Output = Self;
    fn mul(self, s: f32) -> Self {
        Self::new(self.x * s, self.y * s)
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
struct Rect {
    min: Vec2,
    max: Vec2,
}

impl Rect {
    #[inline]
    fn from_ltrb(l: f32, t: f32, r: f32, b: f32) -> Self {
        Self { min: Vec2::new(l, t), max: Vec2::new(r.max(l), b.max(t)) }
    }
    #[inline]
    fn from_center_size(c: Vec2, size: Vec2) -> Self {
        let half = size * 0.5;
        Self { min: c - half, max: c + half }
    }
    #[inline]
    fn size(self) -> Vec2 {
        self.max - self.min
    }
    #[inline]
    fn width(self) -> f32 {
        (self.max.x - self.min.x).max(0.0)
    }
    #[inline]
    fn height(self) -> f32 {
        (self.max.y - self.min.y).max(0.0)
    }
    #[inline]
    fn center(self) -> Vec2 {
        Vec2::new((self.min.x + self.max.x) * 0.5, (self.min.y + self.max.y) * 0.5)
    }
}

#[derive(Clone, Copy, Debug)]
struct Tuning {
    response: f32,
    damping: f32,
}

impl Tuning {
    const fn new(response: f32, damping: f32) -> Self {
        Self { response, damping }
    }
    // Centered modal (Adjustments / Fonts / Export PNG)
    const APPEAR: Self = Self::new(0.54, 0.72);
    const LEAVE: Self = Self::new(0.34, 1.0);

    // Lush slower orb-to-menu IN: round orb clearly glides to menu center + soft elastic rebound, then blooms
    const POS_IN: Self = Self::new(0.46, 0.68);
    const SIZE_IN: Self = Self::new(0.64, 0.78);
    const CONTENT_IN: Self = Self::new(0.48, 1.0);

    // Lush menu-to-orb OUT: contracts visibly into a round orb first, then glides briskly home with zero crawl
    const SIZE_OUT: Self = Self::new(0.31, 0.96);
    const POS_OUT: Self = Self::new(0.33, 0.94);
    const CONTENT_OUT: Self = Self::new(0.22, 1.0);
}

#[derive(Clone, Copy, Debug, Default)]
struct Spring {
    value: f32,
    velocity: f32,
    started: bool,
}

impl Spring {
    const PRECISION: f32 = 0.0018;
    fn new(value: f32) -> Self {
        Self { value, velocity: 0.0, started: true }
    }
    fn set(&mut self, value: f32) {
        *self = Self::new(value);
    }
    fn step(&mut self, target: f32, tuning: Tuning, dt: f32) -> bool {
        self.step_within(target, tuning, dt, Self::PRECISION)
    }
    fn step_within(&mut self, target: f32, tuning: Tuning, dt: f32, precision: f32) -> bool {
        if !self.started {
            *self = Self::new(target);
            return false;
        }
        if self.value == target && self.velocity == 0.0 {
            return false;
        }
        let w = TAU / tuning.response.max(0.01);
        let z = tuning.damping.clamp(0.05, 1.0);
        let x0 = self.value - target;
        let v0 = self.velocity;
        let (x, v, reach) = if z > 0.999 {
            let c = v0 + w * x0;
            let e = (-w * dt).exp();
            let (x, v) = ((x0 + c * dt) * e, (v0 - w * c * dt) * e);
            (x, v, x.abs() + (v + w * x).abs() / (E * w))
        } else {
            let wd = w * (1.0 - z * z).sqrt();
            let e = (-z * w * dt).exp();
            let (s, c) = (wd * dt).sin_cos();
            let b = (v0 + z * w * x0) / wd;
            let (x, v) = (e * (x0 * c + b * s), e * (v0 * c - (z * w * b + wd * x0) * s));
            (x, v, x.hypot((v + z * w * x) / wd))
        };
        self.value = target + x;
        self.velocity = v;
        if reach < precision {
            self.value = target;
            self.velocity = 0.0;
            return false;
        }
        true
    }
}

/// One frame computed by the pure Rust `rust-glass` animation engine (all coordinates in screen px).
#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct RustGlassFrame {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
    pub corner_px: f32,
    pub progress: f32,
    pub glass_alpha: f32,
    pub content_alpha: f32,
    pub content_scale: f32,
    pub content_drift_x: f32,
    pub content_drift_y: f32,
    pub forming_blur_dp: f32,
    pub rim_glow: f32,
    pub visible: bool,
    pub moving: bool,
    pub settled: bool,
}

#[derive(Debug)]
struct AnimInner {
    is_modal: bool,
    expanded: bool,
    live: bool,
    geometry_ready: bool,
    has_anchor: bool,
    clamp_to_target: bool,
    density: f32,
    anchor: Rect,
    anchor_corner: f32,
    tap_frac: Vec2,
    target: Rect,
    target_corner: f32,
    origin: Vec2,
    pos_spring: Spring,
    size_spring: Spring,
    content_spring: Spring,
    moving: bool,
}

impl AnimInner {
    fn new(is_modal: bool) -> Self {
        Self {
            is_modal,
            expanded: false,
            live: false,
            geometry_ready: false,
            has_anchor: false,
            clamp_to_target: false,
            density: 1.0,
            anchor: Rect::default(),
            anchor_corner: 20.0,
            tap_frac: Vec2::splat(0.5),
            target: Rect::default(),
            target_corner: 22.0,
            origin: Vec2::splat(0.5),
            pos_spring: Spring::new(0.0),
            size_spring: Spring::new(0.0),
            content_spring: Spring::new(0.0),
            moving: false,
        }
    }

    fn begin_fresh_open(&mut self) {
        self.live = true;
        self.moving = true;
        self.pos_spring = Spring::new(0.0);
        self.size_spring = Spring::new(0.0);
        self.content_spring = Spring::new(0.0);
        if !self.is_modal {
            // Gentle launch so orb forms visibly right away without skipping past the round phase
            self.pos_spring.velocity = 0.85;
            self.size_spring.velocity = 0.25;
        }
    }

    fn anchor_tap_point(&self) -> Vec2 {
        if !self.has_anchor {
            return Vec2::new(
                self.target.min.x + self.target.width() * self.origin.x,
                self.target.min.y + self.target.height() * self.origin.y,
            );
        }
        let r = self.anchor;
        let short = r.width().min(r.height()).max(16.0);
        let inset_x = (short * 0.5).min(r.width() * 0.45);
        let inset_y = (short * 0.5).min(r.height() * 0.45);
        Vec2::new(
            (r.min.x + r.width() * self.tap_frac.x)
                .clamp(r.min.x + inset_x, (r.max.x - inset_x).max(r.min.x + inset_x)),
            (r.min.y + r.height() * self.tap_frac.y)
                .clamp(r.min.y + inset_y, (r.max.y - inset_y).max(r.min.y + inset_y)),
        )
    }

    fn snapshot(&self) -> RustGlassFrame {
        let d = self.density.max(0.5);
        if !self.live || !self.geometry_ready {
            return RustGlassFrame {
                left: 0.0,
                top: 0.0,
                right: 0.0,
                bottom: 0.0,
                corner_px: self.target_corner * d,
                progress: 0.0,
                glass_alpha: if self.expanded && !self.is_modal { 1.0 } else { 0.0 },
                content_alpha: 0.0,
                content_scale: 1.0,
                content_drift_x: 0.0,
                content_drift_y: 0.0,
                forming_blur_dp: 0.0,
                rim_glow: 0.0,
                visible: self.live || self.expanded,
                moving: self.moving || self.expanded,
                settled: false,
            };
        }

        if self.is_modal {
            let tv = self.size_spring.value;
            let k = tv.clamp(0.0, 1.0);
            let scale = lerp(0.88, 1.0, tv.clamp(0.0, 1.12)).clamp(0.84, 1.05);
            let cur = Rect::from_center_size(self.target.center(), self.target.size() * scale);
            let corner_dp = (self.target_corner * scale).clamp(0.0, cur.width().min(cur.height()) * 0.5);
            let settled = self.expanded && !self.moving;
            let blur_dp = if settled { 0.0 } else { BLUR_WHILE_FORMING * 0.78 * (1.0 - smoothstep(0.32, 0.98, k)) };
            return RustGlassFrame {
                left: cur.min.x * d,
                top: cur.min.y * d,
                right: cur.max.x * d,
                bottom: cur.max.y * d,
                corner_px: corner_dp * d,
                progress: k,
                glass_alpha: smoothstep(0.0, 0.30, k),
                content_alpha: smoothstep(0.22, 0.88, k),
                content_scale: scale,
                content_drift_x: 0.0,
                content_drift_y: 0.0,
                forming_blur_dp: blur_dp,
                rim_glow: 0.0,
                visible: true,
                moving: self.moving,
                settled,
            };
        }

        let pos_raw = self.pos_spring.value;
        let size_raw = self.size_spring.value;
        let p = pos_raw.clamp(0.0, 1.0);
        let s = size_raw.clamp(0.0, 1.0);
        let c = self.content_spring.value.clamp(0.0, 1.0);
        let p_over = (pos_raw - 1.0).max(0.0);
        let s_over = (size_raw - 1.0).max(0.0);

        let t_w = self.target.width().max(2.0);
        let t_h = self.target.height().max(2.0);
        let t_c = self.target.center();
        let t_min = t_w.min(t_h);

        let tap = self.anchor_tap_point();
        let (a_w, a_h, a_center) = if self.has_anchor {
            (self.anchor.width().max(16.0), self.anchor.height().max(16.0), self.anchor.center())
        } else {
            (24.0, 24.0, tap)
        };
        let a_short = a_w.min(a_h);

        // Proportional round orb diameter (same orb used on BOTH IN and OUT)
        let orb_min = (a_short * 1.28).min(t_min * 0.80);
        let orb_max = (t_min * 0.78).min(138.0).max(orb_min);
        let orb_d = (t_min * 0.50).clamp(orb_min, orb_max);

        // Stay a crisp round orb across the entire glide; only morph bar <-> orb right at the anchor (0..0.16)
        let travel_phase = p.max(s);
        let (to_orb, from_orb) = if self.expanded {
            (smoothstep(0.0, 0.16, travel_phase), smoothstep(0.32, 1.0, s))
        } else {
            (smoothstep(0.0, 0.42, travel_phase), smoothstep(0.14, 1.0, s))
        };
        let w_s1 = lerp(a_w, orb_d, to_orb);
        let h_s1 = lerp(a_h, orb_d, to_orb);
        let breath = 1.0 + s_over * 0.20;
        let cur_w = (lerp(w_s1, t_w, from_orb) * breath).max(2.0);
        let cur_h = (lerp(h_s1, t_h, from_orb) * breath).max(2.0);

        // Hold circular/capsule curvature throughout the entire orb glide (both IN and OUT)
        let full_pill = (cur_w.min(cur_h) * 0.5).max(0.5);
        let orb_round = if self.expanded {
            smoothstep(0.0, 0.12, travel_phase) * (1.0 - smoothstep(0.58, 0.97, s))
        } else {
            smoothstep(0.0, 0.36, travel_phase) * (1.0 - smoothstep(0.45, 0.95, s))
        };
        let base_r = lerp(self.anchor_corner.min(full_pill), self.target_corner.min(full_pill), smoothstep(0.0, 1.0, s));
        let corner_dp = lerp(base_r, full_pill, orb_round).clamp(0.0, full_pill);

        // Smooth center travel: glides from anchor/tap to target center while still a round orb,
        // then softly overshoots & rebounds along the exact opening direction (down/up/left/right)!
        let start_c = Vec2::new(
            lerp(a_center.x, tap.x, to_orb),
            lerp(a_center.y, tap.y, to_orb),
        );
        let travel = t_c - start_c;
        let base_c = start_c + travel * p;

        let dir_raw = t_c - tap;
        let dir_len = dir_raw.length();
        let bounce_dir = if dir_len > 2.0 {
            dir_raw * (1.0 / dir_len)
        } else {
            Vec2::new(0.5 - self.origin.x, 0.5 - self.origin.y).normalized()
        };
        // ~12-16 dp soft elastic directional rebound at peak overshoot (~0.068)
        let bounce_amp = (dir_len * 0.45).clamp(170.0, 240.0);
        let cur_c = base_c + bounce_dir * (p_over * bounce_amp);

        let mut cur = Rect::from_center_size(cur_c, Vec2::new(cur_w, cur_h));
        if self.clamp_to_target && !self.has_anchor {
            let cw = cur.width().min(t_w);
            let ch = cur.height().min(t_h);
            let l = (cur.center().x - cw * 0.5)
                .clamp(self.target.min.x, (self.target.max.x - cw).max(self.target.min.x));
            let t = (cur.center().y - ch * 0.5)
                .clamp(self.target.min.y, (self.target.max.y - ch).max(self.target.min.y));
            cur = Rect::from_ltrb(l, t, l + cw, t + ch);
        }

        let prog = travel_phase;
        let glass_alpha = if self.has_anchor {
            // Single continuous piece of glass all the way until exact landing on the anchor bar
            1.0
        } else if self.expanded {
            lerp(0.60, 1.0, smoothstep(0.0, 0.30, prog))
        } else {
            smoothstep(0.0, 0.34, prog)
        };

        let content_t = s.max(c * 0.65);
        let content_alpha = smoothstep(0.10, 0.72, content_t);
        let drift = (cur.center() - t_c) * 0.28;
        let settled = self.expanded && !self.moving && s >= 0.995 && p >= 0.995;
        let forming_blur_dp = if settled {
            0.0
        } else {
            BLUR_WHILE_FORMING * smoothstep(0.0, 0.16, s) * (1.0 - smoothstep(0.46, 0.97, s))
        };
        let rim_glow = if s <= 0.01 || s >= 0.92 {
            0.0
        } else {
            (((s - 0.01) / 0.91) * PI).sin().clamp(0.0, 1.0)
        };

        RustGlassFrame {
            left: cur.min.x * d,
            top: cur.min.y * d,
            right: cur.max.x * d,
            bottom: cur.max.y * d,
            corner_px: corner_dp * d,
            progress: prog,
            glass_alpha,
            content_alpha,
            content_scale: 1.0,
            content_drift_x: drift.x * d,
            content_drift_y: drift.y * d,
            forming_blur_dp,
            rim_glow,
            visible: true,
            moving: self.moving,
            settled,
        }
    }
}

/// Stateful pure-Rust Liquid Glass popup/panel/modal animation controller.
#[derive(uniffi::Object)]
pub struct RustGlassAnim {
    inner: Mutex<AnimInner>,
}

#[uniffi::export]
impl RustGlassAnim {
    #[uniffi::constructor]
    pub fn new(is_modal: bool) -> Arc<Self> {
        Arc::new(Self { inner: Mutex::new(AnimInner::new(is_modal)) })
    }

    pub fn set_expanded(&self, expanded: bool, skip_close: bool) -> RustGlassFrame {
        let mut guard = self.inner.lock().unwrap();
        let s = &mut *guard;
        let was_live = s.live;
        s.expanded = expanded;
        if expanded {
            if !was_live {
                if s.geometry_ready {
                    s.begin_fresh_open();
                } else {
                    s.live = true;
                    s.moving = true;
                    s.pos_spring = Spring::new(0.0);
                    s.size_spring = Spring::new(0.0);
                    s.content_spring = Spring::new(0.0);
                }
            } else {
                // Seamless mid-flight interruption: reverse smoothly from current position & velocity!
                s.moving = true;
            }
        } else if skip_close {
            s.live = false;
            s.moving = false;
            s.pos_spring.set(0.0);
            s.size_spring.set(0.0);
            s.content_spring.set(0.0);
        } else if s.live {
            s.moving = true;
        }
        s.snapshot()
    }

    #[allow(clippy::too_many_arguments)]
    pub fn configure(
        &self,
        has_anchor: bool,
        anchor_l: f32,
        anchor_t: f32,
        anchor_r: f32,
        anchor_b: f32,
        anchor_corner_px: f32,
        tap_x_frac: f32,
        tap_y_frac: f32,
        target_l: f32,
        target_t: f32,
        target_r: f32,
        target_b: f32,
        target_corner_px: f32,
        origin_x: f32,
        origin_y: f32,
        clamp_to_target: bool,
        density: f32,
    ) -> RustGlassFrame {
        let mut guard = self.inner.lock().unwrap();
        let s = &mut *guard;
        let d = density.max(0.5);
        let new_anchor = Rect::from_ltrb(anchor_l / d, anchor_t / d, anchor_r / d, anchor_b / d);
        let new_target = Rect::from_ltrb(target_l / d, target_t / d, target_r / d, target_b / d);

        let anchor_jumped = s.geometry_ready
            && s.has_anchor
            && has_anchor
            && (new_anchor.center() - s.anchor.center()).length() > 14.0;
        let target_jumped = s.geometry_ready
            && !has_anchor
            && (new_target.center() - s.target.center()).length() > 40.0;

        s.density = d;
        s.has_anchor = has_anchor;
        s.clamp_to_target = clamp_to_target;
        s.anchor = new_anchor;
        s.anchor_corner = (anchor_corner_px / d).max(0.0);
        s.tap_frac = Vec2::new(tap_x_frac.clamp(0.04, 0.96), tap_y_frac.clamp(0.04, 0.96));
        s.target = new_target;
        s.target_corner = (target_corner_px / d).max(0.0);
        s.origin = Vec2::new(origin_x.clamp(0.0, 1.0), origin_y.clamp(0.0, 1.0));

        if !s.geometry_ready {
            s.geometry_ready = true;
            if s.expanded {
                s.begin_fresh_open();
            }
        } else if s.expanded && (anchor_jumped || target_jumped) {
            // Switched directly to another button/panel while previous was open/closing: launch fresh from new anchor!
            s.begin_fresh_open();
        }
        s.snapshot()
    }

    pub fn snap(&self, expanded: bool) -> RustGlassFrame {
        let mut guard = self.inner.lock().unwrap();
        let s = &mut *guard;
        s.expanded = expanded;
        s.moving = false;
        if expanded && s.geometry_ready {
            s.live = true;
            s.pos_spring.set(1.0);
            s.size_spring.set(1.0);
            s.content_spring.set(1.0);
        } else {
            s.live = false;
            s.pos_spring.set(0.0);
            s.size_spring.set(0.0);
            s.content_spring.set(0.0);
        }
        s.snapshot()
    }

    pub fn current_frame(&self) -> RustGlassFrame {
        self.inner.lock().unwrap().snapshot()
    }

    pub fn step(&self, dt_sec: f32) -> RustGlassFrame {
        let mut guard = self.inner.lock().unwrap();
        let s = &mut *guard;
        let dt = dt_sec.clamp(0.001, 0.033);
        if !s.live {
            s.moving = false;
            return s.snapshot();
        }
        if !s.geometry_ready {
            s.moving = s.expanded;
            return s.snapshot();
        }

        if s.is_modal {
            let tune = if s.expanded { Tuning::APPEAR } else { Tuning::LEAVE };
            let target = if s.expanded { 1.0 } else { 0.0 };
            let moving = s.size_spring.step(target, tune, dt);
            s.pos_spring.set(s.size_spring.value);
            s.content_spring.set(s.size_spring.value);
            s.moving = moving;
            if !s.expanded && (!moving || s.size_spring.value < 0.004) {
                s.live = false;
                s.moving = false;
                s.size_spring.set(0.0);
            }
            return s.snapshot();
        }

        let open = s.expanded;
        // Aim slightly past 0 on close (like rust-glass Pour) so the orb arrives cleanly without asymptotic crawl
        let shape_goal = if open { 1.0 } else { -0.045 };
        let content_goal = if open { 1.0 } else { 0.0 };
        let (pos_t, size_t, content_t) = if open {
            (Tuning::POS_IN, Tuning::SIZE_IN, Tuning::CONTENT_IN)
        } else {
            (Tuning::POS_OUT, Tuning::SIZE_OUT, Tuning::CONTENT_OUT)
        };

        let mut moving = s.pos_spring.step(shape_goal, pos_t, dt);
        moving |= s.size_spring.step(shape_goal, size_t, dt);
        moving |= s.content_spring.step(content_goal, content_t, dt);

        if !open {
            let landed = s.pos_spring.value <= 0.002 && s.size_spring.value <= 0.002;
            if !moving || landed {
                s.live = false;
                s.moving = false;
                s.pos_spring.set(0.0);
                s.size_spring.set(0.0);
                s.content_spring.set(0.0);
                return s.snapshot();
            }
        }
        s.moving = moving;
        s.snapshot()
    }
}
