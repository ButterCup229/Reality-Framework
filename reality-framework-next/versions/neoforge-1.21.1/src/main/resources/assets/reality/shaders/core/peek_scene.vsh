#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Sampler2;
out vec2 texCoord;
out vec4 color;
out vec3 localPos;
void main() {
 gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
 texCoord = UV0;
 // Minecraft 1.21.1 light.glsl: preserve sub-level interpolation, not integer texel truncation.
 color = Color * texture(Sampler2, clamp(UV2 / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
 localPos = Position;
}
