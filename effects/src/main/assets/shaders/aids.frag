// Dấu hiệu cho người chụp: sọc chéo ở chỗ cháy sáng, viền đỏ ở chỗ nét. Chỉ hiện lúc ngắm, không vào ảnh.
uniform sampler2D image;
uniform mat4 place;
uniform vec2 size;
uniform float peaking;
uniform float zebra;
uniform float time;
void main() {
    vec2 at = (place * vec4(uv, 0.0, 1.0)).xy;
    vec3 c = texture(image, at).rgb;
    if (zebra > 0.0 && luma(c) > 0.94) {
        c = mix(c, vec3(step(0.5, fract((at.x * size.x + at.y * size.y + time * 40.0) / (size.y * 0.014)))), 0.75);
    }
    if (peaking > 0.0) {
        vec2 px = 1.5 / size;
        float across = luma(texture(image, at + vec2(px.x, 0.0)).rgb) - luma(texture(image, at - vec2(px.x, 0.0)).rgb);
        float down = luma(texture(image, at + vec2(0.0, px.y)).rgb) - luma(texture(image, at - vec2(0.0, px.y)).rgb);
        c = mix(c * 0.85, vec3(1.0, 0.25, 0.15), smoothstep(0.1, 0.2, length(vec2(across, down))));
    }
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
