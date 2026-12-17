"""Đóng gói các dáng đã duyệt thành file mà app đọc.

Chạy trong `tools/pose-pipeline`:
    python -m poses.pack ../../pose-data/candidates ../../guidance/src/main/assets/poses.csv
"""

import argparse
import json
from pathlib import Path

import numpy as np

from .skeleton import Joint

HEADER = """\
# Dáng mẫu của CamX, tạo bằng tools/pose-pipeline. Đừng sửa tay.
# Dáng coco-*: nhãn khớp của COCO 2017, COCO Consortium, CC BY 4.0. https://cocodataset.org
# Dáng fav-*: tọa độ khớp đo từ ảnh mẫu do chủ dự án chọn, không kèm ảnh.
# Gốc tọa độ là giữa hai hông, đơn vị là chiều dài thân, y hướng xuống.
# id, tư thế, điểm, tay bị khuất, 1 là yêu thích sẵn, mặt x y, hướng mặt, rồi vai khuỷu cổ tay hông gối cổ chân bên trái và bên phải
"""

# Dáng xếp sau bị trừ điểm, để chỉ hiện khi người dùng đã xem hết các dáng khác.
LATER_PENALTY = 30


def face(points: list, shoulders: np.ndarray) -> np.ndarray:
    """Giữa khuôn mặt: trung bình của mũi với giữa hai tai, hoặc với một tai khi chỉ thấy một bên."""
    ears = [points[joint] for joint in (Joint.LEFT_EAR, Joint.RIGHT_EAR) if points[joint]]
    nose = np.array(points[Joint.NOSE])
    return (np.mean(ears, axis=0) + nose) / 2 if ears else nose


def posture(pose: dict) -> str:
    if pose["posture"] == "standing":
        return "standing"
    ankles = max(pose["points"][joint][1] for joint in (Joint.LEFT_ANKLE, Joint.RIGHT_ANKLE))
    return "chair" if ankles > 0.75 else "floor"


def row(pose: dict, later: bool = False, favorite: bool = False) -> str:
    points, seen = pose["points"], pose["visibility"]
    shoulders = (np.array(points[Joint.LEFT_SHOULDER]) + points[Joint.RIGHT_SHOULDER]) / 2
    hidden = "".join(
        side
        for side, joints in {
            "L": (Joint.LEFT_ELBOW, Joint.LEFT_WRIST),
            "R": (Joint.RIGHT_ELBOW, Joint.RIGHT_WRIST),
        }.items()
        if min(seen[joint] for joint in joints) == 1
    )
    numbers = [*face(points, shoulders), points[Joint.NOSE][0] - shoulders[0]]
    for start in (Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER):
        # Trong thứ tự của COCO, mỗi khớp bên trái đứng ngay trước khớp bên phải.
        for joint in range(start, len(Joint), 2):
            numbers.extend(points[joint])
    score = pose["score"] - (LATER_PENALTY if later else 0)
    numbers = [f"{number:.3f}" for number in numbers]
    return ",".join([pose["id"], posture(pose), str(score), hidden, str(int(favorite)), *numbers])


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("candidates", type=Path, help="thư mục chứa coco.json, coco-review.json và favorites.json")
    parser.add_argument("output", type=Path)
    arguments = parser.parse_args()
    poses = {pose["id"]: pose for pose in json.loads((arguments.candidates / "coco.json").read_text(encoding="utf-8"))}
    review = json.loads((arguments.candidates / "coco-review.json").read_text(encoding="utf-8"))
    favorites = json.loads((arguments.candidates / "favorites.json").read_text(encoding="utf-8"))
    rows = [row(pose, favorite=True) for pose in favorites]
    rows += [row(poses[name]) for name in review["first"]]
    rows += [row(poses[name], later=True) for name in review["later"]]
    arguments.output.parent.mkdir(parents=True, exist_ok=True)
    arguments.output.write_text(HEADER + "\n".join(rows) + "\n", encoding="utf-8")
    print(f"{len(rows)} dáng")


if __name__ == "__main__":
    main()
