#version 150
uniform sampler2D Sampler0;
in vec4 fx;
in vec2 uv;
out vec4 fragColor;
uint scramble(uint x) {
    x ^= x >> 16u;
    x *= 0x7feb352du;
    x ^= x >> 15u;
    x *= 0x846ca68bu;
    return x ^ (x >> 16u);
}
void main() {
    if (fx.r > 0.0) {
        float falloff = 1.0 - smoothstep(0.22, 1.0, length(uv * 2.0 - 1.0));
        fragColor = vec4(0.0, 0.0, 0.0, falloff * fx.r * 0.93);
    } else {
        float mask = texture(Sampler0, uv).a;
        if (mask < 0.1) discard;
        uvec2 pixel = uvec2(floor(uv * vec2(textureSize(Sampler0, 0))));
        uint h = scramble(pixel.x * 43991u + pixel.y * 75431u + uint(round(fx.b * 255.0)) * 92821u);
        float coverage = float((h >> 8u) & 255u) / 256.0;
        if (coverage >= fx.g) discard;
        float gray = float(h & 255u) / 255.0;
        fragColor = vec4(vec3(gray), mask);
    }
    if (fragColor.a < 0.003) discard;
}
