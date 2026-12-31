// ============================================================================
// backdrop.wgsl — Pure Rust Liquid Glass (MasterKPG/rust-glass architecture)
// - 5-tap tent downsample mip-chain (zero exp(), single scene render)
// - Analytical rounded-rect SDF + normal (zero finite-difference calls)
// - Quarter-circle bevel refraction, RGB chromatic dispersion, tone + vibrance
// - Interior fast-path (skips bevel/dispersion/rim math inside panel body)
// ============================================================================

struct BackdropUniform {
    // fs_frost: [x0, y0, x1, y1] (target px)
    // fs_blur : [inv_src_w, inv_src_h, 0.0, 0.0]
    v0: vec4<f32>,
    // fs_frost: [corner_radius, target_w, target_h, is_light (0.0 = dark, 1.0 = light)]
    v1: vec4<f32>,
    // fs_frost: [alpha, scale_k, blur_lod, max_lod]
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

// 5-tap tent downsample filter (from rust-glass/src/gpu/blur.wgsl)
@fragment
fn fs_blur(in: FullVertOut) -> @location(0) vec4<f32> {
    let px = u.v0.xy;
    let lo = vec2<f32>(0.0);
    let hi = vec2<f32>(1.0);
    var c = textureSampleLevel(src_tex, src_smp, in.uv, 0.0) * 4.0;
    c = c + textureSampleLevel(src_tex, src_smp, clamp(in.uv + px * vec2<f32>(-1.0, -1.0), lo, hi), 0.0);
    c = c + textureSampleLevel(src_tex, src_smp, clamp(in.uv + px * vec2<f32>( 1.0, -1.0), lo, hi), 0.0);
    c = c + textureSampleLevel(src_tex, src_smp, clamp(in.uv + px * vec2<f32>(-1.0,  1.0), lo, hi), 0.0);
    c = c + textureSampleLevel(src_tex, src_smp, clamp(in.uv + px * vec2<f32>( 1.0,  1.0), lo, hi), 0.0);
    return c * 0.125;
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

// Analytical rounded-rectangle SDF + unit outward normal in 1 evaluation (zero pow / finite-diff)
fn sd_rrect_grad(p: vec2<f32>, half_sz: vec2<f32>, r_in: f32) -> vec3<f32> {
    let r = max(min(r_in, min(half_sz.x, half_sz.y)), 0.001);
    let s = select(vec2<f32>(-1.0), vec2<f32>(1.0), p >= vec2<f32>(0.0));
    let q = abs(p) - (half_sz - vec2<f32>(r));
    if (q.x > 0.0 && q.y > 0.0) {
        let l = max(length(q), 1e-5);
        return vec3<f32>(l - r, s * (q / l));
    }
    if (q.x > q.y) {
        return vec3<f32>(q.x - r, s.x, 0.0);
    }
    return vec3<f32>(q.y - r, 0.0, s.y);
}

// Quarter-circle bevel profile from rust-glass: 1 at rim, falling steeply to 0 inside
fn bevel_profile(t: f32) -> f32 {
    let u = 1.0 - clamp(t, 0.0, 1.0);
    return 1.0 - sqrt(max(1.0 - u * u, 0.0));
}

fn sample_mip(uv: vec2<f32>, lod: f32, max_lod: f32) -> vec3<f32> {
    let q = clamp(uv, vec2<f32>(0.0), vec2<f32>(1.0));
    let cl = clamp(lod, 0.0, max_lod);
    let l0 = floor(cl);
    let f = cl - l0;
    let a = textureSampleLevel(src_tex, src_smp, q, l0).rgb;
    if (f < 0.02 || l0 >= max_lod) {
        return a;
    }
    let b = textureSampleLevel(src_tex, src_smp, q, min(l0 + 1.0, max_lod)).rgb;
    return mix(a, b, f);
}

fn luma_rgb(c: vec3<f32>) -> f32 {
    return dot(c, vec3<f32>(0.299, 0.587, 0.114));
}

// Smooth brightness tone remap from rust-glass/src/gpu/glass.wgsl
fn tone_remap(l: f32, lo: f32, hi: f32) -> f32 {
    let range = max(hi - lo, 0.001);
    return lo + range * (l * (1.18 - 0.18 * l));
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
    let blur_lod = max(u.v2.z, 0.0);
    let max_lod = max(u.v2.w, 0.0);

    let center = 0.5 * (rect.xy + rect.zw);
    let half_size = max(0.5 * (rect.zw - rect.xy), vec2<f32>(1.0));
    let min_half = max(min(half_size.x, half_size.y), 1.0);
    let radius = clamp(u.v1.x, 0.0, min_half);

    let p = in.pixel_pos - center;
    let fg = sd_rrect_grad(p, half_size, radius);
    let d = fg.x;
    let n = fg.yz;

    // Anti-aliased coverage (rust-glass 0.72 px AA)
    let cov = smoothstep(0.72, -0.72, d) * alpha;
    if (cov <= 0.001) {
        discard;
    }

    let tex_px = max(vec2<f32>(textureDimensions(src_tex, 0)) * scale_k, vec2<f32>(1.0));
    let base_uv = in.pixel_pos / tex_px;
    let dpr = clamp(min(screen.x, screen.y) / 800.0, 1.0, 3.0);

    let depth = max(-d, 0.0);
    let bezel = max(min(15.5 * dpr, min_half * 0.72), 4.5 * dpr);

    // Thin clear glass (lower blur_lod) gets slightly stronger optical dispersion
    let clearness = 1.0 - smoothstep(1.2, 2.8, blur_lod);
    var glass_rgb: vec3<f32>;
    var highlight = 0.0;
    var dark_rim = 0.0;

    if (depth < bezel) {
        // Bevel optical refraction + RGB chromatic dispersion (rust-glass physics)
        let t = depth / bezel;
        let b = bevel_profile(t);
        let refract_px = min(22.0 * dpr, min_half * 0.90) * b;
        // Rim stays slightly clearer than frosted body
        let edge_lod = blur_lod * mix(0.50, 1.0, smoothstep(0.0, 1.0, t));

        let disp = (0.10 + 0.08 * clearness) * b;
        if (refract_px > 0.75) {
            let uv_r = base_uv - (n * refract_px * (1.0 + disp)) / tex_px;
            let uv_g = base_uv - (n * refract_px) / tex_px;
            let uv_b = base_uv - (n * refract_px * (1.0 - disp)) / tex_px;
            glass_rgb = vec3<f32>(
                sample_mip(uv_r, edge_lod, max_lod).r,
                sample_mip(uv_g, edge_lod, max_lod).g,
                sample_mip(uv_b, edge_lod, max_lod).b
            );
        } else {
            glass_rgb = sample_mip(base_uv - (n * refract_px) / tex_px, edge_lod, max_lod);
        }

        // Calm rust-glass rim: thin top/bottom catchlight (n.y^2) + subtle dark side definition (n.x^2)
        let rim_w = max(0.95 * dpr, 0.9);
        let rim_line = exp(-((depth / rim_w) * (depth / rim_w)));
        let level = n.y * n.y;
        let inner_halo = exp(-depth / max(2.4 * dpr, 1.0)) * 0.16;
        if (is_light) {
            highlight = level * (rim_line * 0.13 + inner_halo * 0.08);
        } else {
            highlight = (level * 0.82 + 0.18) * rim_line * 0.22 + level * inner_halo * 0.14;
        }

        let edge_sd = depth / max(0.75 * dpr, 0.9);
        dark_rim = exp(-(edge_sd * edge_sd)) * select(0.16, 0.18, is_light) * (0.28 + 0.72 * n.x * n.x);
    } else {
        // Interior fast-path: single mip-chain lookup, zero bevel/refraction/rim math
        glass_rgb = sample_mip(base_uv, blur_lod, max_lod);
    }

    // Rust-glass face tone + vibrance: preserves underlying color saturation while keeping UI legible
    let lum = luma_rgb(glass_rgb);
    let sat_boost = select(1.20, 1.15, is_light);
    let chroma = (glass_rgb - vec3<f32>(lum)) * sat_boost;
    let face_lo = select(0.06, 0.22, is_light);
    let face_hi = select(0.72, 0.94, is_light);
    glass_rgb = clamp(vec3<f32>(tone_remap(lum, face_lo, face_hi)) + chroma, vec3<f32>(0.0), vec3<f32>(1.0));

    // Subtle frosted tint (lighter on thin clear glass, slightly richer on frosted panels)
    let tint_rgb = select(vec3<f32>(0.08, 0.085, 0.105), vec3<f32>(0.955, 0.962, 0.976), is_light);
    let tint_amt = select(0.30, 0.36, is_light) * (1.0 - 0.28 * clearness);
    glass_rgb = mix(glass_rgb, tint_rgb, tint_amt);

    // Glare / deep contrast guard
    let post_l = luma_rgb(glass_rgb);
    if (!is_light) {
        let glare = smoothstep(0.62, 0.95, post_l);
        glass_rgb = mix(glass_rgb, tint_rgb, glare * 0.20);
    } else {
        let deep = 1.0 - smoothstep(0.08, 0.34, post_l);
        glass_rgb = mix(glass_rgb, tint_rgb, deep * 0.20);
    }

    glass_rgb = glass_rgb * (1.0 - dark_rim) + vec3<f32>(highlight);
    glass_rgb = clamp(glass_rgb, vec3<f32>(0.0), vec3<f32>(1.0));

    return vec4<f32>(glass_rgb * cov, cov);
}
