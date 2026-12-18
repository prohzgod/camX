// Tông màu kiểu máy photobooth: đen trắng gắt, hoặc phim cũ hơi ngả vàng. Có hạt.
uniform sampler2D image;
uniform vec2 size;
uniform int tone;
uniform float seed;
float grain(vec2 at) {
    return fract(sin(dot(floor(at), vec2(12.9898, 78.233)) + seed) * 43758.5453) - 0.5;
}
void main() {
    vec3 c = texture(image, uv).rgb;
    if (tone == 1) {
        float l = clamp((luma(c) - 0.5) * 1.5 + 0.5, 0.0, 1.0);
        c = vec3(mix(l, l * l * (3.0 - 2.0 * l), 0.6));
    }
    if (tone == 2) {
        c = c * vec3(1.06, 1.0, 0.86) + vec3(0.035, 0.02, 0.0);
        c = mix(vec3(0.09, 0.075, 0.1), c, 0.9);
        vec2 d = uv - 0.5;
        c *= 1.0 - dot(d, d) * 0.7;
    }
    c += grain(uv * size * 0.75) * 0.08;
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
