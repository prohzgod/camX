# Kế hoạch CamX

Cập nhật 17/12/2026

## Mục tiêu và quyết định đã chốt

CamX (`com.alfred.camx`) là app camera Android nhìn khung hình đang preview và gợi ý ngay dáng đứng, bố cục, hoàn toàn trên máy và không cần mạng. Bản beta đầu tiên dự kiến sau 10 tuần, tính cho một người làm toàn thời gian.

| Hạng mục | Quyết định | Lý do |
| --- | --- | --- |
| Nền tảng | Android trước | Dễ cài và thử trên nhiều máy thật |
| Ngôn ngữ chính | Kotlin, Jetpack Compose | Gần API camera nhất, ít lớp trung gian |
| Camera | CameraX | Preview, phân tích và chụp chạy chung một pipeline |
| Nhận diện dáng | MediaPipe Pose Landmarker, bản lite | Có sẵn tracking, 33 điểm trên cơ thể |
| Hậu kỳ | Rust, chạy sau khi chụp | Xử lý ảnh full-res trên CPU, dùng lại được cho iOS |
| Dáng mẫu | Thư viện lớn, mở rộng liên tục | Đây là phần quyết định chất lượng gợi ý |

Rust không tham gia luồng real-time. Phần nặng ở đó là chạy model trên GPU, còn phép tính góc trên 33 điểm thì Kotlin dư sức.

## Phạm vi bản đầu

Bản đầu tập trung vào một việc: chụp chân dung một người, gợi ý rõ ràng và không giật.

| Có trong bản đầu | Để sau |
| --- | --- |
| Ảnh một người, camera trước và sau | Ảnh đôi, ảnh nhóm |
| 5 luật bố cục: nghiêng máy, cắt khớp, khoảng trống trên đầu, vị trí chủ thể, ngược sáng | Đường dẫn, đối xứng, bố cục ảnh phong cảnh |
| 200 dáng mẫu, lọc theo cỡ khung và tư thế | Trên 1.000 dáng, người dùng tự đóng góp |
| Người dùng tự chọn loại cảnh | Model tự nhận cảnh |
| Hậu kỳ: xoay thẳng, cắt, sáng và màu, bộ lọc LUT | Xóa vật thể |
| Video, chân dung, làm đẹp, chế độ sáng tạo và chuyên nghiệp, thêm ở bản 1.0.0 theo yêu cầu. Photobooth, chụp đêm, remote và các kiểu chụp nhiều tấm ở bản 1.1.0 | 8K, thanh kéo độ K |
| Chạy offline hoàn toàn | Gợi ý bằng model trên cloud, NPU, iOS |

Mỗi lúc app chỉ hiện **một** gợi ý. Thứ tự ưu tiên: cắt vào khớp, nghiêng máy, ngược sáng, vị trí chủ thể, rồi mới tới dáng.

## Lộ trình

Sáu giai đoạn, mỗi giai đoạn kết thúc bằng một bản cài được và một điều kiện phải đạt. Chưa đạt thì sửa tiếp, không chồng thêm tính năng.

Việc quay người mẫu chạy song song từ tuần 5, để tuần 7 đã có sẵn video đưa vào quy trình tạo dáng. Phép thử ở giai đoạn 5 là chụp cùng một người hai lần, có và không có gợi ý, rồi đưa cặp ảnh cho người khác chọn mà không nói ảnh nào là ảnh nào.

| Giai đoạn | Tuần | Việc chính | Điều kiện để đi tiếp |
| --- | --- | --- | --- |
| 1. Khung app | 1 | Repo nhiều module, CI, preview, chụp, lưu ảnh, thư viện Rust build được | Chụp và lưu được ảnh trên 2 máy thật |
| 2. Nhận diện dáng | 2–3 | MediaPipe trên GPU, vẽ khung xương, đo độ trễ và nhiệt | 95% khung xương vẽ ra trễ dưới 120 ms |
| 3. Gợi ý bố cục | 4 | 5 luật, thứ tự ưu tiên, câu gợi ý, cảm biến nghiêng máy. Màn chụp: lấy nét, chỉnh sáng, zoom, hẹn giờ, tự chụp, màu chủ đề | 5 người thử hiểu gợi ý mà không cần giải thích |
| 4. Chỉnh sửa ảnh | 5–6 | Cắt, xoay, ghép, ánh sáng, chi tiết, bộ lọc màu có sẵn và tự tạo, dấu CamX, xử lý bằng Rust. Tiếng Việt và tiếng Anh | Xuất ảnh 12 MP dưới 800 ms, khớp bộ ảnh chuẩn |
| 5. Dáng mẫu và cảnh | 7–9 | Quy trình tạo dáng, so khớp, vẽ viền dáng, kho dáng có đánh dấu yêu thích, nhận diện bố cục cảnh | Đủ 200 dáng, và 60% người chấm chọn ảnh có gợi ý |
| 6. Beta | 10 | Phát hành thử trên Play, thu lỗi, sửa theo phản hồi | 20 người dùng thử, 99% phiên không crash |

**Sau beta:** nếu dùng tài khoản Play cá nhân tạo sau ngày 13/11/2023, Google yêu cầu [ít nhất 12 người thử liên tục 14 ngày](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) trước khi được xin phát hành chính thức. Vì vậy ngày lên Play sớm nhất là khoảng 2 tuần sau khi beta bắt đầu.

## Kiến trúc

Camera tách thành ba nhánh độc lập: hiển thị, phân tích và chụp. Nhánh phân tích chậm hay lỗi thì preview và nút chụp vẫn chạy bình thường.

```mermaid
flowchart TD
    camera[CameraX] --> preview[Preview]
    camera --> analysis[Phân tích<br>MediaPipe, 640 × 480, 10–15 fps]
    camera --> capture[Ảnh chụp full-res]
    analysis --> guidance[Bộ chọn gợi ý]
    sensor[Cảm biến trọng lực] --> guidance
    poses[Thư viện dáng] --> guidance
    pipeline[Quy trình tạo dáng<br>Python, trên máy tính] -.-> poses
    guidance --> overlay[Lớp gợi ý] --> preview
    capture --> rust[Hậu kỳ Rust] --> gallery[Thư viện ảnh của máy]
```

Mọi khung hình được xử lý trên máy và không gửi đi đâu. App không có quyền Internet, kể cả cho thư viện bên thứ ba.

| Module | Nhiệm vụ | Ngôn ngữ |
| --- | --- | --- |
| `:app` | Màn hình camera, chỉnh ảnh, cài đặt | Kotlin, Compose |
| `:camera` | Cấu hình CameraX, chụp, lưu ảnh | Kotlin |
| `:analysis` | Chạy MediaPipe, điều tiết nhịp theo nhiệt, đo độ trễ | Kotlin |
| `:effects` | Xóa phông, làm đẹp, trang điểm và hiệu ứng trên GPU, cho cả lúc ngắm, quay và ảnh đã chụp | Kotlin, OpenGL ES 3 |
| `:guidance` | Luật bố cục, so khớp dáng, chọn gợi ý | Kotlin |
| `:poses` | File dáng mẫu và bộ đọc | Kotlin |
| `:imaging` | Cầu nối JNI tới lõi hậu kỳ | Kotlin, Rust |
| `tools/pose-pipeline` | Tạo và kiểm tra dáng mẫu | Python |

`:guidance` không gọi API Android, nên có thể test trên máy tính bằng dữ liệu khung xương đã ghi lại. Nhờ vậy, sửa một luật gợi ý không cần cầm điện thoại ra chụp lại từ đầu.

## Thư viện dáng mẫu

Số dáng có thể tăng gần như không giới hạn, vì app chỉ lưu tọa độ khớp và nhãn, không lưu ảnh. Một dáng nặng khoảng 0,5 KB, nên 1.000 dáng chỉ khoảng 0,5 MB. Giới hạn thật là chất lượng: dáng trùng nhau hoặc xấu làm gợi ý kém đi.

**Mốc số lượng:** 30 dáng chọn tay để thử thuật toán, 200 dáng cho beta, trên 1.000 dáng sau beta. Dù thư viện lớn tới đâu, màn hình chỉ đưa ra 3 dáng hợp nhất.

### Nguồn dáng

| Nguồn | Dùng thế nào | Điều kiện |
| --- | --- | --- |
| Ảnh và video tự chụp | Nguồn chính, gồm ảnh đã có và ảnh chụp mới. Nhanh nhất là quay video người mẫu đổi dáng liên tục rồi tách khung hình | Có giấy đồng ý sử dụng hình ảnh |
| Chỉnh từ dáng có sẵn | Lật trái phải, đổi vị trí tay hoặc chân bằng công cụ chỉnh khớp | Người duyệt lại từng dáng |
| Ảnh trên mạng | Ảnh có giấy phép rõ ràng: CC0, CC BY hoặc đã xin phép. Bắt đầu từ bộ Open Images, lọc ảnh có người | Open Images ghi ảnh là CC BY 2.0, nhưng phải [tự kiểm tra giấy phép từng ảnh](https://www.github.com/openimages/dataset/blob/main/READMEV2.md) và ghi nguồn |
| Unsplash Lite Dataset | Chỉ để thử thuật toán nội bộ, không đưa vào app | [Điều khoản](https://huggingface.co/datasets/image-search-2/unsplash_lite_image_dataset/commit/c9ab866576b08dd92819e413fc0b3853757da304) cho train nội bộ, cấm phát hành lại dữ liệu |
| Người dùng đóng góp | Sau beta, chỉ gửi tọa độ khớp | Người dùng chủ động bật |

**Không dùng:** Pexels API, vì [họ cấm gom ảnh làm dataset hoặc phát triển model](https://help.pexels.com/hc/de-de/articles/900005880463) khi chưa được cho phép. Ảnh Unsplash thường cũng [bị hạn chế cho mục đích AI](https://help.unsplash.com/articles/2612332-what-do-you-mean-by-compiling-photos-to-replicate-a-similar-or-competing-service). Ảnh cào từ Pinterest hay Instagram có rủi ro bản quyền và quyền hình ảnh.

### Quy trình biến ảnh thành dáng

COCO đã có sẵn nhãn khớp nên bỏ qua bước 1. Cách lọc dáng đẹp nằm ở `tools/pose-pipeline/README.md`.

1. Chạy MediaPipe bản heavy trên máy tính để lấy 33 điểm khớp.
2. Loại ảnh có khớp chính bị che hoặc độ tin cậy dưới 0,8.
3. Chuẩn hóa theo tâm hông và chiều dài thân, rồi tính góc khớp.
4. Gom các dáng gần giống nhau, giữ lại một dáng đại diện mỗi nhóm.
5. Ba người chấm từ 1 đến 5, giữ dáng có điểm trung bình từ 4 trở lên.
6. Gắn nhãn: cỡ khung, đứng, ngồi, tựa, cảnh, đạo cụ, độ khó.
7. Ghi nguồn và giấy phép vào từng dáng, rồi đóng gói thành file cho app.

Các bước 1 đến 4 và bước 7 chạy tự động bằng script Python. Con người chỉ chấm điểm và sửa nhãn.

### Cách app chọn dáng

App lọc theo cỡ khung và cảnh, so góc khớp hiện tại với các dáng còn lại, rồi chọn 3 dáng vừa đẹp vừa dễ chuyển sang từ tư thế đang đứng. Khi người dùng chọn một dáng, app vẽ viền của chính người mẫu trong dáng đó lên preview và nhắc khớp lệch nhiều nhất trước.

Dáng người dùng đánh dấu yêu thích được xếp lên trước. Bản 0.7.0 có 134 dáng: 80 dáng từ COCO và 54 dáng yêu thích đo từ ảnh mẫu do chủ dự án chọn.

### Viền dáng

Viền dáng lấy từ chính người trong khung: model nhận diện dáng cho biết phần ảnh nào là người, app cắt phần đó theo từng đoạn xương, xếp lại theo khung xương của dáng mẫu rồi vẽ đường bao. Nhờ vậy viền giữ nguyên vóc người, tóc và ống quần. Mã nằm ở `guidance/.../outline`.

So với người thật đứng đúng dáng, trên 24 cặp ảnh cùng người: trùng trung bình 77%, thấp nhất 64%. Dáng ngồi và dáng quay nghiêng kém hơn dáng đứng thẳng, và đồ cầm trên tay bị tính là một phần của người.

## Nhận diện bố cục cảnh

App tìm bố cục của cảnh rồi chỉ cách ngắm. Có người trong khung thì app xóa họ khỏi ảnh trước khi tìm đường nét, rồi chỉ chỗ họ nên đứng: điểm tụ của đường dẫn, đáy chữ V, hoặc một điểm mạnh của lưới. Viền dáng được đặt ngay ở chỗ đó. Không dùng thêm model: khung hình thu nhỏ còn cạnh dài 320 pixel, rồi tìm bằng hình học, khoảng ba lần mỗi giây. Mã nằm ở `guidance/.../scene`.

| Bố cục | Máy nhận ra bằng cách nào | Gợi ý |
| --- | --- | --- |
| Đường dẫn | Nhiều đường xiên cùng chạy về một điểm, từ hai phía trở lên | Đưa điểm tụ vào giữa hoặc vào đường tỉ lệ vàng |
| Song song | Phần lớn các đường cùng một hướng và trải rộng | Đứng thẳng trước mặt tường cho đường hết xiên |
| Phản chiếu | Nửa dưới khớp với nửa trên lật ngược, ở cả gần và xa mép nước | Đưa mép nước vào giữa hoặc vào đường tỉ lệ vàng |
| Đối xứng | Nửa trái khớp với nửa phải lật ngược. Chỉ tìm khi không có người, vì người mẫu thường che mất trục giữa | Đưa trục vào chính giữa |
| Đường chéo | Một nét dài gần song song với đường chéo của ảnh, hoặc mép của một mảng lớn như bờ biển | Chụp luôn. Có người thì cho mặt nằm trên đường chéo |
| Chữ V | Mép dưới của bầu trời gãy thành hai sườn dốc, hoặc hai mảng lớn đổ về một đáy | Đưa đáy vào giữa hoặc vào đường tỉ lệ vàng |
| Tỏa tia | Các đường chạy về một điểm từ ít nhất 10 trong 12 phía | Như đường dẫn |
| Chữ thập, chữ L | Một nét đứng gặp đường chân trời, ở giữa thân hoặc ở chân. Có người thì người là nét đứng | Chữ thập: đứng giữa. Chữ L: đứng hẳn về một bên |
| Khối trọng tâm | Một khối nổi bật, gọn, chung quanh trống; hoặc người nhỏ giữa nền thoáng | Đưa khối vào giữa hoặc vào đường tỉ lệ vàng |
| Một phần ba, lưới vàng, tam giác vàng, xoắn ốc vàng | Có người, có chủ thể nhỏ nổi hẳn, hoặc có đường chân trời (hai kiểu đầu) | Đưa mặt hoặc chủ thể vào điểm mạnh gần nhất |

Bốn kiểu lưới cảnh nào cũng dùng được, nên luôn xếp sau các kiểu có thật trong cảnh. Khi một kiểu khác hợp hơn hẳn trong 1,2 giây thì app tự đổi, trừ khi người dùng đã tự chọn.

Thuật toán được chỉnh trên khoảng 190 ảnh, gồm ảnh kiến trúc, hành lang, phong cảnh, biển và ảnh phản chiếu dựng thêm. Các ảnh đó không nằm trong repo. Chỗ còn yếu: mặt nước gợn mạnh, đường dẫn cong như lối mòn hay bờ biển, và tường sọc có người đứng trước.

## Hiệu ứng, chân dung và video

Mỗi hiệu ứng là một shader OpenGL ES 3 trong `effects/src/main/assets/shaders`. Lúc ngắm, lúc quay và ảnh lưu dùng chung shader và chung bộ số `PortraitLook`, nên ảnh lưu giống những gì đã thấy.

| Vấn đề | Cách làm |
| --- | --- |
| Không làm chậm chế độ chụp ảnh thường | Bước hiệu ứng chỉ được gắn vào camera khi chế độ đang chọn cần tới nó |
| Phông và son dính đúng vào người đang cử động | Model nhận đúng khung hình sẽ hiện ra. Khung hình được giữ lại hai nhịp, khoảng 70 ms, để chờ kết quả |
| Viền tóc và vai | Mặt nạ của model chỉ vài trăm ô, nên được kéo về đúng chỗ ảnh đổi màu trước khi dùng |
| Chụp cận hay lem nền quanh đầu | Người chiếm hơn 20% khung hình thì ghép thêm kết quả của model Selfie Segmentation (250 KB). Đứng xa thì không, vì model đó hay mất chân |
| Da không bị như nhựa | Tách chi tiết nhỏ (lỗ chân lông) và chi tiết lớn (mụn, thâm), chỉ ép phần lớn. Bỏ qua chỗ không có màu da |
| Ảnh đã chụp | Giữ ảnh gốc, lưu thêm bản đã xử lý. Tìm lại người và mặt trên ảnh thật chứ không dùng kết quả lúc ngắm |
| Máy không chạy nổi | Tự tắt hiệu ứng lúc ngắm, ảnh vẫn được xử lý sau khi chụp. Video tự lùi về mức thấp hơn |

Khuôn mặt dùng thêm model MediaPipe Face Landmarker (3,6 MB), chạy bằng CPU và chỉ khi có làm đẹp hoặc trang điểm. Hiệu ứng lúc quay tính ở 1080p trở xuống; 4K và 2K chỉ dùng khi không vẽ gì lên hình.

## Photobooth và chụp nhiều tấm (bản 1.1)

| Tính năng | Cách làm |
| --- | --- |
| Photobooth | Chụp từng tấm vào bộ nhớ ở 2400 px, vẽ phông, đạo cụ và tông bằng chung shader với lúc ngắm, rồi xếp lên tờ 300 dpi theo `planSheet`. Ô ảnh cắt quanh khuôn mặt |
| Không ai nhắm mắt | Face Landmarker trả thêm điểm chớp mắt. Lúc ngắm đợi tối đa 1,5 giây cho mọi người mở mắt; ảnh đã chụp có ai nhắm thì chụp lại tấm đó, tối đa hai lần |
| Boomerang | Giữ 10 khung cuối trước lúc bấm từ khung ngắm, ở 480 px. Video ghi bằng MediaCodec, không cần thư viện ngoài |
| Đạo cụ | Vẽ tay bằng Canvas theo mắt, mũi, trán; không dùng nhân vật có bản quyền |
| Chụp đêm | Ưu tiên chế độ đêm của hãng qua CameraX Extensions; không có thì chụp 6 tấm và lấy trung bình sau khi căn |
| Xóa người qua lại | 6 tấm cách nhau 400 ms, căn rồi lấy trung vị từng điểm ảnh |
| Ảnh nhóm | 5 tấm cách nhau 250 ms; mặt nào nhắm mắt thì dán mặt mở mắt của cùng người từ tấm khác, có viền mờ |
| Chụp giống ảnh mẫu | Ảnh mẫu qua bộ chọn ảnh của hệ thống (không cần quyền đọc ảnh). Pose Landmarker lấy dáng, thành dáng để so khớp như dáng trong thư viện |
| Mỗi ngày một tấm | Chỉ nhớ địa chỉ ảnh. Video căn theo hai mắt để mặt không nhảy |
| Giơ tay để chụp | Cổ tay cao hơn mắt một khoảng bằng 0,15 thân, giữ 600 ms; nghỉ 6 giây giữa hai lần |
| Remote | Bluetooth RFCOMM, không dùng Wi-Fi vì sẽ cần quyền Internet. Khung hình JPEG 400 px, tối đa 8 khung mỗi giây |
| Quay hai camera | CameraX concurrent camera và CompositionSettings, camera phụ ở góc trên. Chỉ khi máy báo làm được |

## Hậu kỳ bằng Rust

Rust nhận ảnh đã chụp và công thức chỉnh, rồi trả về ảnh mới. Ảnh gốc luôn được giữ nguyên, nên người dùng có thể chỉnh lại bất cứ lúc nào.

**Thứ tự xử lý:** xoay thẳng và cắt, cân bằng trắng, phơi sáng và tương phản, bộ lọc LUT, làm nét, lưu JPEG kèm EXIF.

| Vấn đề | Cách làm |
| --- | --- |
| Ranh giới Kotlin và Rust | 3 đến 4 hàm JNI viết tay, Rust đọc thẳng vùng nhớ của Bitmap để tránh copy |
| Xem trước khi chỉnh | Dùng chung code Rust trên ảnh thu nhỏ khoảng 2 MP, nên ảnh xem trước giống ảnh lưu |
| Bộ nhớ | Ảnh 12 MP chiếm khoảng 48 MB khi giải nén, xử lý theo dải và chạy song song nhiều nhân |
| Lỗi trong Rust | Bắt mọi panic ở ranh giới JNI, trả mã lỗi về Kotlin, app không bị văng |
| Kiểm thử | So ảnh đầu ra với bộ ảnh chuẩn trong CI, chạy được trên máy tính không cần điện thoại |

**Build:** dùng cargo-ndk với NDK r28 trở lên, vì bản này [tự căn chỉnh thư viện theo trang nhớ 16 KB](https://developer.android.com/guide/practices/page-sizes?hl=en). Google Play yêu cầu hỗ trợ 16 KB với app nhắm tới Android 15 trở lên. Từ ngày 1/2/2027, bản cập nhật không đạt sẽ không phát hành được.

**Điểm cần thử sớm:** ảnh Ultra HDR có thể mất lớp dữ liệu HDR khi giải nén rồi nén lại. Bản đầu chấp nhận lưu ảnh đã chỉnh ở dạng SDR, còn ảnh gốc vẫn giữ HDR.

## Chỉ tiêu hiệu năng

Đây là mục tiêu đề xuất. Số đo trên máy thật với bản release 0.4.0, ngày 16/12/2026: 15 fps trên GPU, độ trễ trung vị 114–117 ms, 95% dưới 131–134 ms, mức nhiệt 0. Còn vượt mục tiêu 120 ms khoảng 11–14 ms; camera chiếm 70 ms, model 31–34 ms, vẽ 9–11 ms.

| Chỉ số | Mục tiêu trên máy tầm trung | Cách đo |
| --- | --- | --- |
| Preview | Giữ 30 fps khi bật gợi ý | Perfetto, Macrobenchmark |
| Nhịp phân tích | 10 đến 15 fps | Log trong app |
| Trễ từ khung hình tới gợi ý | 95% dưới 120 ms | So timestamp của frame với lúc vẽ |
| So khớp 1.000 dáng | Dưới 2 ms | Microbenchmark |
| Xuất ảnh 12 MP qua Rust | Dưới 800 ms | Benchmark trên máy thật |
| Nhiệt sau 10 phút dùng liên tục | Không vượt mức MODERATE | PowerManager thermal status |
| Dung lượng tải về | Dưới 60 MB | Play Console |

**Khi máy nóng hoặc chậm:** giảm nhịp phân tích xuống 8 fps, rồi 5 fps, cuối cùng chỉ giữ gợi ý nghiêng máy vì gợi ý này dùng cảm biến. Preview và nút chụp không bao giờ bị ảnh hưởng.

## Rủi ro

Rủi ro lớn nhất là gợi ý đúng kỹ thuật nhưng ảnh không đẹp hơn. Vì vậy bản thử với người dùng thật bắt đầu từ giai đoạn 3, không đợi tới beta.

| Rủi ro | Dấu hiệu | Cách xử lý |
| --- | --- | --- |
| Gợi ý không làm ảnh đẹp hơn | Người chấm chọn ảnh có gợi ý dưới 60% | Sửa thư viện dáng và luật trước khi thêm tính năng |
| Gợi ý nhấp nháy, gây rối | Chữ đổi nhiều hơn 1 lần mỗi giây | MediaPipe đã làm mượt khớp bằng One Euro filter, lỗi kéo dài 0,5 giây mới hiện gợi ý |
| Nhận diện sai khi mặc đồ rộng, ngồi, quay lưng | Khung xương nhảy lung tung | Ẩn gợi ý dáng khi độ tin cậy thấp, giữ gợi ý bố cục |
| GPU lỗi trên một số dòng máy | Crash hoặc kết quả rỗng | Tự chuyển sang CPU, ghi nhớ theo từng máy |
| Dáng mẫu vướng bản quyền | Không truy được nguồn | Script từ chối đóng gói dáng thiếu nguồn hoặc giấy phép |
| Người được chụp không thấy màn hình | Người chụp phải đọc gợi ý thành lời | Viết câu ngắn như lời nói, sau này thêm giọng đọc |

## Việc cần quyết và bước đầu tiên

### Cần quyết trước giai đoạn 1

- [ ] Hai máy dùng để đo: một máy tầm trung, một máy yếu
- [ ] Số giờ mỗi tuần dành cho dự án, để quy đổi 10 tuần sang lịch thật
- [ ] Nơi để ảnh gốc, vì repo này đang public nên không chứa ảnh người

### Cần quyết trước giai đoạn 5

- [ ] Ai làm mẫu và ai quay
- [ ] Ba người chấm điểm dáng, nên có ít nhất một người biết chụp ảnh

### Phải xong trước beta

- [ ] Bỏ tên hãng máy ảnh và tên phim khỏi bộ lọc (`like` và tên nhóm trong `BuiltInLook.kt`), vì đó là nhãn hiệu của hãng khác
- [ ] Chụp thử gợi ý dáng với ít nhất 5 người, chỉnh ngưỡng khớp trong `PoseCoach` theo kết quả
- [ ] Đo thời gian xuất ảnh 12 MP trên hai máy thật
- [ ] Đo số khung hình mỗi giây và nhiệt độ khi quay 1080p có xóa phông, trên hai máy thật
- [ ] Ký bằng khóa riêng, không dùng khóa công khai của bản cài thử

### Commit đầu tiên khi có repo

1. Khung Gradle nhiều module và thư viện Rust rỗng build được cho arm64-v8a và x86_64.
2. GitHub Actions: build, unit test Kotlin, `cargo test`, kiểm tra căn chỉnh 16 KB.
3. Màn hình camera tối thiểu: preview, chụp, lưu vào thư viện ảnh.
4. File `README.md` và bản plan này trong `docs/`.
