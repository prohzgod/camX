// Xóa phông: lấy mẫu trong một đĩa tròn, bỏ qua những mẫu rơi vào người nên quanh tóc không có quầng.
uniform sampler2D image;
uniform sampler2D mask;
uniform vec2 size;
uniform float radius;
uniform float disc;
uniform float swirl;
uniform float feet;
uniform float band;
const int COUNT = SAMPLES;
void main() {
    // Sàn ngay dưới chân nằm cùng khoảng cách với người nên còn nét, càng lên cao càng xa.
    float far = feet > 1.0 ? 1.0 : mix(0.12, 1.0, 1.0 - smoothstep(feet - 0.22, feet, uv.y));
    if (band >= 0.0) far = smoothstep(0.16, 0.42, abs(uv.y - band));
    vec2 fromCenter = uv - 0.5;
    float edge = dot(fromCenter, fromCenter) * 4.0;
    vec2 outward = normalize(fromCenter * size + 1e-4);
    vec2 around = vec2(-outward.y, outward.x);
    // Mỗi điểm xoay đĩa một góc khác nhau, đổi vân sọc thành hạt mịn khó thấy.
    float turn = fract(sin(dot(floor(gl_FragCoord.xy), vec2(12.9898, 78.233))) * 43758.5453) * 0.6;
    vec3 sum = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < COUNT; i++) {
        float t = sqrt((float(i) + 0.5) / float(COUNT));
        float angle = float(i) * 2.39996 + turn;
        vec2 d = vec2(cos(angle), sin(angle)) * t;
        if (swirl > 0.0) d = around * d.x * (1.0 + edge * 0.9) + outward * d.y * max(0.25, 1.0 - edge * 0.75);
        vec2 at = clamp(uv + d * radius * far / size, vec2(0.002), vec2(0.998));
        vec3 c = texture(image, at).rgb;
        // Đốm sáng phải nở thành đĩa rõ chứ không tan vào nền.
        float w = mix(exp(-t * t * 2.2), 1.0 + 14.0 * pow(max(luma(c) - 0.55, 0.0) * 1.6, 2.0), disc);
        if (band < 0.0) w *= 1.0 - smoothstep(0.05, 0.4, texture(mask, at).r) + 0.0005;
        sum += c * w;
        weight += w;
    }
    color = vec4(sum / weight, 1.0);
}
