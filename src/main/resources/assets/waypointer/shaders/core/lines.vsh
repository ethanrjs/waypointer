#version 330

#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec3 Normal;
in float LineWidth;
out vec4 vertexColor;

void main() {
    mat4 viewScale = mat4(1.0);
    viewScale[0][0] = viewScale[1][1] = viewScale[2][2] = 1.0 - 1.0 / 256.0;
    vec4 start = ProjMat * viewScale * ModelViewMat * vec4(Position, 1.0);
    vec4 end = ProjMat * viewScale * ModelViewMat * vec4(Position + Normal, 1.0);
    // The on-screen direction, before the divide by depth: dividing turns it around when only one
    // of the two points is behind the camera, which twists the line.
    vec2 direction = (end.xy * start.w - start.xy * end.w) * ScreenSize;
    float depthScale = start.w * end.w;
    float lengthSquared = dot(direction, direction);
    direction = lengthSquared > 0.000001 * depthScale * depthScale
            ? direction * inversesqrt(lengthSquared) : vec2(1.0, 0.0);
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
    float side = gl_VertexID % 2 == 0 ? 1.0 : -1.0;
    gl_Position = start;
    gl_Position.xy += perpendicular * (side * width) / ScreenSize * start.w;
    if (boxEdge && start.w > 0.0) {
        float end = gl_VertexID % 4 < 2 ? -1.0 : 1.0;
        gl_Position.xy += direction * (end * width) / ScreenSize * start.w;
    }
    vertexColor = vec4(Color.rgb, Color.a * coverage);
}
