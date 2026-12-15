fn pixel(colour: vec4<f32>, at: vec2<f32>) -> vec4<f32> {
    let size = canvas_size();

    // 1. Ukuran 1 kotak grid selalu persegi 1:1 (anti-gepeng/stretch)
    let min_side = min(size.x, size.y);
    let amount = max(v.grid_amount, 4.0);
    let cell_size = max(min_side / amount, 1.0);

    // 2. Cari koordinat pojok kiri-atas dari kotak grid saat ini
    let cell_index = floor(at / cell_size);
    let cell_origin = cell_index * cell_size;

    // 3. Pindai 7x7 titik di dalam kotak grid agar goresan sekecil apapun
    // yang menyentuh kotak ini langsung mengisi penuh 1 kotak grid!
    var best_sample = vec4<f32>(0.0, 0.0, 0.0, 0.0);
    for (var iy: i32 = 0; iy < 7; iy = iy + 1) {
        for (var ix: i32 = 0; ix < 7; ix = ix + 1) {
            let uv = (vec2<f32>(f32(ix), f32(iy)) + vec2<f32>(0.5, 0.5)) / 7.0;
            let sample_pos = cell_origin + uv * cell_size;
            let s = layer_at(sample_pos);
            if (s.a > best_sample.a) {
                best_sample = s;
            }
        }
    }

    // 4. Paksa menjadi 100% solid (tanpa fade/feather), tetap mendukung Layer Opacity
    let solid_alpha = step(0.1, best_sample.a);
    let base_pixel = vec4<f32>(best_sample.rgb, solid_alpha);

    // 5. Gambar garis Grid di atas kanvas sesuai slider Opacity & Thickness
    let local_pos = at - cell_origin;
    let dist_x = min(local_pos.x, cell_size - local_pos.x);
    let dist_y = min(local_pos.y, cell_size - local_pos.y);
    let dist_to_grid = min(dist_x, dist_y);

    let half_thickness = v.grid_thickness * 0.5;
    let on_grid_line = step(dist_to_grid, half_thickness);
    let grid_alpha = clamp(v.grid_opacity, 0.0, 1.0) * on_grid_line;

    let grid_rgb = vec3<f32>(0.5, 0.5, 0.5);
    let out_rgb = base_pixel.rgb + (grid_rgb - base_pixel.rgb) * grid_alpha;
    let out_a = max(base_pixel.a, grid_alpha);

    return vec4<f32>(out_rgb, out_a);
}