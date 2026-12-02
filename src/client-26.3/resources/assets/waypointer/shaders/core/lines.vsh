#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec3 Normal;
layout(location = 3) in float LineWidth;
layout(location = 0) out vec4 vertexColor;

void main() {
    mat4 viewScale = mat4(1.0);
    viewScale[0][0] = viewScale[1][1] = viewScale[2][2] = 1.0 - 1.0 / 256.0;
    vec4 start = ProjMat * viewScale * ModelViewMat * vec4(Position, 1.0);
    vec4 end = ProjMat * viewScale * ModelViewMat * vec4(Position + Normal, 1.0);
    vec2 direction = (end.xy / end.w - start.xy / start.w) * ScreenSize;
    float lengthSquared = dot(direction, direction);
    direction = lengthSquared > 0.000001 ? direction * inversesqrt(lengthSquared) : vec2(1.0, 0.0);
    vec2 perpendicular = vec2(-direction.y, direction.x);
    // A negative width marks a box edge: no wider than a share of its block, so a far marker keeps
    // its shape, and squared off at both ends, so corners meet.
    bool boxEdge = LineWidth < 0.0;
    float width = LineWidth;
    float coverage = 1.0;
    if (boxEdge) {
        width = (-LineWidth - floor(-LineWidth / 64.0) * 64.0) * 0.25;
        float blockPixels = abs(ProjMat[1][1]) * ScreenSize.y * 0.5 / max(start.w, 0.05);
        width = min(width, blockPixels * 0.1);
        // Narrower than a pixel, an aliased edge would break into gaps: it stays a pixel wide and
        // fades by the share of that pixel it covers.
        coverage = min(width, 1.0);
        width = max(width, 1.0);
    }
    float side = gl_VertexIndex % 2 == 0 ? 1.0 : -1.0;
    gl_Position = start;
    gl_Position.xy += perpendicular * (side * width) / ScreenSize * start.w;
    if (boxEdge && start.w > 0.0) {
        float end = gl_VertexIndex % 4 < 2 ? -1.0 : 1.0;
        gl_Position.xy += direction * (end * width) / ScreenSize * start.w;
    }
    vertexColor = vec4(Color.rgb, Color.a * coverage);
}
