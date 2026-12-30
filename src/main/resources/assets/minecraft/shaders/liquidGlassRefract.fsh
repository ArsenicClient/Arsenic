#version 120
#extension GL_ARB_shader_texture_lod : enable

// Refractive glass: bends the captured backdrop through a convex bezel, frosts it,
// then adds a tint and a rim lit from the top left. Sizes are in screen pixels.

uniform sampler2D backdrop;
uniform vec2 screenSize;
uniform vec2 quadSize, rectSize;
uniform float radius;
uniform vec4 tint;        // a = how much of the tint covers the backdrop
uniform float opacity;
uniform float bezel;      // width of the curved edge
uniform float blurRadius;
uniform float light;      // 1 in light mode
uniform float depth;      // how far the rim bends what is behind it
uniform float unit;       // screen pixels per GUI unit

float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

vec3 fetch(vec2 px, float lod) {
    vec2 uv = clamp(px / screenSize, 0.001, 0.999);
#ifdef GL_ARB_shader_texture_lod
    return texture2DLod(backdrop, uv, lod).rgb;
#else
    return texture2D(backdrop, uv, lod).rgb;
#endif
}

// golden-angle spiral over a mip level that fills the gaps between the taps
vec3 frosted(vec2 px, float blur, float lod) {
    vec3 sum = fetch(px, lod);
    for (int i = 1; i < 10; i++) {
        float a = float(i) * 2.39996;
        float dist = sqrt(float(i) / 9.0) * blur;
        sum += fetch(px + vec2(cos(a), sin(a)) * dist, lod);
    }
    return sum / 10.0;
}

void main() {
    vec2 p = (gl_TexCoord[0].st - 0.5) * quadSize;
    vec2 hs = rectSize * 0.5;
    float r = clamp(radius, 0.0, min(hs.x, hs.y));

    float d = sdRoundBox(p, hs, r);
    float aa = max(fwidth(d), 0.75);
    float coverage = 1.0 - smoothstep(-aa, aa, d);
    if (coverage <= 0.001)
        discard;

    // outward normal of the shape
    vec2 e = vec2(1.0, 0.0);
    vec2 n = vec2(sdRoundBox(p + e.xy, hs, r) - sdRoundBox(p - e.xy, hs, r),
            sdRoundBox(p + e.yx, hs, r) - sdRoundBox(p - e.yx, hs, r));
    n /= max(length(n), 0.0001);

    // lens profile: flat in the middle, bending ever harder towards the rim
    float t = clamp(-d / max(bezel, 1.0), 0.0, 1.0);
    float inv = 1.0 - t;
    float bend = (1.0 - sqrt(max(0.0, 1.0 - inv * inv))) * depth;

    // screen pixels per shape pixel: 1 in the GUI, less on labels drawn far away in the world
    float zoom = clamp(1.0 / max(length(dFdx(p)), 0.001), 0.02, 4.0);
    bend *= zoom;

    // gl_FragCoord has y up, the shape has y down
    vec2 shift = -vec2(n.x, -n.y) * bend;
    // the rim stays sharp, otherwise the frost hides the lensing
    float blur = blurRadius * zoom * mix(1.0, 0.2, inv * inv);
    float lod = max(0.0, log2(max(blur, 1.0) * 0.6));

    vec3 col;
    if (bend > 0.5) {
        col.r = frosted(gl_FragCoord.xy + shift * 0.94, blur, lod).r;
        col.g = frosted(gl_FragCoord.xy + shift, blur, lod).g;
        col.b = frosted(gl_FragCoord.xy + shift * 1.06, blur, lod).b;
    } else {
        col = frosted(gl_FragCoord.xy, blur, lod);
    }

    // vibrancy, then a tint that thickens where the backdrop would swallow the text
    const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
    col = clamp(mix(vec3(dot(col, LUMA)), col, 1.35), 0.0, 1.0);
    float around = dot(fetch(gl_FragCoord.xy, 6.0), LUMA);
    float clash = mix(around, 1.0 - around, light);
    float cover = clamp(tint.a + (1.0 - tint.a) * 0.6 * smoothstep(0.2, 0.8, clash), 0.0, 1.0);
    col = mix(col, tint.rgb, cover);

    // highlights on the corner facing the light and the opposite one, almost none elsewhere
    float facing = dot(n, normalize(vec2(-0.6, -0.8)));
    float lit = pow(abs(facing), 3.0) * (facing > 0.0 ? 1.0 : 0.7);
    float line = 1.0 - smoothstep(0.0, 1.1 * unit, abs(d + 0.6 * unit));
    float glow = inv * inv * inv * inv;
    col += vec3(line * (0.07 + 0.75 * lit));
    col += vec3(glow * (0.03 + 0.14 * lit));
    col -= vec3(glow * (1.0 - abs(facing)) * 0.06);

    gl_FragColor = vec4(clamp(col, 0.0, 1.0), coverage * opacity);
}
