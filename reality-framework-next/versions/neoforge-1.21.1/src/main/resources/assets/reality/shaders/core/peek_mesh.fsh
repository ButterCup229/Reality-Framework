#version 150
uniform sampler2D Sampler0;
uniform sampler2D PeekScene;
uniform vec2 Viewport;
in vec2 maskUV;
out vec4 fragColor;
void main() {
    // The author selected this part as an aperture. Opaque paint is not a second
    // housing mask; only truly transparent texture pixels cut holes in the pane.
    if (texture(Sampler0, maskUV).a < 0.01) discard;
    fragColor = vec4(texture(PeekScene, gl_FragCoord.xy / Viewport).rgb, 1.0);
}
