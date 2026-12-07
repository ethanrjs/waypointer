#version 330

#moj_import <minecraft:dynamictransforms.glsl>

in vec4 vertexColor;
#ifdef ANTIALIASING
noperspective in float edgeDistance;
noperspective in float halfWidth;
noperspective in float alongDistance;
noperspective in float lineLength;
noperspective in float trimsJoint;
#endif

out vec4 fragColor;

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
