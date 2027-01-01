#version 120

// A neon tube around each player: a solid coloured line with a white-hot core, and a short soft edge outside it.

uniform sampler2D textureIn;   // from neonDown
uniform vec2 fieldSize;
uniform float reach;           // in pixels of the screen
uniform float scale;           // pixels of the screen per pixel of the texture
uniform float halo;            // how far the soft edge goes past the line, as a part of its width; 0 for none
uniform float opacity;
uniform vec4 lines[32];        // colour, and how far each line reaches in pixels of the texture

float player;
float sum = 0.0, weights = 0.0;

void add(vec2 texel, float weight) {
    vec2 cell = texture2D(textureIn, (texel + 0.5) / fieldSize).rg;
    // a neighbour that belongs to someone else's line says nothing about this one
    if (abs(cell.g * 255.0 - player) < 0.5) {
        sum += cell.r * weight;
        weights += weight;
    }
}

void main() {
    vec2 at = gl_TexCoord[0].st * fieldSize - 0.5;
    vec2 texel = floor(at + 0.5);
    player = floor(texture2D(textureIn, (texel + 0.5) / fieldSize).g * 255.0 + 0.5);
    if (player < 0.5)
        discard;

    // The shape has hard pixel edges. Averaging the pixels around takes their steps out of the line, and weighing them
    // by how close they are to this exact spot makes the distance smooth between them.
    vec2 off = at - texel;
    vec3 wx = vec3(0.5 * (0.5 - off.x) * (0.5 - off.x), 0.75 - off.x * off.x, 0.5 * (0.5 + off.x) * (0.5 + off.x));
    vec3 wy = vec3(0.5 * (0.5 - off.y) * (0.5 - off.y), 0.75 - off.y * off.y, 0.5 * (0.5 + off.y) * (0.5 + off.y));
    add(texel + vec2(-1.0, -1.0), wx.x * wy.x);
    add(texel + vec2( 0.0, -1.0), wx.y * wy.x);
    add(texel + vec2( 1.0, -1.0), wx.z * wy.x);
    add(texel + vec2(-1.0,  0.0), wx.x * wy.y);
    add(texel, wx.y * wy.y);
    add(texel + vec2( 1.0,  0.0), wx.z * wy.y);
    add(texel + vec2(-1.0,  1.0), wx.x * wy.z);
    add(texel + vec2( 0.0,  1.0), wx.y * wy.z);
    add(texel + vec2( 1.0,  1.0), wx.z * wy.z);
    float d = sum / weights * reach;

    vec4 look = lines[int(player)];
    float width = (look.a * scale - 2.0 * scale) / (1.0 + halo);
    if (d <= 0.01)
        discard;

    float inner = clamp(d, 0.0, 1.0);
    float line = 1.0 - smoothstep(width - 0.75, width + 0.75, d);
    float coreHalf = max(width * 0.13, 0.5);
    float core = 1.0 - smoothstep(coreHalf - 0.6, coreHalf + 0.6, abs(d - width * 0.5));
    float soft = halo > 0.0 ? clamp(1.0 - (d - width) / (halo * width), 0.0, 1.0) : 0.0;
    gl_FragColor = vec4(mix(look.rgb, vec3(1.0), core * 0.94), max(line, soft * soft * 0.4) * inner * opacity);
}
