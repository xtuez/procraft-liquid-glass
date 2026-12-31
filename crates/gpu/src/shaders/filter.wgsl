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

// ============================================================================
// Unified Native FX Shaders (Color & Light, Blur, Drawing & Edges) — Full RGB
// ============================================================================

fn fx_luma(c: vec3<f32>) -> f32 {
    return dot(c, vec3<f32>(0.2126, 0.7152, 0.0722));
}

fn fx_unpack_rgb(packed: f32) -> vec3<f32> {
    let u = u32(round(max(packed, 0.0)));
    return vec3<f32>(f32((u >> 16u) & 255u), f32((u >> 8u) & 255u), f32(u & 255u)) / 255.0;
}

fn fx_hsv2rgb(c: vec3<f32>) -> vec3<f32> {
    let k = vec4<f32>(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
    let p = abs(fract(vec3<f32>(c.x) + k.xyz) * 6.0 - vec3<f32>(k.w));
    return c.z * mix(vec3<f32>(k.x), clamp(p - vec3<f32>(k.x), vec3<f32>(0.0), vec3<f32>(1.0)), c.y);
}

fn fx_rgb2hsv(c: vec3<f32>) -> vec3<f32> {
    let k = vec4<f32>(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    let p = select(vec4<f32>(c.gb, k.xy), vec4<f32>(c.bg, k.wz), c.g < c.b);
    let q = select(vec4<f32>(c.r, p.yzx), vec4<f32>(p.xyw, c.r), c.r < p.x);
    let d = q.x - min(q.w, q.y);
    let e = 1.0e-6;
    return vec3<f32>(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

fn fx_hash12(p: vec2<f32>) -> f32 {
    var p3 = fract(vec3<f32>(p.x, p.y, p.x) * 0.1031);
    p3 = p3 + vec3<f32>(dot(p3, p3.yzx + vec3<f32>(33.33)));
    return fract((p3.x + p3.y) * p3.z);
}

fn fx_vnoise(p: vec2<f32>) -> f32 {
    let i = floor(p);
    let f = fract(p);
    let u = f * f * (vec2<f32>(3.0) - 2.0 * f);
    return mix(
        mix(fx_hash12(i), fx_hash12(i + vec2<f32>(1.0, 0.0)), u.x),
        mix(fx_hash12(i + vec2<f32>(0.0, 1.0)), fx_hash12(i + vec2<f32>(1.0, 1.0)), u.x),
        u.y
    );
}

fn fx_fbm(p: vec2<f32>, oct: i32) -> f32 {
    var v = 0.0;
    var amp = 0.5;
    var q = p;
    for (var k: i32 = 0; k < 5; k = k + 1) {
        if (k >= oct) { break; }
        v = v + amp * fx_vnoise(q);
        q = q * 2.03 + vec2<f32>(17.1, 31.7);
        amp = amp * 0.5;
    }
    return v;
}

fn fx_bayer4(p: vec2<i32>) -> f32 {
    var m = array<f32, 16>(
        0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0,
        3.0, 11.0, 1.0, 9.0, 15.0, 7.0, 13.0, 5.0
    );
    return (m[((p.y & 3) * 4) + (p.x & 3)] + 0.5) / 16.0;
}

fn fx_blend_rgb(base: vec3<f32>, top: vec3<f32>, mode: i32) -> vec3<f32> {
    if (mode == 1) { return base * top; }
    if (mode == 2) { return vec3<f32>(1.0) - (vec3<f32>(1.0) - base) * (vec3<f32>(1.0) - top); }
    if (mode == 3) {
        let lo = 2.0 * base * top;
        let hi = vec3<f32>(1.0) - 2.0 * (vec3<f32>(1.0) - base) * (vec3<f32>(1.0) - top);
        return select(hi, lo, base < vec3<f32>(0.5));
    }
    return top;
}

fn fx_load_before(p: vec2<i32>, dims: vec2<i32>) -> vec4<f32> {
    return textureLoad(before, clamp(p, vec2<i32>(0), dims - vec2<i32>(1)), 0);
}

fn fx_sample_before(uv: vec2<f32>) -> vec4<f32> {
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) { return vec4<f32>(0.0); }
    return textureSampleLevel(src, smp, uv, 0.0);
}

fn fx_hue_dist(a: f32, b: f32) -> f32 {
    let d = abs(a - b);
    return min(d, 1.0 - d);
}

fn fx_thr_mask(v: f32, thr: f32, spread: f32) -> f32 {
    let e0 = min(thr, 0.98);
    return smoothstep(e0, min(1.0, e0 + max(spread, 0.02)), v);
}

fn fx_palette_color(pal: i32, idx: i32) -> vec3<f32> {
    let j = clamp(idx, 0, 3);
    if (pal == 0) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.059, 0.220, 0.059), vec3<f32>(0.188, 0.384, 0.188), vec3<f32>(0.545, 0.675, 0.059), vec3<f32>(0.608, 0.737, 0.059));
        return c[j];
    }
    if (pal == 1) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.06, 0.03, 0.16), vec3<f32>(0.48, 0.08, 0.56), vec3<f32>(0.98, 0.16, 0.58), vec3<f32>(0.12, 0.94, 0.96));
        return c[j];
    }
    if (pal == 2) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.14, 0.06, 0.22), vec3<f32>(0.62, 0.16, 0.32), vec3<f32>(0.94, 0.48, 0.22), vec3<f32>(0.99, 0.88, 0.55));
        return c[j];
    }
    if (pal == 3) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.36, 0.34, 0.52), vec3<f32>(0.64, 0.76, 0.88), vec3<f32>(0.96, 0.72, 0.78), vec3<f32>(0.98, 0.95, 0.86));
        return c[j];
    }
    if (pal == 4) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.18, 0.20, 0.25), vec3<f32>(0.30, 0.34, 0.42), vec3<f32>(0.53, 0.75, 0.82), vec3<f32>(0.92, 0.94, 0.96));
        return c[j];
    }
    if (pal == 5) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.12, 0.08, 0.06), vec3<f32>(0.38, 0.25, 0.17), vec3<f32>(0.72, 0.56, 0.39), vec3<f32>(0.95, 0.89, 0.78));
        return c[j];
    }
    if (pal == 6) {
        var c = array<vec3<f32>, 4>(vec3<f32>(0.09, 0.04, 0.24), vec3<f32>(0.24, 0.45, 0.86), vec3<f32>(0.96, 0.42, 0.78), vec3<f32>(0.42, 0.98, 0.90));
        return c[j];
    }
    var c = array<vec3<f32>, 4>(vec3<f32>(0.05, 0.02, 0.28), vec3<f32>(0.78, 0.12, 0.36), vec3<f32>(0.98, 0.56, 0.08), vec3<f32>(0.99, 0.98, 0.76));
    return c[j];
}

@fragment
fn fs_fx_color(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims = vec2<i32>(textureDimensions(before));
    let uv = pos.xy / max(fu.size.xy, vec2<f32>(1.0));
    let kind = i32(round(fu.c.x));
    let fc0 = fx_unpack_rgb(fu.c.y);
    let fc1 = fx_unpack_rgb(fu.c.z);
    let fc2 = fx_unpack_rgb(fu.c.w);
    let orig = textureLoad(before, i, 0);
    let a = orig.a;
    let rgb0 = select(vec3<f32>(0.0), clamp(orig.rgb / max(a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), a > 1e-5);
    if (kind <= 18 && a <= 1e-5) { return kept(i, orig); }

    var rgb = rgb0;
    var out_a = a;

    if (kind == 1) {
        let in_b = fu.a.x * 0.95;
        let in_w = max(fu.a.y, in_b + 0.02);
        let gam = mix(0.25, 3.0, fu.a.z);
        let n = clamp((rgb - vec3<f32>(in_b)) / (in_w - in_b), vec3<f32>(0.0), vec3<f32>(1.0));
        rgb = mix(vec3<f32>(fu.a.w), vec3<f32>(fu.b.x), pow(max(n, vec3<f32>(0.0)), vec3<f32>(1.0 / max(gam, 0.05))));
    } else if (kind == 2) {
        let lift_col = (fc0 - vec3<f32>(0.5)) * fu.a.y * 0.65;
        let gam_col = (fc1 - vec3<f32>(0.5)) * fu.a.w * 0.85;
        let gain_col = (fc2 - vec3<f32>(0.5)) * fu.b.y * 0.85;
        var c = clamp(rgb * (vec3<f32>(1.0 + (fu.b.w - 0.5) * 1.2) + gain_col) + lift_col + vec3<f32>((fu.b.z - 0.5) * 0.45), vec3<f32>(0.0), vec3<f32>(1.0));
        rgb = pow(max(c, vec3<f32>(0.0)), clamp(vec3<f32>(1.0) - gam_col * 0.9, vec3<f32>(0.25), vec3<f32>(3.0)));
    } else if (kind == 3) {
        let hsv = fx_rgb2hsv(rgb);
        let target_h = fx_rgb2hsv(fc0).x;
        let rng = max(0.03, fu.a.y * 0.45);
        let w = (1.0 - smoothstep(rng * 0.4, rng, fx_hue_dist(hsv.x, target_h))) * smoothstep(0.02, 0.14, hsv.y);
        rgb = fx_hsv2rgb(vec3<f32>(fract(hsv.x + (fu.a.z - 0.5) * w), clamp(hsv.y * (1.0 + (fu.a.w - 0.5) * 2.0 * w), 0.0, 1.0), clamp(hsv.z + (fu.b.x - 0.5) * 0.9 * w, 0.0, 1.0)));
    } else if (kind == 4) {
        let l = fx_luma(rgb);
        let sh_m = 1.0 - smoothstep(0.0, 0.62, l);
        let hi_m = smoothstep(0.38, 1.0, l);
        let delta = (fu.a.y - 0.5) * 2.0 * sh_m * sh_m * 0.55 + (fu.a.x - 0.5) * 2.0 * hi_m * hi_m * 0.55;
        let c = clamp(rgb + vec3<f32>(delta), vec3<f32>(0.0), vec3<f32>(1.0));
        rgb = clamp((c - vec3<f32>(0.5)) * (1.0 + (fu.a.z - 0.5) * 1.12) + vec3<f32>(0.5), vec3<f32>(0.0), vec3<f32>(1.0));
    } else if (kind == 5) {
        let temp = (fu.a.x - 0.5) * 2.0;
        let tint = (fu.a.y - 0.5) * 2.0;
        let str = fu.a.z;
        let shift = vec3<f32>(temp * 0.24 + tint * 0.08, -tint * 0.18, -temp * 0.24 + tint * 0.08) * str;
        let l0 = fx_luma(rgb);
        let c = clamp(rgb + shift, vec3<f32>(0.0), vec3<f32>(1.0));
        rgb = mix(rgb0, clamp(c * (l0 / max(fx_luma(c), 1e-4)), vec3<f32>(0.0), vec3<f32>(1.0)), str);
    } else if (kind == 6) {
        let gp = vec3<f32>(mix(0.3, 2.5, fu.a.w), mix(0.3, 2.5, fu.b.x), mix(0.3, 2.5, fu.b.y));
        var c = clamp(rgb * vec3<f32>(fu.a.x * 2.0, fu.a.y * 2.0, fu.a.z * 2.0), vec3<f32>(0.0), vec3<f32>(1.0));
        c = pow(max(c, vec3<f32>(0.0)), vec3<f32>(1.0) / max(gp, vec3<f32>(0.1)));
        rgb = mix(c, vec3<f32>(fx_luma(c)), step(0.5, fu.b.z));
    } else if (kind == 7) {
        let bal = fu.b.x;
        let l = fx_luma(rgb);
        let sh_w = (1.0 - smoothstep(bal * 0.3, min(1.0, bal + 0.35), l)) * fu.a.y;
        let hi_w = smoothstep(max(0.0, bal - 0.35), min(1.0, bal + 0.45), l) * fu.a.w;
        var c = mix(rgb, fx_blend_rgb(rgb, fc0, 3), sh_w * 0.85);
        rgb = mix(c, fx_blend_rgb(c, fc1, 3), hi_w * 0.85);
    } else if (kind == 8) {
        let l = clamp((fx_luma(rgb) - 0.5) * (0.5 + fu.a.z * 2.2) + 0.5, 0.0, 1.0);
        rgb = mix(rgb0, mix(fc0, fc1, l), fu.a.w);
    } else if (kind == 9) {
        rgb = mix(rgb0, mix(fc0, fc1, fx_luma(rgb)), fu.a.w);
    } else if (kind == 10) {
        let l = fx_luma(rgb);
        let thsv = fx_rgb2hsv(fc0);
        let c = fx_hsv2rgb(vec3<f32>(thsv.x, thsv.y, clamp(l * max(thsv.z, 0.25) * 1.15, 0.0, 1.0)));
        rgb = mix(rgb0, c, fu.a.z);
    } else if (kind == 11) {
        let w = 0.7 + fu.a.y * 0.6;
        let sep = clamp(vec3<f32>(dot(rgb, vec3<f32>(0.393, 0.769, 0.189)) * w, dot(rgb, vec3<f32>(0.349, 0.686, 0.168)) * mix(1.0, w, 0.6), dot(rgb, vec3<f32>(0.272, 0.534, 0.131)) * mix(1.0, 2.0 - w, 0.4)), vec3<f32>(0.0), vec3<f32>(1.0));
        rgb = mix(rgb0, sep, fu.a.x);
    } else if (kind == 12) {
        let inv_c = vec3<f32>(mix(rgb.r, 1.0 - rgb.r, step(0.5, fu.a.y)), mix(rgb.g, 1.0 - rgb.g, step(0.5, fu.a.z)), mix(rgb.b, 1.0 - rgb.b, step(0.5, fu.a.w)));
        rgb = mix(rgb0, inv_c, fu.a.x);
    } else if (kind == 13) {
        let lv = max(2.0, round(2.0 + fu.a.x * 22.0));
        let q = floor(rgb * lv) / max(lv - 1.0, 1.0);
        rgb = mix(rgb0, clamp(mix(q, rgb, fu.a.y * 0.5), vec3<f32>(0.0), vec3<f32>(1.0)), fu.a.z);
    } else if (kind == 14) {
        let hsv = fx_rgb2hsv(rgb);
        let kh = fx_rgb2hsv(fc0).x;
        let tol = 0.02 + fu.a.y * 0.35;
        let keep = (1.0 - smoothstep(tol, tol + 0.01 + fu.a.z * 0.25, fx_hue_dist(hsv.x, kh))) * smoothstep(0.04, 0.16, hsv.y);
        let boost = fx_hsv2rgb(vec3<f32>(hsv.x, clamp(hsv.y * (0.5 + fu.b.x * 1.4), 0.0, 1.0), hsv.z));
        rgb = mix(mix(rgb, vec3<f32>(fx_luma(rgb)), fu.a.w), boost, keep);
    } else if (kind == 15) {
        let hsv = fx_rgb2hsv(rgb);
        let sh = fx_rgb2hsv(fc0).x;
        let thsv = fx_rgb2hsv(fc1);
        let tol = 0.02 + fu.a.z * 0.35;
        let m = (1.0 - smoothstep(tol, tol + 0.01 + fu.a.w * 0.25, fx_hue_dist(hsv.x, sh))) * smoothstep(0.04, 0.16, hsv.y);
        let repl = fx_hsv2rgb(vec3<f32>(thsv.x, clamp(mix(hsv.y, thsv.y, 0.75), 0.0, 1.0), clamp(hsv.z * max(thsv.z, 0.15) + (fu.b.y - 0.5) * 0.8, 0.0, 1.0)));
        rgb = mix(rgb0, repl, m);
    } else if (kind == 16) {
        let l = fx_luma(rgb);
        rgb = mix(rgb0, fx_hsv2rgb(vec3<f32>(fract(fu.a.x + l * (0.5 + fu.a.y * 3.5)), fu.a.z, clamp(0.18 + l * 0.88, 0.0, 1.0))), fu.a.w);
    } else if (kind == 17) {
        let px = max(1.0, floor(1.0 + fu.a.x * 15.0));
        let cell = vec2<i32>(floor(pos.xy / px));
        let sc = fx_load_before(cell * i32(px) + vec2<i32>(i32(px) / 2), dims);
        let sr = select(vec3<f32>(0.0), sc.rgb / max(sc.a, 1e-5), sc.a > 1e-5);
        let lv = max(2.0, round(2.0 + fu.a.y * 10.0));
        let b = (fx_bayer4(cell) - 0.5) * (fu.a.z / lv);
        let base_c = mix(sr, vec3<f32>(fx_luma(sr)), step(0.5, fu.a.w));
        let q = floor(clamp(base_c + vec3<f32>(b), vec3<f32>(0.0), vec3<f32>(1.0)) * (lv - 1.0) + vec3<f32>(0.5)) / (lv - 1.0);
        rgb = mix(rgb0, q, fu.b.x);
    } else if (kind == 18) {
        let pal = clamp(i32(floor(fu.a.x * 7.99)), 0, 7);
        let l0 = clamp((fx_luma(rgb) - 0.5) * (0.5 + fu.a.z * 1.8) + 0.5, 0.0, 1.0);
        let idx = clamp(i32(floor(clamp(l0 + (fx_bayer4(i) - 0.5) * fu.a.y * 0.35, 0.0, 0.999) * 4.0)), 0, 3);
        rgb = mix(rgb0, fx_palette_color(pal, idx), fu.a.w);
    } else if (kind == 19) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let b_rgb = select(vec3<f32>(0.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5);
        let glow_m = fx_thr_mask(fx_luma(b_rgb), fu.a.y * 0.85, 0.35);
        let warm = vec3<f32>(1.0 + (fu.b.x - 0.5) * 0.35, 1.0, 1.0 - (fu.b.x - 0.5) * 0.35);
        let g = b_rgb * glow_m * fu.a.z * 1.6 * warm * bl.a;
        let base_c = clamp((rgb - vec3<f32>(0.5)) * (0.6 + fu.a.w * 0.9) + vec3<f32>(0.5), vec3<f32>(0.0), vec3<f32>(1.0));
        let out_pre = base_c * a + g * (vec3<f32>(1.0) - base_c * a * 0.55);
        out_a = max(a, clamp(bl.a * glow_m * fu.a.z, 0.0, 1.0));
        rgb = select(vec3<f32>(0.0), clamp(out_pre / max(out_a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), out_a > 1e-5);
    } else if (kind == 20) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let b_rgb = select(vec3<f32>(0.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5);
        let m = fx_thr_mask(fx_luma(b_rgb), fu.a.y, 0.32);
        let g = mix(b_rgb, fc0 * max(fx_luma(b_rgb), 0.5), fu.b.x) * m * fu.a.z * 2.1 * bl.a;
        out_a = clamp(max(a, bl.a * m * fu.a.z), 0.0, 1.0);
        rgb = select(vec3<f32>(0.0), clamp((orig.rgb + g) / max(out_a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), out_a > 1e-5);
    } else if (kind == 21) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let b_rgb = select(vec3<f32>(1.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5);
        let dark_m = (1.0 - smoothstep(max(0.0, fu.a.y - 0.35), max(0.05, fu.a.y), fx_luma(b_rgb))) * bl.a;
        let d_col = mix(vec3<f32>(0.02, 0.02, 0.04), fc0, fu.b.x);
        let amt = clamp(dark_m * fu.a.z * 1.35, 0.0, 0.95);
        rgb = mix(rgb, d_col, amt);
        out_a = max(a, amt * 0.85);
    } else if (kind == 22) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let b_rgb = select(vec3<f32>(0.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5);
        let w_tint = mix(vec3<f32>(1.0, 0.95, 0.86), vec3<f32>(1.0, 0.64, 0.24), fu.a.z);
        let soft = smoothstep(0.15 * (1.0 - fu.a.w), 0.92, fx_luma(b_rgb));
        let g = b_rgb * w_tint * soft * fu.a.y * 1.85 * bl.a;
        out_a = clamp(max(a, bl.a * soft * fu.a.y), 0.0, 1.0);
        rgb = select(vec3<f32>(0.0), clamp((orig.rgb + g * (vec3<f32>(1.0) - orig.rgb * 0.45)) / max(out_a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), out_a > 1e-5);
    } else if (kind == 23) {
        let center = vec2<f32>(fu.a.x, fu.a.y);
        let reach = 0.05 + fu.a.z * 0.55;
        let inten = fu.b.x * 2.2;
        var ray = vec3<f32>(0.0);
        var ray_a = 0.0;
        for (var s: i32 = 0; s < 24; s = s + 1) {
            let t = (f32(s) + 0.5) / 24.0;
            let sc = fx_sample_before(mix(uv, center, t * reach));
            let sr = select(vec3<f32>(0.0), sc.rgb / max(sc.a, 1e-5), sc.a > 1e-5);
            let bm = fx_thr_mask(fx_luma(sr), fu.a.w, 0.25) * sc.a;
            let w = (1.0 - t) * (1.0 - t);
            ray = ray + sr * bm * w;
            ray_a = ray_a + bm * w;
        }
        ray = (ray / 24.0) * inten * 2.8;
        ray = mix(ray, fc0 * fx_luma(ray) * 1.4, fu.b.z);
        out_a = clamp(max(a, (ray_a / 24.0) * inten * 1.6), 0.0, 1.0);
        rgb = select(vec3<f32>(0.0), clamp((orig.rgb + ray) / max(out_a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), out_a > 1e-5);
    } else if (kind == 24) {
        let light = vec2<f32>(fu.a.x, fu.a.y);
        let reach = 0.04 + fu.a.z * 0.45;
        var sh_acc = 0.0;
        for (var s: i32 = 1; s <= 24; s = s + 1) {
            let t = f32(s) / 24.0;
            sh_acc = max(sh_acc, fx_sample_before(mix(uv, light, t * reach)).a * mix(1.0, 1.0 - t, fu.b.x));
        }
        let sh_a = clamp(sh_acc * fu.a.w, 0.0, 1.0);
        let comb = orig + vec4<f32>(fc0 * sh_a, sh_a) * (1.0 - orig.a);
        out_a = comb.a;
        rgb = select(vec3<f32>(0.0), clamp(comb.rgb / max(out_a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), out_a > 1e-5);
    } else if (kind == 25) {
        if (a <= 1e-5) { return kept(i, orig); }
        let ang = fu.a.x * 6.2831853;
        let h_scale = 0.5 + fu.a.y * 8.0;
        let l_l = fx_luma(fx_load_before(i + vec2<i32>(-1, 0), dims).rgb);
        let l_r = fx_luma(fx_load_before(i + vec2<i32>( 1, 0), dims).rgb);
        let l_u = fx_luma(fx_load_before(i + vec2<i32>( 0,-1), dims).rgb);
        let l_d = fx_luma(fx_load_before(i + vec2<i32>( 0, 1), dims).rgb);
        let n = normalize(vec3<f32>((l_l - l_r) * h_scale, (l_u - l_d) * h_scale, 1.0));
        let ldir = normalize(vec3<f32>(cos(ang), sin(ang), 0.72));
        let spec = pow(max(dot(n, normalize(ldir + vec3<f32>(0.0, 0.0, 1.0))), 0.0), 18.0) * fu.a.w * 0.9;
        rgb = clamp(rgb * (0.25 + fu.a.z * 0.85 + max(dot(n, ldir), 0.0) * fu.b.x * 1.4) + vec3<f32>(spec), vec3<f32>(0.0), vec3<f32>(1.0));
    } else if (kind == 26) {
        let fc3 = fx_unpack_rgb(fu.b.w);
        let grad = mix(mix(fc0, fc1, uv.x), mix(fc2, fc3, uv.x), uv.y);
        let mode = clamp(i32(floor(fu.b.z * 3.99)), 0, 3);
        if (a <= 1e-5) { return kept(i, orig); }
        rgb = mix(rgb, fx_blend_rgb(rgb, grad, mode), fu.b.y);
    } else if (kind == 27) {
        let ang = fu.a.z * 6.2831853;
        let p = (uv - vec2<f32>(0.5)) / max(0.15, 0.3 + fu.a.w * 1.8);
        let t = mix(clamp(dot(p, vec2<f32>(cos(ang), sin(ang))) + 0.5, 0.0, 1.0), clamp(length(p) * 1.414, 0.0, 1.0), step(0.5, fu.b.z));
        let grad = mix(fc0, fc1, t);
        let mode = clamp(i32(floor(fu.b.y * 3.99)), 0, 3);
        if (a <= 1e-5) { return kept(i, orig); }
        rgb = mix(rgb, fx_blend_rgb(rgb, grad, mode), fu.b.x);
    } else if (kind == 28) {
        let mode = clamp(i32(floor(fu.b.x * 3.99)), 0, 3);
        if (a <= 1e-5) { return kept(i, orig); }
        rgb = mix(rgb, fx_blend_rgb(rgb, fc0, mode), fu.a.w);
    }

    return kept(i, vec4<f32>(clamp(rgb, vec3<f32>(0.0), vec3<f32>(1.0)) * clamp(out_a, 0.0, 1.0), clamp(out_a, 0.0, 1.0)));
}

@fragment
fn fs_fx_blur(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims_f = max(fu.size.xy, vec2<f32>(1.0));
    let uv = pos.xy / dims_f;
    let inv = vec2<f32>(1.0) / dims_f;
    let kind = i32(round(fu.c.x));
    let orig = textureLoad(before, i, 0);
    var out_c = orig;

    if (kind == 29) {
        let r = fu.a.x * 48.0;
        if (r > 0.25) {
            let asp = fu.a.y;
            let sx = select(1.0, asp * 2.0, asp < 0.5);
            let sy = select((1.0 - asp) * 2.0, 1.0, asp < 0.5);
            let step_uv = inv * vec2<f32>(r * sx / 3.0, r * sy / 3.0);
            var acc = vec4<f32>(0.0);
            for (var oy: i32 = -3; oy <= 3; oy = oy + 1) {
                for (var ox: i32 = -3; ox <= 3; ox = ox + 1) {
                    acc = acc + fx_sample_before(uv + vec2<f32>(f32(ox), f32(oy)) * step_uv);
                }
            }
            out_c = acc / 49.0;
        }
    } else if (kind == 30) {
        let ang = fu.a.y * 6.2831853;
        let dir = vec2<f32>(cos(ang), sin(ang)) * inv * (fu.a.x * 140.0);
        var acc = vec4<f32>(0.0);
        for (var k: i32 = 0; k < 17; k = k + 1) {
            acc = acc + fx_sample_before(uv + dir * ((f32(k) / 16.0) - 0.5));
        }
        out_c = acc / 17.0;
    } else if (kind == 31) {
        let center = vec2<f32>(fu.a.x, fu.a.y);
        let sweep = fu.a.z * 1.05;
        let aspect = dims_f.x / dims_f.y;
        let rel = vec2<f32>((uv.x - center.x) * aspect, uv.y - center.y);
        var acc = vec4<f32>(0.0);
        for (var k: i32 = 0; k < 17; k = k + 1) {
            let a = ((f32(k) / 16.0) - 0.5) * sweep;
            let rot = vec2<f32>(rel.x * cos(a) - rel.y * sin(a), rel.x * sin(a) + rel.y * cos(a));
            acc = acc + fx_sample_before(vec2<f32>(center.x + rot.x / aspect, center.y + rot.y));
        }
        out_c = acc / 17.0;
    } else if (kind == 32) {
        let dir = uv - vec2<f32>(fu.a.x, fu.a.y);
        let amt = fu.a.z * 0.28;
        let ch = fu.a.w * 0.45;
        var r_acc = 0.0; var g_acc = 0.0; var b_acc = 0.0; var a_acc = 0.0;
        for (var k: i32 = 0; k < 16; k = k + 1) {
            let t = f32(k) / 15.0;
            let sr = fx_sample_before(uv - dir * (t * amt * (1.0 + ch)));
            let sg = fx_sample_before(uv - dir * (t * amt));
            let sb = fx_sample_before(uv - dir * (t * amt * max(0.0, 1.0 - ch)));
            r_acc = r_acc + sr.r; g_acc = g_acc + sg.g; b_acc = b_acc + sb.b; a_acc = a_acc + (sr.a + sg.a + sb.a) / 3.0;
        }
        out_c = vec4<f32>(r_acc, g_acc, b_acc, a_acc) / 16.0;
    } else if (kind == 33) {
        let center = vec2<f32>(fu.a.x, fu.a.y);
        let aspect = dims_f.x / dims_f.y;
        let rel = vec2<f32>((uv.x - center.x) * aspect, uv.y - center.y);
        let fall = exp(-length(rel) / max(0.08, fu.a.w));
        let ab = fu.b.x * 0.35;
        var acc_r = 0.0; var acc_g = 0.0; var acc_b = 0.0; var acc_a = 0.0;
        for (var k: i32 = 0; k < 16; k = k + 1) {
            let a_g = ((f32(k) / 15.0) - 0.5) * fu.a.z * 0.95 * fall;
            let a_r = a_g * (1.0 + ab);
            let a_b = a_g * (1.0 - ab);
            let sr = fx_sample_before(vec2<f32>(center.x + (rel.x * cos(a_r) - rel.y * sin(a_r)) / aspect, center.y + rel.x * sin(a_r) + rel.y * cos(a_r)));
            let sg = fx_sample_before(vec2<f32>(center.x + (rel.x * cos(a_g) - rel.y * sin(a_g)) / aspect, center.y + rel.x * sin(a_g) + rel.y * cos(a_g)));
            let sb = fx_sample_before(vec2<f32>(center.x + (rel.x * cos(a_b) - rel.y * sin(a_b)) / aspect, center.y + rel.x * sin(a_b) + rel.y * cos(a_b)));
            acc_r = acc_r + sr.r; acc_g = acc_g + sg.g; acc_b = acc_b + sb.b; acc_a = acc_a + (sr.a + sg.a + sb.a) / 3.0;
        }
        out_c = vec4<f32>(acc_r, acc_g, acc_b, acc_a) / 16.0;
    } else if (kind == 34) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let b_rgb = select(vec3<f32>(0.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5);
        let o_rgb = select(vec3<f32>(0.0), orig.rgb / max(orig.a, 1e-5), orig.a > 1e-5);
        let mixed = mix(o_rgb, b_rgb, fu.a.y * mix(1.0, smoothstep(0.0, 0.95, bl.a), fu.a.z));
        out_c = vec4<f32>(mixed * orig.a, orig.a);
    } else if (kind == 35) {
        let rad = 1.0 + fu.a.y * 7.0;
        let sigma_c = max(0.04, (1.0 - fu.a.z * 0.82) * 0.45);
        let inv2sc = 1.0 / (2.0 * sigma_c * sigma_c);
        var acc = orig;
        var w_sum = 1.0;
        for (var oy: i32 = -2; oy <= 2; oy = oy + 1) {
            for (var ox: i32 = -2; ox <= 2; ox = ox + 1) {
                if (ox == 0 && oy == 0) { continue; }
                let sc = fx_sample_before(uv + vec2<f32>(f32(ox), f32(oy)) * inv * (rad * 0.5));
                let dc = sc - orig;
                let w = exp(-dot(dc, dc) * inv2sc);
                acc = acc + sc * w;
                w_sum = w_sum + w;
            }
        }
        out_c = mix(orig, acc / max(w_sum, 1e-5), fu.a.x);
    } else if (kind == 36) {
        let sz = max(2.0, 2.0 + fu.a.x * 94.0);
        let asp = 0.4 + fu.a.y * 1.2;
        let cell_sz = vec2<f32>(sz * asp, sz / asp);
        let cf = fract(pos.xy / cell_sz);
        let c = fx_sample_before((floor(pos.xy / cell_sz) + vec2<f32>(0.5)) * cell_sz * inv);
        let gap = fu.a.z * 0.25;
        out_c = c * step(gap, cf.x) * step(gap, cf.y) * step(cf.x, 1.0 - gap) * step(cf.y, 1.0 - gap);
    } else if (kind == 37) {
        let ang = fu.a.y * 6.2831853;
        let dec = 0.4 + fu.a.z * 2.4;
        let dir = vec2<f32>(cos(ang), sin(ang)) * inv * (fu.a.x * 160.0);
        var acc = vec4<f32>(0.0);
        var w_sum = 0.0;
        for (var k: i32 = 0; k < 18; k = k + 1) {
            let t = f32(k) / 17.0;
            let w = exp(-t * dec);
            acc = acc + fx_sample_before(uv - dir * t) * w;
            w_sum = w_sum + w;
        }
        out_c = acc / max(w_sum, 1e-5);
    } else if (kind == 38) {
        let ang = fu.a.x * 6.2831853;
        let dir = vec2<f32>(cos(ang), sin(ang)) * inv * (fu.a.y * 180.0);
        let inten = fu.a.w * 2.4;
        var streak = vec3<f32>(0.0);
        var sa = 0.0;
        for (var k: i32 = 0; k < 20; k = k + 1) {
            let t = (f32(k) / 19.0) - 0.5;
            let sc = fx_sample_before(uv + dir * t);
            let sr = select(vec3<f32>(0.0), sc.rgb / max(sc.a, 1e-5), sc.a > 1e-5);
            let bm = fx_thr_mask(fx_luma(sr), fu.a.z, 0.25) * sc.a * max(1.0 - abs(t) * 1.9, 0.0);
            streak = streak + sr * bm; sa = sa + bm;
        }
        let oa = clamp(max(orig.a, (sa / 20.0) * inten * 1.6), 0.0, 1.0);
        out_c = vec4<f32>(clamp(orig.rgb + (streak / 20.0) * inten * 2.5, vec3<f32>(0.0), vec3<f32>(oa)), oa);
    } else if (kind == 39) {
        let dir = uv - vec2<f32>(fu.a.x, fu.a.y);
        let reach = fu.a.z * 0.35;
        let inten = fu.b.x * 2.4;
        var streak = vec3<f32>(0.0);
        var sa = 0.0;
        for (var k: i32 = 0; k < 20; k = k + 1) {
            let t = f32(k) / 19.0;
            let sc = fx_sample_before(uv - dir * (t * reach));
            let sr = select(vec3<f32>(0.0), sc.rgb / max(sc.a, 1e-5), sc.a > 1e-5);
            let bm = fx_thr_mask(fx_luma(sr), fu.a.w, 0.25) * sc.a * (1.0 - t);
            streak = streak + sr * bm; sa = sa + bm;
        }
        let oa = clamp(max(orig.a, (sa / 20.0) * inten * 1.6), 0.0, 1.0);
        out_c = vec4<f32>(clamp(orig.rgb + (streak / 20.0) * inten * 2.6, vec3<f32>(0.0), vec3<f32>(oa)), oa);
    } else if (kind == 40) {
        let center = vec2<f32>(fu.a.x, fu.a.y);
        let aspect = dims_f.x / dims_f.y;
        let rel = vec2<f32>((uv.x - center.x) * aspect, uv.y - center.y);
        let inten = fu.b.x * 2.4;
        var streak = vec3<f32>(0.0);
        var sa = 0.0;
        for (var k: i32 = 0; k < 20; k = k + 1) {
            let t = (f32(k) / 19.0) - 0.5;
            let a = t * fu.a.z * 0.95;
            let rot = vec2<f32>(rel.x * cos(a) - rel.y * sin(a), rel.x * sin(a) + rel.y * cos(a));
            let sc = fx_sample_before(vec2<f32>(center.x + rot.x / aspect, center.y + rot.y));
            let sr = select(vec3<f32>(0.0), sc.rgb / max(sc.a, 1e-5), sc.a > 1e-5);
            let bm = fx_thr_mask(fx_luma(sr), fu.a.w, 0.25) * sc.a * max(1.0 - abs(t) * 1.9, 0.0);
            streak = streak + sr * bm; sa = sa + bm;
        }
        let oa = clamp(max(orig.a, (sa / 20.0) * inten * 1.6), 0.0, 1.0);
        out_c = vec4<f32>(clamp(orig.rgb + (streak / 20.0) * inten * 2.6, vec3<f32>(0.0), vec3<f32>(oa)), oa);
    }

    return kept(i, valid(out_c));
}

@fragment
fn fs_fx_edge(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims = vec2<i32>(textureDimensions(before));
    let dims_f = max(fu.size.xy, vec2<f32>(1.0));
    let uv = pos.xy / dims_f;
    let inv = vec2<f32>(1.0) / dims_f;
    let kind = i32(round(fu.c.x));
    let fc0 = fx_unpack_rgb(fu.c.y);
    let fc1 = fx_unpack_rgb(fu.c.z);
    let orig = textureLoad(before, i, 0);
    let a = orig.a;
    let rgb0 = select(vec3<f32>(0.0), clamp(orig.rgb / max(a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), a > 1e-5);
    var out_c = orig;

    if (kind == 41) {
        let width = 1.0 + fu.a.x * 38.0;
        let soft = max(0.05, fu.b.y);
        var max_a = a;
        for (var ring: i32 = 1; ring <= 2; ring = ring + 1) {
            let rr = width * (f32(ring) / 2.0);
            for (var k: i32 = 0; k < 16; k = k + 1) {
                let ang = f32(k) * 0.39269908;
                max_a = max(max_a, fx_sample_before(uv + vec2<f32>(cos(ang), sin(ang)) * rr * inv).a);
            }
        }
        let ring_m = smoothstep(0.05, 0.05 + soft * 0.55, max_a) * fu.b.x;
        out_c = orig + vec4<f32>(fc0 * ring_m, ring_m) * (1.0 - orig.a);
    } else if (kind == 42) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let ga = clamp(pow(clamp(bl.a, 0.0, 1.0), mix(1.3, 0.35, fu.a.z)) * fu.a.y * 2.2, 0.0, 1.0);
        out_c = orig + vec4<f32>(fc0 * ga, ga) * (1.0 - orig.a);
    } else if (kind == 43) {
        if (a <= 1e-5) { return kept(i, orig); }
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let res = mix(rgb0, clamp(rgb0 + fc0 * 0.9, vec3<f32>(0.0), vec3<f32>(1.0)), clamp((1.0 - bl.a) * fu.a.y * 2.2, 0.0, 1.0));
        out_c = vec4<f32>(res * a, a);
    } else if (kind == 44) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let l_l = fx_luma(fx_load_before(i + vec2<i32>(-1, 0), dims).rgb);
        let l_r = fx_luma(fx_load_before(i + vec2<i32>( 1, 0), dims).rgb);
        let l_u = fx_luma(fx_load_before(i + vec2<i32>( 0,-1), dims).rgb);
        let l_d = fx_luma(fx_load_before(i + vec2<i32>( 0, 1), dims).rgb);
        let em = smoothstep(fu.a.x * 0.6, fu.a.x * 0.6 + 0.3, max(length(vec2<f32>(l_r - l_l, l_d - l_u)) * 3.0, abs(fx_luma(orig.rgb) - fx_luma(bl.rgb)) * 3.5));
        let ecol = mix(fc0, max(rgb0, vec3<f32>(0.25)), step(0.5, fu.b.x));
        let oa = clamp(max(a, em * fu.a.z), 0.0, 1.0);
        out_c = vec4<f32>(clamp(orig.rgb + ecol * em * fu.a.z * 2.0, vec3<f32>(0.0), vec3<f32>(oa)), oa);
    } else if (kind == 45) {
        if (a <= 1e-5) { return kept(i, orig); }
        let tl = fx_luma(fx_load_before(i + vec2<i32>(-1,-1), dims).rgb);
        let tc = fx_luma(fx_load_before(i + vec2<i32>( 0,-1), dims).rgb);
        let tr = fx_luma(fx_load_before(i + vec2<i32>( 1,-1), dims).rgb);
        let ml = fx_luma(fx_load_before(i + vec2<i32>(-1, 0), dims).rgb);
        let mr = fx_luma(fx_load_before(i + vec2<i32>( 1, 0), dims).rgb);
        let bl = fx_luma(fx_load_before(i + vec2<i32>(-1, 1), dims).rgb);
        let bc = fx_luma(fx_load_before(i + vec2<i32>( 0, 1), dims).rgb);
        let br = fx_luma(fx_load_before(i + vec2<i32>( 1, 1), dims).rgb);
        let mag = clamp(length(vec2<f32>(-tl - 2.0 * ml - bl + tr + 2.0 * mr + br, -tl - 2.0 * tc - tr + bl + 2.0 * bc + br)) * (0.6 + fu.a.x * 2.8) - fu.a.y * 0.6, 0.0, 1.0);
        let val = mix(mag, 1.0 - mag, step(0.5, fu.a.z));
        out_c = vec4<f32>(mix(vec3<f32>(val), rgb0 * val, fu.a.w) * a, a);
    } else if (kind == 46) {
        if (a <= 1e-5) { return kept(i, orig); }
        let ang = fu.a.x * 6.2831853;
        let step_px = max(1, i32(round(1.0 + fu.a.z * 5.0)));
        let off = vec2<i32>(i32(round(cos(ang) * f32(step_px))), i32(round(sin(ang) * f32(step_px))));
        let diff = (fx_luma(fx_load_before(i + off, dims).rgb) - fx_luma(fx_load_before(i - off, dims).rgb)) * (0.5 + fu.a.y * 4.0);
        let res = mix(vec3<f32>(clamp(0.5 + diff, 0.0, 1.0)), clamp(rgb0 + vec3<f32>(diff * 0.7), vec3<f32>(0.0), vec3<f32>(1.0)), fu.a.w);
        out_c = vec4<f32>(res * a, a);
    } else if (kind == 47) {
        if (a <= 1e-5) { return kept(i, orig); }
        let ang = fu.a.y * 6.2831853;
        let eps = inv * 2.0;
        let al = textureSampleLevel(src, smp, clamp(uv - vec2<f32>(eps.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0)), 0.0).a;
        let ar = textureSampleLevel(src, smp, clamp(uv + vec2<f32>(eps.x, 0.0), vec2<f32>(0.0), vec2<f32>(1.0)), 0.0).a;
        let au = textureSampleLevel(src, smp, clamp(uv - vec2<f32>(0.0, eps.y), vec2<f32>(0.0), vec2<f32>(1.0)), 0.0).a;
        let ad = textureSampleLevel(src, smp, clamp(uv + vec2<f32>(0.0, eps.y), vec2<f32>(0.0), vec2<f32>(1.0)), 0.0).a;
        let d = dot(vec2<f32>(ar - al, ad - au) * (0.5 + fu.a.z * 6.0) * 8.0, vec2<f32>(cos(ang), sin(ang)));
        let res = clamp(rgb0 * (1.0 - clamp(-d, 0.0, 1.0) * fu.b.x * 0.7) + vec3<f32>(clamp(d, 0.0, 1.0) * fu.a.w * 0.75), vec3<f32>(0.0), vec3<f32>(1.0));
        out_c = vec4<f32>(res * a, a);
    } else if (kind == 48) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let choke = mix(0.25, 0.75, fu.a.y);
        let w = mix(0.35, 0.03, fu.a.z);
        let na = smoothstep(choke - w, choke + w, bl.a);
        let col = select(select(vec3<f32>(0.0), bl.rgb / max(bl.a, 1e-5), bl.a > 1e-5), rgb0, a > 0.1);
        out_c = vec4<f32>(col * na, na);
    } else if (kind == 49) {
        let sc = 0.01 + fu.a.y * 0.08;
        let oct = clamp(i32(round(1.0 + fu.a.z * 4.0)), 1, 5);
        let seed = fu.a.w * 47.0;
        let n = vec2<f32>(fx_fbm(pos.xy * sc + vec2<f32>(seed, 11.3), oct) - 0.5, fx_fbm(pos.xy * sc + vec2<f32>(37.1, seed), oct) - 0.5);
        out_c = fx_sample_before(uv + n * (fu.a.x * 36.0) * inv);
    } else if (kind == 50) {
        if (a <= 1e-5) { return kept(i, orig); }
        let bands = max(2.0, round(2.0 + fu.a.x * 10.0));
        let sens = 0.1 + (1.0 - fu.a.z) * 0.55;
        let l_l = fx_luma(fx_load_before(i + vec2<i32>(-1, 0), dims).rgb);
        let l_r = fx_luma(fx_load_before(i + vec2<i32>( 1, 0), dims).rgb);
        let l_u = fx_luma(fx_load_before(i + vec2<i32>( 0,-1), dims).rgb);
        let l_d = fx_luma(fx_load_before(i + vec2<i32>( 0, 1), dims).rgb);
        let ed = smoothstep(sens * 0.5, sens, length(vec2<f32>(l_r - l_l, l_d - l_u)) * 2.2);
        let hsv = fx_rgb2hsv(rgb0);
        let cel = fx_hsv2rgb(vec3<f32>(hsv.x, clamp(hsv.y * (0.5 + fu.a.w * 1.1), 0.0, 1.0), clamp(floor(hsv.z * bands + 0.5) / bands, 0.0, 1.0)));
        out_c = vec4<f32>(mix(cel, vec3<f32>(0.05, 0.05, 0.07), ed * fu.a.y) * a, a);
    } else if (kind == 51) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let wid = 0.06 + fu.a.y * 0.42;
        let show_orig = step(0.5, fu.b.y);
        let ring = abs(fract(bl.a * (1.0 + fu.a.x * 11.0)) - 0.5) * 2.0;
        let m = (1.0 - smoothstep(wid * 0.7, wid, ring)) * step(0.03, bl.a) * step(bl.a, 0.98) * fu.b.x;
        out_c = orig * show_orig + vec4<f32>(fc0 * m, m) * (1.0 - orig.a * show_orig);
    } else if (kind == 52) {
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let show_orig = step(0.5, fu.b.x);
        let ga = smoothstep(0.02, 0.92, bl.a) * fu.a.w;
        let gcol = mix(fc1, fc0, bl.a);
        out_c = orig * show_orig + vec4<f32>(gcol * ga, ga) * (1.0 - orig.a * show_orig);
    } else if (kind == 53) {
        if (a <= 1e-5) { return kept(i, orig); }
        let pitch = 3.0 + fu.a.x * 45.0;
        let ang = fu.a.y * 3.14159265;
        let wave = abs(fract((pos.x * cos(ang) + pos.y * sin(ang)) / pitch) - 0.5) * 2.0;
        let l = clamp((fx_luma(rgb0) - 0.5) * (0.5 + fu.a.z * 1.8) + 0.5, 0.0, 1.0);
        let ink = smoothstep(l - 0.08, l + 0.08, wave);
        let col = mix(mix(vec3<f32>(0.97), vec3<f32>(0.05), ink), mix(vec3<f32>(0.97), rgb0, ink), step(0.5, fu.b.x));
        out_c = vec4<f32>(mix(rgb0, col, fu.a.w) * a, a);
    } else if (kind == 54) {
        if (a <= 1e-5) { return kept(i, orig); }
        let pitch = 3.0 + fu.a.x * 39.0;
        let base_a = fu.a.y * 1.5707963;
        let cmy = vec3<f32>(1.0) - rgb0;
        let k = min(cmy.x, min(cmy.y, cmy.z)) * fu.a.w;
        let cmy_n = clamp((cmy - vec3<f32>(k)) / max(1.0 - k, 0.05), vec3<f32>(0.0), vec3<f32>(1.0));
        let dc = screen_dot(pos.xy, base_a + 0.2618, pitch, cmy_n.x);
        let dm = screen_dot(pos.xy, base_a + 1.3090, pitch, cmy_n.y);
        let dy = screen_dot(pos.xy, base_a, pitch, cmy_n.z);
        let dk = screen_dot(pos.xy, base_a + 0.7854, pitch, k);
        let out_rgb = clamp((vec3<f32>(1.0) - vec3<f32>(dc, dm, dy)) * (1.0 - dk), vec3<f32>(0.0), vec3<f32>(1.0));
        out_c = vec4<f32>(mix(rgb0, out_rgb, fu.a.z) * a, a);
    } else if (kind == 55) {
        let thick = 1.0 + fu.a.x * 7.0;
        let sc = 0.02 + fu.a.z * 0.08;
        let seed = fu.b.y * 61.0;
        let n = vec2<f32>(fx_fbm(pos.xy * sc + vec2<f32>(seed, 7.1), 3) - 0.5, fx_fbm(pos.xy * sc + vec2<f32>(19.3, seed), 3) - 0.5);
        let wuv = uv + n * (fu.a.y * 18.0) * inv;
        let c0 = fx_sample_before(wuv);
        let c1 = fx_sample_before(wuv + vec2<f32>(thick, 0.0) * inv);
        let c2 = fx_sample_before(wuv + vec2<f32>(0.0, thick) * inv);
        let d_a = abs(c0.a - c1.a) + abs(c0.a - c2.a);
        let d_l = abs(fx_luma(c0.rgb) - fx_luma(c1.rgb)) + abs(fx_luma(c0.rgb) - fx_luma(c2.rgb));
        let bolt = smoothstep(0.18, 0.65, max(d_a, d_l) * 2.2);
        let glow = fu.b.x * 2.2;
        let elec = fc0 * bolt * glow + vec3<f32>(1.0) * smoothstep(0.55, 0.95, bolt) * 0.9;
        let oa = clamp(max(a, bolt * min(glow, 1.0)), 0.0, 1.0);
        out_c = vec4<f32>(clamp(orig.rgb + elec, vec3<f32>(0.0), vec3<f32>(oa)), oa);
    } else if (kind == 56) {
        let sz = max(3.0, 3.0 + fu.a.x * 45.0);
        let lv = max(2.0, round(2.0 + fu.a.y * 10.0));
        let gap = fu.a.z * 0.28;
        let cf = fract(pos.xy / sz);
        let sc = fx_sample_before((floor(pos.xy / sz) + vec2<f32>(0.5)) * sz * inv);
        if (sc.a <= 1e-5) { return kept(i, vec4<f32>(0.0)); }
        let sr = clamp((sc.rgb / max(sc.a, 1e-5) - vec3<f32>(0.5)) * (0.5 + fu.a.w * 1.6) + vec3<f32>(0.5), vec3<f32>(0.0), vec3<f32>(1.0));
        let q = floor(sr * (lv - 1.0) + vec3<f32>(0.5)) / (lv - 1.0);
        let inside = step(gap, cf.x) * step(gap, cf.y) * step(cf.x, 1.0 - gap) * step(cf.y, 1.0 - gap);
        let tile_rgb = mix(q * 0.22, clamp(q * (0.88 + 0.24 * (1.0 - cf.y) - 0.12 * cf.x), vec3<f32>(0.0), vec3<f32>(1.0)), inside);
        out_c = vec4<f32>(tile_rgb * sc.a, sc.a);
    }

    return kept(i, valid(out_c));
}
// ============================================================================
// AbsentMotion-inspired Matte / Mask / Key (57..69) & Distortion / Warp (70..85)
// ============================================================================

fn fx_sample_sharp(uv: vec2<f32>) -> vec4<f32> {
    let q = clamp(uv, vec2<f32>(0.0005), vec2<f32>(0.9995));
    return textureSampleLevel(src, smp, q, 0.0);
}

fn fx_sample_sharp_zero(uv: vec2<f32>) -> vec4<f32> {
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) { return vec4<f32>(0.0); }
    return textureSampleLevel(src, smp, uv, 0.0);
}

fn fx_load_backdrop(px: vec2<f32>) -> vec4<f32> {
    let td = vec2<i32>(textureDimensions(table, 0));
    if (td.y <= 4) {
        return vec4<f32>(0.0);
    }
    let q = clamp(px - vec2<f32>(0.5), vec2<f32>(0.0), vec2<f32>(f32(td.x - 1), f32(td.y - 1)));
    let i0 = vec2<i32>(floor(q));
    let i1 = min(i0 + vec2<i32>(1), td - vec2<i32>(1));
    let f = fract(q);
    let c00 = textureLoad(table, i0, 0);
    let c10 = textureLoad(table, vec2<i32>(i1.x, i0.y), 0);
    let c01 = textureLoad(table, vec2<i32>(i0.x, i1.y), 0);
    let c11 = textureLoad(table, i1, 0);
    return mix(mix(c00, c10, f.x), mix(c01, c11, f.x), f.y);
}

fn fx_frosted_backdrop(px: vec2<f32>, frost: f32) -> vec4<f32> {
    var s = fx_load_backdrop(px);
    if (frost < 0.5) { return s; }
    s = s * 0.2;
    for (var k: i32 = 0; k < 8; k = k + 1) {
        let a = f32(k) * 0.7853982;
        let r = frost * select(0.55, 1.0, (k % 2) == 0);
        s = s + fx_load_backdrop(px + vec2<f32>(cos(a), sin(a)) * r) * 0.1;
    }
    return s;
}

fn fx_hash22(p: vec2<f32>) -> vec2<f32> {
    return vec2<f32>(
        fx_hash12(p + vec2<f32>(11.7, 29.3)),
        fx_hash12(p + vec2<f32>(73.1, 19.7))
    );
}

fn fx_rrect_grad(p: vec2<f32>, half_sz: vec2<f32>, r_in: f32) -> vec3<f32> {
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

fn fx_voronoi(p: vec2<f32>, seed: f32) -> vec4<f32> {
    let n = floor(p);
    let f = fract(p);
    var md1 = 8.0;
    var md2 = 8.0;
    var best_id = vec2<f32>(0.0);
    for (var j: i32 = -1; j <= 1; j = j + 1) {
        for (var k: i32 = -1; k <= 1; k = k + 1) {
            let g = vec2<f32>(f32(k), f32(j));
            let cell = n + g;
            let o = fx_hash22(cell + vec2<f32>(seed * 31.7, seed * 17.3));
            let r = g + (vec2<f32>(0.12) + o * 0.76) - f;
            let d = length(r);
            if (d < md1) {
                md2 = md1;
                md1 = d;
                best_id = cell;
            } else if (d < md2) {
                md2 = d;
            }
        }
    }
    let edge = clamp(md2 - md1, 0.0, 2.0);
    return vec4<f32>(best_id.x, best_id.y, md1, edge);
}

@fragment
fn fs_fx_matte(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims_f = max(fu.size.xy, vec2<f32>(1.0));
    let uv = pos.xy / dims_f;
    let kind = i32(round(fu.c.x));
    let fc0 = fx_unpack_rgb(fu.c.y);
    let orig = textureLoad(before, i, 0);
    let a = orig.a;
    let rgb0 = select(vec3<f32>(0.0), clamp(orig.rgb / max(a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), a > 1e-5);
    var out_c = orig;

    if (kind == 57) {
        // Vignette (57): color tint or alpha punch, aspect-aware roundness, softness, strength, invert
        let center = vec2<f32>(fu.b.x, fu.b.y);
        let asp = dims_f.x / dims_f.y;
        let dp = (uv - center) * 2.0;
        let circ = vec2<f32>(dp.x * max(asp, 1.0), dp.y * max(1.0 / asp, 1.0));
        let d_rect = max(abs(dp.x), abs(dp.y));
        let d_ell = length(dp);
        let d_cir = length(circ);
        let r_param = fu.a.w;
        var dist = d_ell;
        if (r_param < 0.5) {
            dist = mix(d_rect, d_ell, r_param * 2.0);
        } else {
            dist = mix(d_ell, d_cir, (r_param - 0.5) * 2.0);
        }
        let inner = mix(0.05, 1.18, fu.a.x);
        let soft = max(0.02, fu.a.y * 1.15);
        var vig = smoothstep(inner - soft * 0.45, inner + soft * 0.85, dist);
        if (fu.b.w > 0.5) { vig = 1.0 - vig; }
        let m = clamp(vig * fu.a.z, 0.0, 1.0);
        if (fu.b.z > 0.5) {
            let na = a * (1.0 - m);
            out_c = vec4<f32>(rgb0 * na, na);
        } else {
            let res = mix(rgb0, fc0, m);
            out_c = vec4<f32>(res * a, a);
        }
    } else if (kind == 58) {
        // Matte Choker (58): blurred alpha choke/expand with crisp anti-aliased edge
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let choke = mix(0.04, 0.96, fu.a.y);
        let soft = mix(0.015, 0.48, fu.a.z) * mix(1.35, 0.35, fu.a.w);
        var na = smoothstep(choke - soft, choke + soft, bl.a);
        if (fu.b.x > 0.5) { na = 1.0 - na; }
        let bl_rgb = select(vec3<f32>(0.0), clamp(bl.rgb / max(bl.a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), bl.a > 1e-5);
        let col = select(bl_rgb, rgb0, a > 0.12);
        out_c = vec4<f32>(col * na, na);
    } else if (kind == 59) {
        // Matte Fringe (59): edge halo cleanup / colored fringe trim
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        let choke = mix(0.10, 0.90, fu.a.y);
        let soft = max(0.02, fu.a.z * 0.42);
        let na = smoothstep(choke - soft, choke + soft, bl.a);
        let rim = clamp(4.0 * na * (1.0 - na), 0.0, 1.0);
        let bl_rgb = select(vec3<f32>(0.0), clamp(bl.rgb / max(bl.a, 1e-5), vec3<f32>(0.0), vec3<f32>(1.0)), bl.a > 1e-5);
        var col = select(bl_rgb, rgb0, a > 0.15);
        if (fu.b.x > 0.5) {
            // Pull inner un-contaminated color outward toward the fringe
            col = mix(col, bl_rgb, rim * 0.65);
        }
        col = mix(col, fc0, rim * fu.a.w);
        out_c = vec4<f32>(col * na, na);
    } else if (kind == 60) {
        // Chroma Key (60)
        if (a > 1e-5) {
            let yuv_c = to_yuv(rgb0);
            let yuv_k = to_yuv(fc0);
            let cd = length(yuv_c.yz - yuv_k.yz);
            let tol = 0.04 + fu.a.x * 0.65;
            let fth = max(0.015, fu.a.y * 0.45);
            var keep = smoothstep(tol, tol + fth, cd);
            if (fu.a.w > 0.5) { keep = 1.0 - keep; }
            let spill = (1.0 - smoothstep(tol, tol + fth * 2.2, cd)) * fu.a.z;
            let luma = fx_luma(rgb0);
            let res = mix(rgb0, vec3<f32>(luma), clamp(spill, 0.0, 1.0));
            let na = a * keep;
            out_c = vec4<f32>(res * na, na);
        }
    } else if (kind == 61) {
        // Advanced Chroma Key (61): HSV hue/sat/luma key + spill suppress + optional blur choke
        let bl = textureSampleLevel(src, smp, uv, 0.0);
        if (a > 1e-5) {
            let hc = fx_rgb2hsv(rgb0);
            let hk = fx_rgb2hsv(fc0);
            let hd = fx_hue_dist(hc.x, hk.x);
            let h_range = 0.02 + fu.a.x * 0.42;
            let fth = max(0.015, fu.a.w * 0.30);
            let h_match = 1.0 - smoothstep(h_range, h_range + fth, hd);
            let s_match = smoothstep(fu.a.y * 0.85, fu.a.y * 0.85 + max(fth * 0.6, 0.03), hc.y);
            let v_match = smoothstep(fu.a.z * 0.85, fu.a.z * 0.85 + max(fth * 0.6, 0.03), hc.z);
            var key_m = h_match * s_match * v_match;
            var keep = 1.0 - key_m;
            if (abs(fu.b.y - 0.5) > 0.015) {
                let c_thr = mix(0.15, 0.85, fu.b.y);
                keep = clamp(keep * smoothstep(c_thr - 0.12, c_thr + 0.12, bl.a), 0.0, 1.0);
            }
            if (fu.b.z > 0.5) { keep = 1.0 - keep; }
            let spill_m = (1.0 - smoothstep(h_range, h_range + fth * 2.6, hd)) * s_match * fu.b.x;
            let luma = fx_luma(rgb0);
            let res = mix(rgb0, vec3<f32>(luma), clamp(spill_m, 0.0, 1.0));
            let na = a * keep;
            out_c = vec4<f32>(res * na, na);
        }
    } else if (kind == 62) {
        // Key Spill Cleaner (62)
        if (a > 1e-5) {
            let hc = fx_rgb2hsv(rgb0);
            let hk = fx_rgb2hsv(fc0);
            let hd = fx_hue_dist(hc.x, hk.x);
            let tol = 0.04 + fu.a.x * 0.42;
            let m = (1.0 - smoothstep(tol * 0.45, tol, hd)) * smoothstep(0.08, 0.35, hc.y) * fu.a.y;
            let luma = fx_luma(rgb0);
            let neutral = mix(rgb0, vec3<f32>(luma), fu.a.w);
            let shift = fx_hsv2rgb(vec3<f32>(fract(hc.x + 0.5), hc.y * (1.0 - fu.a.w * 0.75), hc.z));
            var res = mix(rgb0, mix(shift, neutral, 0.75), clamp(m, 0.0, 1.0));
            let nl = max(fx_luma(res), 1e-4);
            res = clamp(mix(res, res * (luma / nl), fu.a.z * m), vec3<f32>(0.0), vec3<f32>(1.0));
            out_c = vec4<f32>(res * a, a);
        }
    } else if (kind == 63) {
        // Luma Key (63)
        if (a > 1e-5) {
            let l = fx_luma(rgb0);
            let lo = min(fu.a.x, fu.a.y);
            let hi = max(fu.a.x, fu.a.y);
            let fth = max(0.01, fu.a.z * 0.45);
            let m_lo = smoothstep(lo - fth * 0.5, lo + fth * 0.5, l);
            let m_hi = 1.0 - smoothstep(hi - fth * 0.5, hi + fth * 0.5, l);
            var keep = clamp(m_lo * m_hi, 0.0, 1.0);
            if (fu.a.w > 0.5) { keep = 1.0 - keep; }
            let na = a * keep;
            let out_rgb = select(rgb0 * a, rgb0 * na, fu.b.x > 0.5);
            out_c = vec4<f32>(min(out_rgb, vec3<f32>(na)), na);
        }
    } else if (kind == 64) {
        // Difference Matte (64)
        if (a > 1e-5) {
            let diff = length(rgb0 - fc0) * (0.5 + fu.a.z * 1.5);
            let tol = fu.a.x * 1.25;
            let fth = max(0.015, fu.a.y * 0.65);
            var keep = smoothstep(tol, tol + fth, diff);
            if (fu.a.w > 0.5) { keep = 1.0 - keep; }
            let na = a * keep;
            out_c = vec4<f32>(rgb0 * na, na);
        }
    } else if (kind == 65) {
        // Luma Stamper (65): converts brightness into alpha matte
        if (a > 1e-5) {
            let l = clamp((fx_luma(rgb0) - 0.5) * (0.5 + fu.a.z * 2.2) + 0.5, 0.0, 1.0);
            let soft = max(0.015, fu.a.y * 0.65);
            var m = smoothstep(fu.a.x - soft, fu.a.x + soft, l);
            if (fu.a.w > 0.5) { m = 1.0 - m; }
            let na = a * m;
            let col = select(rgb0, fc0, fu.b.x > 0.5);
            out_c = vec4<f32>(col * na, na);
        }
    } else if (kind == 66) {
        // Solid Matte (66)
        let boost = pow(clamp(a, 0.0, 1.0), mix(2.2, 0.25, fu.a.y));
        var na = select(boost, 1.0 - boost, fu.a.z > 0.5);
        na = clamp(na * fu.a.x, 0.0, 1.0);
        let col = select(fc0, rgb0, fu.a.w > 0.5);
        out_c = vec4<f32>(col * na, na);
    } else if (kind == 67) {
        // Crop (67): left, right, top, bottom + feather + rounded corners + invert
        let l_c = fu.a.x * 0.5;
        let r_c = 1.0 - fu.a.y * 0.5;
        let t_c = fu.a.z * 0.5;
        let b_c = 1.0 - fu.a.w * 0.5;
        let c_mid = vec2<f32>((l_c + r_c) * 0.5, (t_c + b_c) * 0.5) * dims_f;
        let h_sz = max(vec2<f32>((r_c - l_c) * 0.5, (b_c - t_c) * 0.5) * dims_f, vec2<f32>(1.0));
        let rad = fu.b.y * min(h_sz.x, h_sz.y);
        let d = fx_rrect_grad(pos.xy - c_mid, h_sz, rad).x;
        let fth = max(1.0, fu.b.x * min(dims_f.x, dims_f.y) * 0.25);
        var m = 1.0 - smoothstep(-fth * 0.5, fth * 0.5, d);
        if (fu.b.z > 0.5) { m = 1.0 - m; }
        let na = a * m;
        out_c = vec4<f32>(rgb0 * na, na);
    } else if (kind == 68) {
        // Wipe (68): linear angled wipe
        let ang = fu.a.y * 6.2831853;
        let dir = vec2<f32>(cos(ang), sin(ang));
        let proj = dot(uv - vec2<f32>(0.5), dir) + 0.5;
        let edge = mix(-0.22, 1.22, fu.a.x);
        let fth = max(0.004, fu.a.z * 0.45);
        var m = smoothstep(edge - fth, edge + fth, proj);
        if (fu.a.w > 0.5) { m = 1.0 - m; }
        let na = a * m;
        out_c = vec4<f32>(rgb0 * na, na);
    } else if (kind == 69) {
        // Radial Wipe (69)
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let dp = uv - ctr;
        var ang = atan2(dp.y, dp.x) - fu.a.y * 6.2831853;
        if (fu.b.y > 0.5) { ang = -ang; }
        let norm_a = fract(ang / 6.2831853);
        let fth = max(0.002, fu.b.x * 0.18);
        let m = smoothstep(fu.a.x - fth, fu.a.x + fth, norm_a);
        let na = a * m;
        out_c = vec4<f32>(rgb0 * na, na);
    } else if (kind == 88) {
        // Vaporize (88): Progress-driven top-down erase into drifting dust specks
        let prog = clamp(fu.a.x, 0.0, 1.0);
        if (prog > 0.001) {
            let px = 1.5 + fu.a.y * 9.0;
            let sp = px * 1.6;
            let drift_dist = 16.0 + fu.a.z * 210.0;
            let ang = (fu.a.w - 0.5) * 6.2831853 - 1.5707963;
            let dir = vec2<f32>(cos(ang), sin(ang));
            let perp = vec2<f32>(-dir.y, dir.x);
            let density = fu.b.x;
            let soft = fu.b.y;
            let use_layer_col = fu.b.z > 0.5;
            let life = 0.38;
            let h_life = max(dims_f.y * life, px * 6.0);
            let col_id = floor(pos.x / px);
            let rag = (fx_hash12(vec2<f32>(col_id * 1.73 + 3.0, 11.1)) - 0.5) * soft * 24.0 * px;
            let erase_y = prog * (1.0 + life) * dims_f.y;
            var base_c = select(vec4<f32>(0.0), orig, pos.y >= erase_y + rag);
            var best_a = 0.0;
            var best_rgb = fc0;
            let pitch = max(sp, px * 2.0);
            if (prog < 0.998 && density > 0.005) {
                for (var m: i32 = 0; m < 3; m = m + 1) {
                    let mf = f32(m);
                    let spd = select(select(1.35, 0.90, m == 1), 0.52, m == 0);
                    let vel = dir * (drift_dist * spd);
                    let k = vel.y / h_life;
                    let sy = select(pos.y - vel.y * 0.35, (pos.y - k * erase_y) / (1.0 - k), abs(1.0 - k) > 0.15);
                    let est_age = clamp((erase_y - sy) / h_life, 0.0, 1.0);
                    let base_cell = floor((pos.xy - vel * est_age) / pitch);
                    for (var dy: i32 = -1; dy <= 1; dy = dy + 1) {
                        for (var dx: i32 = -1; dx <= 1; dx = dx + 1) {
                            let c = base_cell + vec2<f32>(f32(dx), f32(dy));
                            let src_pt = (c + vec2<f32>(0.5)) * pitch;
                            if (src_pt.x >= 0.0 && src_pt.x <= dims_f.x && src_pt.y >= 0.0 && src_pt.y <= dims_f.y) {
                                let c_rag = (fx_hash12(vec2<f32>(floor(src_pt.x / px) * 1.73 + 3.0, 11.1)) - 0.5) * soft * 24.0 * px;
                                let age = (erase_y + c_rag - src_pt.y) / h_life;
                                if (age > 0.0 && age < 1.0) {
                                    let h1 = fx_hash12(c + vec2<f32>(mf * 23.1 + 5.0, 7.0));
                                    if (h1 <= density * (1.0 - age * 0.55) * (0.88 - mf * 0.14)) {
                                        let h2 = fx_hash12(c * 1.9 + vec2<f32>(mf * 41.7, 31.0));
                                        let h3 = fx_hash12(c * 2.7 + vec2<f32>(mf * 67.3, 59.0));
                                        let sway = clamp((h2 - 0.5) * 0.55 * drift_dist * age, -pitch * 0.65, pitch * 0.65);
                                        let along = drift_dist * spd * age;
                                        let landed = src_pt + dir * along + perp * sway;
                                        let dd = abs(pos.xy - landed);
                                        if (dd.x <= sp * 0.5 && dd.y <= sp * 0.5) {
                                            let sc = fx_sample_sharp(src_pt / dims_f);
                                            if (sc.a > 0.08) {
                                                let srgb = clamp(sc.rgb / max(sc.a, 1e-4), vec3<f32>(0.0), vec3<f32>(1.0));
                                                let fade = (1.0 - smoothstep(0.45, 1.0, age)) * (0.68 + 0.32 * h3) * sc.a;
                                                if (fade > best_a) {
                                                    best_a = fade;
                                                    best_rgb = select(fc0, srgb, use_layer_col);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (best_a > 0.002) {
                let dust = vec4<f32>(best_rgb * best_a, best_a);
                out_c = dust + base_c * (1.0 - dust.a);
            } else {
                out_c = base_c;
            }
        }
    } else if (kind == 89) {
        // Block Dissolve (89): Progress-driven random block cutout
        let prog = clamp(fu.a.x, 0.0, 1.0);
        let bsz = 4.0 + fu.a.y * 140.0;
        let sx = pow(2.0, (fu.a.z - 0.5) * 3.0);
        let sy = pow(2.0, (fu.a.w - 0.5) * 3.0);
        let fade = fu.b.x * 0.45;
        let seed = fu.b.y * 57.0;
        let cell_sz = max(vec2<f32>(bsz * sx, bsz * sy), vec2<f32>(2.0));
        let cell = floor((pos.xy - dims_f * 0.5) / cell_sz);
        let h = fx_hash12(cell + vec2<f32>(seed * 11.7, seed * 5.3));
        let m = prog * (1.0 + 2.0 * fade) - fade;
        let keep = select(step(prog, h), smoothstep(m - fade, m + fade, h), fade > 0.002);
        out_c = orig * keep;
    }

    return kept(i, valid(out_c));
}

@fragment
fn fs_fx_distort(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let i = vec2<i32>(pos.xy);
    let dims_f = max(fu.size.xy, vec2<f32>(1.0));
    let uv = pos.xy / dims_f;
    let inv = vec2<f32>(1.0) / dims_f;
    let min_dim = max(min(dims_f.x, dims_f.y), 1.0);
    let asp = dims_f.x / dims_f.y;
    let kind = i32(round(fu.c.x));
    let fc0 = fx_unpack_rgb(fu.c.y);
    let orig = textureLoad(before, i, 0);
    var out_c = orig;

    if (kind == 70) {
        // Glass (70): AbsentMotion-style beveled glass using layer silhouette (alpha) to refract layers below
        if (orig.a <= 0.001) {
            out_c = vec4<f32>(0.0);
        } else {
            let td = vec2<i32>(textureDimensions(table, 0));
            let has_bg = td.y > 4;
            let blur_px = 2.0 + fu.a.x * 90.0;
            let refr_px = (fu.a.y - 0.5) * 260.0;
            let ang = fu.a.z * 6.2831853;
            let hl_amt = fu.a.w;
            let tint_amt = fu.b.x;
            let disp_amt = fu.b.y;
            let e = max(blur_px * 0.16, 1.5);
            let h_r = textureSampleLevel(src, smp, clamp((pos.xy + vec2<f32>(e, 0.0)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_l = textureSampleLevel(src, smp, clamp((pos.xy - vec2<f32>(e, 0.0)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_d = textureSampleLevel(src, smp, clamp((pos.xy + vec2<f32>(0.0, e)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_u = textureSampleLevel(src, smp, clamp((pos.xy - vec2<f32>(0.0, e)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let g = vec2<f32>(h_r - h_l, h_d - h_u) / (2.0 * e);
            let n = normalize(vec3<f32>(-g * max(blur_px, 1.0), 1.0));
            let edge = clamp(length(n.xy), 0.0, 1.0);
            let bend = -n.xy * refr_px;
            let k = disp_amt * 0.45 * edge;
            var bg_r: vec4<f32>;
            var bg_g: vec4<f32>;
            var bg_b: vec4<f32>;
            if (has_bg) {
                bg_r = fx_load_backdrop(pos.xy + bend * (1.0 + k));
                bg_g = fx_load_backdrop(pos.xy + bend);
                bg_b = fx_load_backdrop(pos.xy + bend * (1.0 - k));
            } else {
                bg_r = fx_sample_sharp((pos.xy + bend * (1.0 + k)) * inv);
                bg_g = fx_sample_sharp((pos.xy + bend) * inv);
                bg_b = fx_sample_sharp((pos.xy + bend * (1.0 - k)) * inv);
            }
            var rgb = vec3<f32>(
                bg_r.r / max(bg_r.a, 1e-4),
                bg_g.g / max(bg_g.a, 1e-4),
                bg_b.b / max(bg_b.a, 1e-4)
            );
            rgb = select(vec3<f32>(0.0), clamp(rgb, vec3<f32>(0.0), vec3<f32>(1.0)), bg_g.a > 1e-4);
            rgb = mix(rgb, rgb * fc0, tint_amt);
            let l = normalize(vec3<f32>(cos(ang), -sin(ang), 0.6));
            let refl = reflect(-l, n);
            let spec = pow(max(refl.z, 0.0), 30.0);
            let shine = clamp((spec + (1.0 - n.z) * 0.55) * hl_amt, 0.0, 1.0);
            let alpha = max(bg_g.a, shine);
            let final_rgb = clamp(rgb * bg_g.a / max(alpha, 0.001) + vec3<f32>(shine), vec3<f32>(0.0), vec3<f32>(1.0));
            out_c = vec4<f32>(final_rgb * alpha, alpha) * orig.a;
        }
    } else if (kind == 71) {
        // Liquid Glass (71): AbsentMotion-style silhouette liquid glass (refraction + frost + rainbow edge + rim)
        if (orig.a <= 0.001) {
            out_c = vec4<f32>(0.0);
        } else {
            let td = vec2<i32>(textureDimensions(table, 0));
            let has_bg = td.y > 4;
            let blur_px = 3.0 + fu.a.x * 115.0;
            let refr_px = (fu.a.y - 0.5) * 320.0;
            let frost_px = fu.a.z * 32.0;
            let disp_amt = fu.a.w;
            let ang = fu.b.x * 6.2831853;
            let hl_amt = fu.b.y;
            let tint_amt = fu.b.z;
            let e = max(blur_px * 0.15, 1.5);
            let h_r = textureSampleLevel(src, smp, clamp((pos.xy + vec2<f32>(e, 0.0)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_l = textureSampleLevel(src, smp, clamp((pos.xy - vec2<f32>(e, 0.0)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_d = textureSampleLevel(src, smp, clamp((pos.xy + vec2<f32>(0.0, e)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let h_u = textureSampleLevel(src, smp, clamp((pos.xy - vec2<f32>(0.0, e)) * inv, vec2<f32>(0.0005), vec2<f32>(0.9995)), 0.0).a;
            let g = vec2<f32>(h_r - h_l, h_d - h_u) / (2.0 * e);
            let n = normalize(vec3<f32>(-g * max(blur_px, 1.0), 1.0));
            let edge = clamp(length(n.xy), 0.0, 1.0);
            let bend = -n.xy * refr_px * (0.35 + 0.65 * edge);
            let k = clamp(disp_amt, 0.0, 1.0) * 0.65 * edge;
            var mid: vec4<f32>;
            var bg_r: vec4<f32>;
            var bg_b: vec4<f32>;
            if (has_bg) {
                mid = fx_frosted_backdrop(pos.xy + bend, frost_px);
                bg_r = fx_frosted_backdrop(pos.xy + bend * (1.0 + k), frost_px);
                bg_b = fx_frosted_backdrop(pos.xy + bend * (1.0 - k), frost_px);
            } else {
                mid = fx_sample_sharp((pos.xy + bend) * inv);
                bg_r = fx_sample_sharp((pos.xy + bend * (1.0 + k)) * inv);
                bg_b = fx_sample_sharp((pos.xy + bend * (1.0 - k)) * inv);
            }
            var rgb = vec3<f32>(
                bg_r.r / max(bg_r.a, 1e-4),
                mid.g / max(mid.a, 1e-4),
                bg_b.b / max(bg_b.a, 1e-4)
            );
            rgb = select(fc0, clamp(rgb, vec3<f32>(0.0), vec3<f32>(1.0)), mid.a > 1e-4);
            rgb = mix(rgb, fc0, tint_amt);
            let toward = vec2<f32>(cos(ang), -sin(ang));
            let l = normalize(vec3<f32>(toward, 0.6));
            let refl = reflect(-l, n);
            let spec = pow(max(refl.z, 0.0), 40.0);
            let facing = select(0.0, dot(n.xy / max(edge, 1e-4), toward), edge > 0.001);
            let rim = edge * edge * edge * (0.9 * max(facing, 0.0) + 0.45 * max(-facing, 0.0));
            let shine = clamp((spec * 0.6 + rim) * hl_amt, 0.0, 1.0);
            let alpha = max(max(mid.a, shine), tint_amt * 0.6);
            let final_rgb = clamp(rgb * max(mid.a, tint_amt * 0.6) / max(alpha, 0.001) + vec3<f32>(shine), vec3<f32>(0.0), vec3<f32>(1.0));
            out_c = vec4<f32>(final_rgb * alpha, alpha) * orig.a;
        }
    } else if (kind == 72) {
        // Broken Glass (72): Progress-driven Shatter (cracks spread -> shards break apart, spin, 3D tilt & fall)
        let prog = clamp(fu.a.x, 0.0, 1.0);
        if (prog <= 0.001) {
            out_c = orig;
        } else {
            let pieces = 5.0 + fu.a.y * 22.0;
            let force = fu.a.z * 0.55;
            let spin_max = fu.a.w * 4.5;
            let tilt_amt = fu.b.x;
            let grav = (fu.b.y - 0.5) * 1.4;
            let impact = vec2<f32>(fu.b.z, fu.b.w);
            let tau = clamp((prog - 0.22) / 0.78, 0.0, 1.0);
            let crack_reach = clamp(prog / 0.28, 0.0, 1.0) * 1.65;
            let fall = vec2<f32>(0.0, grav * tau * tau * 0.55);
            let vp_base = vec2<f32>((uv.x - impact.x) * asp, uv.y - impact.y);
            let vor = fx_voronoi(vp_base * pieces + vec2<f32>(17.3, 9.1), 0.37);
            let h1 = fx_hash22(vor.xy + vec2<f32>(11.7, 29.3));
            let h2 = fx_hash22(vor.xy + vec2<f32>(53.1, 19.7));
            let shard_ctr = (vor.xy + vec2<f32>(0.5) - vec2<f32>(17.3, 9.1)) / pieces;
            let r_ctr = length(shard_ctr);
            let out_dir = shard_ctr / max(r_ctr, 1e-3);
            let speed = (0.45 + 0.95 * h1.x) * (1.2 - 0.45 * clamp(r_ctr, 0.0, 1.0));
            let shift = out_dir * (force * speed * tau) + fall;
            let local_p = vp_base - shard_ctr - shift;
            let theta = (h1.y - 0.5) * 2.0 * spin_max * tau;
            let ct = cos(theta);
            let st = sin(theta);
            let rot_p = vec2<f32>(local_p.x * ct + local_p.y * st, -local_p.x * st + local_p.y * ct);
            let tilt_s = 1.0 + (h2.x - 0.5) * 0.85 * tilt_amt * tau;
            let src_rel = shard_ctr + vec2<f32>(rot_p.x / max(abs(tilt_s), 0.25), rot_p.y);
            let src_uv = impact + vec2<f32>(src_rel.x / asp, src_rel.y);
            let vor_src = fx_voronoi(src_rel * pieces + vec2<f32>(17.3, 9.1), 0.37);
            let same_shard = select(0.0, 1.0, length(vor_src.xy - vor.xy) < 0.5);
            let col = fx_sample_sharp_zero(src_uv) * same_shard;
            let hit_dist = length(vp_base);
            let crack_vis = (1.0 - smoothstep(crack_reach - 0.14, crack_reach, hit_dist)) * (1.0 - smoothstep(0.0, 0.25, tau));
            let crack_line = (1.0 - smoothstep(0.008, 0.032, vor.w)) * crack_vis;
            let edge_hl = (1.0 - smoothstep(0.01, 0.055, vor_src.w)) * smoothstep(0.0, 0.15, tau) * 0.55;
            let glint = (h2.y - 0.45) * 0.28 * smoothstep(0.0, 0.3, prog);
            var rgb = select(vec3<f32>(0.0), clamp(col.rgb / max(col.a, 1e-4), vec3<f32>(0.0), vec3<f32>(1.0)), col.a > 1e-4);
            rgb = clamp(rgb + vec3<f32>(glint + edge_hl + crack_line * 0.85), vec3<f32>(0.0), vec3<f32>(1.0));
            let oa = clamp(max(col.a, crack_line * orig.a), 0.0, 1.0);
            out_c = vec4<f32>(rgb * oa, oa);
        }
    } else if (kind == 73) {
        // Swirl (73)
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let rad = max(0.05, fu.a.y * 0.95);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let dist = length(d);
        if (dist < rad) {
            let pct = (rad - dist) / rad;
            let theta = pct * pct * (fu.a.x - 0.5) * 14.0;
            let s = sin(theta);
            let c = cos(theta);
            let rot = vec2<f32>(d.x * c - d.y * s, d.x * s + d.y * c);
            out_c = fx_sample_sharp(ctr + vec2<f32>(rot.x / asp, rot.y));
        }
    } else if (kind == 74) {
        // Pinch / Bulge (74)
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let rad = max(0.05, fu.a.y * 0.95);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let dist = length(d);
        if (dist < rad && dist > 1e-5) {
            let pct = dist / rad;
            let strength = (fu.a.x - 0.5) * 2.0;
            let p = select(pow(pct, 1.0 + abs(strength) * 1.8), pow(pct, 1.0 / (1.0 + strength * 1.8)), strength >= 0.0);
            let nd = d * (p / pct);
            out_c = fx_sample_sharp(ctr + vec2<f32>(nd.x / asp, nd.y));
        }
    } else if (kind == 75) {
        // Inner Pinch / Bulge (75): smooth localized core warp
        let ctr = vec2<f32>(fu.a.w, fu.b.x);
        let rad = max(0.05, fu.a.y * 0.95);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let dist = length(d);
        if (dist < rad && dist > 1e-5) {
            let pct = dist / rad;
            let fall = pow(1.0 - pct, 1.2 + fu.a.z * 2.6);
            let strength = (fu.a.x - 0.5) * 2.0;
            let scale_f = clamp(1.0 - strength * 0.72 * fall, 0.15, 3.0);
            let nd = d * scale_f;
            out_c = fx_sample_sharp(ctr + vec2<f32>(nd.x / asp, nd.y));
        }
    } else if (kind == 76) {
        // Fisheye (76): spherical barrel/pincushion lens + optional chroma edge
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let zoom = pow(2.0, (0.5 - fu.a.y) * 1.8);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y) * zoom;
        let r = length(d);
        let k = (fu.a.x - 0.5) * 3.6;
        let r2 = r * r;
        let fac = max(0.15, 1.0 + k * r2);
        let base_uv = ctr + vec2<f32>((d.x * fac) / asp, d.y * fac);
        if (fu.b.x > 0.01) {
            let ca = fu.b.x * r2 * 0.045;
            let ur = ctr + vec2<f32>((d.x * (fac + ca)) / asp, d.y * (fac + ca));
            let ub = ctr + vec2<f32>((d.x * (fac - ca)) / asp, d.y * (fac - ca));
            let cr = fx_sample_sharp_zero(ur);
            let cg = fx_sample_sharp_zero(base_uv);
            let cb = fx_sample_sharp_zero(ub);
            let rgb = vec3<f32>(cr.r / max(cr.a, 1e-4), cg.g / max(cg.a, 1e-4), cb.b / max(cb.a, 1e-4));
            out_c = vec4<f32>(clamp(rgb, vec3<f32>(0.0), vec3<f32>(1.0)) * cg.a, cg.a);
        } else {
            out_c = fx_sample_sharp_zero(base_uv);
        }
    } else if (kind == 77) {
        // Squeeze (77): directional anamorphic pinch/expand
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let ang = fu.a.y * 6.2831853;
        let ca = cos(ang);
        let sa = sin(ang);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let rot = vec2<f32>(d.x * ca + d.y * sa, -d.x * sa + d.y * ca);
        let strength = (fu.a.x - 0.5) * 2.0;
        let env = exp(-rot.y * rot.y * 3.2);
        let sx = pow(2.0, -strength * 1.45 * env);
        let sq = vec2<f32>(rot.x * sx, rot.y);
        let unrot = vec2<f32>(sq.x * ca - sq.y * sa, sq.x * sa + sq.y * ca);
        out_c = fx_sample_sharp_zero(ctr + vec2<f32>(unrot.x / asp, unrot.y));
    } else if (kind == 78) {
        // Polar Coordinates (78): Rect->Polar or Polar->Rect
        let ctr = vec2<f32>(fu.b.x, fu.b.y);
        let amt = fu.a.y;
        let rot_off = fu.a.z;
        let zoom = pow(2.0, (0.5 - fu.a.w) * 1.8);
        var target_uv = uv;
        if (fu.a.x < 0.5) {
            let d = (uv - ctr) * 2.0 * zoom;
            let rad = length(d);
            let ang = fract(atan2(d.y, d.x) / 6.2831853 + 0.5 + rot_off);
            target_uv = vec2<f32>(ang, clamp(rad, 0.0, 1.0));
        } else {
            let ang = (uv.x + rot_off) * 6.2831853;
            let rad = uv.y * 0.5 * zoom;
            target_uv = ctr + vec2<f32>(cos(ang) * rad, sin(ang) * rad);
        }
        out_c = fx_sample_sharp(mix(uv, target_uv, amt));
    } else if (kind == 79) {
        // Wave Warp (79)
        let mag = fu.a.x * 0.14;
        let freq = 2.0 + fu.a.y * 28.0;
        let ang = fu.a.z * 6.2831853;
        let phase = fu.a.w * 6.2831853;
        let w_ang = fu.b.x * 6.2831853;
        let axis = vec2<f32>(cos(ang), sin(ang));
        let w_dir = vec2<f32>(cos(w_ang), sin(w_ang));
        let proj = dot((uv - vec2<f32>(0.5)) * vec2<f32>(asp, 1.0), axis);
        let disp = sin(proj * freq * 6.2831853 + phase) * mag;
        out_c = fx_sample_sharp(uv + vec2<f32>(w_dir.x / asp, w_dir.y) * disp);
    } else if (kind == 80) {
        // Ripple (80)
        let str = fu.a.x * 0.085;
        let freq = 4.0 + fu.a.y * 36.0;
        let ang = fu.a.z * 6.2831853;
        let phase = fu.a.w * 6.2831853;
        let sharp = fu.b.x;
        let d = vec2<f32>(cos(ang), sin(ang));
        let p_vec = vec2<f32>(-d.y, d.x);
        let q = (uv - vec2<f32>(0.5)) * vec2<f32>(asp, 1.0);
        let w1 = sin(dot(q, d) * freq * 6.2831853 + phase);
        let w2 = sin(dot(q, p_vec) * freq * 3.1415926 - phase * 0.7) * 0.45;
        let w = mix(w1 + w2, sign(w1) * pow(max(abs(w1), 1e-5), 0.55) + w2 * 0.5, sharp);
        out_c = fx_sample_sharp(uv + vec2<f32>(p_vec.x / asp, p_vec.y) * (w * str));
    } else if (kind == 81) {
        // Circular Ripple (81)
        let ctr = vec2<f32>(fu.b.x, fu.b.y);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let dist = length(d);
        let freq = 4.0 + fu.a.y * 36.0;
        let phase = fu.a.w * 6.2831853;
        let decay = exp(-dist * fu.a.z * 5.0);
        let wave = sin(dist * freq * 6.2831853 - phase) * fu.a.x * 0.075 * decay;
        let dir = d / max(dist, 1e-4);
        out_c = fx_sample_sharp(uv + vec2<f32>(dir.x / asp, dir.y) * wave);
    } else if (kind == 82) {
        // Turbulent Displace (82)
        let str = fu.a.x * 0.14;
        let sc = 1.5 + fu.a.y * 18.0;
        let oct = clamp(i32(round(1.0 + fu.a.z * 4.0)), 1, 5);
        let sx = mix(0.35, 2.8, fu.a.w);
        let seed = fu.b.x * 53.0;
        let q = vec2<f32>(uv.x * asp * sx, uv.y / sx) * sc;
        let dx = fx_fbm(q + vec2<f32>(seed, 13.7), oct) - 0.5;
        let dy = fx_fbm(q + vec2<f32>(41.2, seed + 5.3), oct) - 0.5;
        out_c = fx_sample_sharp(uv + vec2<f32>(dx / asp, dy) * str);
    } else if (kind == 83) {
        // Noise Displace (83)
        let str = fu.a.x * 0.08;
        let sc = 18.0 + fu.a.y * 220.0;
        let bias = fu.a.z;
        let seed = fu.a.w * 79.0;
        let q = vec2<f32>(uv.x * asp, uv.y) * sc;
        let nx = (fx_vnoise(q + vec2<f32>(seed, 3.1)) - 0.5) * (1.0 - bias) * 2.0;
        let ny = (fx_vnoise(q + vec2<f32>(19.7, seed)) - 0.5) * bias * 2.0;
        out_c = fx_sample_sharp(uv + vec2<f32>(nx / asp, ny) * str);
    } else if (kind == 84) {
        // Kaleidoscope (84)
        let segs = max(2.0, round(2.0 + fu.a.x * 14.0));
        let sector = 6.2831853 / segs;
        let ctr = vec2<f32>(fu.a.w, fu.b.x);
        let zoom = pow(2.0, (0.5 - fu.a.z) * 2.0);
        let d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y) * zoom;
        let dist = length(d);
        var theta = atan2(d.y, d.x) - fu.a.y * 6.2831853;
        theta = fract(theta / sector) * sector;
        if (fu.b.y > 0.5 && theta > sector * 0.5) {
            theta = sector - theta;
        }
        let rot = vec2<f32>(cos(theta), sin(theta)) * dist;
        out_c = fx_sample_sharp(ctr + vec2<f32>(rot.x / asp, rot.y));
    } else if (kind == 85) {
        // Mirror (85)
        let ang = fu.a.x * 6.2831853;
        let off = (fu.a.y - 0.5) * 1.4;
        let ctr = vec2<f32>(fu.a.z, fu.a.w);
        let n = vec2<f32>(cos(ang), sin(ang));
        var d = vec2<f32>((uv.x - ctr.x) * asp, uv.y - ctr.y);
        let side = dot(d, n) - off;
        var flip = side > 0.0;
        if (fu.b.x > 0.5) { flip = side < 0.0; }
        if (flip) {
            d = d - n * (2.0 * side);
        }
        out_c = fx_sample_sharp(ctr + vec2<f32>(d.x / asp, d.y));
    } else if (kind == 86) {
        // Page Curl (86): AbsentMotion-style page turn driven by Progress
        let prog = clamp(fu.a.x, 0.0, 1.0);
        let r = max(0.015, fu.a.y * 0.45) * min_dim;
        let ang = fu.a.z * 6.2831853;
        let shine = fu.a.w;
        let shad = fu.b.x;
        let back_op = fu.b.y;
        let d = vec2<f32>(cos(ang), sin(ang));
        let s0 = min(0.0, d.x * dims_f.x) + min(0.0, d.y * dims_f.y);
        let s1 = max(0.0, d.x * dims_f.x) + max(0.0, d.y * dims_f.y);
        let pi = 3.14159265;
        let fold = s1 - prog * (s1 - s0 + pi * r);
        let s_p = dot(pos.xy, d);
        let base_p = pos.xy - s_p * d;
        if (s_p <= fold) {
            let over = 2.0 * fold + pi * r - s_p;
            let q = base_p + over * d;
            if (over <= s1 && q.x >= 0.0 && q.y >= 0.0 && q.x <= dims_f.x && q.y <= dims_f.y) {
                let bc = fx_sample_sharp_zero(q * inv);
                let b_rgb = mix(bc.rgb, fc0 * bc.a, back_op) * 0.90;
                let back_col = vec4<f32>(b_rgb, bc.a);
                out_c = back_col + orig * (1.0 - back_col.a);
            } else {
                out_c = orig;
            }
        } else if (s_p < fold + r) {
            let k = clamp((s_p - fold) / r, 0.0, 1.0);
            let back_s = fold + r * (pi - asin(k));
            let q = base_p + back_s * d;
            if (back_s <= s1 && q.x >= 0.0 && q.y >= 0.0 && q.x <= dims_f.x && q.y <= dims_f.y) {
                let bc = fx_sample_sharp_zero(q * inv);
                let b_rgb = mix(bc.rgb, fc0 * bc.a, back_op) * (0.72 + 0.28 * k);
                out_c = vec4<f32>(b_rgb, bc.a);
            } else {
                let front_s = fold + r * asin(k);
                let f_pt = base_p + front_s * d;
                let c = fx_sample_sharp_zero(f_pt * inv);
                let glow = shine * pow(max(1.0 - abs(k * 2.0 - 1.0), 0.0), 4.0) * 0.5;
                out_c = vec4<f32>(min(c.rgb * (1.0 - 0.3 * k) + vec3<f32>(glow * c.a), vec3<f32>(c.a)), c.a);
            }
        } else {
            let fade = 1.0 - (s_p - fold - r) / (0.65 * r);
            if (fade > 0.0) {
                out_c = vec4<f32>(0.0, 0.0, 0.0, clamp(shad * fade * 0.5 * orig.a, 0.0, 1.0));
            } else {
                out_c = vec4<f32>(0.0);
            }
        }
    } else if (kind == 87) {
        // Curl (87): AbsentMotion-style circular roll driven by Progress
        var p = pos.xy;
        let from_right = fu.a.w > 0.5;
        let dir_down = fu.b.x > 0.5;
        if (!from_right) { p.x = dims_f.x - p.x; }
        if (dir_down) { p.y = dims_f.y - p.y; }
        let off_v = mix(1.0, 0.0, fu.a.x);
        let x0 = dims_f.x * off_v;
        let yc = dims_f.y * 0.5;
        let r = max(0.06, fu.a.y * 0.95) * dims_f.y * 0.5;
        let k = max(0.25, fu.a.z * 3.5) / r;
        let reach = dims_f.x - x0;
        let c = vec2<f32>(x0, yc - r);
        let d = p - c;
        let off = length(d) - r;
        var phi = atan2(d.x, d.y);
        if (phi < 0.0) { phi = phi + 6.2831853; }
        var src_p = vec2<f32>(-1.0);
        if (abs(off) <= yc + 0.5 && reach > 0.0) {
            for (var n: i32 = 5; n >= 0; n = n - 1) {
                let along = (phi + 6.2831853 * f32(n)) / k;
                if (along < reach) {
                    src_p = vec2<f32>(x0 + along, yc + off);
                    break;
                }
            }
        }
        if (src_p.x < 0.0 && p.x <= x0) { src_p = p; }
        if (src_p.x < 0.0) {
            out_c = vec4<f32>(0.0);
        } else {
            if (!from_right) { src_p.x = dims_f.x - src_p.x; }
            if (dir_down) { src_p.y = dims_f.y - src_p.y; }
            out_c = fx_sample_sharp_zero(src_p * inv);
        }
    } else if (kind == 90) {
        // Bend (90): AbsentMotion-style circular arc bend
        let theta = -(fu.a.x - 0.5) * 6.2831853;
        if (abs(theta) < 0.001) {
            out_c = orig;
        } else {
            let origin_m = i32(floor(fu.a.z * 3.99));
            var o = vec2<f32>(dims_f.x * 0.5, dims_f.y);
            var u = vec2<f32>(0.0, -1.0);
            var v = vec2<f32>(1.0, 0.0);
            var span_len = dims_f.y;
            var wide = dims_f.x;
            if (origin_m == 0) {
                o = vec2<f32>(0.0, dims_f.y * 0.5); u = vec2<f32>(1.0, 0.0); v = vec2<f32>(0.0, 1.0); span_len = dims_f.x; wide = dims_f.y;
            } else if (origin_m == 1) {
                o = vec2<f32>(dims_f.x, dims_f.y * 0.5); u = vec2<f32>(-1.0, 0.0); v = vec2<f32>(0.0, -1.0); span_len = dims_f.x; wide = dims_f.y;
            } else if (origin_m == 2) {
                o = vec2<f32>(dims_f.x * 0.5, 0.0); u = vec2<f32>(0.0, 1.0); v = vec2<f32>(-1.0, 0.0);
            }
            let q = vec2<f32>(dot(pos.xy - o, u), dot(pos.xy - o, v));
            let s = clamp(fu.a.y, 0.0, 0.95) * span_len;
            let rem = max(span_len - s, 1.0);
            let k = theta / rem;
            let r = 1.0 / k;
            let d_arc = vec2<f32>(q.x - s, q.y);
            let c_arc = vec2<f32>(d_arc.x, d_arc.y - r);
            let sg = sign(k);
            var a_arc = atan2(c_arc.x, -sg * c_arc.y);
            if (a_arc < 0.0 && abs(theta) > 3.14159265) { a_arc = a_arc + 6.2831853; }
            let hit = vec2<f32>(a_arc / abs(k), r - sg * length(c_arc));
            let hw = wide * 0.5 + 1.0;
            if (hit.x >= 0.0 && hit.x <= rem + 0.5 && abs(hit.y) <= hw) {
                let sp = o + (s + min(hit.x, rem)) * u + hit.y * v;
                out_c = fx_sample_sharp_zero(sp * inv);
            } else if (q.x >= -1.0 && q.x <= s && abs(q.y) <= hw) {
                out_c = fx_sample_sharp_zero((o + q.x * u + q.y * v) * inv);
            } else {
                out_c = vec4<f32>(0.0);
            }
        }
    } else if (kind == 91) {
        // Stretch Segment (91): cuts along angled line and stretches gap
        let ang = fu.a.y * 6.2831853;
        let dir = vec2<f32>(cos(ang), sin(ang));
        let shift_px = (fu.a.z - 0.5) * min_dim * 0.9;
        let gap = fu.a.x * min_dim * 0.45;
        let spread = fu.a.w * min_dim * 0.15;
        let d = dot(pos.xy - dims_f * 0.5, dir) + shift_px;
        var from_p = pos.xy;
        if (abs(d) <= gap) {
            from_p = pos.xy - dir * d + dir * ((d / max(gap, 0.001)) * spread);
        } else {
            from_p = pos.xy - dir * sign(d) * gap;
        }
        out_c = fx_sample_sharp(from_p * inv);
    } else if (kind == 92) {
        // VHS (92): Phase-driven analog tape bleed, smear, scanlines, tracking band & wobble
        let phase = fu.a.x * 12.0;
        let chroma = fu.a.y * 28.0;
        let smear = fu.a.z * 14.0;
        let scanlines = fu.a.w;
        let noise_amt = fu.b.x;
        let track = fu.b.y;
        let wobble = fu.b.z * 16.0;
        let sat = fu.b.w * 1.5;
        let line = floor(pos.y);
        let j1 = (fx_hash12(vec2<f32>(line * 0.37, floor(phase * 15.0))) - 0.5) * wobble * 0.7;
        let j2 = sin(pos.y * 0.025 + phase * 2.1) * wobble * 0.8;
        let roll = fract(phase * 0.14) * dims_f.y * 1.2 - dims_f.y * 0.1;
        let band = (1.0 - smoothstep(0.0, dims_f.y * 0.06 + 6.0, abs(pos.y - roll))) * track;
        let shift_x = j1 + j2 + band * (fx_hash12(vec2<f32>(line, phase)) - 0.3) * 26.0;
        let p = vec2<f32>(pos.x - shift_x, pos.y);
        let base_s = fx_sample_sharp(p * inv);
        var sm_s = base_s;
        for (var k: i32 = 1; k <= 4; k = k + 1) {
            sm_s = sm_s + fx_sample_sharp((p - vec2<f32>(smear * f32(k) * 0.5, 0.0)) * inv);
        }
        sm_s = sm_s * 0.2;
        var bl_s = vec4<f32>(0.0);
        for (var k: i32 = 0; k < 4; k = k + 1) {
            bl_s = bl_s + fx_sample_sharp((p - vec2<f32>(chroma * (0.5 + 0.4 * f32(k)), 0.0)) * inv);
        }
        bl_s = bl_s * 0.25;
        let alpha = max(base_s.a, max(sm_s.a, bl_s.a));
        if (alpha <= 0.001) {
            out_c = vec4<f32>(0.0);
        } else {
            let b_rgb = select(vec3<f32>(0.0), base_s.rgb / max(base_s.a, 1e-4), base_s.a > 1e-4);
            let s_rgb = select(vec3<f32>(0.0), sm_s.rgb / max(sm_s.a, 1e-4), sm_s.a > 1e-4);
            let c_rgb = select(vec3<f32>(0.0), bl_s.rgb / max(bl_s.a, 1e-4), bl_s.a > 1e-4);
            let yuv_l = to_yuv(mix(b_rgb, s_rgb, 0.65));
            let yuv_c = to_yuv(c_rgb);
            var lum = yuv_l.x;
            let gr = (fx_hash12(vec2<f32>(pos.x * 0.71 + phase * 9.0, line * 1.3)) - 0.5) * noise_amt * 0.26;
            lum = lum + gr + band * (fx_hash12(vec2<f32>(pos.x * 0.35, line)) - 0.35) * 0.35;
            lum = lum * (1.0 - scanlines * 0.45 * (0.5 + 0.5 * sin(line * 3.1415926)));
            let rgb = clamp(from_yuv(vec3<f32>(lum, yuv_c.y * sat, yuv_c.z * sat)), vec3<f32>(0.0), vec3<f32>(1.0));
            out_c = vec4<f32>(rgb * alpha, alpha);
        }
    }

    return kept(i, valid(out_c));
}
