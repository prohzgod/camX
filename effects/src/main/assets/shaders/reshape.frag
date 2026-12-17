// Thon mặt và mở to mắt. Chỉ lệch vài phần trăm, và tắt dần ở mép để nền không bị cong.
uniform sampler2D image;
uniform vec2 size;
uniform vec4 eye[2];
uniform vec2 chin;
uniform vec2 up;
uniform float span;
uniform float slim;
uniform float widen;
void main() {
    vec2 p = uv * size;
    for (int i = 0; i < 2; i++) {
        vec2 d = p - eye[i].xy;
        float far = length(d) / eye[i].z;
        if (far < 1.0) p = eye[i].xy + d * (1.0 - widen * 0.22 * (1.0 - far) * (1.0 - far));
    }
    // Trục dọc của mặt đi từ cằm lên. Càng gần hàm càng kéo vào nhiều.
    vec2 d = p - chin;
    vec2 side = vec2(-up.y, up.x);
    float along = dot(d, up) / span;
    float across = dot(d, side) / span;
    float jaw = smoothstep(-0.25, 0.05, along) * (1.0 - smoothstep(0.1, 0.75, along));
    float cheek = smoothstep(0.08, 0.4, abs(across)) * (1.0 - smoothstep(0.5, 0.95, abs(across)));
    p += side * sign(across) * jaw * cheek * slim * 0.06 * span;
    color = vec4(texture(image, p / size).rgb, 1.0);
}
