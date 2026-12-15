# CamX

App camera Android gợi ý dáng và bố cục ngay trên khung hình đang xem. Xử lý hoàn toàn trên máy, không cần mạng.

**Đang ở giai đoạn 1:** xem trước, chụp, đổi camera trước sau, lưu ảnh. Chưa có gợi ý dáng và bố cục.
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

Gradle tự build lõi Rust. Không muốn cài gì thì lấy `camx-debug-apk` trong tab Actions của lần chạy mới nhất.
Mỗi lần CI ký bằng một khóa debug khác nhau, nên phải gỡ bản cũ trước khi cài bản mới.

## Cấu trúc

| Thư mục | Nhiệm vụ |
| --- | --- |
| `app/` | Giao diện Compose, xin quyền, trạng thái màn hình |
| `camera/` | CameraX: preview, chụp, lưu ảnh |
| `imaging/` | Cầu nối Kotlin tới lõi hậu kỳ |
| `rust/crates/imaging-core` | Thuật toán xử lý ảnh, không phụ thuộc Android |
| `rust/crates/imaging-jni` | Lớp JNI mỏng, đọc thẳng vùng nhớ của Bitmap |
| `pose-data/` | Nguồn và giấy phép của ảnh dùng để tạo dáng mẫu |

Module `analysis`, `guidance` và `poses` trong plan sẽ được thêm khi tới giai đoạn cần chúng.
