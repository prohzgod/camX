# Dữ liệu dáng mẫu

Ảnh gốc chỉ là nguyên liệu. App chỉ chứa tọa độ khớp và nhãn rút ra từ ảnh, không chứa ảnh.

## Đặt ảnh ở đâu

```
pose-data/
  images/
    own/    ảnh tự chụp
    web/    ảnh lấy trên mạng
  sources.csv
```

Thư mục `images/` nằm trong `.gitignore`. **Đừng commit ảnh vào repo này**: repo đang public, nên ảnh người
thật sẽ lộ ra ngoài, và đăng lại ảnh trên mạng có thể vi phạm bản quyền.

## Ghi nguồn cho từng ảnh

Mỗi ảnh là một dòng trong `sources.csv`. Ảnh thiếu dòng này sẽ không được dùng để tạo dáng.

| Cột | Ý nghĩa | Ví dụ |
| --- | --- | --- |
| `file` | Đường dẫn tính từ `images/` | `own/2026-12-20/001.jpg` |
| `origin` | `own` hoặc `web` | `web` |
| `source_url` | Trang chứa ảnh, bỏ trống nếu tự chụp | `https://…` |
| `author` | Người chụp | |
| `license` | Giấy phép ghi trên trang, hoặc `own` | `CC BY 2.0` |
| `consent` | Với ảnh tự chụp: người mẫu đã đồng ý chưa, `yes` hoặc `no` | `yes` |

Đừng ghi tên người mẫu vào file này, vì nó được commit công khai.

## Nguồn ảnh trên mạng

- Dùng được: ảnh CC0, phạm vi công cộng, CC BY (phải ghi tác giả), hoặc đã xin phép.
- Không dùng: Pexels API và ảnh Unsplash thường, vì điều khoản hạn chế dùng cho AI và dataset.
- Không dùng: ảnh cào từ Pinterest, Instagram hoặc ảnh không rõ giấy phép.
