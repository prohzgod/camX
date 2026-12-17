// Làm mịn mà giữ cạnh, mỗi lượt một hướng.
uniform sampler2D image;
uniform vec2 stride;
void main() {
    vec3 here = texture(image, uv).rgb;
    vec3 sum = here;
    float weight = 1.0;
    for (int i = -8; i <= 8; i++) {
        if (i == 0) continue;
        float t = float(i) / 8.0;
        vec3 other = texture(image, uv + stride * t).rgb;
        vec3 apart = other - here;
        float w = exp(-t * t * 2.0 - dot(apart, apart) / 0.028);
        sum += other * w;
        weight += w;
    }
    color = vec4(sum / weight, 1.0);
}
