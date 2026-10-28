#version 150
uniform sampler2D Sampler0;
uniform vec4 ClipPlane;
uniform vec3 Eye;
uniform vec4 PreviewFog;
uniform float AlphaCutoff;
in vec2 texCoord;
in vec4 color;
in vec3 localPos;
out vec4 fragColor;
void main() {
 if (dot(vec4(localPos, 1.0), ClipPlane) < 0.002) discard;
 vec4 c = texture(Sampler0, texCoord) * color;
 if (c.a < AlphaCutoff) discard;
 float fog = smoothstep(PreviewFog.w * 0.9, PreviewFog.w, length(localPos - Eye));
 fragColor = vec4(mix(c.rgb, PreviewFog.rgb, fog), c.a);
}
