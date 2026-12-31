
//! Adjustments: the current layer redrawn through a filter while its values are dragged, kept as
//! one undo step or put back; only what is selected changes.

use procraft_engine::document::LayerId;
use procraft_engine::geom::Vec2;
use procraft_engine::selection::feather_radius;
use procraft_engine::tone;
use procraft_gpu::{Filter, LiquifyStamp};

use procraft_engine::stroke::StrokeBuilder;
use procraft_gpu::{Canvas, StrokeStyle, StrokeTool};

use crate::liquify::{self, LiquifyRun, Point};
use crate::{CanvasSession, PenSample, PointerKind, Shared, State, ToolKind};

/// The adjustments whose one amount (0..1) is dragged across the canvas.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum SwipeAdjustment {
    GaussianBlur,
    Sharpen,
    Noise,
    PerspectiveBlur,
    ChromaticAberration,
    Halftone,
    Bloom,
    DeepGlow,
}

/// The kinds of noise.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum NoiseKind {
    Clouds,
    Billows,
    Ridges,
}

/// The kinds of halftone.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum HalftoneKind {
    FullColor,
    ScreenPrint,
    Newspaper,
}

/// Chromatic aberration pulled from the middle, or moved one way everywhere.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum ChromaticKind {
    Perspective,
    Displace,
}

/// Perspective blur from its puck all round, or only towards its arrow.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum PerspectiveKind {
    Positional,
    Directional,
}

/// At its whole amount a perspective blur draws each pixel out this much of the way to its puck;
/// directional, this many times that straight along its arrow (it reads a little stronger).
const PERSPECTIVE_REACH: f32 = 0.25;
const DIRECTIONAL_GAIN: f32 = 1.25;

/// Perspective blur of `kind` from `centre` (canvas pixels), `amount` (0..1) of it; directional,
/// towards `arrow` (a canvas angle, radians).
pub(crate) fn perspective(centre: [f32; 2], kind: PerspectiveKind, amount: f32, arrow: f32) -> Filter {
    match kind {
        PerspectiveKind::Positional => Filter::Zoom { centre, amount: amount * PERSPECTIVE_REACH, toward: [0.0; 2] },
        PerspectiveKind::Directional => Filter::Zoom {
            centre,
            amount: amount * PERSPECTIVE_REACH * DIRECTIONAL_GAIN,
            toward: if arrow.is_finite() { [arrow.cos(), arrow.sin()] } else { [0.0, -1.0] },
        },
    }
}

/// The divisor of the canvas's size `filter` is drawn at while a touch drags it: a motion blur at
/// min(1, 1/(3 × its amount)) of the size, a perspective blur at min(1, 1/(4 × its amount)), each
/// rounded to a whole divisor (so what it is drawn into is one of a few sizes); any other filter
/// whole (1). Its taps are as many times fewer, so a big canvas follows the drag; drawn whole
/// once the touch lifts.
pub(crate) fn dragged_divisor(filter: &Filter) -> u32 {
    let wanted = match *filter {
        Filter::Motion { along: [x, y] } => 3.0 * x.hypot(y) / MOTION_LENGTH_PX,
        Filter::Zoom { amount, toward: [tx, ty], .. } => {
            let gain = if tx != 0.0 || ty != 0.0 { DIRECTIONAL_GAIN } else { 1.0 };
            4.0 * amount / (PERSPECTIVE_REACH * gain)
        }
        _ => return 1,
    };
    if wanted.is_finite() { wanted.round().clamp(1.0, 8.0) as u32 } else { 1 }
}

/// Noise from its sliders (0..1): the amount reads three times as strong (mixed in, all of it by a
/// third, then stronger); the scale makes it coarser, the octaves add finer layers (one to five),
/// the turbulence swirls it (up to a third of its lumps either way).
fn noise(amount: f32, kind: NoiseKind, scale: f32, octaves: f32, turbulence: f32, multi: bool, added: bool) -> Filter {
    Filter::Noise {
        amount: amount * 3.0,
        frequency: 0.0000517 + 0.4564 * (scale - 1.0).powi(4),
        octaves: (octaves * 4.0) as u32 + 1,
        turbulence: turbulence * 0.32,
        kind: kind as u32,
        multi,
        added,
    }
}

/// Bloom from its sliders (0..1): the size through the blur's own curve, the burn from a little
/// weaker to much stronger.
fn bloom(amount: f32, transition: f32, size: f32, burn: f32) -> Filter {
    Filter::Bloom {
        sigma: feather_radius(size.powf(1.8)),
        amount,
        threshold: BLOOM_THRESHOLD,
        transition,
        burn: -0.3 + 1.3 * burn,
    }
}

/// Chromatic aberration from its sliders (0..1): perspective pulls from `centre` by the amount,
/// `a` smearing the fringes and `b` keeping them off the middle; displace moves them by `offset`
/// (canvas pixels), `a` smearing them and `b` making them transparent.
fn chromatic(centre: [f32; 2], kind: ChromaticKind, amount: f32, offset: [f32; 2], a: f32, b: f32) -> Filter {
    let displace = kind == ChromaticKind::Displace;
    Filter::Chromatic {
        centre,
        amount: amount * 0.05,
        displace,
        offset,
        blur: a,
        falloff: if displace { 0.0 } else { b },
        transparency: if displace { b } else { 0.0 },
    }
}

/// The Gaussian blur's sigma (canvas pixels) at `amount` (0..1), on the layer. It runs on the
/// layer made smaller by 32 × the amount (rounded up), as many taps as one more than 63 × the
/// amount's root, a third of them its sigma there at the share of that smaller size the amount
/// reaches: so on the canvas a third of the taps times 32 × the amount, and a step narrower where
/// that is a whole number (the smaller layer then as small as it reaches).
pub(crate) fn gaussian_blur_sigma(amount: f32) -> f32 {
    if amount.is_nan() || amount <= 0.0 {
        return 0.0;
    }
    let a = amount.min(1.0);
    let taps = (a.sqrt() * 63.0).floor() + 1.0;
    let steps = a * 32.0;
    let whole = steps >= 1.0 && steps.fract() == 0.0;
    taps / 3.0 * if whole { steps - 1.0 } else { steps }
}

/// A halftone's cells (canvas pixels) for the amount.
fn halftone_pitch(amount: f32) -> f32 {
    amount * 96.0 + 2.0
}

/// A slider's value kept to 0..1 (0 if not a number).
fn unit(v: f32) -> f32 {
    if v.is_finite() { v.clamp(0.0, 1.0) } else { 0.0 }
}

/// The ways a glitch breaks the layer up.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum GlitchKind {
    /// Blocks copied from a few blocks away.
    Artifact,
    /// Rows bent sideways.
    Wave,
    /// Bands ghosted sideways.
    Signal,
    /// The channels moved apart, block by block.
    Diverge,
}

/// How a liquify brush moves what is under it.
#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum LiquifyKind {
    Push,
    TwirlRight,
    TwirlLeft,
    Pinch,
    Expand,
    Crystals,
    Edge,
    Reconstruct,
}

/// The liquify brush: its way, and its size, pressure and distortion sliders (0..1).
#[derive(Clone, Copy, Debug, PartialEq, uniffi::Record)]
pub struct LiquifyBrush {
    pub kind: LiquifyKind,
    pub size: f32,
    pub pressure: f32,
    pub distortion: f32,
}

/// Noise's default fineness (per canvas pixel), octaves and turbulence.
/// Noise's turbulence slider as it starts.
const NOISE_TURBULENCE: f32 = 0.7;
/// Bloom's default size (as a blur amount) and where its light starts.
/// Bloom's size and burn sliders as they start.
const BLOOM_SIZE: f32 = 0.3;
const BLOOM_BURN: f32 = 0.35;
const BLOOM_THRESHOLD: f32 = 0.5;
/// The (set, brush) cloning paints with: the soft airbrush.
const CLONE_BRUSH: (usize, usize) = (3, 0);
/// How far (points) a motion blur's drag goes for its whole amount, and the blur that is (canvas
/// pixels).
pub(crate) const MOTION_DRAG_PT: f32 = 500.0;
const MOTION_LENGTH_PX: f32 = 256.0;
/// Nothing sharpened: the layer as it was, shown while Preview is held.
const AS_IT_WAS: Filter = Filter::Sharpen { amount: 0.0 };

impl State {
    /// A stroke that paints the adjustment on, with the paint brush (white into the mask). Cloning,
    /// the first stroke fixes how far from the source it copies.
    pub(crate) fn pencil_stroke(&mut self, pointer: PointerKind, samples: &[PenSample]) {
        let current = self.doc.current();
        let sliders = self.shown_sliders();
        let brush = if self.cloning {
            self.shipped.get(CLONE_BRUSH.0).and_then(|s| s.brushes.get(CLONE_BRUSH.1)).unwrap_or(&self.fallback).clone()
        } else {
            self.brush(ToolKind::Paint).clone()
        };
        self.strokes = self.strokes.wrapping_add(1);
        let seed = self.strokes.wrapping_mul(0x9e37_79b9);
        let builder = StrokeBuilder::with_seed(brush.clone(), brush.diameter(sliders.size), pointer.into(), seed)
            .with_input(self.input.clone())
            .on_view_turned(self.view.map_or(0.0, |v| v.rotation()))
            .on_canvas_made_turned(self.doc.made_turns)
            .seen_at(self.view.map_or(1.0, |v| v.zoom()) / self.display_scale);
        let mut builder = self.pressing.applied(builder, self.canvas_per_point());
        if let Some(zoom) = self.whole_pixels(samples) {
            builder = builder.read_in_whole_pixels(zoom);
        }
        let canvas_samples = self.to_canvas(samples);
        if let (Some(source), None, Some(first)) = (self.clone_source, self.clone_offset, canvas_samples.first()) {
            let offset = source - first.pos;
            self.clone_offset = Some(offset);
            self.last_filter = Some(Filter::Clone { offset: [offset.x, offset.y] });
        }
        let stamps = builder.add(&canvas_samples);
        let mut style =
            StrokeStyle::for_brush(&brush, StrokeTool::Paint, [1.0, 1.0, 1.0], brush.opacity(sliders.opacity), false);
        let Some(canvas) = self.canvas.as_mut() else { return };
        if let Some(gpu) = self.gpu.as_ref() {
            canvas.use_sources(gpu, &mut style, &brush);
        }
        canvas.begin_pencil_stroke(current, style);
        canvas.add_stamps(&stamps);
        self.stroke = Some(Box::new(builder));
        self.redraw_painted_on();
    }

    /// The filter the adjustment shows: its own, or the layer as it was while Preview is held.
    fn shown_filter(&self) -> Option<Filter> {
        if self.adjust.previewing() { Some(AS_IT_WAS) } else { self.last_filter }
    }

    /// Cloning, keeps the stroke just painted as its own undo step, and goes on cloning (each
    /// stroke copies from where its source was). An adjustment painted on keeps its strokes in its
    /// mask, each a step of the mask's, its values reaching all of them, until it ends.
    pub(crate) fn bake_painted_on(&mut self) {
        if !(self.adjusting && self.pencil && self.cloning) {
            return;
        }
        // a locked source goes back to where it was locked
        if let Some(lock) = self.adjust.puck_lock() {
            self.adjust.lock_back(lock);
        }
        let (current, shown) = (self.doc.current(), self.shown_filter());
        if let Some(canvas) = self.canvas.as_mut() {
            canvas.name_next_step(crate::FILTER_STROKE);
            canvas.end_transform(true);
            canvas.begin_transform(current);
            canvas.begin_pencil();
            if let Some(filter) = shown {
                canvas.set_filter(filter);
            }
        }
    }

    /// Drops what was painted on since the last stroke kept (cloning) or since the adjustment was
    /// painted on (nothing, when it is painted nowhere), runs `between` (an undo or redo), and goes
    /// on with the adjustment.
    pub(crate) fn restart_painted_on(&mut self, between: fn(&mut Canvas)) {
        if !(self.adjusting && self.pencil) {
            return;
        }
        let (current, shown) = (self.doc.current(), self.shown_filter());
        if let Some(canvas) = self.canvas.as_mut() {
            canvas.end_transform(false);
            between(canvas);
            canvas.begin_transform(current);
            canvas.begin_pencil();
            if let Some(filter) = shown {
                canvas.set_filter(filter);
            }
        }
    }

    /// Draws the adjustment again after more of it was painted on (or less): the layer as it was
    /// while Preview is held.
    pub(crate) fn redraw_painted_on(&mut self) {
        if self.pencil
            && let (Some(filter), Some(canvas)) = (self.shown_filter(), self.canvas.as_mut())
        {
            canvas.set_filter(filter);
        }
    }

    /// Whether undo (`undo`), or redo, has a step on the canvas: painting an adjustment on (not
    /// cloning), a stroke of its mask's, or the canvas's own while it is painted nowhere (see
    /// [`CanvasSession::step_painted_on`]).
    pub(crate) fn canvas_can_step(&self, undo: bool) -> bool {
        let Some(canvas) = self.canvas.as_deref() else { return false };
        let own = if undo { canvas.can_undo() } else { canvas.can_redo() };
        if !(self.adjusting && self.pencil) || self.cloning {
            return own;
        }
        let (back, ahead) = canvas.pencil_steps();
        let left = if undo { back } else { ahead };
        left > 0 || (own && canvas.pencil_bare())
    }

    /// Ends an open adjustment: `commit` keeps it as one undo step, otherwise the layer goes back.
    pub(crate) fn end_adjustment(&mut self, commit: bool) {
        if let Some(mut edit) = self.live_adj.take() {
            if edit.preview_hidden {
                if let Some(layer) = self.doc.layer_mut(edit.layer) {
                    layer.adjustment_data = edit.preview_backup.take();
                }
            }
            self.adjusting = false;
            self.pencil = false;
            self.adjust_dragged = false;
            self.filter_smaller = false;
            if commit {
                if self.doc != edit.before_doc {
                    if let Some(canvas) = self.canvas.as_mut() {
                        canvas.name_next_step(crate::message!("adjustment layer"));
                        canvas.record_document_dirty_of(edit.before_doc, Some(edit.layer));
                        canvas.settings_dragged(None);
                    }
                    self.revision += 1;
                }
            } else {
                if let Some(layer) = self.doc.layer_mut(edit.layer) {
                    layer.adjustment_data = edit.before_data;
                    layer.name = edit.before_name;
                }
                if let Some(canvas) = self.canvas.as_mut() {
                    canvas.settings_dragged(None);
                }
            }
            return;
        }
        // what is kept is drawn whole (put back, it needn't be)
        if commit {
            self.adjust_drag_ended();
        } else {
            self.adjust_dragged = false;
            self.filter_smaller = false;
        }
        let within = if commit && self.adjusting { self.changed_since_begin() } else { None };
        if self.heed_filter_run() {
            return;
        }
        // Liquify: its last step closed, and set aside to come back as it ends (kept, or undone
        // past its first step), with how many canvas steps there were before
        let liquifying = self.liquify_open();
        let set_aside = liquifying && (commit || self.liquify_set_aside);
        let made = if liquifying {
            self.liquify.halt();
            self.close_liquify_step();
            self.flush();
            self.canvas.as_deref().map_or(0, Canvas::steps_made)
        } else {
            0
        };
        self.pencil = false;
        self.cloning = false;
        self.clone_source = None;
        self.clone_offset = None;
        if std::mem::take(&mut self.adjusting)
            && let Some(canvas) = self.canvas.as_mut()
        {
            // perspective blur's step goes unnamed
            let name = match self.last_filter {
                _ if liquifying => Some(crate::liquify_steps::LIQUIFY_STEP),
                Some(Filter::Hsb { .. }) => Some("adjust HSB"),
                Some(Filter::Curves) => Some("adjust Curves"),
                Some(Filter::ColorBalance { .. }) => Some("change Color Balance"),
                Some(Filter::GradientMap { .. }) => Some("change Gradient Map"),
                Some(Filter::DropShadow { .. }) => Some("Drop Shadow"),
                Some(Filter::LongShadow { .. }) => Some("Long Shadow"),
                Some(Filter::Repeater { .. }) => Some("Repeater"),
                Some(Filter::Threshold { .. }) => Some("Threshold"),
                Some(Filter::Zoom { .. }) => None,
                _ => Some("adjustment"),
            };
            let filter = self.filters.close();
            if let (true, Some(name)) = (commit, filter.as_deref().or(name)) {
                canvas.name_next_step(name);
            }
            if set_aside {
                canvas.keep_liquify();
            }
            // only where it changed is kept
            match within {
                Some(within) => canvas.end_transform_within(commit, within),
                None => canvas.end_transform(commit),
            }
            if self.simplified_undos {
                canvas.collapse_steps();
            }
        }
        if liquifying {
            self.liquify_ended(commit, set_aside, made);
        }
    }

    fn adjust(&mut self, filter: Filter) {
        if let Some(edit) = self.live_adj.as_mut() {
            self.last_filter = Some(filter);
            if let Some(lf) = filter_to_live(filter) {
                let kind_enum = self.adjust.open_kind();
                let kind = kind_enum.map_or_else(|| "Custom".to_owned(), |k| format!("{k:?}"));
                let label = kind_enum.map_or_else(|| "Adjustment".to_owned(), crate::adjust_menu::adjustment_label);
                let ui_state = self.adjust.to_live_ui_json();
                let payload = procraft_engine::document::LiveAdjustment {
                    kind,
                    label: label.clone(),
                    filter: lf,
                    table: edit.table.clone(),
                    ui_state,
                };
                let layer_id = edit.layer;
                if let Some(layer) = self.doc.layer_mut(layer_id) {
                    let mut stack = layer.live_adjustment_stack();
                    if edit.item_id == 0 || !stack.set_item(edit.item_id, payload.clone()) {
                        edit.item_id = stack.push(payload);
                    }
                    let count = stack.items.len();
                    layer.adjustment_data = stack.to_json();
                    if layer.name.starts_with("Adjustment ") {
                        layer.name = if count <= 1 { label } else { "Adjustment Stack".to_owned() };
                    }
                }
                if let Some(canvas) = self.canvas.as_mut() {
                    canvas.settings_dragged(Some(layer_id));
                }
            }
            return;
        }
        if self.adjusting
            && let Some(canvas) = self.canvas.as_mut()
        {
            self.last_filter = Some(filter);
            // a motion or perspective blur a touch drags is drawn smaller, and whole once it lifts
            let divisor = if self.adjust_dragged { dragged_divisor(&filter) } else { 1 };
            self.filter_smaller = divisor > 1;
            canvas.set_filter_at(filter, divisor);
        }
    }

    /// A touch dragging the adjustment lifted (or became another gesture, or the adjustment is
    /// kept): what was drawn smaller as it followed the drag is drawn whole.
    pub(crate) fn adjust_drag_ended(&mut self) {
        self.adjust_dragged = false;
        if std::mem::take(&mut self.filter_smaller)
            && self.adjusting
            && let Some(filter) = self.shown_filter()
            && let Some(canvas) = self.canvas.as_mut()
        {
            canvas.set_filter(filter);
        }
    }
}

impl CanvasSession {
    /// A touch dragging the adjustment ended: see [`State::adjust_drag_ended`].
    pub(crate) fn adjust_drag_ended(&self) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let smaller = st.filter_smaller;
        st.adjust_drag_ended();
        if smaller {
            self.shared.frame(st);
        }
    }
}

impl Shared {
    /// Steps of the liquify brush drawn into the field, and shown.
    fn lay_liquify(&self, st: &mut State, steps: Vec<Vec<LiquifyStamp>>) {
        if steps.is_empty() {
            return;
        }
        // with Drawing Assist on the layer, the symmetry's copies too, as a stroke's
        let guide = st.doc.stroke_guide();
        if let Some(canvas) = st.canvas.as_mut() {
            for step in &steps {
                canvas.liquify_stamps(&crate::guide::mirrored_liquify(&guide, step));
            }
            if let Some(f) = st.last_filter {
                canvas.set_filter(f);
            }
            self.frame(st);
        }
    }
}

#[uniffi::export]
impl CanvasSession {
    /// Starts adjusting the current layer; false when it cannot be (locked or hidden). An
    /// adjustment already open is kept first.
    pub fn adjust_begin(&self) -> bool {
        self.adjust_begin_with_item(None)
    }

    pub(crate) fn adjust_begin_with_item(&self, item_id: Option<u64>) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.finish_stroke();
        st.settle();
        let current = st.doc.current();
        let supports_live = st.doc.layer(current).is_some_and(|l| {
            matches!(
                l.kind,
                procraft_engine::document::LayerKind::Adjustment
                    | procraft_engine::document::LayerKind::Paint
                    | procraft_engine::document::LayerKind::Group
            ) && l.filter.is_none()
        });
        if st.doc.is_locked(current) || st.doc.layer(current).is_none_or(|l| !l.visible) {
            return false;
        }
        if !supports_live && st.doc.layer(current).is_some_and(|l| l.drawn_from_data()) {
            return false;
        }
        if supports_live {
            let before_doc = st.doc.clone();
            let (before_data, before_name, table) = st
                .doc
                .layer(current)
                .map(|l| {
                    let stack = l.live_adjustment_stack();
                    let tbl = item_id.and_then(|id| stack.get(id)).and_then(|it| it.adjustment.table.clone());
                    (l.adjustment_data.clone(), l.name.clone(), tbl)
                })
                .unwrap_or((None, String::new(), None));
            if let (Some(bytes), Some(canvas), Some(gpu)) = (table.as_deref(), st.canvas.as_mut(), st.gpu.as_ref()) {
                canvas.set_table(gpu, bytes);
            }
            st.live_adj = Some(LiveAdjEdit {
                layer: current,
                item_id: item_id.unwrap_or(0),
                before_doc,
                before_data,
                before_name,
                table,
                preview_hidden: false,
                preview_backup: None,
            });
            st.adjusting = true;
            st.last_filter = None;
            st.adjust_dragged = false;
            st.filter_smaller = false;
            self.shared.frame(st);
            return true;
        }
        let alpha_locked = st.doc.layer(current).is_some_and(|l| l.alpha_lock);
        let Some(canvas) = st.canvas.as_mut() else { return false };
        canvas.mark_steps();
        canvas.set_filter_keeps_alpha(alpha_locked);
        canvas.begin_transform(current);
        st.adjusting = true;
        st.last_filter = None;
        st.adjust_dragged = false;
        st.filter_smaller = false;
        self.shared.frame(st);
        true
    }

    /// Hue, saturation and brightness, each 0..1 with 0.5 leaving the layer as it is: the hue turns
    /// the colour up to half a turn either way, saturation scales it from grey to twice as strong,
    /// brightness lightens or darkens it all the way.
    pub fn adjust_hsb(&self, hue: f32, saturation: f32, brightness: f32) {
        let [h, s, b] =
            [hue, saturation, brightness].map(|v| if v.is_finite() { (v.clamp(0.0, 1.0) - 0.5) * 2.0 } else { 0.0 });
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Hsb { hue: h * std::f32::consts::PI, saturation: 1.0 + s, brightness: b });
        self.shared.frame(st);
    }

    pub fn adjust_black_and_white(&self, reds: f32, yellows: f32, greens: f32, cyans: f32, blues: f32, magentas: f32) {
        let [r, y, g, c, b, m] = [reds, yellows, greens, cyans, blues, magentas]
            .map(|v| if v.is_finite() { (v.clamp(0.0, 1.0) - 0.5) * 2.0 } else { 0.0 });
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::BlackAndWhite { reds: r, yellows: y, greens: g, cyans: c, blues: b, magentas: m });
        self.shared.frame(st);
    }

    pub fn adjust_color_offset(&self, r: f32, g: f32, b: f32) {
        let [or, og, ob] = [r, g, b].map(|v| if v.is_finite() { (v.clamp(0.0, 1.0) - 0.5) * 2.0 } else { 0.0 });
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::ColorOffset { offset: [or, og, ob] });
        self.shared.frame(st);
    }

    pub fn adjust_unsharp_mask(&self, radius: f32, amount: f32, threshold: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::UnsharpMask { radius: radius * 32.0, amount: amount * 5.0, threshold: threshold * 0.2 });
        self.shared.frame(st);
    }

    pub fn adjust_fast_lens_blur(
        &self,
        radius: f32,
        blades: f32,
        roundness: f32,
        rotation: f32,
        threshold: f32,
        gain: f32,
        ring: f32,
    ) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::FastLensBlur {
            radius: radius * 64.0,
            blades: 3.0 + blades * 9.0,
            roundness,
            rotation: rotation * std::f32::consts::TAU,
            threshold,
            gain: gain * 10.0,
            ring,
        });
        self.shared.frame(st);
    }
    pub fn adjust_camera_lens_blur(&self, radius: f32, blades: f32, roundness: f32, gain: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::CameraLensBlur {
            radius: radius * 32.0,
            blades: 3.0 + blades * 9.0,
            roundness,
            gain: 1.0 + gain * 4.0,
        });
        self.shared.frame(st);
    }
    pub fn adjust_tritone(&self, shadows: Vec<f32>, midtones: Vec<f32>, highlights: Vec<f32>) {
        let mut sh = [0.0; 3];
        if shadows.len() >= 3 {
            sh.copy_from_slice(&shadows[0..3]);
        }
        let mut mi = [0.0; 3];
        if midtones.len() >= 3 {
            mi.copy_from_slice(&midtones[0..3]);
        }
        let mut hi = [0.0; 3];
        if highlights.len() >= 3 {
            hi.copy_from_slice(&highlights[0..3]);
        }
        let (shadows, midtones, highlights) = (sh, mi, hi);
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Tritone { shadows, midtones, highlights });
        self.shared.frame(st);
    }
    pub fn adjust_vibrance(&self, amount: f32) {
        let amount = if amount.is_finite() { (amount.clamp(0.0, 1.0) - 0.5) * 2.0 } else { 0.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Vibrance { amount });
        self.shared.frame(st);
    }

    pub fn adjust_exposure(&self, exposure: f32, offset: f32, gamma: f32) {
        // map exposure from 0..1 to -10..10. (0.5 is 0)
        let ex = if exposure.is_finite() { (exposure.clamp(0.0, 1.0) - 0.5) * 20.0 } else { 0.0 };
        // map offset from 0..1 to -0.5..0.5
        let off = if offset.is_finite() { offset.clamp(0.0, 1.0) - 0.5 } else { 0.0 };
        // map gamma from 0..1 to 0.1..5.0
        let gam = if gamma.is_finite() { 0.1 + gamma.clamp(0.0, 1.0) * 4.9 } else { 1.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Exposure { exposure: ex, offset: off, gamma: gam });
        self.shared.frame(st);
    }

    pub fn adjust_drop_shadow(
        &self,
        angle: f32,
        distance: f32,
        softness: f32,
        opacity: f32,
        r: f32,
        g: f32,
        b: f32,
        shadow_only: bool,
    ) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::DropShadow {
            angle: angle * std::f32::consts::TAU,
            distance: distance * 300.0,
            softness: softness * 100.0,
            opacity,
            color: [r, g, b],
            shadow_only,
        });
        self.shared.frame(st);
    }

    pub fn adjust_long_shadow(
        &self,
        angle: f32,
        distance: f32,
        opacity: f32,
        r: f32,
        g: f32,
        b: f32,
        shadow_only: bool,
    ) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::LongShadow {
            angle: angle * std::f32::consts::TAU,
            distance: distance * 500.0,
            opacity,
            color: [r, g, b],
            shadow_only,
        });
        self.shared.frame(st);
    }

    pub fn adjust_repeater(&self, copies: u32, pos_x: f32, pos_y: f32, rot_x: f32, rot_y: f32, rot_z: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Repeater {
            copies: copies.clamp(1, 64),
            pos_x,
            pos_y,
            rot_x: rot_x.to_radians(),
            rot_y: rot_y.to_radians(),
            rot_z: rot_z.to_radians(),
        });
        self.shared.frame(st);
    }

    pub fn adjust_brightness_contrast(&self, brightness: f32, contrast: f32) {
        let [b, c] = [brightness, contrast].map(|v| if v.is_finite() { (v.clamp(0.0, 1.0) - 0.5) * 2.0 } else { 0.0 });
        // contrast mapped from 0..4, default 1 when c=0
        let c_factor = (c + 1.0).max(0.0);
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::BrightnessContrast { brightness: b, contrast: c_factor });
        self.shared.frame(st);
    }

    /// One of the dragged adjustments at `amount` (0..1), with its other values at their defaults.
    pub fn adjust_swipe(&self, kind: SwipeAdjustment, amount: f32) {
        let a = if amount.is_finite() { amount.clamp(0.0, 1.0) } else { 0.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let centre = [st.doc.width() as f32 / 2.0, st.doc.height() as f32 / 2.0];
        let filter = match kind {
            // painted on, each pixel picks a blur of its own by how much is painted there
            SwipeAdjustment::GaussianBlur if st.pencil => Filter::PyramidBlur { amount: a },
            SwipeAdjustment::GaussianBlur => Filter::Blur { sigma: gaussian_blur_sigma(a) },
            SwipeAdjustment::Sharpen => Filter::Sharpen { amount: a },
            // the amount reads three times as strong
            SwipeAdjustment::Noise => noise(a, NoiseKind::Clouds, 0.0, 0.0, NOISE_TURBULENCE, false, true),
            SwipeAdjustment::PerspectiveBlur => perspective(centre, PerspectiveKind::Positional, a, 0.0),
            SwipeAdjustment::ChromaticAberration => {
                chromatic(centre, ChromaticKind::Perspective, a, [0.0; 2], 0.0, 0.0)
            }
            SwipeAdjustment::Halftone => Filter::Halftone { pitch: halftone_pitch(a), kind: 0 },
            SwipeAdjustment::Bloom => bloom(a, 1.0, BLOOM_SIZE, BLOOM_BURN),
            SwipeAdjustment::DeepGlow => Filter::DeepGlow {
                radius: 1.0 + a * 6.0,
                exposure: 0.5 + a * 2.5,
                threshold: 0.55,
                soft_knee: 0.35,
                falloff: 1.2,
                aspect_ratio: 1.0,
                chromatic_aberration: 0.005,
                core_tint: [1.0, 1.0, 1.0],
                core_mix: 0.0,
                outer_tint: [1.0, 1.0, 1.0],
                outer_mix: 0.0,
                highlight_desaturation: 0.25,
                aces_tonemap: true,
                blend_mode: 0,
            },
        };
        st.adjust(filter);
        self.shared.frame(st);
    }

    /// A motion blur along the drag from its start to window point offset (`dx`, `dy`): longer the
    /// further the drag goes. Returns the amount (0..1).
    pub fn adjust_motion(&self, dx: f32, dy: f32) -> f32 {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let points = Vec2::new(dx, dy) * (1.0 / st.display_scale.max(1e-6));
        let amount = (points.length() / MOTION_DRAG_PT).clamp(0.0, 1.0);
        // the drag's direction on the canvas, through the view's turn
        let turn = st.view.map_or(0.0, |v| v.to_screen().rotation());
        let angle = dy.atan2(dx) - turn;
        let length = amount * MOTION_LENGTH_PX;
        if length.is_finite() {
            st.adjust(Filter::Motion { along: [length * angle.cos(), length * angle.sin()] });
            self.shared.frame(st);
        }
        amount
    }

    /// Curves: the points (x, y pairs in 0..1) of the curve for all three channels and of the red,
    /// green and blue curves; each runs through its points as a smooth spline.
    pub fn adjust_curves(&self, all: Vec<f32>, red: Vec<f32>, green: Vec<f32>, blue: Vec<f32>) {
        let points = |v: &[f32]| v.as_chunks::<2>().0.iter().map(|&[x, y]| (x, y)).collect::<Vec<_>>();
        let [a, r, g, b] = [&all, &red, &green, &blue].map(|v| tone::curve_table(&points(v)));
        let entries: Vec<u8> = r.iter().zip(&g).zip(&b).zip(&a).flat_map(|(((&r, &g), &b), &a)| [r, g, b, a]).collect();
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if let Some(edit) = st.live_adj.as_mut() {
            edit.table = Some(entries.clone());
        }
        if let (Some(canvas), Some(gpu)) = (st.canvas.as_mut(), st.gpu.as_ref()) {
            canvas.set_table(gpu, &entries);
        }
        st.adjust(Filter::Curves);
        self.shared.frame(st);
    }

    /// The curve through `points` (x, y pairs in 0..1) as 256 heights (0..1), for drawing.
    pub fn curve_shape(&self, points: Vec<f32>) -> Vec<f32> {
        let pts: Vec<(f32, f32)> = points.as_chunks::<2>().0.iter().map(|&[x, y]| (x, y)).collect();
        tone::curve_table(&pts).iter().map(|&v| f32::from(v) / 255.0).collect()
    }

    /// Noise of `kind`, `amount` (0..1) of it, with its sliders (0..1); each channel its own when
    /// `multi`; added to the colour, or else mixed in.
    #[allow(clippy::too_many_arguments)]
    pub fn adjust_noise(
        &self,
        kind: NoiseKind,
        amount: f32,
        scale: f32,
        octaves: f32,
        turbulence: f32,
        multi: bool,
        added: bool,
    ) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(noise(unit(amount), kind, unit(scale), unit(octaves), unit(turbulence), multi, added));
        self.shared.frame(st);
    }

    /// Bloom, `amount` (0..1) of it, with its transition, size and burn sliders (0..1).
    pub fn adjust_bloom(&self, amount: f32, transition: f32, size: f32, burn: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(bloom(unit(amount), unit(transition), unit(size), unit(burn)));
        self.shared.frame(st);
    }

    /// A halftone of `kind`, its cells growing with `amount` (0..1).
    pub fn adjust_halftone(&self, kind: HalftoneKind, amount: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Halftone { pitch: halftone_pitch(unit(amount)), kind: kind as u32 });
        self.shared.frame(st);
    }

    /// Chromatic aberration of `kind`: perspective by `amount` (0..1) from the middle; displace by
    /// the drag (`dx`, `dy`, window pixels). `a` and `b` are its two sliders (0..1): perspective's
    /// transition and fall off, displace's blur and transparency.
    pub fn adjust_chromatic(&self, kind: ChromaticKind, amount: f32, dx: f32, dy: f32, a: f32, b: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let centre = [st.doc.width() as f32 / 2.0, st.doc.height() as f32 / 2.0];
        // the drag on the canvas, through the view's scale and turn
        let offset = st
            .view
            .and_then(|v| v.to_screen().inverse())
            .map(|inv| inv.apply(Vec2::new(dx, dy)) - inv.apply(Vec2::new(0.0, 0.0)))
            .filter(|o| o.is_finite())
            .map_or([0.0; 2], |o| [o.x, o.y]);
        st.adjust(chromatic(centre, kind, unit(amount), offset, unit(a), unit(b)));
        self.shared.frame(st);
    }

    /// A glitch of `kind`, `amount` (0..1) of it. `values` are the kind's own sliders: artifact and
    /// signal amount and block size, wave amplitude and frequency (each 0..1), diverge the red,
    /// green and blue shifts (−1..1); `zoom` (0..1) scales the pattern.
    pub fn adjust_glitch(&self, kind: GlitchKind, amount: f32, values: Vec<f32>, zoom: f32) {
        let finite = |v: f32, lo: f32| if v.is_finite() { v.clamp(lo, 1.0) } else { 0.0 };
        let lo = if kind == GlitchKind::Diverge { -1.0 } else { 0.0 };
        let v = |k: usize| finite(values.get(k).copied().unwrap_or(0.0), lo);
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        // the same pattern for the whole adjustment, another for the next
        let seed = (st.revision % 97) as f32 * 0.731;
        st.adjust(Filter::Glitch {
            kind: kind as u32,
            amount: finite(amount, 0.0),
            values: [v(0), v(1), v(2)],
            zoom: finite(zoom, 0.0),
            seed,
        });
        self.shared.frame(st);
    }

    /// Colour balance: for the shadows, midtones and highlights, how far each of red (against
    /// cyan), green (against magenta) and blue (against yellow) moves, each −1..1.
    pub fn adjust_color_balance(&self, shadows: Vec<f32>, midtones: Vec<f32>, highlights: Vec<f32>) {
        let three = |v: &[f32]| -> [f32; 3] {
            std::array::from_fn(|i| v.get(i).copied().filter(|x| x.is_finite()).unwrap_or(0.0).clamp(-1.0, 1.0))
        };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::ColorBalance {
            shadows: three(&shadows),
            midtones: three(&midtones),
            highlights: three(&highlights),
        });
        self.shared.frame(st);
    }

    /// A gradient map: the gradient through `stops` (position and red, green, blue, all 0..1, four
    /// numbers a stop) by brightness, `amount` (0..1) of the way.
    pub fn adjust_gradient_map(&self, stops: Vec<f32>, amount: f32) {
        let stops: Vec<(f32, [f32; 3])> = stops.as_chunks::<4>().0.iter().map(|&[p, r, g, b]| (p, [r, g, b])).collect();
        let table = tone::gradient_table(&stops);
        let entries: Vec<u8> = table.iter().flat_map(|&[r, g, b]| [r, g, b, 255]).collect();
        let a = if amount.is_finite() { amount.clamp(0.0, 1.0) } else { 1.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if let Some(edit) = st.live_adj.as_mut() {
            edit.table = Some(entries.clone());
        }
        if let (Some(canvas), Some(gpu)) = (st.canvas.as_mut(), st.gpu.as_ref()) {
            canvas.set_table(gpu, &entries);
        }
        st.adjust(Filter::GradientMap { amount: a });
        self.shared.frame(st);
    }

    /// Starts liquifying what is chosen: the current layer, or with several chosen or a group
    /// current, every layer chosen or in a chosen group, pushed the same way; false when there is
    /// none that can change. An adjustment already open is kept first.
    pub fn liquify_begin(&self) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.finish_stroke();
        st.settle();
        let layers = st.edited_layers();
        let Some((&first, _)) = layers.split_first() else { return false };
        let alpha_locked = layers.len() == 1 && st.doc.layer(first).is_some_and(|l| l.alpha_lock);
        // each layer's mask is pushed along with it
        let along: Vec<LayerId> =
            layers.iter().skip(1).copied().chain(layers.iter().filter_map(|&id| st.doc.mask_of(id))).collect();
        let along_kept = along.clone();
        let Some(canvas) = st.canvas.as_mut() else { return false };
        canvas.mark_steps();
        canvas.set_filter_keeps_alpha(alpha_locked);
        canvas.begin_transform(first);
        for id in along {
            canvas.transform_also(id);
        }
        canvas.begin_liquify();
        st.adjusting = true;
        st.last_filter = None;
        st.liquify = LiquifyRun::default();
        st.liquify_steps = crate::liquify_steps::Steps::new(layers.iter().copied().take(1).chain(along_kept).collect());
        st.liquify_kept = None;
        st.adjust(Filter::Liquify { amount: 1.0 });
        self.shared.frame(st);
        true
    }

    /// The liquify brush along window points `points` (x, y, pressure 0..1, milliseconds since the
    /// last, each), a pen's if `pen`; `start` begins a new stroke. What was turned down by the
    /// amount stays as it is, and the stroke works at full strength on top of it.
    pub fn liquify_stroke(&self, points: Vec<f32>, start: bool, pen: bool, brush: LiquifyBrush) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(view) = st.view else { return };
        if start {
            st.liquify_stroke_begins(brush.kind);
            st.liquify.begin();
            if let (Some(Filter::Liquify { amount }), Some(canvas)) = (st.last_filter, st.canvas.as_mut())
                && amount < 1.0
            {
                canvas.liquify_scale(amount);
                st.adjust(Filter::Liquify { amount: 1.0 });
            }
        }
        let mut stroke = Vec::with_capacity(points.len() / 4);
        for &[x, y, force, ms] in points.as_chunks::<4>().0 {
            let Some(at) = view.screen_to_canvas(Vec2::new(x, y)).filter(|p| p.is_finite()) else { continue };
            let force = if pen && force.is_finite() {
                st.input.pressure_curve.eval(force.clamp(0.0, 1.0)).clamp(0.0, 1.0)
            } else {
                1.0
            };
            stroke.push(Point { at, force, seconds: if ms.is_finite() { ms.max(0.0) / 1000.0 } else { 0.0 } });
        }
        let steps = st.liquify.along(&stroke, pen, brush);
        self.shared.lay_liquify(st, steps);
    }

    /// The liquify brush held still at window point (`x`, `y`) works on, from `from` to `to`
    /// seconds of being held. False if `brush` does nothing held.
    pub fn liquify_held(&self, x: f32, y: f32, from: f32, to: f32, brush: LiquifyBrush) -> bool {
        if !liquify::timed(brush.kind) {
            return false;
        }
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(view) = st.view else { return true };
        let Some(at) = view.screen_to_canvas(Vec2::new(x, y)).filter(|p| p.is_finite()) else { return true };
        let steps = st.liquify.held(at, to - from, brush);
        self.shared.lay_liquify(st, steps);
        true
    }

    /// The pen's barrel rolled `turn` radians with the liquify brush at window point (`x`, `y`): a
    /// twirl turns as far with it, right or left as the barrel went. False if `brush` isn't a twirl.
    pub fn liquify_rolled(&self, x: f32, y: f32, turn: f32, mut brush: LiquifyBrush) -> bool {
        if !matches!(brush.kind, LiquifyKind::TwirlRight | LiquifyKind::TwirlLeft) {
            return false;
        }
        brush.kind = if turn > 0.0 { LiquifyKind::TwirlRight } else { LiquifyKind::TwirlLeft };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(view) = st.view else { return true };
        let Some(at) = view.screen_to_canvas(Vec2::new(x, y)).filter(|p| p.is_finite()) else { return true };
        let steps = st.liquify.rolled(at, turn.abs(), brush);
        self.shared.lay_liquify(st, steps);
        true
    }

    /// The liquify brush lifts: it carries on as it was going, for as long as `momentum` (0..1)
    /// lets it. True if something goes on, which needs [`CanvasSession::liquify_tick`].
    pub fn liquify_lift(&self, momentum: f32, brush: LiquifyBrush) -> bool {
        let momentum = if momentum.is_finite() { momentum.clamp(0.0, 1.0) } else { 0.0 };
        let mut guard = self.shared.lock();
        guard.liquify.lift(momentum, brush);
        guard.liquify.going()
    }

    /// `seconds` go by for what is going on by itself. True if it is still going.
    pub fn liquify_tick(&self, seconds: f32, brush: LiquifyBrush) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let steps = st.liquify.tick(seconds.clamp(0.0, 0.1), brush);
        self.shared.lay_liquify(st, steps);
        st.liquify.going()
    }

    /// How much of the liquify shows (0..1): the adjust slider. A drag of it is one undo step,
    /// ended by [`CanvasSession::adjustment_liquify_amount_end`] (or by whatever is done next).
    pub fn liquify_amount(&self, amount: f32) {
        let a = if amount.is_finite() { amount.clamp(0.0, 1.0) } else { 1.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.liquify_adjusts();
        st.adjust(Filter::Liquify { amount: a });
        self.shared.frame(st);
    }

    /// Everything liquified goes back to where it was: an undo step of its own.
    pub fn liquify_reset(&self) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.liquify_resets();
        st.liquify = LiquifyRun::default();
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.liquify_clear();
        }
        st.adjust(Filter::Liquify { amount: 1.0 });
        st.close_liquify_step();
        self.shared.frame(st);
    }

    /// Ends the adjustment: `commit` keeps it as one undo step, otherwise the layer goes back.
    pub fn adjust_end(&self, commit: bool) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        // a filter layer's settings: kept as a step, or put back
        if let Some(edit) = st.filters.layer.as_ref() {
            let (layer, added) = (edit.layer, edit.added);
            st.end_layer_edit(commit);
            self.shared.frame(st);
            drop(guard);
            // Cancel in the settings a filter layer opened with as it was added: it goes again,
            // its adding undone and nothing left to redo, as if it was never added
            if added && !commit {
                self.take_back_added(layer);
            }
            return;
        }
        if st.adjusting {
            st.end_adjustment(commit);
            st.flush();
            st.revision += 1;
            self.shared.frame(st);
        }
    }

    /// From now on the adjustment shows only where it is painted on with the paint brush.
    pub fn adjust_pencil(&self) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if !st.adjusting || st.pencil {
            return;
        }
        st.pencil = true;
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.begin_pencil();
            if let Some(filter) = st.last_filter {
                canvas.set_filter(filter);
            }
        }
        self.shared.frame(st);
    }

    /// Whether leaving an adjustment makes the steps made in it one undo step (on at first).
    pub fn set_simplified_undos(&self, on: bool) {
        self.shared.lock().simplified_undos = on;
    }

    /// Starts cloning the current layer: painting copies from the source (see
    /// [`Self::clone_source`]); false when the layer cannot take it.
    pub fn clone_begin(&self) -> bool {
        if !self.adjust_begin() {
            return false;
        }
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.pencil = true;
        st.cloning = true;
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.begin_pencil();
        }
        st.adjust(Filter::Clone { offset: [0.0, 0.0] });
        self.shared.frame(st);
        true
    }

    /// The clone source moved to window point (`x`, `y`): the next stroke copies from there.
    pub fn clone_source(&self, x: f32, y: f32) {
        let mut st = self.shared.lock();
        if let Some(p) = st.view.and_then(|v| v.screen_to_canvas(Vec2::new(x, y))).filter(|p| p.is_finite()) {
            st.clone_source = Some(p);
            st.clone_offset = None;
        }
    }

    /// While `original`, the layer shows as it was before the adjustment; then the adjustment again.
    pub fn adjust_preview(&self, original: bool) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if let Some(edit) = st.live_adj.as_mut() {
            if original && !edit.preview_hidden {
                edit.preview_backup = st.doc.layer(edit.layer).and_then(|l| l.adjustment_data.clone());
                if let Some(layer) = st.doc.layer_mut(edit.layer) {
                    layer.adjustment_data = edit.before_data.clone();
                }
                edit.preview_hidden = true;
                if let Some(canvas) = st.canvas.as_mut() {
                    canvas.settings_dragged(Some(edit.layer));
                }
                self.shared.frame(st);
            } else if !original && edit.preview_hidden {
                if let Some(layer) = st.doc.layer_mut(edit.layer) {
                    layer.adjustment_data = edit.preview_backup.take();
                }
                edit.preview_hidden = false;
                if let Some(canvas) = st.canvas.as_mut() {
                    canvas.settings_dragged(Some(edit.layer));
                }
                self.shared.frame(st);
            }
            return;
        }
        if !st.adjusting {
            return;
        }
        // back from it, a plugin's filter draws as it does on any change
        if !original && st.draw_filter() {
            self.shared.frame(st);
            return;
        }
        let filter = if original { Some(AS_IT_WAS) } else { st.last_filter };
        if let (Some(f), Some(canvas)) = (filter, st.canvas.as_mut()) {
            canvas.set_filter(f);
            self.shared.frame(st);
        }
    }

    pub fn is_adjusting(&self) -> bool {
        self.shared.lock().adjusting
    }
}

impl CanvasSession {
    /// Painting an adjustment on (not cloning, whose strokes are the canvas's steps): undo takes
    /// its last stroke back off its mask, redo paints the last taken back again, and it stays open;
    /// returns that step's name. None when it isn't painted on, or with no stroke to step and the
    /// adjustment painted nowhere: then the canvas's own step is taken, and painting on goes on
    /// after it (see `CanvasSession::edit`). Strokes still painted on whose steps the history let
    /// go stay as they are.
    pub(crate) fn step_painted_on(&self, undo: bool) -> Option<Option<String>> {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        if !(st.adjusting && st.pencil) || st.cloning {
            return None;
        }
        st.finish_stroke();
        let canvas = st.canvas.as_mut()?;
        let (back, ahead) = canvas.pencil_steps();
        let left = if undo { back } else { ahead };
        if left == 0 {
            return if canvas.pencil_bare() { None } else { Some(None) };
        }
        if undo {
            canvas.pencil_undo();
        } else {
            canvas.pencil_redo();
        }
        st.redraw_painted_on();
        st.flush();
        st.revision += 1;
        let name = st.canvas.as_deref().and_then(|c| c.pencil_step_name(!undo));
        self.shared.frame(st);
        Some(name)
    }

    /// Perspective blur of `kind`, `amount` (0..1) of it, from `origin` (canvas pixels; none for
    /// the canvas's middle); directional, towards `arrow` (a canvas angle, radians).
    pub(crate) fn adjust_perspective(&self, kind: PerspectiveKind, amount: f32, origin: Option<[f32; 2]>, arrow: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let middle = [st.doc.width() as f32 / 2.0, st.doc.height() as f32 / 2.0];
        let centre = origin.filter(|o| o.iter().all(|v| v.is_finite())).unwrap_or(middle);
        st.adjust(perspective(centre, kind, unit(amount), arrow));
        self.shared.frame(st);
    }

    pub fn adjust_threshold(&self, threshold: f32, blend_with_original: f32, color1: Vec<f32>, color2: Vec<f32>) {
        let mut c1 = [0.0; 3];
        if color1.len() >= 3 {
            c1.copy_from_slice(&color1[0..3]);
        }
        let mut c2 = [1.0; 3];
        if color2.len() >= 3 {
            c2.copy_from_slice(&color2[0..3]);
        }
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Threshold {
            threshold: unit(threshold),
            blend_with_original: unit(blend_with_original),
            color1: c1.map(unit),
            color2: c2.map(unit),
        });
        self.shared.frame(st);
    }

    pub fn adjust_fx(&self, kind: u32, params: Vec<f32>, blur_sigma: f32, colors: Vec<f32>) {
        let mut p = [0.0_f32; 8];
        for (i, dst) in p.iter_mut().enumerate() {
            *dst = params.get(i).copied().map(unit).unwrap_or(0.0);
        }
        let mut c = [[1.0_f32; 3]; 4];
        for slot in 0..4 {
            for ch in 0..3 {
                if let Some(&v) = colors.get(slot * 3 + ch) {
                    c[slot][ch] = unit(v);
                }
            }
        }
        let sigma = if blur_sigma.is_finite() { blur_sigma.clamp(0.0, 128.0) } else { 0.0 };
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        st.adjust(Filter::Fx { kind, params: p, blur_sigma: sigma, colors: c });
        self.shared.frame(st);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The Gaussian blur on the layer worked out as it runs, step by step: the layer made smaller
    /// by 32 × the amount rounded up (once that is past one), the taps one more than 63 × the
    /// amount's root, and their Gaussian a third of the taps times the share of the smaller layer
    /// the amount reaches (the part of a step it is into, the rest of that step at one less than
    /// the whole); in the smaller layer's texels, so as many canvas pixels each as it is smaller.
    fn as_run(a: f32) -> f32 {
        let taps = (a.sqrt() * 63.0).floor() + 1.0;
        let steps = a * 32.0;
        let smaller = steps.ceil();
        let into = steps - steps.trunc();
        let share = if smaller > 1.0 { into + (1.0 - into) * (1.0 - 1.0 / smaller) } else { into };
        let texel = if smaller > 1.0 { smaller } else { 1.0 };
        taps / 3.0 * share * texel
    }

    /// The Gaussian blur's sigma at each amount is the one its run on the layer makes, which is
    /// much narrower than the feather's at the first few percent and a little wider between whole
    /// steps; the amounts are those the swipe reaches, and its sigma is in canvas pixels, the same
    /// for any canvas, zoom or screen.
    #[test]
    fn the_gaussian_blur_is_as_wide_as_its_run_on_the_layer_makes_it() {
        let amounts = [
            0.0, 0.002, 0.005, 0.01, 0.02, 0.03, 0.031_25, 0.032, 0.04, 0.05, 0.062_5, 0.07, 0.08, 0.1, 0.15, 0.2,
            0.25, 0.3, 0.4, 0.5, 0.55, 0.6, 0.75, 0.9, 0.99, 1.0,
        ];
        println!("amount  feather(before)  now  as run  before/now");
        for a in amounts {
            let (before, now, run) = (feather_radius(a), gaussian_blur_sigma(a), as_run(a));
            println!("{a:6.4} {before:9.3} {now:9.3} {run:9.3} {:6.2}", before / now.max(1e-6));
            assert!((now - run).abs() <= 1e-4 * run.max(1.0), "{a}: {now} against {run}");
        }
        // known points: the most, a tenth, a hundredth, and a whole step (its smaller layer exact)
        for (a, sigma) in
            [(1.0, 64.0 / 3.0 * 31.0), (0.1, 20.0 / 3.0 * 3.2), (0.01, 7.0 / 3.0 * 0.32), (0.5, 15.0 * 15.0)]
        {
            assert!((gaussian_blur_sigma(a) - sigma).abs() < 1e-3, "{a}: {}", gaussian_blur_sigma(a));
        }
        // the first few percent blur much less than the feather did: a third at 1%
        assert!(gaussian_blur_sigma(0.01) * 3.0 < feather_radius(0.01) * 1.01);
        // nothing for nothing, and nothing for what isn't a number
        assert_eq!(gaussian_blur_sigma(0.0), 0.0);
        assert_eq!(gaussian_blur_sigma(f32::NAN), 0.0);
        assert_eq!(gaussian_blur_sigma(-1.0), 0.0);
        assert_eq!(gaussian_blur_sigma(2.0), gaussian_blur_sigma(1.0));
    }
}


pub(crate) struct LiveAdjEdit {
    pub layer: procraft_engine::document::LayerId,
    pub item_id: u64,
    pub before_doc: procraft_engine::document::Document,
    pub before_data: Option<String>,
    pub before_name: String,
    pub table: Option<Vec<u8>>,
    pub preview_hidden: bool,
    pub preview_backup: Option<String>,
}

fn filter_to_live(f: Filter) -> Option<procraft_engine::document::LiveFilter> {
    use procraft_engine::document::LiveFilter;
    Some(match f {
        Filter::Hsb { hue, saturation, brightness } => LiveFilter::Hsb { hue, saturation, brightness },
        Filter::BrightnessContrast { brightness, contrast } => LiveFilter::BrightnessContrast { brightness, contrast },
        Filter::BlackAndWhite { reds, yellows, greens, cyans, blues, magentas } => {
            LiveFilter::BlackAndWhite { reds, yellows, greens, cyans, blues, magentas }
        }
        Filter::ColorOffset { offset } => LiveFilter::ColorOffset { offset },
        Filter::Exposure { exposure, offset, gamma } => LiveFilter::Exposure { exposure, offset, gamma },
        Filter::Tritone { shadows, midtones, highlights } => LiveFilter::Tritone { shadows, midtones, highlights },
        Filter::Vibrance { amount } => LiveFilter::Vibrance { amount },
        Filter::ColorBalance { shadows, midtones, highlights } => LiveFilter::ColorBalance { shadows, midtones, highlights },
        Filter::Curves => LiveFilter::Curves,
        Filter::GradientMap { amount } => LiveFilter::GradientMap { amount },
        Filter::Blur { sigma } => LiveFilter::Blur { sigma },
        Filter::Sharpen { amount } => LiveFilter::Sharpen { amount },
        Filter::UnsharpMask { radius, amount, threshold } => LiveFilter::UnsharpMask { radius, amount, threshold },
        Filter::Noise { amount, frequency, octaves, turbulence, kind, multi, added } => {
            LiveFilter::Noise { amount, frequency, octaves, turbulence, kind, multi, added }
        }
        Filter::Motion { along } => LiveFilter::Motion { along },
        Filter::Zoom { centre, amount, toward } => LiveFilter::Zoom { centre, amount, toward },
        Filter::Chromatic { centre, amount, displace, offset, blur, falloff, transparency } => {
            LiveFilter::Chromatic { centre, amount, displace, offset, blur, falloff, transparency }
        }
        Filter::Halftone { pitch, kind } => LiveFilter::Halftone { pitch, kind },
        Filter::Bloom { sigma, amount, threshold, transition, burn } => {
            LiveFilter::Bloom { sigma, amount, threshold, transition, burn }
        }
        Filter::Glitch { kind, amount, values, zoom, seed } => LiveFilter::Glitch { kind, amount, values, zoom, seed },
        Filter::FastLensBlur { radius, blades, roundness, rotation, threshold, gain, ring } => {
            LiveFilter::FastLensBlur { radius, blades, roundness, rotation, threshold, gain, ring }
        }
        Filter::CameraLensBlur { radius, blades, roundness, gain } => {
            LiveFilter::CameraLensBlur { radius, blades, roundness, gain }
        }
        Filter::DropShadow { angle, distance, softness, opacity, color, shadow_only } => {
            LiveFilter::DropShadow { angle, distance, softness, opacity, color, shadow_only }
        }
        Filter::LongShadow { angle, distance, opacity, color, shadow_only } => {
            LiveFilter::LongShadow { angle, distance, opacity, color, shadow_only }
        }
        Filter::Repeater { copies, pos_x, pos_y, rot_x, rot_y, rot_z } => {
            LiveFilter::Repeater { copies, pos_x, pos_y, rot_x, rot_y, rot_z }
        }
        Filter::Threshold { threshold, blend_with_original, color1, color2 } => {
            LiveFilter::Threshold { threshold, blend_with_original, color1, color2 }
        }
        Filter::DeepGlow {
            radius, exposure, threshold, soft_knee, falloff, aspect_ratio, chromatic_aberration,
            core_tint, core_mix, outer_tint, outer_mix, highlight_desaturation, aces_tonemap, blend_mode,
        } => LiveFilter::DeepGlow {
            radius, exposure, threshold, soft_knee, falloff, aspect_ratio, chromatic_aberration,
            core_tint, core_mix, outer_tint, outer_mix, highlight_desaturation, aces_tonemap, blend_mode,
        },
        Filter::Fx { kind, params, blur_sigma, colors } => LiveFilter::Fx { kind, params, blur_sigma, colors },
        Filter::Liquify { .. } | Filter::Clone { .. } | Filter::PyramidBlur { .. } => return None,
    })
}


#[uniffi::export]
impl CanvasSession {
    /// Toggles visibility of one filter entry inside an adjustment layer stack (undoable).
    pub fn adjustment_toggle_item(&self, layer_id: u64, item_id: u64) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let lid = procraft_engine::document::LayerId(layer_id);
        if st.doc.is_locked(lid) {
            return false;
        }
        let before_doc = st.doc.clone();
        let changed = st.doc.layer_mut(lid).is_some_and(|l| {
            if l.kind == procraft_engine::document::LayerKind::Mask || l.filter.is_some() {
                return false;
            }
            let mut stack = l.live_adjustment_stack();
            if !stack.toggle(item_id) {
                return false;
            }
            l.adjustment_data = stack.to_json();
            true
        });
        if !changed {
            return false;
        }
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.name_next_step(crate::message!("adjustment layer"));
            canvas.record_document_dirty_of(before_doc, Some(lid));
        }
        st.revision += 1;
        self.shared.frame(st);
        true
    }

    /// Removes one filter entry from an adjustment layer stack (undoable).
    pub fn adjustment_remove_item(&self, layer_id: u64, item_id: u64) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let lid = procraft_engine::document::LayerId(layer_id);
        if st.doc.is_locked(lid) {
            return false;
        }
        let before_doc = st.doc.clone();
        let changed = st.doc.layer_mut(lid).is_some_and(|l| {
            if l.kind == procraft_engine::document::LayerKind::Mask || l.filter.is_some() {
                return false;
            }
            let mut stack = l.live_adjustment_stack();
            if !stack.remove(item_id) {
                return false;
            }
            l.adjustment_data = stack.to_json();
            true
        });
        if !changed {
            return false;
        }
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.name_next_step(crate::message!("adjustment layer"));
            canvas.record_document_dirty_of(before_doc, Some(lid));
        }
        st.revision += 1;
        self.shared.frame(st);
        true
    }

    /// Moves one filter entry up (`toward_top = true`, applied later) or down in the stack (undoable).
    pub fn adjustment_move_item(&self, layer_id: u64, item_id: u64, toward_top: bool) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let lid = procraft_engine::document::LayerId(layer_id);
        if st.doc.is_locked(lid) {
            return false;
        }
        let before_doc = st.doc.clone();
        let changed = st.doc.layer_mut(lid).is_some_and(|l| {
            if l.kind == procraft_engine::document::LayerKind::Mask || l.filter.is_some() {
                return false;
            }
            let mut stack = l.live_adjustment_stack();
            if !stack.move_item(item_id, toward_top) {
                return false;
            }
            l.adjustment_data = stack.to_json();
            true
        });
        if !changed {
            return false;
        }
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.name_next_step(crate::message!("adjustment layer"));
            canvas.record_document_dirty_of(before_doc, Some(lid));
        }
        st.revision += 1;
        self.shared.frame(st);
        true
    }
}
