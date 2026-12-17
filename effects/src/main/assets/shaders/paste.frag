// Dán người từ ảnh khác lên ảnh này. [place] bù phần máy bị xê dịch giữa hai lần chụp.
uniform sampler2D image;
uniform sampler2D person;
uniform sampler2D mask;
uniform mat4 place;
uniform float amount;
void main() {
    vec3 c = texture(image, uv).rgb;
    vec2 at = (place * vec4(uv, 0.0, 1.0)).xy;
    bool inside = at.x > 0.0 && at.x < 1.0 && at.y > 0.0 && at.y < 1.0;
    float m = inside ? texture(mask, at).r * amount : 0.0;
    color = vec4(mix(c, texture(person, at).rgb, m), 1.0);
}
