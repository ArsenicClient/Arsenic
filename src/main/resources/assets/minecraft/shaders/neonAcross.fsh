#version 120

// First half of the distance field: along each row, the closest player (they are numbered from far to near) whose line
// could reach this pixel, and how far its shape is.
// Out: distance / 255, that player's number / 255, the number of the shape right here / 255.

uniform sampler2D textureIn;
uniform vec2 texelSize;
uniform float reach;
uniform float only;            // when not 0, every shape has this number
uniform float last;            // the highest number there is
uniform vec4 lines[32];        // colour, and how far each line reaches in pixels of this texture

float number(vec2 at) {
    vec4 shape = texture2D(textureIn, at);
    if (shape.a < 0.05)
        return 0.0;
    return only > 0.0 ? only : floor(shape.r * 255.0 + 0.5);
}

void main() {
    vec2 at = gl_TexCoord[0].st;
    float here = number(at);
    float best = here, away = 0.0;
    for (float x = 1.0; x <= reach; x++) {
        if (best >= last)
            break;
        float side = max(number(at + vec2(x * texelSize.x, 0.0)), number(at - vec2(x * texelSize.x, 0.0)));
        if (side > best && x <= lines[int(side)].a) {
            best = side;
            away = x;
        }
    }
    gl_FragColor = vec4(away / 255.0, best / 255.0, here / 255.0, 1.0);
}
