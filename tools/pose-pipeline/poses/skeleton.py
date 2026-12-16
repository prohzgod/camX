"""Khung xương 17 khớp theo thứ tự của COCO, dùng chung cho mọi nguồn ảnh."""

from dataclasses import dataclass, field
from enum import IntEnum

import numpy as np


class Joint(IntEnum):
    NOSE = 0
    LEFT_EYE = 1
    RIGHT_EYE = 2
    LEFT_EAR = 3
    RIGHT_EAR = 4
    LEFT_SHOULDER = 5
    RIGHT_SHOULDER = 6
    LEFT_ELBOW = 7
    RIGHT_ELBOW = 8
    LEFT_WRIST = 9
    RIGHT_WRIST = 10
    LEFT_HIP = 11
    RIGHT_HIP = 12
    LEFT_KNEE = 13
    RIGHT_KNEE = 14
    LEFT_ANKLE = 15
    RIGHT_ANKLE = 16


BODY = [joint for joint in Joint if joint >= Joint.LEFT_SHOULDER]

BONES = [
    (Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER),
    (Joint.LEFT_SHOULDER, Joint.LEFT_ELBOW),
    (Joint.LEFT_ELBOW, Joint.LEFT_WRIST),
    (Joint.RIGHT_SHOULDER, Joint.RIGHT_ELBOW),
    (Joint.RIGHT_ELBOW, Joint.RIGHT_WRIST),
    (Joint.LEFT_SHOULDER, Joint.LEFT_HIP),
    (Joint.RIGHT_SHOULDER, Joint.RIGHT_HIP),
    (Joint.LEFT_HIP, Joint.RIGHT_HIP),
    (Joint.LEFT_HIP, Joint.LEFT_KNEE),
    (Joint.LEFT_KNEE, Joint.LEFT_ANKLE),
    (Joint.RIGHT_HIP, Joint.RIGHT_KNEE),
    (Joint.RIGHT_KNEE, Joint.RIGHT_ANKLE),
]

# Đổi bên trái với bên phải, dùng khi soi gương.
MIRROR = [0, 2, 1, 4, 3, 6, 5, 8, 7, 10, 9, 12, 11, 14, 13, 16, 15]


@dataclass(frozen=True)
class Candidate:
    """Một người trong một ảnh.

    points: (17, 2), y hướng xuống, hai trục cùng đơn vị và chiều cao ảnh bằng 1.
    visibility: 0 không có, 1 bị che, 2 nhìn thấy.
    """

    id: str
    points: np.ndarray
    visibility: np.ndarray
    aspect: float
    box_height: float
    other_heights: tuple[float, ...] = ()
    objects: frozenset[str] = frozenset()
    source: dict = field(default_factory=dict)

    def middle(self, a: Joint, b: Joint) -> np.ndarray:
        return (self.points[a] + self.points[b]) / 2

    @property
    def torso(self) -> float:
        """Từ giữa hai vai tới giữa hai hông. Là thước đo cho mọi khoảng cách khác."""
        shoulders = self.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
        hips = self.middle(Joint.LEFT_HIP, Joint.RIGHT_HIP)
        return float(np.linalg.norm(shoulders - hips))


def normalized(points: np.ndarray) -> np.ndarray:
    """Đưa tâm hông về gốc tọa độ và chiều dài thân về 1."""
    hips = (points[Joint.LEFT_HIP] + points[Joint.RIGHT_HIP]) / 2
    shoulders = (points[Joint.LEFT_SHOULDER] + points[Joint.RIGHT_SHOULDER]) / 2
    return (points - hips) / np.linalg.norm(shoulders - hips)


def mirrored(points: np.ndarray) -> np.ndarray:
    return points[MIRROR] * [-1, 1]


def angle(a: np.ndarray, b: np.ndarray, c: np.ndarray) -> float:
    """Góc tại [b], 0..180 độ."""
    u, v = a - b, c - b
    cosine = np.dot(u, v) / (np.linalg.norm(u) * np.linalg.norm(v) + 1e-9)
    return float(np.degrees(np.arccos(np.clip(cosine, -1, 1))))
