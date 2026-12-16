"""Đọc nhãn khớp của COCO 2017. Chỉ dùng tọa độ khớp, không cần tới ảnh."""

import re
from collections.abc import Iterator
from pathlib import Path
from zipfile import ZipFile

import numpy as np

from .skeleton import Candidate

# Các lớp của COCO có ý nghĩa với dáng chụp, theo số thứ tự trong nhãn YOLO.
OBJECTS = {
    1: "bicycle", 3: "motorcycle", 8: "boat", 13: "bench", 16: "dog", 17: "horse", 20: "elephant", 24: "backpack",
    25: "umbrella", 26: "handbag", 27: "tie", 28: "suitcase", 29: "frisbee", 30: "skis", 31: "snowboard",
    32: "sports ball", 33: "kite", 34: "baseball bat", 35: "baseball glove", 36: "skateboard", 37: "surfboard",
    38: "tennis racket", 39: "bottle", 41: "cup", 42: "fork", 43: "knife", 44: "spoon", 45: "bowl", 46: "banana",
    47: "apple", 48: "sandwich", 49: "orange", 50: "broccoli", 51: "carrot", 52: "hot dog", 53: "pizza",
    54: "donut", 55: "cake", 56: "chair", 57: "couch", 58: "potted plant", 59: "bed", 60: "dining table",
    61: "toilet", 62: "tv", 63: "laptop", 64: "mouse", 65: "remote", 66: "keyboard", 67: "cell phone",
    68: "microwave", 69: "oven", 71: "sink", 73: "book", 78: "hair drier", 79: "toothbrush",
}  # fmt: skip

LONG_SIDE = 640


def image_size(x: np.ndarray, y: np.ndarray) -> tuple[int, int] | None:
    """Tìm lại cỡ ảnh từ tọa độ đã chia cho cỡ ảnh.

    Nhãn gốc là số nguyên pixel, nên chỉ cỡ đúng mới nhân ra số nguyên ở mọi khớp. Cạnh dài của ảnh COCO
    là 640. Trả về None nếu còn nhiều hơn một cỡ khớp.
    """

    def sides(values: np.ndarray) -> list[int]:
        candidates = np.arange(120, LONG_SIDE + 1)
        pixels = values[:, None] * candidates
        # Nhãn làm tròn tới 6 chữ số thập phân.
        error = np.abs(pixels - np.round(pixels)).max(axis=0)
        return candidates[error < 6e-7 * candidates + 1e-4].tolist()

    found = [(w, h) for w in sides(x) for h in sides(y) if max(w, h) == LONG_SIDE]
    return found[0] if len(found) == 1 else None


def read(pose_zip: Path, object_zip: Path) -> Iterator[Candidate]:
    """Mỗi ảnh cho tối đa một ứng viên: người cao nhất trong ảnh."""
    with ZipFile(pose_zip) as poses, ZipFile(object_zip) as objects:
        for name in sorted(poses.namelist()):
            match = re.fullmatch(r"coco-pose/labels/(train2017|val2017)/(\d{12})\.txt", name)
            if not match:
                continue
            split, image = match.groups()
            rows = [line.split() for line in poses.read(name).decode().splitlines() if line]
            people = np.array(rows, dtype=float)
            main = people[people[:, 4].argmax()]
            keypoints = main[5:].reshape(17, 3)
            seen = people[:, 5:].reshape(-1, 3)
            seen = seen[seen[:, 2] > 0]
            size = image_size(seen[:, 0], seen[:, 1]) if len(seen) >= 4 else None
            if size is None:
                continue
            width, height = size
            labels = [line.split() for line in objects.read(f"coco/labels/{split}/{image}.txt").decode().splitlines()]
            # Nhãn vật thể có đủ mọi người trong ảnh, kể cả người không có nhãn khớp.
            heights = sorted((float(row[4]) for row in labels if row[0] == "0"), reverse=True)
            yield Candidate(
                id=f"coco-{int(image)}",
                points=keypoints[:, :2] * [width / height, 1],
                visibility=keypoints[:, 2].astype(int),
                aspect=width / height,
                box_height=float(main[4]),
                other_heights=tuple(heights[1:]),
                objects=frozenset(OBJECTS[int(row[0])] for row in labels if int(row[0]) in OBJECTS),
                source={
                    "name": "COCO 2017",
                    "url": f"https://cocodataset.org/#explore?id={int(image)}",
                    "license": "CC BY 4.0 (nhãn khớp)",
                },
            )
