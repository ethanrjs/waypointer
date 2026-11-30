#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 vertexColor;
#ifdef ANTIALIASING
layout(location = 1) noperspective in float edgeDistance;
layout(location = 2) noperspective in float halfWidth;
layout(location = 3) noperspective in float alongDistance;
layout(location = 4) noperspective in float lineLength;
layout(location = 5) noperspective in float trimsJoint;
#endif

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vertexColor * ColorModulator;
#ifdef ANTIALIASING
    float past = alongDistance - clamp(alongDistance, 0.0, lineLength);
    float coverage = clamp(halfWidth + 0.5 - length(vec2(edgeDistance, past)), 0.0, 1.0);
    if (trimsJoint > 0.5 && color.a < 0.99) {
        float toJoint = min(length(vec2(edgeDistance, alongDistance)),
                length(vec2(edgeDistance, alongDistance - lineLength)));
        coverage *= clamp(toJoint - halfWidth + 0.5, 0.0, 1.0);
    }
    color.a *= coverage;
#endif
    fragColor = color;
}
