# Lọc dáng mẫu

Từ nhãn khớp của ảnh có sẵn, chọn ra các dáng đáng đưa vào CamX. App chỉ nhận tọa độ khớp, không nhận ảnh.

## Ba vòng lọc

1. **Ảnh dùng được** (`gate.py`), theo tiêu chí của [InstaPose](https://openaccess.thecvf.com/content/ICCV2025W/SAUAFG/papers/Ji_InstaPose_Scene-Aware_Pose_Recommendation_via_Vision_Transformers_and_Diversity-Optimized_Reranking_ICCVW_2025_paper.pdf): một người, thấy mặt và đủ toàn thân, người đủ lớn.
2. **Dáng đẹp** (`score.py`), theo nguyên tắc tạo dáng: dồn trọng tâm một chân, tay có việc, hở eo, xoay chéo người.
3. **Không trùng nhau** (`select.py`), dùng greedy DPP như InstaPose. Dáng soi gương tính là một.

InstaPose không chấm đẹp xấu. Ảnh của họ đẹp sẵn vì lấy từ người nổi tiếng trên Instagram, còn COCO là ảnh đời thường,
nên cần thêm vòng 2. CamX chỉ mượn tiêu chí, không dùng ảnh hay dữ liệu của InstaPose: bộ đó lấy từ Instagram và
không ghi giấy phép.

## Chạy

Tải `coco2017labels-pose.zip` và `coco2017labels.zip` từ
[bản phát hành của Ultralytics](https://github.com/ultralytics/assets/releases/tag/v0.0.0), rồi:

```
pip install numpy
python -m poses <thư mục chứa hai file zip> ../../pose-data/candidates/coco.json
```

Kết quả mới là **danh sách chờ chấm**. Dáng nào vào app do người thật quyết định, ghi trong
`pose-data/candidates/coco-review.json`. Chấm xong thì đóng gói cho app:

```
python -m poses.pack ../../pose-data/candidates ../../guidance/src/main/assets/poses.csv
```

## Nguồn

Nhãn khớp: [COCO 2017](https://cocodataset.org/#termsofuse), COCO Consortium, giấy phép CC BY 4.0.

## Còn thiếu

- Lọc trẻ em mới chỉ dựa vào tỉ lệ cơ thể, nên chỉ bắt được trẻ nhỏ. Cần đọc thêm chú thích ảnh trong file gốc của COCO.
- Chưa có Openverse.
