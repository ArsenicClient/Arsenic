#version 120

// Second half: combines the rows into the straight-line distance to the closest player whose line reaches this pixel.
// Out: distance / reach, that player's number / 255.

uniform sampler2D textureIn;
uniform vec2 texelSize;
uniform float reach;
uniform vec4 lines[32];

float best, nearest;

void row(float y) {
    vec3 cell = texture2D(textureIn, gl_TexCoord[0].st + vec2(0.0, y * texelSize.y)).rgb * 255.0;
    float player = floor(cell.g + 0.5);
    if (player < best || player < 0.5)
        return;
    float squared = cell.r * cell.r + y * y;
    float limit = lines[int(player)].a;
    if (squared <= limit * limit && (player > best || squared < nearest)) {
        best = player;
        nearest = squared;
    }
}

void main() {
    // a player's own shape covers the lines of everyone behind it
    best = floor(texture2D(textureIn, gl_TexCoord[0].st).b * 255.0 + 0.5);
    nearest = best > 0.5 ? 0.0 : reach * reach;
    row(0.0);
    for (float y = 1.0; y <= reach; y++) {
        row(y);
        row(-y);
    }
    gl_FragColor = vec4(sqrt(nearest) / reach, best / 255.0, 0.0, 1.0);
}
