// Mặt nạ từ model chỉ vài trăm ô. Kéo mép của nó về đúng chỗ ảnh đổi màu, để viền tóc và vai không lem.
uniform sampler2D image;
uniform sampler2D mask;
uniform sampler2D before;
uniform vec2 cell;
uniform float keep;
void main() {
    vec3 here = texture(image, uv).rgb;
    float sum = 0.0;
    float weight = 0.0;
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            vec2 at = uv + vec2(x, y) * cell;
            vec3 other = texture(image, at).rgb - here;
            float w = exp(-dot(other, other) * 60.0 - float(x * x + y * y) * 0.12);
            sum += texture(mask, at).r * w;
            weight += w;
        }
    }
    float alpha = smoothstep(0.22, 0.78, sum / weight);
    color = vec4(mix(alpha, texture(before, uv).r, keep), 0.0, 0.0, 1.0);
}
