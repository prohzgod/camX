// Đạo cụ vẽ sẵn quanh một khuôn mặt, đặt lại theo chỗ mặt đang ở. Màu đã nhân sẵn với độ trong.
uniform sampler2D image;
uniform sampler2D props;
uniform mat3 toMap;
void main() {
    vec3 c = texture(image, uv).rgb;
    vec2 at = (toMap * vec3(uv, 1.0)).xy;
    if (at.x > 0.0 && at.x < 1.0 && at.y > 0.0 && at.y < 1.0) {
        vec4 p = texture(props, at);
        c = c * (1.0 - p.a) + p.rgb;
    }
    color = vec4(c, 1.0);
}
