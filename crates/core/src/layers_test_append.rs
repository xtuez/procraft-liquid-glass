    #[test]
    fn duplicate_layer_and_separate_parts_not_blank() {
        let s = CanvasSession::new(100, 100);
        let id = s.add_layer().unwrap();
        s.set_layer_name(id, "Imported");

        let mut pixels = vec![0u8; 100 * 100 * 4];
        for i in 0..100 * 100 {
            pixels[i * 4] = 255;
            pixels[i * 4 + 3] = 255;
        }

        {
            let mut guard = s.shared.lock();
            let st = &mut *guard;
            if let Some(canvas) = st.canvas.as_mut() {
                canvas.put_layer(procraft_engine::document::LayerId(id), pixels);
            }
        }

        // 1. Test duplicate
        let dup_id = s.duplicate_layer(id).expect("Duplicate failed");
        let dup_pixels = s.layer_pixels(dup_id).expect("No pixels for duplicate");
        assert!(dup_pixels.iter().any(|&x| x > 0), "Duplicated layer should not be blank");

        // 2. Test separate
        let num_parts = s.separate_layer_parts(id, 0.25, 16);
        assert!(num_parts > 0, "Should have created some parts");
        let mut found_non_empty = false;

        let all_layers = s.layer_ids();
        for l in all_layers {
            let name = s.layer_name(l).unwrap_or_default();
            if name.starts_with("Part ") {
                let p = s.layer_pixels(l).expect("No pixels for part");
                if p.iter().any(|&x| x > 0) {
                    found_non_empty = true;
                }
            }
        }
        assert!(found_non_empty, "Separated layers should not be blank");
    }
