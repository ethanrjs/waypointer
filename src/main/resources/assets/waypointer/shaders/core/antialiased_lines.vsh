#version 330

#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec3 Normal;
in float LineWidth;

out vec4 vertexColor;
noperspective out float edgeDistance;
noperspective out float halfWidth;
noperspective out float alongDistance;
noperspective out float lineLength;
noperspective out float trimsJoint;

const float NEAR = 0.05;

vec4 project(vec3 position) {
    mat4 viewScale = mat4(1.0);
    viewScale[0][0] = viewScale[1][1] = viewScale[2][2] = 1.0 - 1.0 / 256.0;
    return ProjMat * viewScale * ModelViewMat * vec4(position, 1.0);
}

// The part of a line in front of the camera, so a corner behind it cannot turn the line around.
vec4 clipNear(vec4 point, vec4 other) {
    if (point.w >= NEAR || other.w <= NEAR) return point;
    return mix(point, other, (NEAR - point.w) / (other.w - point.w));
}

void main() {
    bool atEnd = gl_VertexID % 4 >= 2;
    float side = gl_VertexID % 2 == 0 ? 1.0 : -1.0;
    float width = max(LineWidth, 0.0);
    vec4 here = project(Position);
    vec2 direction;
    float extension = 0.0;
    alongDistance = 0.0;
    lineLength = 0.0;
    trimsJoint = 0.0;

    if (LineWidth < 0.0) {
        // A box edge: the value holds its length in 1/4096 blocks and its width in quarter pixels
        // (WaypointerRenderPipelines.packBoxEdge), so the edge knows both its corners. Every edge of a corner
        // projects it alike and ends in the same round joint, which leaves no gap or spike.
        float edgeLength = floor(-LineWidth / 64.0);
        width = (-LineWidth - edgeLength * 64.0) * 0.25;
        vec4 other = project(Position + Normal * (edgeLength / 4096.0) * (atEnd ? -1.0 : 1.0));
        vec4 clipped = clipNear(here, other);
        other = clipNear(other, here);
        here = clipped;
        // No wider than a share of its block, so a far box keeps its shape. Each end goes by its
        // own depth, so every edge is equally wide at the corner they share.
        float blockPixels = abs(ProjMat[1][1]) * ScreenSize.y * 0.5 / max(here.w, NEAR);
        width = min(width, blockPixels * 0.1);
        vec2 span = (other.xy / other.w - here.xy / here.w) * 0.5 * ScreenSize;
        if (atEnd) span = -span;
        lineLength = length(span);
        direction = lineLength > 0.001 ? span / lineLength : vec2(1.0, 0.0);
        extension = width * 0.5 + 0.5;
        alongDistance = atEnd ? lineLength + extension : -extension;
        // The upright edges draw the joints; the others stop there where overlap would show.
        trimsJoint = abs(Normal.y) < 0.5 ? 1.0 : 0.0;
    } else {
        vec4 ahead = project(Position + Normal);
        // The on-screen direction, before the divide by depth: dividing turns it around when only
        // one of the two points is behind the camera, which twists the line.
        vec2 span = (ahead.xy * here.w - here.xy * ahead.w) * ScreenSize;
        float depthScale = here.w * ahead.w;
        float lengthSquared = dot(span, span);
        direction = lengthSquared > 0.000001 * depthScale * depthScale
                ? span * inversesqrt(lengthSquared) : vec2(1.0, 0.0);
    }

    vec2 perpendicular = vec2(-direction.y, direction.x);
    halfWidth = width * 0.5;
    edgeDistance = side * (halfWidth + 0.5);
    vec2 offset = perpendicular * edgeDistance + direction * (atEnd ? extension : -extension);
    gl_Position = here;
    gl_Position.xy += offset * 2.0 / ScreenSize * here.w;

    vertexColor = Color;
}
