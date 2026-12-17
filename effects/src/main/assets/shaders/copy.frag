// Chép một ảnh, có thể cắt, xoay và lật qua ma trận.
uniform sampler2D image;
uniform mat4 place;
void main() {
    color = vec4(texture(image, (place * vec4(uv, 0.0, 1.0)).xy).rgb, 1.0);
}
