#version 150
uniform sampler2D Sampler0;
uniform vec2 Viewport;
in vec2 edgeUV;
out vec4 fragColor;
void main() {
 vec2 border = min(edgeUV, vec2(1.0) - edgeUV);
 vec3 color = texture(Sampler0, gl_FragCoord.xy / Viewport).rgb;
 if (min(border.x, border.y) < 0.012) color = vec3(0.2, 0.75, 0.85);
 fragColor = vec4(color, 1.0);
}
