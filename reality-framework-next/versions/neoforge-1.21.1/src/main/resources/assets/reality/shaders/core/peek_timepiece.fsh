#version 150
uniform sampler2D Sampler0;
uniform sampler2D PeekScene;
uniform vec2 Viewport;
in vec2 maskUV;
out vec4 fragColor;
void main() {
    vec4 glass = texture(Sampler0, maskUV);
    if (glass.a < 0.01) discard;
    // Opaque metal edging stays visible between the three independently hinged panes.
    if (glass.a > 0.9) { fragColor = vec4(glass.rgb, 1.0); return; }
    vec3 scene = texture(PeekScene, gl_FragCoord.xy / Viewport).rgb;
    fragColor = vec4(mix(scene, glass.rgb, glass.a * 0.08), 1.0);
}
