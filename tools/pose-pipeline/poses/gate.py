"""Vòng 1: ảnh có dùng được không, theo tiêu chí của InstaPose.

InstaPose (Ji và Hsiao, ICCV Workshops 2025) giữ ảnh có đúng một người, thấy đủ toàn thân, người đủ lớn trong
khung và ở bối cảnh tự nhiên. Bài báo không chấm dáng đẹp hay xấu: độ đẹp của họ đến từ nguồn ảnh, là ảnh của người
nổi tiếng trên Instagram. COCO là ảnh đời thường, nên phải có thêm vòng 2 ở `score.py`.

Các ngưỡng dưới đây là của CamX, vì nguồn dữ liệu khác nhau.
"""

import numpy as np

from .skeleton import BODY, Candidate, Joint, angle

MIN_BODY_HEIGHT = 0.4
MAX_OTHER_PERSON = 0.5
EDGE = 0.01

# Có các vật này thì gần như chắc là đang chơi thể thao, ăn uống hoặc làm việc, không phải tạo dáng.
ACTION = {
    "bicycle", "motorcycle", "boat", "horse", "elephant", "frisbee", "skis", "snowboard", "sports ball", "kite",
    "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket", "fork", "knife", "spoon", "bowl",
    "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "bed",
    "toilet", "laptop", "mouse", "remote", "keyboard", "cell phone", "microwave", "oven", "sink", "hair drier",
    "toothbrush",
}  # fmt: skip


def reject_reason(person: Candidate) -> str | None:
    """Vì sao loại, hoặc None nếu đạt."""
    points, seen = person.points, person.visibility
    if any(height > MAX_OTHER_PERSON * person.box_height for height in person.other_heights):
        return "có người khác"
    if any(seen[joint] == 0 for joint in BODY) or sum(seen[joint] == 1 for joint in BODY) > 1:
        return "không thấy đủ toàn thân"
    if seen[Joint.NOSE] != 2 or max(seen[Joint.LEFT_EYE], seen[Joint.RIGHT_EYE]) != 2:
        return "không thấy mặt"
    if person.box_height < MIN_BODY_HEIGHT:
        return "người quá nhỏ"
    used = points[[Joint.NOSE, *BODY]] / [person.aspect, 1]
    if used.min() < EDGE or used.max() > 1 - EDGE:
        return "bị cắt ở mép ảnh"
    if person.objects & ACTION:
        return "đang chơi hoặc làm việc"
    if looks_like_child(person):
        return "có thể là trẻ em"
    return None


def looks_like_child(person: Candidate) -> bool:
    """Đoán theo tỉ lệ đầu so với thân và chân, cố ý loại dư.

    Chỉ bắt được trẻ nhỏ. Muốn chắc hơn phải đọc thêm chú thích ảnh của COCO (boy, girl, child).
    """
    points = person.points
    eyes = [points[joint] for joint in (Joint.LEFT_EYE, Joint.RIGHT_EYE) if person.visibility[joint]]
    shoulders = person.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
    head = np.linalg.norm(np.mean(eyes, axis=0) - shoulders)
    legs = max(
        np.linalg.norm(points[hip] - points[knee]) + np.linalg.norm(points[knee] - points[ankle])
        for hip, knee, ankle in (
            (Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE),
            (Joint.RIGHT_HIP, Joint.RIGHT_KNEE, Joint.RIGHT_ANKLE),
        )
    )
    return bool(head > 0.62 * person.torso or head > 0.38 * legs)


def posture(person: Candidate) -> str | None:
    """`standing`, `sitting`, hoặc None nếu nằm, cúi gập hay khuất quá nhiều."""
    points = person.points
    shoulders = person.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
    hips = person.middle(Joint.LEFT_HIP, Joint.RIGHT_HIP)
    lean = np.degrees(np.arctan2(abs(shoulders[0] - hips[0]), hips[1] - shoulders[1]))
    if lean > 30:
        return None
    drop = max(points[Joint.LEFT_ANKLE][1], points[Joint.RIGHT_ANKLE][1]) - hips[1]
    knees = [
        angle(points[Joint.LEFT_HIP], points[Joint.LEFT_KNEE], points[Joint.LEFT_ANKLE]),
        angle(points[Joint.RIGHT_HIP], points[Joint.RIGHT_KNEE], points[Joint.RIGHT_ANKLE]),
    ]
    if drop > 1.25 * person.torso and max(knees) > 150:
        return "standing"
    return "sitting" if drop < 1.25 * person.torso and max(knees) < 150 else None
