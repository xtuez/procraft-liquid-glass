// ============================================================================
// backdrop.wgsl
// Strong Curved Liquid Glass Refraction (No RGB Split) + Theme Tint
// ============================================================================

struct BackdropUniform {
    // fs_frost: [x0, y0, x1, y1] (target px)
    // fs_blur : [step_x, step_y, sigma, radius]
    v0: vec4<f32>,
    // fs_frost: [corner_radius, target_w, target_h, is_light (0.0 = dark, 1.0 = light)]
    v1: vec4<f32>,
    // fs_frost: [alpha, 0, 0, 0]
    v2: vec4<f32>,
};

@group(0) @binding(0) var src_tex: texture_2d<f32>;
@group(0) @binding(1) var src_smp: sampler;
@group(1) @binding(0) var<uniform> u: BackdropUniform;

struct FullVertOut {
    @builtin(position) pos: vec4<f32>,
    @location(0) uv: vec2<f32>,
};

@vertex
fn vs_full(@builtin(vertex_index) vi: u32) -> FullVertOut {
    var out: FullVertOut;
    let uv = vec2<f32>(f32((vi << 1u) & 2u), f32(vi & 2u));
    out.pos = vec4<f32>(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0, 0.0, 1.0);
    out.uv = uv;
    return out;
}

@fragment
fn fs_blur(in: FullVertOut) -> @location(0) vec4<f32> {
    let step_uv = u.v0.xy;
    let sigma = max(u.v0.z, 0.5);
    let radius = i32(clamp(u.v0.w, 1.0, 32.0));
    let inv_two_sig2 = 1.0 / (2.0 * sigma * sigma);

    var accum = vec4<f32>(0.0);
    var w_sum = 0.0;
    for (var i: i32 = -radius; i <= radius; i = i + 1) {
        let fi = f32(i);
        let w = exp(-(fi * fi) * inv_two_sig2);
        let uv = clamp(in.uv + step_uv * fi, vec2<f32>(0.0), vec2<f32>(1.0));
        accum = accum + textureSampleLevel(src_tex, src_smp, uv, 0.0) * w;
        w_sum = w_sum + w;
    }
    return accum / max(w_sum, 1e-5);
}

struct FrostVertOut {
    @builtin(position) pos: vec4<f32>,
    @location(0) pixel_pos: vec2<f32>,
};

@vertex
fn vs_frost(@builtin(vertex_index) vi: u32) -> FrostVertOut {
    let rect = u.v0;
    let screen = max(u.v1.yz, vec2<f32>(1.0));
    let pad = 2.0;

    let x0 = rect.x - pad;
    let y0 = rect.y - pad;
    let x1 = rect.z + pad;
    let y1 = rect.w + pad;

    var p = vec2<f32>(x0, y0);
    switch (vi) {
        case 0u: { p = vec2<f32>(x0, y0); }
        case 1u: { p = vec2<f32>(x1, y0); }
        case 2u: { p = vec2<f32>(x0, y1); }
        case 3u: { p = vec2<f32>(x0, y1); }
        case 4u: { p = vec2<f32>(x1, y0); }
        default: { p = vec2<f32>(x1, y1); }
    }

    var out: FrostVertOut;
    out.pixel_pos = p;
    out.pos = vec4<f32>(
        (p.x / screen.x) * 2.0 - 1.0,
        1.0 - (p.y / screen.y) * 2.0,
        0.0,
        1.0
    );
    return out;
}

fn sd_rounded_box(p: vec2<f32>, b: vec2<f32>, r: f32) -> f32 {
    let q = abs(p) - b + vec2<f32>(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2<f32>(0.0))) - r;
}

// Normal permukaan 2D yang 100% kontinu (tanpa branch jump di sudut maupun sumbu tengah)
// sehingga refraction warp yang kuat tetap melengkung mulus seperti tetesan kaca cair
fn smooth_liquid_normal(p: vec2<f32>, b: vec2<f32>, r: f32) -> vec2<f32> {
    let q = abs(p) - b + vec2<f32>(r);
    let m = max(q.x, q.y);
    let softness = max(min(r * 0.45, 8.0), 2.5);
    let w = vec2<f32>(
        exp(clamp((q.x - m) / softness, -20.0, 0.0)),
        exp(clamp((q.y - m) / softness, -20.0, 0.0))
    );
    // Redam halus tepat di pusat sumbu (p == 0) agar tanda sign(p) tidak berbalik tajam
    let center_damp = tanh(abs(p) / 5.0);
    let dir = sign(p) * w * center_damp;
    let len = length(dir);
    return select(vec2<f32>(0.0), dir / len, len > 1e-4);
}

@fragment
fn fs_frost(in: FrostVertOut) -> @location(0) vec4<f32> {
    let rect = u.v0;
    let screen = max(u.v1.yz, vec2<f32>(1.0));
    let is_light = u.v1.w > 0.5;
    let alpha = clamp(u.v2.x, 0.0, 1.0);

    let center = 0.5 * (rect.xy + rect.zw);
    let half_size = max(0.5 * (rect.zw - rect.xy), vec2<f32>(1.0));
    let min_half = max(min(half_size.x, half_size.y), 1.0);
    let radius = clamp(u.v1.x, 0.0, min_half);

    let p = in.pixel_pos - center;
    let d = sd_rounded_box(p, half_size, radius);

    // Anti-aliasing tepi luar kapsul
    let coverage = (1.0 - smoothstep(-0.75, 0.75, d)) * alpha;
    if (coverage <= 0.001) {
        discard;
    }

    let base_uv = in.pixel_pos / screen;
    let n2d = smooth_liquid_normal(p, half_size, radius);

    // Profil lensa kubah melengkung (circular meniscus arc) dengan jangkauan lebar
    // t = 0 di tepi luar kaca, t = 1 di bagian dalam
    let lens_reach = clamp(min_half, 14.0, 44.0);
    let t = clamp(-d / lens_reach, 0.0, 1.0);
    let one_minus_t = 1.0 - t;
    // Kemiringan lensa cembung melingkar: melengkung sangat kuat di tepi & melandai ke 0 tanpa garis batas
    let arc_slope = one_minus_t / sqrt(max(1.0 - one_minus_t * one_minus_t, 0.06));
    let lens_bend = clamp(arc_slope * 0.42, 0.0, 1.85);

    // Amount refraction dibuat kuat agar garis di belakang kaca terlihat melengkung dramatis
    let refract_px = 54.0 * lens_bend;
    let dome_zoom = (p / half_size) * (-0.095 * (1.0 - t * t)) * min_half;
    let warp_vec = (n2d * refract_px - dome_zoom) / screen;

    // 1x sample tunggal tanpa chromatic aberration / RGB split
    let warped_uv = clamp(base_uv - warp_vec, vec2<f32>(0.0), vec2<f32>(1.0));
    var glass_rgb = textureSampleLevel(src_tex, src_smp, warped_uv, 0.0).rgb;

    // Semi-transparent Pure Black (Dark Mode) atau Pure White (Light Mode) tint
    let tint_color = select(vec3<f32>(0.0, 0.0, 0.0), vec3<f32>(1.0, 1.0, 1.0), is_light);
    let tint_alpha = select(0.36, 0.24, is_light);
    glass_rgb = mix(glass_rgb, tint_color, tint_alpha);

    // Kilau pantulan tepi (Specular Rim) tajam di bibir terluar kapsul
    let d_in = min(d, 0.0);
    let rim = exp(d_in / 1.6);
    let key_dir = normalize(vec2<f32>(-0.6, -0.8));
    let spec = pow(max(dot(n2d, key_dir), 0.0), 2.4) * 0.48 + 0.14;
    let rim_glint = spec * rim * select(0.85, 1.0, is_light);

    glass_rgb = clamp(glass_rgb + vec3<f32>(rim_glint), vec3<f32>(0.0), vec3<f32>(1.0));

    return vec4<f32>(glass_rgb * coverage, coverage);
}