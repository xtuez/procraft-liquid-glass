use std::f32::consts::{FRAC_PI_2, PI, TAU};

use procraft_engine::geom::Vec2;
use procraft_engine::input::Sample;
use procraft_engine::stroke::StrokeBuilder;
use procraft_gpu::StrokeStyle;

use crate::{CanvasSession, PointerKind, State, ToolKind};

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum ShapeToolKind {
    Line,
    Rectangle,
    RoundedRectangle,
    Ellipse,
    Triangle,
    Polygon,
    Star,
    Trapezoid,
    Parallelogram,
    Diamond,
    Arrow,
}

#[derive(Clone, Copy, Debug, PartialEq, uniffi::Record)]
pub struct ShapeToolConfig {
    pub kind: ShapeToolKind,
    pub sides: u32,
    pub corner_radius: f32,
    pub inner_ratio: f32,
}

pub(crate) struct ShapeToolRun {
    pub config: ShapeToolConfig,
    pub start: Vec2,
    pub end: Vec2,
    pub pointer: PointerKind,
    pub style: StrokeStyle,
    pub brush: procraft_engine::brush::Brush,
    pub diameter: f32,
    pub seed: u32,
}

fn build_shape_outline(config: ShapeToolConfig, start: Vec2, end: Vec2) -> Vec<Vec2> {
    let min_x = start.x.min(end.x);
    let max_x = start.x.max(end.x);
    let min_y = start.y.min(end.y);
    let max_y = start.y.max(end.y);
    let w = (max_x - min_x).max(1.0);
    let h = (max_y - min_y).max(1.0);
    let cx = (min_x + max_x) * 0.5;
    let cy = (min_y + max_y) * 0.5;
    let rx = w * 0.5;
    let ry = h * 0.5;

    match config.kind {
        ShapeToolKind::Line => vec![start, end],
        ShapeToolKind::Rectangle => vec![
            Vec2::new(min_x, min_y),
            Vec2::new(max_x, min_y),
            Vec2::new(max_x, max_y),
            Vec2::new(min_x, max_y),
            Vec2::new(min_x, min_y),
        ],
        ShapeToolKind::RoundedRectangle => {
            let max_r = rx.min(ry);
            let r = (config.corner_radius.clamp(0.0, 1.0) * max_r).max(0.0);
            if r < 1.0 {
                return vec![
                    Vec2::new(min_x, min_y),
                    Vec2::new(max_x, min_y),
                    Vec2::new(max_x, max_y),
                    Vec2::new(min_x, max_y),
                    Vec2::new(min_x, min_y),
                ];
            }
            let steps = 12usize;
            let corners = [
                (Vec2::new(max_x - r, min_y + r), -FRAC_PI_2, 0.0),
                (Vec2::new(max_x - r, max_y - r), 0.0, FRAC_PI_2),
                (Vec2::new(min_x + r, max_y - r), FRAC_PI_2, PI),
                (Vec2::new(min_x + r, min_y + r), PI, PI + FRAC_PI_2),
            ];
            let mut pts = Vec::with_capacity(corners.len() * (steps + 1) + 1);
            for (c, a0, a1) in corners {
                for i in 0..=steps {
                    let a = a0 + (a1 - a0) * (i as f32 / steps as f32);
                    pts.push(Vec2::new(c.x + r * a.cos(), c.y + r * a.sin()));
                }
            }
            if let Some(&first) = pts.first() {
                pts.push(first);
            }
            pts
        }
        ShapeToolKind::Ellipse => {
            let steps = 96usize;
            (0..=steps)
                .map(|i| {
                    let a = TAU * (i as f32 / steps as f32);
                    Vec2::new(cx + rx * a.cos(), cy + ry * a.sin())
                })
                .collect()
        }
        ShapeToolKind::Triangle => vec![
            Vec2::new(cx, min_y),
            Vec2::new(max_x, max_y),
            Vec2::new(min_x, max_y),
            Vec2::new(cx, min_y),
        ],
        ShapeToolKind::Polygon => {
            let n = config.sides.clamp(3, 24) as usize;
            (0..=n)
                .map(|i| {
                    let a = -FRAC_PI_2 + TAU * (i as f32 / n as f32);
                    Vec2::new(cx + rx * a.cos(), cy + ry * a.sin())
                })
                .collect()
        }
        ShapeToolKind::Star => {
            let n = config.sides.clamp(3, 24) as usize;
            let inner = config.inner_ratio.clamp(0.15, 0.9);
            let total = n * 2;
            (0..=total)
                .map(|i| {
                    let a = -FRAC_PI_2 + TAU * (i as f32 / total as f32);
                    let scale = if i % 2 == 0 { 1.0 } else { inner };
                    Vec2::new(cx + rx * scale * a.cos(), cy + ry * scale * a.sin())
                })
                .collect()
        }
        ShapeToolKind::Trapezoid => {
            let inset = w * 0.2;
            vec![
                Vec2::new(min_x + inset, min_y),
                Vec2::new(max_x - inset, min_y),
                Vec2::new(max_x, max_y),
                Vec2::new(min_x, max_y),
                Vec2::new(min_x + inset, min_y),
            ]
        }
        ShapeToolKind::Parallelogram => {
            let skew = w * 0.22;
            vec![
                Vec2::new(min_x + skew, min_y),
                Vec2::new(max_x, min_y),
                Vec2::new(max_x - skew, max_y),
                Vec2::new(min_x, max_y),
                Vec2::new(min_x + skew, min_y),
            ]
        }
        ShapeToolKind::Diamond => vec![
            Vec2::new(cx, min_y),
            Vec2::new(max_x, cy),
            Vec2::new(cx, max_y),
            Vec2::new(min_x, cy),
            Vec2::new(cx, min_y),
        ],
        ShapeToolKind::Arrow => {
            let dir = end - start;
            let len = dir.length().max(1.0);
            let u = Vec2::new(dir.x / len, dir.y / len);
            let perp = Vec2::new(-u.y, u.x);
            let head_len = (len * 0.3).min(60.0);
            let head_w = head_len * 0.55;
            let base = end - u * head_len;
            vec![
                start,
                end,
                base + perp * head_w,
                end,
                base - perp * head_w,
            ]
        }
    }
}

fn resample_outline(outline: &[Vec2]) -> Vec<Sample> {
    let Some(&first) = outline.first() else { return Vec::new() };
    let mut out = vec![Sample::at(first, 1.0, 0.0)];
    let mut t = 0.0f64;
    let step_px = 2.0f32;
    for w in outline.windows(2) {
        let [a, b] = w else { continue };
        let dist = a.distance(*b);
        let n = (dist / step_px).ceil().max(1.0) as usize;
        for k in 1..=n {
            let part = k as f32 / n as f32;
            t += 2.0;
            out.push(Sample::at(a.lerp(*b, part), 1.0, t));
        }
    }
    out
}

impl State {
    pub(crate) fn redraw_shape_tool(&mut self) {
        let Some(run) = self.shape_tool_run.as_ref() else { return };
        let outline = build_shape_outline(run.config, run.start, run.end);
        let samples = resample_outline(&outline);
        let mut builder = StrokeBuilder::with_seed(run.brush.clone(), run.diameter, run.pointer.into(), run.seed)
            .scaled(self.brush_scale())
            .exact_path();
        builder.add(&samples);
        let stamps = builder.finish();
        let guide = self.doc.stroke_guide();
        if let Some(canvas) = self.canvas.as_mut() {
            canvas.replace_stamps(&crate::guide::mirrored(&guide, &stamps));
        }
    }
}

#[uniffi::export]
impl CanvasSession {
    pub fn shape_tool_begin(&self, config: ShapeToolConfig, x: f32, y: f32, pointer: PointerKind) -> bool {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(view) = st.view else { return false };
        let Some(start) = view.screen_to_canvas(Vec2::new(x, y)) else { return false };
        let current = st.doc.current();
        st.finish_stroke();
        st.settle();
        if st.doc.is_locked(current)
            || st.doc.unseen(current).is_some()
            || st
                .doc
                .layer(current)
                .is_none_or(|l| l.kind == procraft_engine::document::LayerKind::Group || l.text.is_some())
        {
            return false;
        }
        let (brush, style, base_diameter) = st.stroke_brush(ToolKind::Paint, current);
        let diameter = base_diameter * st.brush_scale();
        st.strokes = st.strokes.wrapping_add(1);
        let seed = st.strokes.wrapping_mul(0x9e37_79b9);
        let Some(canvas) = st.canvas.as_mut() else { return false };
        canvas.begin_stroke(current, style);
        st.shape_tool_run = Some(ShapeToolRun {
            config,
            start,
            end: start,
            pointer,
            style,
            brush,
            diameter,
            seed,
        });
        st.redraw_shape_tool();
        self.shared.frame(st);
        true
    }

    pub fn shape_tool_drag(&self, x: f32, y: f32) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(view) = st.view else { return };
        let Some(end) = view.screen_to_canvas(Vec2::new(x, y)) else { return };
        if let Some(run) = st.shape_tool_run.as_mut() {
            run.end = end;
        } else {
            return;
        }
        st.redraw_shape_tool();
        self.shared.frame(st);
    }

    pub fn shape_tool_end(&self, keep: bool) {
        let mut guard = self.shared.lock();
        let st = &mut *guard;
        let Some(run) = st.shape_tool_run.take() else { return };
        if let Some(canvas) = st.canvas.as_mut() {
            if keep && run.start.distance(run.end) >= 1.0 {
                canvas.name_next_step("Shape");
                canvas.end_stroke();
                st.revision += 1;
            } else {
                canvas.cancel_stroke();
            }
        }
        self.shared.frame(st);
    }
}
