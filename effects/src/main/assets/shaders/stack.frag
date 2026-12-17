// Cộng dồn nhiều khung như phơi sáng lâu. Giữ điểm sáng nhất thì ra vệt đèn, lấy trung bình thì nước mịn.
uniform sampler2D image;
uniform sampler2D before;
uniform float share;
uniform float brightest;
void main() {
    vec3 now = texture(image, uv).rgb;
    vec3 was = texture(before, uv).rgb;
    color = vec4(brightest > 0.0 ? max(now, was) : mix(was, now, share), 1.0);
}
