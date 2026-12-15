use crate::CanvasSession;
use procraft_engine::parts_separation::{separate_parts, preview_parts_colors, PartsConfig};
use procraft_engine::geom::IRect;

#[derive(uniffi::Record)]
pub struct PartsPreview {
    pub x: i32,
    pub y: i32,
    pub width: u32,
    pub height: u32,
    pub image_width: u32,
    pub image_height: u32,
    pub part_count: u32,
    pub rgba: Vec<u8>,
}

#[uniffi::export]
impl CanvasSession {
    pub fn separate_layer_parts(&self, layer_id: u64, sensitivity: f32, inpaint_radius: u32) -> u32 {
        let target_id = procraft_engine::document::LayerId(layer_id);
        let (rgba, bounds) = {
            let mut guard = self.shared.lock();
            let st = &mut *guard;

            let Some(layer) = st.doc.layer(target_id) else { return 0; };
            if layer.locked || matches!(layer.kind, procraft_engine::document::LayerKind::Group | procraft_engine::document::LayerKind::Text(_)) {
                return 0;
            }

            let Some(bounds) = st.painted_box(target_id) else { return 0 };
            if bounds.is_empty() { return 0; }
            let Some(pixels) = st.layer_part(target_id, bounds) else { return 0 };
            (pixels, bounds)
        };

        let config = PartsConfig {
            sensitivity,
            inpaint_radius,
        };

        // Parts separation is run unlocked so UI doesn't hang
        let parts = separate_parts(&rgba, bounds.width(), bounds.height(), &config);

        let valid_parts: Vec<_> = parts.into_iter().filter(|p| !p.rgba.is_empty()).collect();
        if valid_parts.is_empty() {
            return 0;
        }

        let mut guard = self.shared.lock();
        let st = &mut *guard;

        // Verify layer still exists and size matches
        if st.doc.layer(target_id).is_none() {
            return 0; // Layer was deleted
        }

        let before = st.doc.clone();
        if let Some(canvas) = st.canvas.as_mut() {
            canvas.name_next_step("Parts Separation");
        }

        st.doc.set_visible(target_id, false);

        let created_count = valid_parts.len() as u32;
        let mut insert_above = target_id;

        let mut layers_to_write = Vec::new();

        for part in valid_parts.into_iter() {
            st.doc.set_current(insert_above);
            let new_id = st.doc.add_layer();
            st.doc.rename(new_id, &part.name);
            let x0 = part.bounds.x0 + bounds.x0;
            let y0 = part.bounds.y0 + bounds.y0;
            let part_bounds = IRect::new(x0, y0, x0 + part.bounds.width() as i32, y0 + part.bounds.height() as i32);
            layers_to_write.push((new_id, part_bounds, part.rgba));
            insert_above = new_id;
        }

        st.doc.set_current(insert_above);

        if let Some(canvas) = st.canvas.as_mut() {
            canvas.write_layer_parts_and_document(layers_to_write, before);
        }

        st.revision += 1;
        self.shared.frame(st);

        created_count
    }

    pub fn preview_layer_parts(&self, layer_id: u64, sensitivity: f32, inpaint_radius: u32) -> Option<PartsPreview> {
        let target_id = procraft_engine::document::LayerId(layer_id);

        let (rgba, bounds) = {
            let mut guard = self.shared.lock();
            let st = &mut *guard;

            // Try to use cache
            if let Some(cache) = &st.parts_preview_cache {
                if cache.0 == target_id {
                    (cache.1.clone(), cache.2)
                } else {
                    let Some(layer) = st.doc.layer(target_id) else { return None; };
                    if layer.locked || matches!(layer.kind, procraft_engine::document::LayerKind::Group | procraft_engine::document::LayerKind::Text(_)) {
                        return None;
                    }
                    let bounds = st.painted_box(target_id)?;
                    if bounds.is_empty() { return None; }
                    let pixels = st.layer_part(target_id, bounds)?;
                    st.parts_preview_cache = Some((target_id, pixels.clone(), bounds));
                    (pixels, bounds)
                }
            } else {
                let Some(layer) = st.doc.layer(target_id) else { return None; };
                if layer.locked || matches!(layer.kind, procraft_engine::document::LayerKind::Group | procraft_engine::document::LayerKind::Text(_)) {
                    return None;
                }
                let bounds = st.painted_box(target_id)?;
                if bounds.is_empty() { return None; }
                let pixels = st.layer_part(target_id, bounds)?;
                st.parts_preview_cache = Some((target_id, pixels.clone(), bounds));
                (pixels, bounds)
            }
        };

        let config = PartsConfig {
            sensitivity,
            inpaint_radius,
        };

        let (work_w, work_h, preview_rgba, part_count) = preview_parts_colors(&rgba, bounds.width(), bounds.height(), &config);
        if work_w == 0 || work_h == 0 || part_count == 0 {
            return None;
        }

        Some(PartsPreview {
            x: bounds.x0,
            y: bounds.y0,
            width: bounds.width(),
            height: bounds.height(),
            image_width: work_w,
            image_height: work_h,
            part_count,
            rgba: preview_rgba,
        })
    }

    pub fn clear_parts_preview_cache(&self) {
        let mut guard = self.shared.lock();
        guard.parts_preview_cache = None;
    }
}
