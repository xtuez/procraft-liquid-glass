// ============================================================================
// deep_glow.wgsl
// Physically-Based Multi-Octave Deep Glow untuk Procraft
// ============================================================================

struct EffectParams {
    p0: vec4<f32>,  p1: vec4<f32>,  p2: vec4<f32>,  p3: vec4<f32>,
    p4: vec4<f32>,  p5: vec4<f32>,  p6: vec4<f32>,  p7: vec4<f32>,
    p8: vec4<f32>,  p9: vec4<f32>,  p10: vec4<f32>, p11: vec4<f32>,
    p12: vec4<f32>, p13: vec4<f32>, p14: vec4<f32>, p15: vec4<f32>,
    u0: vec4<u32>,  u1: vec4<u32>,
};

@group(0) @binding(0) var src_tex: texture_2d<f32>;
@group(0) @binding(1) var dst_tex: texture_storage_2d<rgba32float, write>;
@group(0) @binding(2) var aux_tex: texture_2d<f32>;
@group(0) @binding(3) var lin_sampler: sampler;
@group(0) @binding(4) var rep_sampler: sampler;
@group(0) @binding(5) var<uniform> params: EffectParams;

fn luma(c: vec3<f32>) -> f32 {
    return dot(c, vec3<f32>(0.2126, 0.7152, 0.0722));
}

fn srgb_to_linear_channel(c: f32) -> f32 {
    let x = max(c, 0.0);
    return select(pow((x + 0.055) / 1.055, 2.4), x / 12.92, x <= 0.04045);
}

fn linear_to_srgb_channel(c: f32) -> f32 {
    let x = max(c, 0.0);
    return select(1.055 * pow(x, 1.0 / 2.4) - 0.055, x * 12.92, x <= 0.0031308);
}

fn srgb_to_linear(c: vec3<f32>) -> vec3<f32> {
    return vec3<f32>(
        srgb_to_linear_channel(c.r),
        srgb_to_linear_channel(c.g),
        srgb_to_linear_channel(c.b)
    );
}

fn linear_to_srgb(c: vec3<f32>) -> vec3<f32> {
    return vec3<f32>(
        linear_to_srgb_channel(c.r),
        linear_to_srgb_channel(c.g),
        linear_to_srgb_channel(c.b)
    );
}

fn aces_tonemap(x: vec3<f32>) -> vec3<f32> {
    let a = 2.51;
    let b = 0.03;
    let c = 2.43;
    let d = 0.59;
    let e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), vec3<f32>(0.0), vec3<f32>(1.0));
}

// Bilinear manual untuk tekstur Rgba32Float agar aman di seluruh GPU mobile (Adreno/Mali)
fn sample_linear(tex: texture_2d<f32>, uv: vec2<f32>) -> vec3<f32> {
    let dims = vec2<f32>(textureDimensions(tex));
    let max_i = vec2<i32>(dims) - vec2<i32>(1, 1);
    let pos = uv * dims - vec2<f32>(0.5, 0.5);
    let i = vec2<i32>(floor(pos));
    let f = fract(pos);

    let t00 = textureLoad(tex, clamp(i, vec2<i32>(0), max_i), 0).rgb;
    let t10 = textureLoad(tex, clamp(i + vec2<i32>(1, 0), vec2<i32>(0), max_i), 0).rgb;
    let t01 = textureLoad(tex, clamp(i + vec2<i32>(0, 1), vec2<i32>(0), max_i), 0).rgb;
    let t11 = textureLoad(tex, clamp(i + vec2<i32>(1, 1), vec2<i32>(0), max_i), 0).rgb;

    return mix(mix(t00, t10, f.x), mix(t01, t11, f.x), f.y);
}

// ----------------------------------------------------------------------------
// PASS 1: deep_glow_prefilter
// ----------------------------------------------------------------------------
@compute @workgroup_size(16, 16, 1)
fn deep_glow_prefilter(@builtin(global_invocation_id) gid: vec3<u32>) {
    let dims = textureDimensions(dst_tex);
    if (gid.x >= dims.x || gid.y >= dims.y) { return; }

    let c = vec2<i32>(gid.xy);
    let src = textureLoad(src_tex, c, 0);

    if (src.a <= 1e-5) {
        textureStore(dst_tex, c, vec4<f32>(0.0));
        return;
    }

    // src.rgb dari layer Procraft sudah premultiplied sRGB -> unpremultiply lalu ke Linear
    let straight_srgb = clamp(src.rgb / src.a, vec3<f32>(0.0), vec3<f32>(1.0));
    let rgb = srgb_to_linear(straight_srgb) * src.a;
    let lum = luma(rgb);

    // Konversi threshold sRGB ke ruang linear agar sesuai dengan ekspektasi slider UI
    let threshold = srgb_to_linear_channel(clamp(params.p0.x, 0.0, 2.0));
    let knee = threshold * clamp(params.p0.y, 0.0, 1.0) + 1e-5;

    var soft = clamp(lum - threshold + knee, 0.0, 2.0 * knee);
    soft = (soft * soft) / (4.0 * knee);

    let contribution = max(lum - threshold, soft);
    let weight = contribution / max(lum, 1e-5);

    var extracted = rgb * max(weight, 0.0);

    let ext_lum = luma(extracted);
    extracted = max(mix(vec3<f32>(ext_lum), extracted, params.p0.z), vec3<f32>(0.0));

    if (params.p0.w > 0.0) {
        extracted = mix(extracted, extracted * srgb_to_linear(params.p1.xyz), params.p0.w);
    }

    textureStore(dst_tex, c, vec4<f32>(extracted, contribution));
}

// ----------------------------------------------------------------------------
// PASS 2: deep_glow_downsample
// ----------------------------------------------------------------------------
@compute @workgroup_size(16, 16, 1)
fn deep_glow_downsample(@builtin(global_invocation_id) gid: vec3<u32>) {
    let dst_dims = textureDimensions(dst_tex);
    if (gid.x >= dst_dims.x || gid.y >= dst_dims.y) { return; }

    let src_dims = textureDimensions(src_tex);
    let uv = (vec2<f32>(gid.xy) + 0.5) / vec2<f32>(dst_dims);
    let aspect = vec2<f32>(max(params.p0.x, 0.1), max(params.p0.y, 0.1));
    let texel = (1.0 / vec2<f32>(src_dims)) * aspect;

    let x = texel.x;
    let y = texel.y;

    let a = sample_linear(src_tex, uv + vec2<f32>(-2.0 * x,  2.0 * y));
    let b = sample_linear(src_tex, uv + vec2<f32>( 0.0,      2.0 * y));
    let c = sample_linear(src_tex, uv + vec2<f32>( 2.0 * x,  2.0 * y));

    let d = sample_linear(src_tex, uv + vec2<f32>(-2.0 * x,  0.0));
    let e = sample_linear(src_tex, uv);
    let f = sample_linear(src_tex, uv + vec2<f32>( 2.0 * x,  0.0));

    let g = sample_linear(src_tex, uv + vec2<f32>(-2.0 * x, -2.0 * y));
    let h = sample_linear(src_tex, uv + vec2<f32>( 0.0,     -2.0 * y));
    let i = sample_linear(src_tex, uv + vec2<f32>( 2.0 * x, -2.0 * y));

    let j = sample_linear(src_tex, uv + vec2<f32>(-x,  y));
    let k = sample_linear(src_tex, uv + vec2<f32>( x,  y));
    let l = sample_linear(src_tex, uv + vec2<f32>(-x, -y));
    let m = sample_linear(src_tex, uv + vec2<f32>( x, -y));

    var downsample = vec3<f32>(0.0);

    if (params.u0.x == 1u) {
        let g0 = (j + k + l + m) * 0.25;
        let g1 = (a + b + d + e) * 0.25;
        let g2 = (b + c + e + f) * 0.25;
        let g3 = (d + e + g + h) * 0.25;
        let g4 = (e + f + h + i) * 0.25;

        let w0 = 0.5   / (1.0 + luma(g0));
        let w1 = 0.125 / (1.0 + luma(g1));
        let w2 = 0.125 / (1.0 + luma(g2));
        let w3 = 0.125 / (1.0 + luma(g3));
        let w4 = 0.125 / (1.0 + luma(g4));

        downsample = (g0 * w0 + g1 * w1 + g2 * w2 + g3 * w3 + g4 * w4) / max(w0 + w1 + w2 + w3 + w4, 1e-5);
    } else {
        downsample = e * 0.125;
        downsample = downsample + (a + c + g + i) * 0.03125;
        downsample = downsample + (b + d + f + h) * 0.0625;
        downsample = downsample + (j + k + l + m) * 0.125;
    }

    textureStore(dst_tex, vec2<i32>(gid.xy), vec4<f32>(max(downsample, vec3<f32>(0.0)), 1.0));
}

// ----------------------------------------------------------------------------
// PASS 3: deep_glow_upsample
// ----------------------------------------------------------------------------
@compute @workgroup_size(16, 16, 1)
fn deep_glow_upsample(@builtin(global_invocation_id) gid: vec3<u32>) {
    let dst_dims = textureDimensions(dst_tex);
    if (gid.x >= dst_dims.x || gid.y >= dst_dims.y) { return; }

    let src_dims = textureDimensions(src_tex);
    let uv = (vec2<f32>(gid.xy) + 0.5) / vec2<f32>(dst_dims);
    let texel = (1.0 / vec2<f32>(src_dims)) * max(params.p0.x, 0.1);

    let x = texel.x;
    let y = texel.y;

    let a = sample_linear(src_tex, uv + vec2<f32>(-x,  y));
    let b = sample_linear(src_tex, uv + vec2<f32>(0.0, y));
    let c = sample_linear(src_tex, uv + vec2<f32>( x,  y));

    let d = sample_linear(src_tex, uv + vec2<f32>(-x, 0.0));
    let e = sample_linear(src_tex, uv);
    let f = sample_linear(src_tex, uv + vec2<f32>( x, 0.0));

    let g = sample_linear(src_tex, uv + vec2<f32>(-x, -y));
    let h = sample_linear(src_tex, uv + vec2<f32>(0.0,-y));
    let i = sample_linear(src_tex, uv + vec2<f32>( x, -y));

    var upsampled = e * 4.0;
    upsampled = upsampled + (b + d + f + h) * 2.0;
    upsampled = upsampled + (a + c + g + i);
    upsampled = upsampled * (1.0 / 16.0);

    let base_mip = textureLoad(aux_tex, vec2<i32>(gid.xy), 0).rgb;
    let combined = base_mip * params.p0.y + upsampled * params.p0.z;

    textureStore(dst_tex, vec2<i32>(gid.xy), vec4<f32>(combined, 1.0));
}

// ----------------------------------------------------------------------------
// PASS 4: deep_glow_composite
// ----------------------------------------------------------------------------
@compute @workgroup_size(16, 16, 1)
fn deep_glow_composite(@builtin(global_invocation_id) gid: vec3<u32>) {
    let dims = textureDimensions(dst_tex);
    if (gid.x >= dims.x || gid.y >= dims.y) { return; }

    let coord = vec2<i32>(gid.xy);
    let uv = (vec2<f32>(gid.xy) + 0.5) / vec2<f32>(dims);
    let src = textureLoad(src_tex, coord, 0);

    let radial_dir = (uv - vec2<f32>(0.5, 0.5)) * params.p0.y;
    let glow_r = sample_linear(aux_tex, clamp(uv + radial_dir, vec2<f32>(0.0), vec2<f32>(1.0))).r;
    let glow_g = sample_linear(aux_tex, uv).g;
    let glow_b = sample_linear(aux_tex, clamp(uv - radial_dir, vec2<f32>(0.0), vec2<f32>(1.0))).b;

    var glow = vec3<f32>(glow_r, glow_g, glow_b) * max(params.p0.x, 0.0);

    if (params.p0.z > 0.0) {
        let g_lum = luma(glow);
        let tinted_halo = glow * srgb_to_linear(params.p1.xyz);
        let halo_mask = clamp(1.0 - smoothstep(0.4, 1.5, g_lum), 0.25, 1.0);
        glow = mix(glow, tinted_halo, params.p0.z * halo_mask);
    }

    if (params.p0.w > 0.0) {
        let g_lum = luma(glow);
        let rolloff = smoothstep(0.8, 3.0, g_lum) * params.p0.w;
        glow = mix(glow, vec3<f32>(g_lum), rolloff);
    }

    if (params.u0.y == 1u) {
        glow = aces_tonemap(glow);
    }

    // Kembalikan ke sRGB premultiplied sesuai LAYER_FORMAT (Rgba8Unorm)
    let glow_srgb = linear_to_srgb(glow);
    let glow_alpha = clamp(max(max(glow_srgb.r, glow_srgb.g), glow_srgb.b), 0.0, 1.0);

    var out_rgba = src;
    let mode = params.u0.x;

    if (mode == 2u) {
        // Glow Only (premultiplied sRGB)
        out_rgba = vec4<f32>(clamp(glow_srgb, vec3<f32>(0.0), vec3<f32>(1.0)), glow_alpha);
    } else if (mode == 1u) {
        // Screen Blend
        let clamped_glow = clamp(glow_srgb, vec3<f32>(0.0), vec3<f32>(1.0));
        let screened = 1.0 - (1.0 - src.rgb) * (1.0 - clamped_glow);
        let new_a = clamp(src.a + glow_alpha * (1.0 - src.a), 0.0, 1.0);
        out_rgba = vec4<f32>(screened, new_a);
    } else {
        // Add / Linear Dodge
        let added = clamp(src.rgb + glow_srgb, vec3<f32>(0.0), vec3<f32>(1.0));
        let new_a = clamp(src.a + glow_alpha * (1.0 - src.a), 0.0, 1.0);
        out_rgba = vec4<f32>(added, new_a);
    }

    textureStore(dst_tex, coord, out_rgba);
}