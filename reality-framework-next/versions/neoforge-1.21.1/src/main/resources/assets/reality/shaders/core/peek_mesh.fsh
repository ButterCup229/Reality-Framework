#version 150
uniform sampler2D Sampler0;
uniform sampler2D PeekScene;
uniform vec2 Viewport;
in vec2 maskUV;
in float materialAlpha;
out vec4 fragColor;
void main() {
    float transmission = 1.0 - texture(Sampler0, maskUV).a * materialAlpha;
    if (transmission < 0.004) discard;
    fragColor = vec4(texture(PeekScene, gl_FragCoord.xy / Viewport).rgb, transmission);
}
