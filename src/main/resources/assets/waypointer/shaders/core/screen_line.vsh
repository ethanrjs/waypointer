#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec4 vertexColor;
noperspective out float edgeDistance;
noperspective out float halfWidth;
noperspective out float alongDistance;
noperspective out float lineLength;
noperspective out float trimsJoint;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
    edgeDistance = UV0.x;
    halfWidth = UV0.y;
    alongDistance = 0.0;
    lineLength = 0.0;
    trimsJoint = 0.0;
}
