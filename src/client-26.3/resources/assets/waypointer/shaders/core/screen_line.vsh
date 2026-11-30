#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) noperspective out float edgeDistance;
layout(location = 2) noperspective out float halfWidth;
layout(location = 3) noperspective out float alongDistance;
layout(location = 4) noperspective out float lineLength;
layout(location = 5) noperspective out float trimsJoint;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
    edgeDistance = UV0.x;
    halfWidth = UV0.y;
    alongDistance = 0.0;
    lineLength = 0.0;
    trimsJoint = 0.0;
}
