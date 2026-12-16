# CamX

App camera Android gợi ý dáng và bố cục ngay trên khung hình đang xem, kèm chỉnh sửa ảnh. Xử lý hoàn toàn trên máy,
không cần mạng.

**Đang ở giai đoạn 5:** chụp ảnh với lấy nét, chỉnh sáng, zoom, hẹn giờ và tự chụp; gợi ý bố cục và gợi ý dáng với 80
dáng mẫu; chỉnh ảnh với 40 bộ lọc và dấu CamX.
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
| `app/` | Giao diện Compose, màu chủ đề, ngôn ngữ, xin quyền, trạng thái màn hình |
| `app/…/editor` | Màn hình chỉnh ảnh: các bước hoàn tác, cắt, bộ lọc tự tạo, ghép ảnh |
| `app/…/pose` | Chọn dáng, vẽ bóng dáng, câu nhắc |
| `app/…/stamp` | Dấu CamX: nội dung, kiểu dáng, cách vẽ |
| `camera/` | CameraX: preview, phân tích, lấy nét, ánh sáng, zoom, chụp, lưu ảnh |
| `analysis/` | Nhận diện khung xương bằng MediaPipe, giữ nhịp, đo độ trễ |
| `guidance/` | Luật bố cục, so khớp dáng, chọn gợi ý để hiện, đo độ nghiêng. Không gọi API Android |
| `guidance/src/main/assets/poses.csv` | 80 dáng mẫu, tạo bằng `tools/pose-pipeline` |
| `imaging/` | Cầu nối Kotlin tới lõi hậu kỳ |
| `rust/crates/imaging-core` | Thuật toán xử lý ảnh, không phụ thuộc Android |
| `rust/crates/imaging-jni` | Lớp JNI mỏng, đọc thẳng vùng nhớ của Bitmap |
| `pose-data/` | Nguồn và giấy phép của ảnh dùng để tạo dáng mẫu |

App không xin quyền Internet, và CI chặn bản build nào có quyền này. Quyền vị trí chỉ được xin khi người dùng tự bật
lưu vị trí hoặc bấm lấy tọa độ cho dấu.

Giao diện có tiếng Việt và tiếng Anh, mặc định tiếng Việt dù máy đặt ngôn ngữ nào. Thêm chuỗi mới phải thêm ở cả
`values` (tiếng Anh) và `values-vi`.

Phông chữ Be Vietnam Pro và Patrick Hand dùng giấy phép SIL Open Font 1.1, xem `licenses/`.

Model nhận diện dáng (MediaPipe Pose Landmarker lite, Google, giấy phép Apache 2.0) được Gradle tải về lúc build và
kiểm tra mã SHA-256.

Module `poses` trong plan được gộp vào `guidance`, vì dữ liệu dáng chỉ là một file nhỏ.
