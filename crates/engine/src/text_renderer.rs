use std::path::Path;
use std::sync::{Mutex, OnceLock};

use cosmic_text::{Align, Attrs, Buffer, Color, Family, FontSystem, Metrics, Shaping, Style, SwashCache, Weight, Wrap};

use crate::document::{TextAlign, TextLayerData};
use crate::geom::IRect;

pub struct TextRasterOutput {
    pub rect: IRect,
    /// Premultiplied RGBA8, ukuran rect.width() * rect.height() * 4
    pub rgba_premul: Vec<u8>,
}

pub struct ProcraftTextEngine {
    font_system: FontSystem,
    swash_cache: SwashCache,
    available_families: Vec<String>,
    system_fonts_loaded: bool,
    // Scratch buffers agar tidak realokasi besar tiap kali ukuran teks diubah
    alpha_scratch: Vec<f32>,
    dist_scratch: Vec<f32>,
}

static TEXT_ENGINE: OnceLock<Mutex<ProcraftTextEngine>> = OnceLock::new();

/// 1D Squared Euclidean Distance Transform (Felzenszwalb & Huttenlocher)
/// Safe 1D Euclidean Distance Transform (bebas integer underflow k == 0 dan bebas NaN)
fn edt_1d(f: &[f32], d: &mut [f32], v: &mut [usize], z: &mut [f32], n: usize) {
    if n == 0 {
        return;
    }
    let mut k: usize = 0;
    v[0] = 0;
    z[0] = f32::NEG_INFINITY;
    z[1] = f32::INFINITY;

    for q in 1..n {
        let fq = f[q];
        let q2 = (q * q) as f32;
        let mut s = ((fq + q2) - (f[v[k]] + (v[k] * v[k]) as f32)) / (2.0 * (q - v[k]) as f32);
        while k > 0 && s <= z[k] {
            k -= 1;
            s = ((fq + q2) - (f[v[k]] + (v[k] * v[k]) as f32)) / (2.0 * (q - v[k]) as f32);
        }
        k += 1;
        v[k] = q;
        z[k] = s;
        z[k + 1] = f32::INFINITY;
    }

    k = 0;
    for q in 0..n {
        while z[k + 1] < q as f32 {
            k += 1;
        }
        let dx = q as f32 - v[k] as f32;
        d[q] = (dx * dx + f[v[k]]).max(0.0);
    }
}

/// Menghitung jarak Euclidean (dalam piksel) dari setiap piksel ke tepi luar glyph
fn compute_outer_distance_into(glyph_alpha: &[f32], grid: &mut Vec<f32>, width: usize, height: usize) {
    const INF: f32 = 1e12;
    grid.clear();
    grid.resize(width * height, INF);

    // Inisialisasi jarak sub-piksel di tepi anti-aliased glyph
    for i in 0..glyph_alpha.len() {
        let a = glyph_alpha[i];
        if a >= 0.5 {
            grid[i] = 0.0;
        } else if a > 0.01 {
            let sub = 0.5 - a;
            grid[i] = sub * sub;
        }
    }

    let max_dim = width.max(height);
    let mut f = vec![0.0; max_dim];
    let mut d = vec![0.0; max_dim];
    let mut v = vec![0usize; max_dim];
    let mut z = vec![0.0; max_dim + 1];

    // Pass Kolom (Vertikal)
    for x in 0..width {
        for y in 0..height {
            f[y] = grid[y * width + x];
        }
        edt_1d(&f, &mut d, &mut v, &mut z, height);
        for y in 0..height {
            grid[y * width + x] = d[y];
        }
    }

    // Pass Baris (Horizontal)
    for y in 0..height {
        let row_offset = y * width;
        f[..width].copy_from_slice(&grid[row_offset..row_offset + width]);
        edt_1d(&f, &mut d, &mut v, &mut z, width);
        for x in 0..width {
            grid[row_offset + x] = d[x].sqrt();
        }
    }
}

impl ProcraftTextEngine {
    pub fn global() -> &'static Mutex<ProcraftTextEngine> {
        TEXT_ENGINE.get_or_init(|| {
            // Inisialisasi FontSystem minimal tanpa scan ratusan file /system/fonts di UI thread
            let db = cosmic_text::fontdb::Database::new();
            let font_system = FontSystem::new_with_locale_and_db("en-US".to_string(), db);

            let initial_families = vec![
                "sans-serif".to_string(),
                "serif".to_string(),
                "monospace".to_string(),
                "Roboto".to_string(),
                "Noto Sans".to_string(),
                "Noto Serif".to_string(),
            ];

            // Muat font sistem Android di background thread agar UI tidak pernah ANR
            std::thread::spawn(|| {
                let mut temp_db = cosmic_text::fontdb::Database::new();
                for dir in ["/system/fonts", "/product/fonts", "/system/ext/fonts"] {
                    let p = Path::new(dir);
                    if p.exists() {
                        temp_db.load_fonts_dir(p);
                    }
                }
                if let Some(engine_mutex) = TEXT_ENGINE.get() {
                    if let Ok(mut engine) = engine_mutex.lock() {
                        if !engine.system_fonts_loaded {
                            for dir in ["/system/fonts", "/product/fonts", "/system/ext/fonts"] {
                                let p = Path::new(dir);
                                if p.exists() {
                                    engine.font_system.db_mut().load_fonts_dir(p);
                                }
                            }
                            engine.rebuild_family_list();
                            engine.system_fonts_loaded = true;
                        }
                    }
                }
            });

            Mutex::new(ProcraftTextEngine {
                font_system,
                swash_cache: SwashCache::new(),
                available_families: initial_families,
                system_fonts_loaded: false,
                alpha_scratch: Vec::new(),
                dist_scratch: Vec::new(),
            })
        })
    }

    fn rebuild_family_list(&mut self) {
        let mut families = vec!["sans-serif".to_string(), "serif".to_string(), "monospace".to_string()];
        let mut sys_fams: Vec<String> =
            self.font_system.db().faces().filter_map(|f| f.families.first().map(|(name, _)| name.clone())).collect();
        sys_fams.sort();
        sys_fams.dedup();
        families.extend(sys_fams);
        families.dedup();
        self.available_families = families;
    }

    pub fn font_families(&self) -> &[String] {
        &self.available_families
    }

    /// Mengimpor file font kustom (.ttf / .otf) dari storage perangkat.
    pub fn cycle_font_family(&self, current: &str, step: isize) -> String {
        if self.available_families.is_empty() {
            return current.to_string();
        }
        let len = self.available_families.len() as isize;
        let idx = self
            .available_families
            .iter()
            .position(|f| f.eq_ignore_ascii_case(current))
            .map(|i| i as isize)
            .unwrap_or(0);
        let next = (idx + step).rem_euclid(len) as usize;
        self.available_families[next].clone()
    }

    pub fn load_font_bytes(&mut self, bytes: Vec<u8>) {
        self.font_system.db_mut().load_font_data(bytes);
        self.rebuild_family_list();
    }

    /// Merasterisasi TextLayerData menjadi buffer premultiplied RGBA8.
    /// `dpi`: DPI dokumen (default 72.0 atau 150.0 / 300.0; 1 pt = dpi / 72.0 px).
    pub fn rasterize(
        &mut self,
        data: &TextLayerData,
        canvas_width: u32,
        canvas_height: u32,
        dpi: f32,
    ) -> TextRasterOutput {
        let px_per_pt = dpi.max(72.0) / 72.0;
        let font_size_px = (data.font_size_pt.clamp(4.0, 512.0) * px_per_pt).max(4.0);
        let line_height_px = (font_size_px * data.line_height_mult.clamp(0.5, 4.0)).max(4.0);

        let fill_px = if data.fill_enabled { (data.fill_weight_pt.clamp(0.0, 24.0) * px_per_pt).max(0.0) } else { 0.0 };
        let stroke_px =
            if data.stroke_enabled { (data.stroke_width_pt.clamp(0.5, 64.0) * px_per_pt).max(0.5) } else { 0.0 };

        let metrics = Metrics::new(font_size_px, line_height_px);
        let mut buffer = Buffer::new(&mut self.font_system, metrics);

        let box_w = data.box_width.clamp(32.0, canvas_width.max(32) as f32);
        let box_h = canvas_height.max(32) as f32;

        buffer.set_size(&mut self.font_system, Some(box_w), Some(box_h));
        buffer.set_wrap(&mut self.font_system, Wrap::WordOrGlyph);

        let family = match data.font_family.as_str() {
            "" | "sans-serif" => Family::SansSerif,
            "serif" => Family::Serif,
            "monospace" => Family::Monospace,
            custom => Family::Name(custom),
        };

        let attrs = Attrs::new()
            .family(family)
            .weight(if data.bold { Weight::BOLD } else { Weight::NORMAL })
            .style(if data.italic { Style::Italic } else { Style::Normal });

        // cosmic-text 0.12 does not support letter_spacing directly on Attrs in this way
        // if data.letter_spacing.abs() > 1e-4 {
        //     attrs = attrs.letter_spacing(data.letter_spacing);
        // }

        let align = match data.align {
            TextAlign::Left => Align::Left,
            TextAlign::Center => Align::Center,
            TextAlign::Right => Align::Right,
            TextAlign::Justify => Align::Justified,
        };

        buffer.set_text(&mut self.font_system, &data.content, attrs, Shaping::Advanced);
        for line in buffer.lines.iter_mut() {
            line.set_align(Some(align));
        }
        buffer.shape_until_scroll(&mut self.font_system, false);

        let mut max_y = line_height_px;
        for run in buffer.layout_runs() {
            max_y = max_y.max(run.line_y + line_height_px * 0.45);
        }

        // Tambahkan padding cukup untuk ketebalan fill dan stroke luar agar tidak terpotong
        let pad = (font_size_px * 0.25 + fill_px + stroke_px + 4.0).ceil() as i32;
        let x0 = (data.position[0].floor() as i32 - pad).clamp(0, canvas_width as i32);
        let y0 = (data.position[1].floor() as i32 - pad).clamp(0, canvas_height as i32);
        let x1 = ((data.position[0] + box_w).ceil() as i32 + pad).clamp(x0, canvas_width as i32);
        let y1 = ((data.position[1] + max_y).ceil() as i32 + pad).clamp(y0, canvas_height as i32);

        let mut dirty = IRect::new(x0, y0, x1, y1);
        if let Some([ox0, oy0, ox1, oy1]) = data.last_rendered_rect {
            let old = IRect::new(ox0, oy0, ox1, oy1).intersect(IRect::from_size(canvas_width as _, canvas_height as _));
            if !old.is_empty() {
                dirty = dirty.union(old);
            }
        }

        let w = dirty.width() as usize;
        let h = dirty.height() as usize;
        if w == 0 || h == 0 {
            return TextRasterOutput { rect: IRect::EMPTY, rgba_premul: Vec::new() };
        }

        if !data.fill_enabled && !data.stroke_enabled {
            return TextRasterOutput { rect: dirty, rgba_premul: vec![0u8; w * h * 4] };
        }

        let pixel_count = w * h;
        self.alpha_scratch.clear();
        self.alpha_scratch.resize(pixel_count, 0.0);

        let offset_x = (data.position[0].round() as i32) - dirty.x0;
        let offset_y = (data.position[1].round() as i32) - dirty.y0;
        let mask_color = Color::rgba(255, 255, 255, 255);

        let alpha_buf = &mut self.alpha_scratch;
        buffer.draw(&mut self.font_system, &mut self.swash_cache, mask_color, |gx, gy, gw, gh, color| {
            let a = color.a() as f32 / 255.0;
            if a <= 0.0 {
                return;
            }
            for py in 0..gh as i32 {
                let dst_y = offset_y + gy + py;
                if dst_y < 0 || dst_y >= h as i32 {
                    continue;
                }
                for px in 0..gw as i32 {
                    let dst_x = offset_x + gx + px;
                    if dst_x < 0 || dst_x >= w as i32 {
                        continue;
                    }
                    let idx = dst_y as usize * w + dst_x as usize;
                    alpha_buf[idx] = 1.0 - (1.0 - alpha_buf[idx]) * (1.0 - a);
                }
            }
        });

        // Underline & Strikethrough
        if data.underline || data.strikethrough {
            let stroke_thick = (font_size_px * 0.065).round().max(1.0) as i32;
            for run in buffer.layout_runs() {
                let mut line_x0 = f32::MAX;
                let mut line_x1 = f32::MIN;
                for glyph in run.glyphs.iter() {
                    line_x0 = line_x0.min(glyph.x);
                    line_x1 = line_x1.max(glyph.x + glyph.w);
                }
                if line_x1 <= line_x0 {
                    continue;
                }
                let gx0 = (offset_x + line_x0.floor() as i32).clamp(0, w as i32);
                let gx1 = (offset_x + line_x1.ceil() as i32).clamp(0, w as i32);

                let mut mark_hline = |center_y: i32| {
                    let y_start = (center_y - stroke_thick / 2).clamp(0, h as i32);
                    let y_end = (y_start + stroke_thick).clamp(0, h as i32);
                    for py in y_start..y_end {
                        for px in gx0..gx1 {
                            alpha_buf[py as usize * w + px as usize] = 1.0;
                        }
                    }
                };

                if data.underline {
                    mark_hline(offset_y + (run.line_y + font_size_px * 0.14).round() as i32);
                }
                if data.strikethrough {
                    mark_hline(offset_y + (run.line_y - font_size_px * 0.30).round() as i32);
                }
            }
        }

        // Hitung Outer Distance jika butuh fill_px > 0 atau stroke
        let has_spread = fill_px > 0.0 || (data.stroke_enabled && stroke_px > 0.0);
        if has_spread {
            compute_outer_distance_into(&self.alpha_scratch, &mut self.dist_scratch, w, h);
        }

        let mut rgba = vec![0u8; pixel_count * 4];
        let [fr, fg, fb, fa] = data.color.map(|v| v.clamp(0.0, 1.0));
        let [sr, sg, sb, sa] = data.stroke_color.map(|v| v.clamp(0.0, 1.0));

        for i in 0..pixel_count {
            let base_cov = self.alpha_scratch[i];

            let fill_cov = if data.fill_enabled {
                if fill_px > 0.0 {
                    let d = self.dist_scratch[i];
                    (fill_px + 0.5 - d).clamp(0.0, 1.0)
                } else {
                    base_cov
                }
            } else {
                0.0
            };

            let fill_a = fill_cov * fa;

            let ring_a = if data.stroke_enabled && stroke_px > 0.0 {
                let d = if has_spread { self.dist_scratch[i] } else { 0.0 };
                let ring_cov = ((fill_px + stroke_px + 0.5 - d).clamp(0.0, 1.0) * (1.0 - fill_cov)).clamp(0.0, 1.0);
                ring_cov * sa
            } else {
                0.0
            };

            let out_a = fill_a + ring_a * (1.0 - fill_a);
            if out_a > 1e-5 {
                let out_r = fr * fill_a + sr * ring_a * (1.0 - fill_a);
                let out_g = fg * fill_a + sg * ring_a * (1.0 - fill_a);
                let out_b = fb * fill_a + sb * ring_a * (1.0 - fill_a);

                let px = i * 4;
                rgba[px] = (out_r.clamp(0.0, 1.0) * 255.0).round() as u8;
                rgba[px + 1] = (out_g.clamp(0.0, 1.0) * 255.0).round() as u8;
                rgba[px + 2] = (out_b.clamp(0.0, 1.0) * 255.0).round() as u8;
                rgba[px + 3] = (out_a.clamp(0.0, 1.0) * 255.0).round() as u8;
            }
        }

        TextRasterOutput { rect: dirty, rgba_premul: rgba }
    }
}
