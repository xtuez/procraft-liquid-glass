// ============================================================================
// backdrop.wgsl
// Optimized Sleek Thin-Depth Liquid Glass:
// - Hardware bilinear-paired symmetric Gaussian blur (~4x fewer taps & exp())
// - Interior fast-path in fs_frost (skips bezel normal/refraction/rim math)
// ============================================================================

struct BackdropUniform {
    // fs_frost: [x0, y0, x1, y1] (target px)
    // fs_blur : [step_x, step_y, sigma, radius]
    v0: vec4<f32>,
    // fs_frost: [corner_radius, target_w, target_h, is_light (0.0 = dark, 1.0 = light)]
    v1: vec4<f32>,
    // fs_frost: [alpha, scale_k, origin_x, origin_y]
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

    var accum = textureSampleLevel(src_tex, src_smp, in.uv, 0.0);
    var w_sum = 1.0;

    // Pair adjacent taps using hardware linear filtering and exploit +/- symmetry
    for (var i: i32 = 1; i <= radius; i = i + 2) {
        let f1 = f32(i);
        let w1 = exp(-(f1 * f1) * inv_two_sig2);
        var w = w1;
        var off = f1;
        if (i + 1 <= radius) {
            let f2 = f32(i + 1);
            let w2 = exp(-(f2 * f2) * inv_two_sig2);
            w = w1 + w2;
            off = (f1 * w1 + f2 * w2) / max(w, 1e-6);
        }
        let delta = step_uv * off;
        let uv_pos = clamp(in.uv + delta, vec2<f32>(0.0), vec2<f32>(1.0));
        let uv_neg = clamp(in.uv - delta, vec2<f32>(0.0), vec2<f32>(1.0));
        accum = accum + (
            textureSampleLevel(src_tex, src_smp, uv_pos, 0.0) +
            textureSampleLevel(src_tex, src_smp, uv_neg, 0.0)
        ) * w;
        w_sum = w_sum + 2.0 * w;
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

fn liquid_normal(p: vec2<f32>, b: vec2<f32>, r: f32) -> vec2<f32> {
    let eps = 1.25;
    let dx = sd_rounded_box(p + vec2<f32>(eps, 0.0), b, r) - sd_rounded_box(p - vec2<f32>(eps, 0.0), b, r);
    let dy = sd_rounded_box(p + vec2<f32>(0.0, eps), b, r) - sd_rounded_box(p - vec2<f32>(0.0, eps), b, r);
    let g = vec2<f32>(dx, dy);
    let len = length(g);
    return select(vec2<f32>(0.0), g / len, len > 1e-4);
}

const KEY_DIR: vec2<f32> = vec2<f32>(-0.5523339, -0.8336229);
const BOUNCE_DIR: vec2<f32> = vec2<f32>(0.5523339, 0.8336229);

@fragment
fn fs_frost(in: FrostVertOut) -> @location(0) vec4<f32> {
    let rect = u.v0;
    let screen = max(u.v1.yz, vec2<f32>(1.0));
    let is_light = u.v1.w > 0.5;
    let alpha = clamp(u.v2.x, 0.0, 1.0);
    let scale_k = max(u.v2.y, 1.0);
    let origin = u.v2.zw;

    let center = 0.5 * (rect.xy + rect.zw);
    let half_size = max(0.5 * (rect.zw - rect.xy), vec2<f32>(1.0));
    let min_half = max(min(half_size.x, half_size.y), 1.0);
    let radius = clamp(u.v1.x, 0.0, min_half);

    let p = in.pixel_pos - center;
    let d = sd_rounded_box(p, half_size, radius);

    let coverage = (1.0 - smoothstep(-0.75, 0.75, d)) * alpha;
    if (coverage <= 0.001) {
        discard;
    }

    let tex_px = max(vec2<f32>(textureDimensions(src_tex)) * scale_k, vec2<f32>(1.0));
    let base_uv = (in.pixel_pos - origin) / tex_px;

    // Frosted Liquid Glass v3: wider 15.5 dp stretched edge refraction + frosted milky light tint
    let dpr = clamp(min(screen.x, screen.y) / 800.0, 1.0, 3.0);
    let bezel = max(min(15.5 * dpr, min_half * 0.72), 4.5 * dpr);
    let t = clamp(-d / bezel, 0.0, 1.0);
    let u_edge = 1.0 - t;

    var sample_uv = clamp(base_uv, vec2<f32>(0.0), vec2<f32>(1.0));
    var highlight = 0.0;

    if (u_edge > 0.001) {
        let n2d = liquid_normal(p, half_size, radius);
        let u2 = u_edge * u_edge;
        let u_curve = u_edge * sqrt(max(u_edge, 0.0));
        let bend = (u_curve * 1.15) / sqrt(max(1.0 - u2 * 0.94, 0.06));
        let refract_amp = min(22.5 * dpr, min_half * 0.92);
        let refract_px = refract_amp * clamp(bend, 0.0, 3.4);
        sample_uv = clamp(base_uv - (n2d * refract_px) / tex_px, vec2<f32>(0.0), vec2<f32>(1.0));

        // Crisp frosted bevel catchlight + wider luminous meniscus glow
        let rim_w = max(2.4 * dpr, 2.2);
        let rim_t = 1.0 - clamp(-d / rim_w, 0.0, 1.0);
        let crisp_rim = (rim_t * rim_t) * smoothstep(0.0, max(0.85 * dpr, 0.8), -d);
        let wide_sheen = (u2 * u_edge) * smoothstep(0.0, max(1.2 * dpr, 1.0), -d);

        let dk = max(dot(n2d, KEY_DIR), 0.0);
        let db = max(dot(n2d, BOUNCE_DIR), 0.0);
        let dir_spec = dk * dk * select(0.46, 0.44, is_light) + db * db * sqrt(max(db, 0.0)) * select(0.22, 0.22, is_light);
        let fresnel_ring = select(0.15, 0.24, is_light);
        highlight = (dir_spec + fresnel_ring) * crisp_rim + (dir_spec * 0.26 + select(0.032, 0.062, is_light)) * wide_sheen;
    }

    var glass_rgb = textureSampleLevel(src_tex, src_smp, sample_uv, 0.0).rgb;

    // Keep underlying colors vibrant as they diffuse through the frosted glass
    let luma = dot(glass_rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
    let sat_boost = select(1.22, 1.16, is_light);
    glass_rgb = clamp(mix(vec3<f32>(luma), glass_rgb, sat_boost), vec3<f32>(0.0), vec3<f32>(1.0));

    // Frosted slate-dark tint (dark) / richer frosted milky-white tint (light)
    let tint_rgb = select(vec3<f32>(0.08, 0.085, 0.105), vec3<f32>(0.965, 0.972, 0.985), is_light);
    let tint_amt = select(0.34, 0.44, is_light);
    glass_rgb = mix(glass_rgb, tint_rgb, tint_amt);

    // Readability & frost diffusion guard on high-contrast backgrounds
    let post_luma = dot(glass_rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
    if (!is_light) {
        let glare = smoothstep(0.62, 0.95, post_luma);
        glass_rgb = mix(glass_rgb, vec3<f32>(0.08, 0.085, 0.105), glare * 0.22);
    } else {
        let deep = 1.0 - smoothstep(0.08, 0.34, post_luma);
        glass_rgb = mix(glass_rgb, vec3<f32>(0.96, 0.97, 0.985), deep * 0.22);
    }

    glass_rgb = clamp(glass_rgb + vec3<f32>(highlight), vec3<f32>(0.0), vec3<f32>(1.0));

    return vec4<f32>(glass_rgb * coverage, coverage);
}
