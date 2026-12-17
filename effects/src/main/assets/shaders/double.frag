// Chồng ảnh: cảnh hiện ra trong bóng người, trên nền giấy.
uniform sampler2D image;
uniform sampler2D person;
uniform sampler2D mask;
uniform mat4 place;
void main() {
    vec3 scene = texture(image, uv).rgb;
    vec2 at = (place * vec4(uv, 0.0, 1.0)).xy;
    bool inside = at.x > 0.0 && at.x < 1.0 && at.y > 0.0 && at.y < 1.0;
    float m = inside ? texture(mask, at).r : 0.0;
    float l = luma(texture(person, at).rgb);
    vec3 ink = pow(scene, vec3(1.7)) * 1.35;
    vec3 c = mix(ink * (0.35 + l * 1.1), ink, 0.4) + vec3(1.0, 0.9, 0.75) * l * l * 0.35;
    color = vec4(clamp(mix(vec3(0.95, 0.935, 0.9), c, m), 0.0, 1.0), 1.0);
}
