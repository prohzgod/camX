// Cuộn ảnh quanh một điểm: mép dưới thành lõi hành tinh, mép trên thành bầu trời. Nửa kia là ảnh soi gương cho liền mạch.
uniform sampler2D image;
uniform vec2 size;
uniform float turn;
void main() {
    vec2 d = (uv - vec2(0.5, 0.52)) * size / min(size.x, size.y);
    float angle = atan(d.x, -d.y) / 6.28318 + turn;
    float up = log(max(length(d), 0.02) / 0.1) * 0.56;
    vec2 at = vec2(abs(fract(angle) * 2.0 - 1.0), 1.0 - clamp(up, 0.0, 1.0));
    vec3 c = texture(image, clamp(at, vec2(0.004), vec2(0.996))).rgb;
    color = vec4(c, 1.0);
}
