// Ghép người với nền rồi chỉnh ánh sáng.
uniform sampler2D image;
uniform sampler2D back;
uniform sampler2D mask;
uniform vec2 size;
uniform float blurred;
uniform float miniature;
uniform vec4 wall;
uniform int pattern;
uniform int light;
uniform float amount;
uniform float popColor;
void main() {
    vec3 c = texture(image, uv).rgb;
    float m = texture(mask, uv).r;
    if (blurred > 0.0) c = mix(texture(back, uv).rgb, c, m);
    if (miniature > 0.0) {
        c = texture(back, uv).rgb;
        c = mix(vec3(luma(c)), c, 1.45);
        c = (c - 0.5) * 1.12 + 0.52;
    }
    if (wall.a > 0.0) {
        float away = length((uv - vec2(0.5, 0.4)) * vec2(1.0, 1.1));
        vec3 w = wall.rgb;
        vec2 px = uv * size / size.y;
        // Rèm: nếp gấp dọc. Kim tuyến: hạt lấp lánh. Chấm bi: chấm tròn xếp so le.
        if (pattern == 1) w *= 0.74 + 0.26 * (0.5 + 0.5 * sin(px.x * 30.0 + sin(px.x * 7.0) * 2.0));
        if (pattern == 2) {
            float h = fract(sin(dot(floor(px * 90.0), vec2(12.9898, 78.233))) * 43758.5453);
            w = w * (0.7 + 0.3 * fract(h * 7.0)) + vec3(1.0, 0.95, 0.8) * step(0.94, h) * 0.7;
        }
        if (pattern == 3) {
            vec2 g = px * 12.0;
            vec2 f = fract(g + vec2(0.5 * mod(floor(g.y), 2.0), 0.0)) - 0.5;
            w = mix(w, vec3(1.0, 0.97, 0.92), 1.0 - smoothstep(0.17, 0.21, length(f)));
        }
        c = mix(w * (pattern == 0 ? 1.12 - away * 0.85 : 1.0 - away * 0.3), c, m);
    }
    if (light == 1) c = mix(c, mix(c * 0.04, c * (1.27 - 0.25 * uv.x), m), amount);
    if (light == 2) {
        float around = 0.0;
        for (int i = 0; i < 12; i++) {
            float a = float(i) * 0.5236;
            around += texture(mask, uv + vec2(cos(a), sin(a)) * size.y * 0.0095 / size).r;
        }
        float rim = m * (1.0 - around / 12.0);
        c = c * (1.0 - amount * 0.3 * (1.0 - m)) + vec3(1.0, 0.86, 0.62) * smoothstep(0.08, 0.6, rim) * amount * 1.1;
    }
    if (light == 3) {
        vec3 warm = c * vec3(1.14, 1.0, 0.8) + vec3(0.05, 0.02, -0.02);
        warm += vec3(1.0, 0.6, 0.25) * 0.34 * (1.0 - smoothstep(0.0, 1.0, distance(uv, vec2(1.0, 0.0))));
        c = mix(c, warm, amount);
    }
    if (light == 4) {
        float l = luma(c);
        l = mix(l, l * l * (3.0 - 2.0 * l), 0.65);
        c = mix(c, vec3(l), amount);
    }
    if (popColor > 0.0) c = mix(vec3(luma(c)), c, m);
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
