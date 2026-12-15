# MediaPipe gọi các lớp này từ mã native và đọc trường protobuf bằng reflection.
-keep class com.google.mediapipe.** { *; }
# Flogger dò tên lớp gọi nó trên stack trace. Đổi tên hoặc gộp hàm thì app văng khi mở model.
-keep class com.google.common.flogger.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Chỉ dùng lúc biên dịch hoặc công cụ đo của MediaPipe, không có trong AAR.
-dontwarn autovalue.shaded.**
-dontwarn com.google.auto.value.**
# Thư viện tùy chọn cho ImageEmbedder, app không dùng tới.
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.mediapipe.proto.**
-dontwarn javax.annotation.processing.**
-dontwarn javax.lang.model.**
-dontwarn javax.tools.**
