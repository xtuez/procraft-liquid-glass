// Adjustments: a layer redrawn from its copy through a filter, kept to the selection. The last
// pass of each mixes the filtered colour with the copy by how much the selection takes.
// Premultiplied throughout.

struct FilterUniform {
    // the filter's own values
    a: vec4<f32>,
    b: vec4<f32>,
    // (the target's width, height, 1 with a selection, 1 with the layer's alpha locked)
    size: vec4<f32>,
    c: vec4<f32>,
}

@group(0) @binding(0) var src: texture_2d<f32>;
@group(0) @binding(1) var smp: sampler;
@group(0) @binding(2) var chosen: texture_2d<f32>;
@group(1) @binding(0) var<uniform> fu: FilterUniform;
// the layer's copy, for the last pass's mix (bound to the copy itself when the source is the copy)
@group(2) @binding(0) var before: texture_2d<f32>;
// 256 entries: the red, green and blue curves and the curve for all three (curves), or a
// gradient by brightness (gradient map)
@group(2) @binding(1) var table: texture_2d<f32>;

@vertex
fn vs_filter(@builtin(vertex_index) vi: u32) -> @builtin(position) vec4<f32> {
    let uv = vec2<f32>(f32((vi << 1u) & 2u), f32(vi & 2u));
    return vec4<f32>(uv * 2.0 - 1.0, 0.0, 1.0);
}

// how much of target pixel i the filter takes: all, or what the selection (or the painted-on mask)
// takes
fn taken(i: vec2<i32>) -> f32 {
    if (fu.size.z > 0.5) {
        let dims = textureDimensions(chosen);
        if (dims.x == 1u && dims.y == 1u) {
            return textureLoad(chosen, vec2<i32>(0, 0), 0).r;
        }
        return textureLoad(chosen, i, 0).r;
    }
    return 1.0;
}

// the filtered colour on a pixel that held `was`: with the alpha locked, the pixel covered as much
// as it was (nothing filtered onto it: as it was)
fn on_alpha(was: vec4<f32>, filtered: vec4<f32>) -> vec4<f32> {
    if (fu.size.w < 0.5) {
        return filtered;
    }
    if (filtered.a < 1e-4) {
        return was;
    }
    return vec4<f32>(min(filtered.rgb * (was.a / filtered.a), vec3<f32>(was.a)), was.a);
}

// the filtered colour mixed with the copy by the selection
fn kept(i: vec2<i32>, filtered: vec4<f32>) -> vec4<f32> {
    let was = textureLoad(before, i, 0);
    return mix(was, on_alpha(was, filtered), taken(i));
}

// luma and the two chroma differences (Rec. 601)
fn to_yuv(c: vec3<f32>) -> vec3<f32> {
    let y = dot(c, vec3<f32>(0.299, 0.587, 0.114));
    return vec3<f32>(y, (c.b - y) * 0.565, (c.r - y) * 0.713);
}

fn from_yuv(c: vec3<f32>) -> vec3<f32> {
    let r = c.x + c.z / 0.713;
    let b = c.x + c.y / 0.565;
    let g = (c.x - 0.299 * r - 0.114 * b) / 0.587;
    return vec3<f32>(r, g, b);
}

// the chroma turned by a.x (radians) and scaled by a.y, a.z added to the luma
@fragment
fn fs_hsb(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let yuv = to_yuv(c.rgb / c.a);
    let cs = cos(fu.a.x);
    let sn = sin(fu.a.x);
    let uv = vec2<f32>(yuv.y * cs - yuv.z * sn, yuv.y * sn + yuv.z * cs) * fu.a.y;
    let rgb = clamp(from_yuv(vec3<f32>(yuv.x + fu.a.z, uv)), vec3<f32>(0.0), vec3<f32>(1.0));
    return kept(i, vec4<f32>(rgb * c.a, c.a));
}



// Tritone
@fragment
fn fs_tritone(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) { return kept(i, c); }
    let rgb = c.rgb / c.a;
    let l = dot(rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
    let out_rgb = select(mix(fu.b.xyz, fu.c.xyz, (l - 0.5) * 2.0), mix(fu.a.xyz, fu.b.xyz, l * 2.0), l < 0.5);
    return kept(i, vec4<f32>(out_rgb * c.a, c.a));
}

// Vibrance
@fragment
fn fs_vibrance(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) { return kept(i, c); }
    let rgb = c.rgb / c.a;
    let luma = dot(rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
    let max_c = max(max(rgb.r, rgb.g), rgb.b);
    let min_c = min(min(rgb.r, rgb.g), rgb.b);
    let sat = max_c - min_c;
    let skin_guard = 1.0 - clamp((rgb.r - rgb.g) * 2.0, 0.0, 0.7);
    let vib_boost = 1.0 + fu.a.x * (1.0 - sat) * skin_guard;
    let out_rgb = mix(vec3<f32>(luma), rgb, vib_boost);
    return kept(i, vec4<f32>(clamp(out_rgb, vec3<f32>(0.0), vec3<f32>(1.0)) * c.a, c.a));
}

// Unsharp Mask
// src is blurred, before is original
@fragment
fn fs_unsharp_mask(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let orig = textureLoad(before, i, 0);
    let blur = textureSampleLevel(src, smp, pos.xy / fu.size.xy, 0.0);
    if (orig.a <= 0.0) { return kept(i, orig); }
    let orig_rgb = orig.rgb / max(orig.a, 1e-5);
    let blur_rgb = blur.rgb / max(blur.a, 1e-5);
    let diff = orig_rgb - blur_rgb;
    let mask = step(vec3<f32>(fu.a.y), abs(diff));
    let out_rgb = max(orig_rgb + diff * fu.a.x * mask, vec3<f32>(0.0));
    return kept(i, vec4<f32>(out_rgb * orig.a, orig.a));
}


// Fast Lens Blur
const GOLDEN_ANGLE: f32 = 2.39996323; // PI * (3.0 - sqrt(5.0))

fn interleaved_gradient_noise(pixel: vec2<f32>) -> f32 {
    let magic = vec3<f32>(0.06711056, 0.00583715, 52.9829189);
    return fract(magic.z * fract(dot(pixel, magic.xy)));
}

fn apply_specular_threshold(rgb: vec3<f32>, threshold: f32, gain: f32, sat_boost: f32) -> vec3<f32> {
    let lum = dot(rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
    if (lum <= 1e-5 || gain <= 0.0) { return rgb; }
    let knee = max(threshold * 0.2, 1e-4);
    let soft = clamp((lum - threshold + knee) / (2.0 * knee), 0.0, 1.0);
    let excess = max(lum - threshold, 0.0) + (soft * soft * knee * 0.5);
    if (excess <= 0.0) { return rgb; }
    let sat_factor = smoothstep(threshold - knee, threshold + knee, lum);
    let saturated = mix(vec3<f32>(lum), rgb, mix(1.0, sat_boost, sat_factor));
    let energy_mult = 1.0 + (excess / lum) * gain;
    return saturated * energy_mult;
}

fn eval_iris_radius(theta: f32, blades: f32, roundness: f32) -> f32 {
    if (blades < 3.0 || roundness >= 0.999) { return 1.0; }
    let sector = 6.28318530718 / blades;
    let half_sector = sector * 0.5;
    let local_angle = (theta - sector * floor(theta / sector)) - half_sector;
    let poly_r = cos(half_sector) / max(cos(local_angle), 0.1);
    return mix(poly_r, 1.0, clamp(roundness, 0.0, 1.0));
}

@fragment
fn fs_fast_lens_blur(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let center = textureLoad(src, i, 0);
    if (center.a <= 0.0) { return kept(i, center); }
    let dims = vec2<i32>(textureDimensions(src));

    let radius = max(fu.a.x, 0.0);
    if (radius < 0.5) { return kept(i, center); }

    let blades = fu.a.y;
    let roundness = fu.a.z;
    let rot = fu.a.w;
    let thresh = fu.b.x;
    let gain = max(fu.b.y, 0.0);
    let sat_boost = max(fu.b.z, 0.0);
    let ring_amt = clamp(fu.b.w, 0.0, 1.0);
    let aspect = 1.0; // Assume 1:1 for fast blur in standard canvas

    let samples = 64;
    let inv_samples = 1.0 / f32(samples);
    let jitter = interleaved_gradient_noise(pos.xy) * 6.28318530718;
    let fdims = vec2<f32>(dims);
    let texel_scale = vec2<f32>(radius * aspect, radius) / fdims;
    let uv = pos.xy / fdims;

    var accum_rgb = vec3<f32>(0.0);
    var accum_a = 0.0;
    var w_total = 0.0;

    for (var k: i32 = 0; k < samples; k = k + 1) {
        let fi = f32(k);
        let r_norm = sqrt((fi + 0.5) * inv_samples);
        let theta = fi * GOLDEN_ANGLE + jitter;

        let iris_r = eval_iris_radius(theta, blades, roundness);
        let final_r = r_norm * iris_r;
        let dir = vec2<f32>(cos(theta + rot), sin(theta + rot));
        let sample_uv = clamp(uv + dir * final_r * texel_scale, vec2<f32>(0.0), vec2<f32>(1.0));
        let s = textureSampleLevel(src, smp, sample_uv, 0.0);

        let w_ring = mix(1.0, 0.25 + 1.75 * (r_norm * r_norm * r_norm), ring_amt);
        if (s.a > 0.0) {
            let s_rgb = s.rgb / max(s.a, 1e-5);
            let boosted_rgb = apply_specular_threshold(s_rgb, thresh, gain, sat_boost);
            accum_rgb += boosted_rgb * s.a * w_ring;
            accum_a += s.a * w_ring;
            w_total += w_ring;
        } else {
            w_total += w_ring;
        }
    }

    let inv_w = 1.0 / max(w_total, 1e-6);
    return kept(i, vec4<f32>(accum_rgb * inv_w, accum_a * inv_w));
}

// Camera Lens Blur
@fragment
fn fs_camera_lens_blur(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let center = textureLoad(src, i, 0);
    if (center.a <= 0.0) { return kept(i, center); }
    let dims = vec2<i32>(textureDimensions(src));

    let radius = fu.a.x;
    if (radius < 0.5) { return kept(i, center); }

    let blades = max(fu.a.y, 3.0);
    let roundness = clamp(fu.a.z, 0.0, 1.0) * radius * 0.5;
    let gain_val = max(fu.a.w, 1.0);

    let r_int = i32(ceil(radius));
    var accum = vec4<f32>(0.0);
    var w_sum = 0.0;

    let an = 3.14159265 / blades;
    let acs = vec2<f32>(cos(an), sin(an));

    for (var dy: i32 = -r_int; dy <= r_int; dy = dy + 1) {
        for (var dx: i32 = -r_int; dx <= r_int; dx = dx + 1) {
            let p = vec2<f32>(f32(dx), f32(dy));

            let bn = (atan2(p.x, p.y) - 2.0 * an * floor(atan2(p.x, p.y) / (2.0 * an))) - an;
            var q = length(p) * vec2<f32>(cos(bn), abs(sin(bn)));
            q = q - radius * (1.0 - clamp(fu.a.z, 0.0, 1.0) * 0.35) * acs;
            q = q + acs * clamp(-dot(q, acs), 0.0, radius * acs.y / acs.y);
            let d = (length(q) * sign(q.x)) - roundness;

            if (d <= 0.5) {
                let w = smoothstep(0.5, -0.5, d);
                let samp_c = clamp(i + vec2<i32>(dx, dy), vec2<i32>(0), dims - vec2<i32>(1));
                let s = textureLoad(src, samp_c, 0);
                if (s.a > 0.0) {
                    let s_rgb = s.rgb / s.a;
                    let pre_s = vec4<f32>(pow(s_rgb, vec3<f32>(gain_val)), s.a);
                    accum += pre_s * w;
                    w_sum += w;
                }
            }
        }
    }

    var out_c = accum / max(w_sum, 1e-6);
    out_c = vec4<f32>(pow(out_c.rgb, vec3<f32>(1.0 / gain_val)) * out_c.a, out_c.a);

    return kept(i, out_c);
}

// Black & White
@fragment
fn fs_black_and_white(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) { return kept(i, c); }
    let rgb = c.rgb / c.a;

    let min_c = min(min(rgb.r, rgb.g), rgb.b);
    let max_c = max(max(rgb.r, rgb.g), rgb.b);
    let mid_c = (rgb.r + rgb.g + rgb.b) - max_c - min_c;

    var primary_w = 0.0;
    var secondary_w = 0.0;

    if (max_c == rgb.r) {
        primary_w = fu.a.x; // Reds
        secondary_w = select(fu.b.z, fu.b.x, rgb.g >= rgb.b); // Magentas vs Yellows
    } else if (max_c == rgb.g) {
        primary_w = fu.a.y; // Greens
        secondary_w = select(fu.b.y, fu.b.x, rgb.r >= rgb.b); // Cyans vs Yellows
    } else {
        primary_w = fu.a.z; // Blues
        secondary_w = select(fu.b.y, fu.b.z, rgb.r >= rgb.g); // Cyans vs Magentas
    }

    let gray = clamp(min_c + (mid_c - min_c) * secondary_w + (max_c - mid_c) * primary_w, 0.0, 1.0);
    return kept(i, vec4<f32>(vec3<f32>(gray) * c.a, c.a));
}

// Color Offset
@fragment
fn fs_color_offset(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) { return kept(i, c); }
    let rgb = c.rgb / c.a;
    let out_rgb = fract(rgb + fu.a.xyz);
    return kept(i, vec4<f32>(out_rgb * c.a, c.a));
}

// Exposure
@fragment
fn fs_exposure(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) { return kept(i, c); }
    let rgb = c.rgb / c.a;
    let mult = exp2(fu.a.x);
    let lin = max(rgb * mult + vec3<f32>(fu.a.y), vec3<f32>(0.0));
    let out_rgb = pow(lin, vec3<f32>(1.0 / max(fu.a.z, 0.01)));
    return kept(i, vec4<f32>(out_rgb * c.a, c.a));
}

// Brightness & Contrast
// a.x: brightness (-1..1), a.y: contrast (0..4, default 1)
@fragment
fn fs_brightness_contrast(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let rgb = c.rgb / c.a;
    let out_rgb = clamp((rgb - 0.5) * fu.a.y + 0.5 + fu.a.x, vec3<f32>(0.0), vec3<f32>(1.0));
    return kept(i, vec4<f32>(out_rgb * c.a, c.a));
}

// half the size: each target pixel the mean of the 2 × 2 under it
@fragment
fn fs_down(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let uv = pos.xy / fu.size.xy;
    return textureSampleLevel(src, smp, uv, 0.0);
}

// a Gaussian along a.xy (one pixel), sigma a.z, out to a.w pixels either side
@fragment
fn fs_blur(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims = vec2<i32>(textureDimensions(src));
    let step_x = i32(round(fu.a.x));
    let step_y = i32(round(fu.a.y));
    let step = vec2<i32>(step_x, step_y);
    let sigma = max(fu.a.z, 0.01);
    let reach = i32(fu.a.w);
    var sum = vec4<f32>(0.0);
    var total = 0.0;
    for (var k = -reach; k <= reach; k++) {
        let w = exp(-f32(k * k) / (2.0 * sigma * sigma));
        let j = clamp(i + step * k, vec2<i32>(0), dims - 1);
        sum += textureLoad(src, j, 0) * w;
        total += w;
    }
    return sum / total;
}

// back to full size from the small blurred texture, kept to the selection
@fragment
fn fs_up(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let uv = pos.xy / fu.size.xy;
    return kept(i, textureSampleLevel(src, smp, uv, 0.0));
}

@fragment
fn fs_copy_unfiltered(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    return kept(i, textureLoad(src, i, 0));
}

// copy pixel i moved by o, held at the edges
fn near(i: vec2<i32>, o: vec2<i32>) -> vec4<f32> {
    let dims = vec2<i32>(textureDimensions(src));
    return textureLoad(src, clamp(i + o, vec2<i32>(0), dims - 1), 0);
}

// a premultiplied colour kept valid
fn valid(c: vec4<f32>) -> vec4<f32> {
    let a = clamp(c.a, 0.0, 1.0);
    return vec4<f32>(clamp(c.rgb, vec3<f32>(0.0), vec3<f32>(a)), a);
}

// a Laplacian sharpen: the pixel pushed away from its four neighbours by a.x
@fragment
fn fs_sharpen(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let s = fu.a.x;
    let around = near(i, vec2<i32>(1, 0)) + near(i, vec2<i32>(-1, 0)) + near(i, vec2<i32>(0, 1)) + near(i, vec2<i32>(0, -1));
    return kept(i, valid((1.0 + 4.0 * s) * textureLoad(src, i, 0) - s * around));
}

// a pseudo-random gradient direction for lattice point p (whole numbers), varied by seed: from an
// integer hash (PCG2D, after Jarzynski and Olano 2020), so every GPU gives the same noise (a hash
// from the sine of large numbers comes out differently on some, Adreno's among them)
fn gradient(p: vec2<f32>, seed: f32) -> vec2<f32> {
    let s = u32(seed);
    var v = bitcast<vec2<u32>>(vec2<i32>(p)) + vec2<u32>(s * 0x9E3779B9u, s * 0x85EBCA6Bu);
    v = v * 1664525u + 1013904223u;
    v.x += v.y * 1664525u;
    v.y += v.x * 1664525u;
    v = v ^ (v >> vec2<u32>(16u));
    v.x += v.y * 1664525u;
    v.y += v.x * 1664525u;
    v = v ^ (v >> vec2<u32>(16u));
    let t = f32(v.x >> 8u) * (6.2831853 / 16777216.0);
    return vec2<f32>(cos(t), sin(t));
}

// smooth gradient noise at p, about -0.7..0.7
fn lattice_noise(p: vec2<f32>, seed: f32) -> f32 {
    let i = floor(p);
    let f = p - i;
    let u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    let a = dot(gradient(i, seed), f);
    let b = dot(gradient(i + vec2<f32>(1.0, 0.0), seed), f - vec2<f32>(1.0, 0.0));
    let c = dot(gradient(i + vec2<f32>(0.0, 1.0), seed), f - vec2<f32>(0.0, 1.0));
    let d = dot(gradient(i + vec2<f32>(1.0, 1.0), seed), f - vec2<f32>(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

// one octave of noise of the kind b.x (clouds signed, billows and ridges 0..1)
fn shaped_noise(p: vec2<f32>, seed: f32) -> f32 {
    let n = lattice_noise(p, seed);
    if (fu.b.x > 1.5) {
        let r = 1.0 - abs(n) * 1.4;
        return r * r;
    }
    if (fu.b.x > 0.5) {
        return abs(n) * 1.4;
    }
    return n;
}

// fractal noise at p (in units of its coarsest lumps) for channel seed s: a.z octaves, each twice
// as fine as the one before and half as strong
fn fractal(p: vec2<f32>, s: f32) -> f32 {
    var total = 0.0;
    var weight = 1.0;
    var sum = 0.0;
    var at = p;
    let octaves = i32(fu.a.z);
    for (var o = 0; o < octaves; o++) {
        total += shaped_noise(at, f32(o) + s) * weight;
        sum += weight;
        weight *= 0.5;
        at *= 2.0;
    }
    return total / max(sum, 1e-4);
}

// fractal noise over the colour: a.x amount (three times the slider), a.y frequency per pixel, a.w
// turbulence (how far a noise of its own, twice as fine, moves where each pixel's noise is read
// from, in lumps); b.x the kind, b.y 1 for each channel its own, b.z 1 to add it (else mixed in).
// The noise starts from the canvas's corner, where it is still: at the largest scales the whole
// canvas lies within a small share of one lump, so the swirl and the other two channels read
// noises of their own well away from there (else they would be still all over it too).
@fragment
fn fs_noise(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    let one = fractal(pos.xy / fu.size.x, 0.0);
    var n = vec3<f32>(one);
    if (fu.b.y > 0.5) {
        n = vec3<f32>(one, fractal(pos.xy / fu.size.x, 17.0), fractal(pos.xy / fu.size.x, 31.0));
    }
    // billows and ridges are 0..1: centred, so adding them both lightens and darkens
    if (fu.b.x > 0.5) {
        n = (n - 0.5) * 1.4;
    }
    if (fu.b.z > 0.5) {
        // added: this noise's spread at 0.6 of the amount is as strong as it should be
        return kept(i, valid(vec4<f32>(c.rgb + n * (fu.a.x * 0.6) * c.a, c.a)));
    }
    // mixed in: all of it by a third of the slider (amount 1); the rest of the slider makes the
    // noise stronger, up to eleven times at its full
    let strength = 1.0 + 5.0 * max(fu.a.x - 1.0, 0.0);
    let grey = clamp(n * (0.5 * strength) + 0.5, vec3<f32>(0.0), vec3<f32>(1.0));
    return kept(i, valid(vec4<f32>(mix(c.rgb, grey * c.a, clamp(fu.a.x, 0.0, 1.0)), c.a)));
}

// samples along a line from the pixel: a.xy the line (pixels), a.z how many, a.w 1 to centre it
@fragment
fn fs_streak(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let count = max(i32(fu.a.z), 1);
    let start = select(vec2<f32>(0.0), -0.5 * fu.a.xy, fu.a.w > 0.5);
    var sum = vec4<f32>(0.0);
    for (var k = 0; k < count; k++) {
        let t = (f32(k) + 0.5) / f32(count);
        let p = pos.xy + start + fu.a.xy * t;
        sum += textureSampleLevel(src, smp, p / fu.size.xy, 0.0);
    }
    return kept(i, sum / f32(count));
}

// each pixel streaked towards (b.xy, pixels) by a.x of the way there; with an arrow (b.zw, a unit
// vector) only on its side: all of it straight along the arrow, falling off evenly with the turn of
// the pixel's way from the centre, none from square to it on
@fragment
fn fs_zoom(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    var share = fu.a.x;
    let away = pos.xy - fu.b.xy;
    if (dot(fu.b.zw, fu.b.zw) > 0.0 && dot(away, away) > 0.0) {
        let turn = acos(clamp(dot(normalize(away), normalize(fu.b.zw)), -1.0, 1.0));
        share *= max(1.0 - turn / 1.5707964, 0.0);
    }
    let towards = -away * share;
    let count = clamp(i32(length(towards)), 1, 96);
    var sum = vec4<f32>(0.0);
    for (var k = 0; k < count; k++) {
        let t = (f32(k) + 0.5) / f32(count);
        sum += textureSampleLevel(src, smp, (pos.xy + towards * t) / fu.size.xy, 0.0);
    }
    return kept(i, sum / f32(count));
}

// red and blue pulled apart, smeared over a.y of the pull: from the centre (b.xy, pixels) by a.x of
// the distance and less within a.z of the half diagonal of it; or (b.z below 0) by b.xy everywhere,
// the fringes beyond the picture a.w transparent
@fragment
fn fs_chroma(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    var away = fu.b.xy;
    if (fu.b.z >= 0.0) {
        let reach = 0.5 * length(fu.size.xy);
        let near_centre = smoothstep(0.0, max(fu.a.z * reach, 1e-3), length(pos.xy - fu.b.xy));
        away = (pos.xy - fu.b.xy) * fu.a.x * select(1.0, near_centre, fu.a.z > 0.0);
    }
    let taps = 1 + i32(fu.a.y * 8.0);
    var red = vec4<f32>(0.0);
    var blue = vec4<f32>(0.0);
    for (var k = 0; k < taps; k++) {
        let t = 1.0 - fu.a.y * f32(k) / f32(max(taps, 1));
        red += textureSampleLevel(src, smp, (pos.xy - away * t) / fu.size.xy, 0.0);
        blue += textureSampleLevel(src, smp, (pos.xy + away * t) / fu.size.xy, 0.0);
    }
    red /= f32(taps);
    blue /= f32(taps);
    let mid = textureLoad(src, i, 0);
    let fringe = max(red.a, blue.a);
    let a = max(mid.a, fringe * (1.0 - fu.a.w * select(0.0, 1.0, fu.b.z < 0.0)));
    return kept(i, valid(vec4<f32>(red.r, mid.g, blue.b, a)));
}

// how much ink a halftone screen at `angle` (radians) with cells `pitch` pixels puts at p, for an
// ink coverage of `ink`
fn screen_dot(p: vec2<f32>, angle: f32, pitch: f32, ink: f32) -> f32 {
    let cs = cos(angle);
    let sn = sin(angle);
    let q = vec2<f32>(p.x * cs + p.y * sn, -p.x * sn + p.y * cs) / pitch;
    let d = length(fract(q) - 0.5) * pitch;
    // a dot whose area is the ink's share of the cell
    let r = sqrt(ink / 3.1415927) * pitch;
    return clamp(r - d + 0.5, 0.0, 1.0);
}

// a halftone with cells a.x pixels across, of the kind a.y: full colour (cyan, magenta, yellow and
// black screens), screen print (the colour itself in dots as big as it is dark), newspaper (black
// dots as big as the grey is dark)
@fragment
fn fs_halftone(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let rgb = c.rgb / c.a;
    let pitch = fu.a.x;
    let deg = 0.017453292;
    let kind = i32(fu.a.y + 0.5);
    if (kind == 2) {
        let dot_ink = screen_dot(pos.xy, 45.0 * deg, pitch, 1.0 - dot(rgb, vec3<f32>(0.299, 0.587, 0.114)));
        return kept(i, vec4<f32>(vec3<f32>(1.0 - dot_ink) * c.a, c.a));
    }
    if (kind == 1) {
        let top = max(rgb.r, max(rgb.g, rgb.b));
        let ink = rgb / max(top, 1e-4);
        let cover = screen_dot(pos.xy, 45.0 * deg, pitch, clamp(1.0 - dot(rgb, vec3<f32>(0.299, 0.587, 0.114)) + 0.25 * top, 0.0, 1.0));
        return kept(i, vec4<f32>(mix(vec3<f32>(1.0), ink * top, cover) * c.a, c.a));
    }
    let k = 1.0 - max(rgb.r, max(rgb.g, rgb.b));
    let under = max(1.0 - k, 1e-4);
    let cmy = (vec3<f32>(1.0) - rgb - vec3<f32>(k)) / under;
    let dc = screen_dot(pos.xy, 15.0 * deg, pitch, cmy.x);
    let dm = screen_dot(pos.xy, 75.0 * deg, pitch, cmy.y);
    let dy = screen_dot(pos.xy, 0.0, pitch, cmy.z);
    let dk = screen_dot(pos.xy, 45.0 * deg, pitch, k);
    let printed = (vec3<f32>(1.0) - vec3<f32>(dc, dm, dy)) * (1.0 - dk);
    return kept(i, vec4<f32>(printed * c.a, c.a));
}

// the blurred copy's light over the copy: a.x how much, from brightness a.y up over a ramp a.z
// (0..1) long, made stronger by a.w (burn, -0.3..1)
@fragment
fn fs_bloom(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let glow = textureSampleLevel(src, smp, pos.xy / fu.size.xy, 0.0);
    let c = textureLoad(before, i, 0);
    let low = fu.a.y * (1.0 - clamp(fu.a.z, 0.0, 1.0));
    let bright = smoothstep(low, fu.a.y + 0.02, dot(glow.rgb, vec3<f32>(0.299, 0.587, 0.114)));
    let strength = fu.a.x * (1.0 + 1.5 * fu.a.w);
    let light = glow.rgb * bright * strength;
    // screened over what is there
    let rgb = c.rgb + light * (1.0 - c.rgb);
    return kept(i, valid(vec4<f32>(rgb, max(c.a, glow.a * bright * strength))));
}

// a colour through the table at v (0..1)
fn look(v: f32) -> vec4<f32> {
    return textureLoad(table, vec2<i32>(i32(clamp(v, 0.0, 1.0) * 255.0 + 0.5), 0), 0);
}

// curves: each channel through the curve for all three, then its own
@fragment
fn fs_curves(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let rgb = c.rgb / c.a;
    let r = look(look(rgb.r).a).r;
    let g = look(look(rgb.g).a).g;
    let b = look(look(rgb.b).a).b;
    return kept(i, vec4<f32>(vec3<f32>(r, g, b) * c.a, c.a));
}

// gradient map: the gradient's colour at the pixel's brightness, a.x of the way
@fragment
fn fs_gradient(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let rgb = c.rgb / c.a;
    let mapped = look(dot(rgb, vec3<f32>(0.299, 0.587, 0.114))).rgb;
    return kept(i, vec4<f32>(mix(rgb, mapped, fu.a.x) * c.a, c.a));
}

// how much of each tone a channel value is: shadows, midtones, highlights
fn tones(v: f32) -> vec3<f32> {
    let sh = clamp(0.5 - 4.0 * (v - 1.0 / 3.0), 0.0, 1.0);
    let mid = clamp(0.5 + 4.0 * (v - 1.0 / 3.0), 0.0, 1.0) * clamp(0.5 - 4.0 * (v - 2.0 / 3.0), 0.0, 1.0);
    let hi = clamp(0.5 + 4.0 * (v - 2.0 / 3.0), 0.0, 1.0);
    return vec3<f32>(sh, mid, hi);
}

// colour balance: each channel shifted by its shadows (a), midtones (b) and highlights (c) values,
// as much as it is of each tone; the brightness kept
@fragment
fn fs_balance(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let c = textureLoad(src, i, 0);
    if (c.a <= 0.0) {
        return kept(i, c);
    }
    let rgb = c.rgb / c.a;
    var shifted = vec3<f32>(0.0);
    for (var k = 0; k < 3; k++) {
        let w = tones(rgb[k]);
        shifted[k] = clamp(rgb[k] + 0.7 * (w.x * fu.a[k] + w.y * fu.b[k] + w.z * fu.c[k]), 0.0, 1.0);
    }
    let kept_y = to_yuv(rgb).x;
    let moved = to_yuv(shifted);
    let out = clamp(from_yuv(vec3<f32>(kept_y, moved.y, moved.z)), vec3<f32>(0.0), vec3<f32>(1.0));
    return kept(i, vec4<f32>(out * c.a, c.a));
}

// liquify: the copy from as far away as the field says, a.x of it; the field is a.yz of the canvas
// across and down, read between its pixels. Where nothing moves it, its own pixel as it is: a
// filtered read at a pixel's middle comes out a level off it on some GPUs (an Adreno 750's, its
// weights in 256ths: the middle worked out a hair short of it took 1/256 of the pixel beside), so
// a layer Liquify had moved nothing of showed changed along every soft edge. Both reads of the
// copy are made here, one after the other, and one is chosen: a Mali-G715's Vulkan compiler
// crashed on them in a helper that returned early from the one (see `spirv_shapes.rs`)
@fragment
fn fs_liquified(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let last = vec2<i32>(textureDimensions(table)) - 1;
    let at = pos.xy * fu.a.yz - 0.5;
    let below = floor(at);
    let t = at - below;
    let a = clamp(vec2<i32>(below), vec2<i32>(0), last);
    let b = clamp(vec2<i32>(below) + 1, vec2<i32>(0), last);
    let top = mix(textureLoad(table, a, 0).xy, textureLoad(table, vec2<i32>(b.x, a.y), 0).xy, t.x);
    let bottom = mix(textureLoad(table, vec2<i32>(a.x, b.y), 0).xy, textureLoad(table, b, 0).xy, t.x);
    let offset = mix(top, bottom, t.y) * fu.a.x;
    let moved = textureSampleLevel(src, smp, (pos.xy + offset) / fu.size.xy, 0.0);
    let still = textureLoad(src, i, 0);
    return kept(i, select(moved, still, all(offset == vec2<f32>(0.0))));
}

// liquify on a GPU that can't draw into floats, its field kept as integers holding each float's
// bits (binding 2 in place of the table)
@group(2) @binding(2) var table_bits: texture_2d<u32>;

fn table_bits_at(q: vec2<i32>) -> vec2<f32> {
    return bitcast<vec2<f32>>(textureLoad(table_bits, q, 0).xy);
}

// (its reads of the copy as `fs_liquified` makes them)
@fragment
fn fs_liquified_bits(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let last = vec2<i32>(textureDimensions(table_bits)) - 1;
    let at = pos.xy * fu.a.yz - 0.5;
    let below = floor(at);
    let t = at - below;
    let a = clamp(vec2<i32>(below), vec2<i32>(0), last);
    let b = clamp(vec2<i32>(below) + 1, vec2<i32>(0), last);
    let top = mix(table_bits_at(a), table_bits_at(vec2<i32>(b.x, a.y)), t.x);
    let bottom = mix(table_bits_at(vec2<i32>(a.x, b.y)), table_bits_at(b), t.x);
    let offset = mix(top, bottom, t.y) * fu.a.x;
    let moved = textureSampleLevel(src, smp, (pos.xy + offset) / fu.size.xy, 0.0);
    let still = textureLoad(src, i, 0);
    return kept(i, select(moved, still, all(offset == vec2<f32>(0.0))));
}

// clone: the copy from a.xy (pixels) away
@fragment
fn fs_clone(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    return kept(i, textureSampleLevel(src, smp, (pos.xy + fu.a.xy) / fu.size.xy, 0.0));
}

// a pseudo-random value 0..1 for cell p, varied by seed
fn cell_random(p: vec2<f32>, seed: f32) -> f32 {
    return fract(sin(dot(p, vec2<f32>(269.5, 183.3)) + seed * 91.3) * 43758.5453);
}

// the copy at canvas point p
fn copy_at(p: vec2<f32>) -> vec4<f32> {
    return textureSampleLevel(src, smp, p / fu.size.xy, 0.0);
}

// glitch: a.x the kind (artifact, wave, signal, diverge), a.y how much, a.zw and b.x the kind's
// values, b.y the zoom, b.z a seed
@fragment
fn fs_glitch(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let p = pos.xy;
    let kind = i32(fu.a.x + 0.5);
    let amount = fu.a.y;
    let span = min(fu.size.x, fu.size.y);
    let scale = 0.3 + 0.7 * fu.b.y;
    let seed = fu.b.z;
    var out = textureLoad(src, i, 0);
    if (kind == 0) {
        // blocks twice as wide as tall, some copied from a few blocks away, and finer pieces
        let h = span * (0.008 + 0.12 * fu.a.w) * scale;
        let block = vec2<f32>(2.0 * h, h);
        let cell = floor(p / block);
        if (cell_random(cell, seed) < fu.a.z * amount * 0.6) {
            let jump = vec2<f32>(cell_random(cell + 1.3, seed), cell_random(cell + 7.1, seed)) - 0.5;
            out = copy_at(p + round(jump * 12.0 * amount) * block);
        }
        let piece = block / 3.0;
        let small = floor(p / piece);
        if (cell_random(small, seed + 3.0) < fu.a.z * amount * 0.15) {
            let jump = vec2<f32>(cell_random(small + 2.9, seed), cell_random(small + 5.3, seed)) - 0.5;
            out = copy_at(p + round(jump * 8.0) * piece);
        }
    } else if (kind == 1) {
        // rows bent sideways along two waves
        let k = 6.2831853 / (span * (1.25 - fu.a.w) * scale);
        let dx = amount * fu.a.z * span * 0.15 * (sin(k * p.y + seed) + 0.5 * sin(2.3 * k * p.y + 1.7 + seed));
        out = copy_at(p + vec2<f32>(dx, 0.0));
    } else if (kind == 2) {
        // bands moved sideways over the picture, their red and blue a little apart
        let h = span * (0.01 + 0.15 * fu.a.w) * scale;
        let band = floor(p.y / h);
        if (cell_random(vec2<f32>(band, 0.5), seed) < fu.a.z * amount * 0.9) {
            let dx = (cell_random(vec2<f32>(band, 3.1), seed) - 0.5) * span * 0.16 * amount;
            let moved = copy_at(p + vec2<f32>(dx, 0.0));
            let r = copy_at(p + vec2<f32>(dx * 1.04, 0.0)).r;
            let b = copy_at(p + vec2<f32>(dx * 0.96, 0.0)).b;
            out = max(out, vec4<f32>(r, moved.g, b, moved.a));
        }
    } else {
        // each channel moved its own way, block by block
        let c = span * (0.04 + 0.3 * fu.b.y);
        let cell = floor(p / c);
        let shift = vec3<f32>(fu.a.z, fu.a.w, fu.b.x) * c * 0.45 * amount;
        let along = vec3<f32>(cell_random(cell, seed), cell_random(cell + 2.0, seed), cell_random(cell + 4.0, seed));
        let across = vec3<f32>(cell_random(cell + 1.0, seed), cell_random(cell + 3.0, seed), cell_random(cell + 5.0, seed)) - 0.5;
        let red = copy_at(p - vec2<f32>(0.4 + 0.6 * along.x, 0.6 * across.x) * shift.x);
        let green = copy_at(p - vec2<f32>(0.4 + 0.6 * along.y, 0.6 * across.y) * shift.y);
        let blue = copy_at(p - vec2<f32>(0.4 + 0.6 * along.z, 0.6 * across.z) * shift.z);
        out = vec4<f32>(red.r, green.g, blue.b, max(max(red.a, green.a), blue.a));
    }
    return kept(i, valid(out));
}

// Drop Shadow
// src: hasil blur_copy(softness) atau copy tajam jika softness <= 0.3
// before: layer asli yang tajam
// fu.a.x: angle (radian), fu.a.y: distance (px), fu.a.z: opacity (0..1), fu.a.w: shadow_only (0/1)
// fu.b.xyz: shadow_color sRGB (0..1)
@fragment
fn fs_drop_shadow(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let orig = textureLoad(before, i, 0);

    let angle = fu.a.x;
    let dist_px = fu.a.y;
    let opacity = clamp(fu.a.z, 0.0, 1.0);
    let shadow_only = fu.a.w > 0.5;
    let shadow_col = clamp(fu.b.xyz, vec3<f32>(0.0), vec3<f32>(1.0));

    let dir = vec2<f32>(cos(angle), sin(angle));
    let sample_uv = (pos.xy - dir * dist_px) / max(fu.size.xy, vec2<f32>(1.0));

    var blur_a = 0.0;
    if (sample_uv.x >= 0.0 && sample_uv.x <= 1.0 && sample_uv.y >= 0.0 && sample_uv.y <= 1.0) {
        blur_a = textureSampleLevel(src, smp, sample_uv, 0.0).a;
    }

    let shadow_a = clamp(blur_a * opacity, 0.0, 1.0);
    let shadow_premul = vec4<f32>(shadow_col * shadow_a, shadow_a);

    var out_col: vec4<f32>;
    if (shadow_only) {
        out_col = shadow_premul;
    } else {
        out_col = vec4<f32>(
            orig.rgb + shadow_premul.rgb * (1.0 - orig.a),
            orig.a + shadow_premul.a * (1.0 - orig.a)
        );
    }

    return kept(i, valid(out_col));
}



// Long Shadow
// Raymarch ekstrusi bayangan panjang mengikuti bentuk alpha layer asli
// fu.a.x: angle (radian), fu.a.y: distance (px), fu.a.z: opacity (0..1), fu.a.w: shadow_only (0/1)
// fu.b.xyz: shadow_color sRGB (0..1)
@fragment
fn fs_long_shadow(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let orig = textureLoad(before, i, 0);

    let angle = fu.a.x;
    let dist_px = max(fu.a.y, 0.0);
    let opacity = clamp(fu.a.z, 0.0, 1.0);
    let shadow_only = fu.a.w > 0.5;
    let shadow_col = clamp(fu.b.xyz, vec3<f32>(0.0), vec3<f32>(1.0));

    var max_alpha = orig.a;
    if (dist_px > 0.25 && opacity > 0.001) {
        let dir = vec2<f32>(cos(angle), sin(angle));
        let steps = i32(clamp(ceil(dist_px), 1.0, 500.0));
        let stride = dist_px / f32(steps);

        for (var k: i32 = 1; k <= steps; k = k + 1) {
            let sample_pos = pos.xy - dir * (f32(k) * stride);
            if (sample_pos.x < 0.0 || sample_pos.x >= fu.size.x || sample_pos.y < 0.0 || sample_pos.y >= fu.size.y) {
                break;
            }
            let s_a = textureSampleLevel(src, smp, sample_pos / fu.size.xy, 0.0).a;
            if (s_a > max_alpha) {
                max_alpha = s_a;
                if (max_alpha >= 0.995) {
                    break;
                }
            }
        }
    }

    let shadow_a = clamp(max_alpha * opacity, 0.0, 1.0);
    let shadow_premul = vec4<f32>(shadow_col * shadow_a, shadow_a);

    var out_col: vec4<f32>;
    if (shadow_only) {
        out_col = shadow_premul;
    } else {
        out_col = vec4<f32>(
            orig.rgb + shadow_premul.rgb * (1.0 - orig.a),
            orig.a + shadow_premul.a * (1.0 - orig.a)
        );
    }

    return kept(i, valid(out_col));
}




// Threshold
@fragment
fn fs_threshold(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
let i = vec2<i32>(pos.xy);
let c = textureLoad(src, i, 0);
if (c.a <= 0.0) {
return kept(i, c);
}
let rgb = c.rgb / c.a;
let lum = dot(rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
let thresh_rgb = select(fu.b.xyz, fu.c.xyz, lum >= fu.a.x);
let out_rgb = mix(thresh_rgb, rgb, clamp(fu.a.y, 0.0, 1.0));
return kept(i, valid(vec4<f32>(out_rgb * c.a, c.a)));
}

@fragment
fn fs_repeater(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);

    let copies_val = fu.a.x;
    let pos_x = fu.a.y;
    let pos_y = fu.a.z;
    let rot_x = fu.a.w;
    let rot_y = fu.b.x;
    let rot_z = fu.b.y;

    let dims = vec2<f32>(textureDimensions(src));
    let center = dims * 0.5;
    let uv = pos.xy / fu.size.xy;
    let p = uv * dims;
    let focal = max(dims.x, dims.y) * 1.5;

    let count = clamp(u32(round(copies_val)), 1u, 64u);
    var acc = vec4<f32>(0.0);

    for (var j: u32 = 0u; j < count; j = j + 1u) {
        let fj = f32(j);
        let offset = vec2<f32>(pos_x, pos_y) * fj;
        let rx = rot_x * fj;
        let ry = rot_y * fj;
        let rz = rot_z * fj;

        var q = p - offset - center;

        let cz = cos(-rz);
        let sz = sin(-rz);
        q = vec2<f32>(q.x * cz - q.y * sz, q.x * sz + q.y * cz);

        if (rx != 0.0 || ry != 0.0) {
            let cx = cos(-rx);
            let sx = sin(-rx);
            let cy = cos(-ry);
            let sy = sin(-ry);

            let x1 = q.x * cy;
            let y1 = q.y;
            let z1 = -q.x * sy;

            let x2 = x1;
            let y2 = y1 * cx - z1 * sx;
            let z2 = y1 * sx + z1 * cx;

            let w = focal / max(focal + z2, 0.01);
            q = vec2<f32>(x2 * w, y2 * w);
        }

        let sample_uv = (q + center) / dims;
        if (sample_uv.x >= 0.0 && sample_uv.x <= 1.0 && sample_uv.y >= 0.0 && sample_uv.y <= 1.0) {
            let sample = textureSampleLevel(src, smp, sample_uv, 0.0);
            acc = sample + acc * (1.0 - sample.a);
        }
    }
    return kept(i, valid(acc));
}

// a Gaussian blur painted on, from the pyramid in src's mip levels (a.y of them, each blurred wider
// than the last): a.x × how much is painted picks how far up it reads (between two levels, mixed),
// and for the least only part of the lowest level is mixed into the copy
@fragment
fn fs_pyramid(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let levels = max(fu.a.y, 1.0);
    let t = clamp(fu.a.x * taken(i), 0.0, 1.0);
    let up = (levels + 1.0) * t;
    let level = max(up - 1.0, 0.0);
    let low = min(floor(level), levels - 1.0);
    let high = min(low + 1.0, levels - 1.0);
    let uv = pos.xy / fu.size.xy;
    let blurred = mix(
        textureSampleLevel(src, smp, uv, low),
        textureSampleLevel(src, smp, uv, high),
        clamp(level - floor(level), 0.0, 1.0),
    );
    let was = textureLoad(before, i, 0);
    return mix(was, on_alpha(was, blurred), min(up, 1.0));
}
