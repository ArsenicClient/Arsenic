#version 120

// Draws a player as a flat shape holding the number of its line.

uniform sampler2D textureIn;
uniform float number;

void main() {
    if (texture2D(textureIn, gl_TexCoord[0].st).a < 0.05)
        discard;
    gl_FragColor = vec4(number / 255.0, 0.0, 0.0, 1.0);
}
