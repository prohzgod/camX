// Làm đẹp một khuôn mặt. Ba ảnh vùng phủ lên chỗ có mặt, mỗi kênh màu là một vùng:
// base: da, môi, má. eyes: bầu mắt, viền mắt, mày. light: quầng mắt, chỗ bắt sáng.
uniform sampler2D image;
uniform sampler2D soft;
uniform sampler2D base;
uniform sampler2D eyes;
uniform sampler2D light;
uniform mat3 toMap;
uniform float smoothing;
uniform float brightness;
uniform float evenness;
uniform float bags;
uniform vec4 lips;
uniform vec4 blush;
uniform vec4 shadow;
uniform float liner;
uniform float brows;
uniform float glow;
uniform vec3 tone;
void main() {
    vec3 c = texture(image, uv).rgb;
    vec2 at = (toMap * vec3(uv, 1.0)).xy;
    if (at.x <= 0.0 || at.x >= 1.0 || at.y <= 0.0 || at.y >= 1.0) {
        color = vec4(c, 1.0);
        return;
    }
    vec3 s = texture(soft, uv).rgb;
    vec3 a = texture(base, at).rgb;
    vec3 b = texture(eyes, at).rgb;
    vec3 e = texture(light, at).rgb;
    // Chỉ đụng tới chỗ có màu da, nên tóc rủ trước trán và gọng kính không bị nhòe.
    float like = smoothstep(0.0, 0.07, s.r - s.b) * smoothstep(0.12, 0.28, luma(s));
    float skin = a.r * like;
    vec3 fine = c - s;
    // Lỗ chân lông là chi tiết nhỏ thì giữ lại. Mụn và thâm lệch nhiều hơn thì ép xuống.
    float large = smoothstep(0.02, 0.09, length(fine));
    vec3 done = s + fine * mix(1.0, mix(0.55, 0.06, large), smoothing);
    c = mix(c, done, skin * smoothstep(0.0, 0.25, smoothing));
    float l = luma(c);
    c = mix(c, tone * (l / max(luma(tone), 0.05)), skin * evenness * 0.55);
    c = mix(c, 1.0 - (1.0 - c) * (1.0 - c * 0.55), skin * brightness * 0.75);
    c = mix(c, mix(c, s, 0.5) + vec3(0.104, 0.092, 0.08), e.r * like * bags);
    l = luma(c);
    c = mix(c, clamp(blush.rgb * (l * 1.45 + 0.12), 0.0, 1.0), a.b * like * blush.a * 0.6);
    c = mix(c, c * mix(vec3(1.0), shadow.rgb * 1.25, 0.95), b.r * like * shadow.a * 0.85);
    vec3 painted = lips.rgb * (l * 1.5 + 0.22) + pow(max(l - 0.45, 0.0), 2.0) * 1.4;
    c = mix(c, painted, a.g * lips.a * 0.88);
    c = mix(c, c * vec3(0.1, 0.07, 0.08), b.g * liner);
    c = mix(c, c * vec3(0.42, 0.34, 0.32), b.b * brows * (1.0 - smoothstep(0.35, 0.75, l)));
    c += vec3(1.0, 0.93, 0.85) * e.g * glow * 0.24 * like;
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
