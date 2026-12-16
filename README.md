# CamX

App camera Android gợi ý dáng và bố cục ngay trên khung hình đang xem. Xử lý hoàn toàn trên máy, không cần mạng.

**Đang ở giai đoạn 3:** chụp ảnh với lấy nét, chỉnh sáng, zoom, hẹn giờ và tự chụp; nhận diện khung xương; gợi ý bố
cục bằng một câu. Chưa có gợi ý dáng.
Lộ trình đầy đủ: [docs/plan.md](docs/plan.md).

## Cần cài

- Android Studio hỗ trợ Android Gradle Plugin 9.5
- NDK `28.2.13676358`, cài trong SDK Manager
- Rust qua [rustup](https://rustup.rs), rồi chạy:

```sh
(cd rust && rustup target add aarch64-linux-android x86_64-linux-android)
cargo install cargo-ndk --version 4.1.2 --locked
```

## Chạy

```sh
./gradlew installDebug                  # cài lên máy đang cắm, Android 10 trở lên
./gradlew testDebugUnitTest lintDebug   # test và lint phần Kotlin
./gradlew connectedDebugAndroidTest     # test trên máy thật hoặc máy ảo
(cd rust && cargo test)                 # test lõi hậu kỳ, không cần điện thoại
```

Gradle tự build lõi Rust.

## Cài thử không cần build

Tải file APK ở trang [Releases](https://github.com/prohzgod/camX/releases). Cần Android 10 trở lên, máy 64-bit.
Bản sau cài đè được lên bản trước.

## Phát hành bản cài thử

1. Tăng `versionCode` và `versionName` trong `app/build.gradle.kts`, viết ghi chú ở `docs/releases/v<phiên bản>.md`.
2. Đẩy lên `main` và chờ CI xanh. CI đã thử chụp ảnh bằng bản release trên máy ảo.
3. Tạo release trên GitHub với tag `v<phiên bản>`, hoặc chạy `git tag v0.1.0 && git push origin v0.1.0`.

GitHub Actions sẽ build APK và đính kèm vào release sau vài phút. APK ký bằng `signing/trial.keystore`, một khóa
công khai chỉ dành cho bản cài thử. Bản lên Google Play phải dùng khóa riêng, không commit vào repo.

## Cấu trúc

| Thư mục | Nhiệm vụ |
| --- | --- |
| `app/` | Giao diện Compose, màu chủ đề, xin quyền, trạng thái màn hình |
| `camera/` | CameraX: preview, phân tích, lấy nét, ánh sáng, zoom, chụp, lưu ảnh |
| `analysis/` | Nhận diện khung xương bằng MediaPipe, giữ nhịp, đo độ trễ |
| `guidance/` | Luật bố cục, chọn gợi ý để hiện, đo độ nghiêng. Không gọi API Android |
| `imaging/` | Cầu nối Kotlin tới lõi hậu kỳ |
| `rust/crates/imaging-core` | Thuật toán xử lý ảnh, không phụ thuộc Android |
| `rust/crates/imaging-jni` | Lớp JNI mỏng, đọc thẳng vùng nhớ của Bitmap |
| `pose-data/` | Nguồn và giấy phép của ảnh dùng để tạo dáng mẫu |

App không xin quyền Internet, và CI chặn bản build nào có quyền này.

Model nhận diện dáng (MediaPipe Pose Landmarker lite, Google, giấy phép Apache 2.0) được Gradle tải về lúc build và
kiểm tra mã SHA-256.

Module `poses` trong plan sẽ được thêm ở giai đoạn 4.
