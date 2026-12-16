"""Vòng 2: dáng có đẹp không, theo các nguyên tắc tạo dáng mà thợ chụp chân dung hay dạy.

Mỗi nguyên tắc cho 0..1, rồi cộng có trọng số. Khung xương 2D không biết nét mặt, quần áo hay ánh mắt, nên điểm này chỉ
để xếp hạng và loại dáng cứng. Người thật vẫn phải duyệt lại.
"""

import numpy as np

from .skeleton import Candidate, Joint, angle

SIDES = {
    "left": (
        Joint.LEFT_SHOULDER,
        Joint.LEFT_ELBOW,
        Joint.LEFT_WRIST,
        Joint.LEFT_HIP,
        Joint.LEFT_KNEE,
        Joint.LEFT_ANKLE,
    ),
    "right": (
        Joint.RIGHT_SHOULDER,
        Joint.RIGHT_ELBOW,
        Joint.RIGHT_WRIST,
        Joint.RIGHT_HIP,
        Joint.RIGHT_KNEE,
        Joint.RIGHT_ANKLE,
    ),
}

WEIGHTS = {
    "standing": {"dồn trọng tâm": 3, "đường cong": 2, "tay có việc": 3, "tay không đối xứng": 1.5, "hở eo": 1.5, "xoay người": 2, "chân gọn": 2, "đầu nghiêng nhẹ": 1},
    "sitting": {"đường cong": 1.5, "tay có việc": 3, "tay không đối xứng": 1.5, "hở eo": 1, "xoay người": 2, "chân gọn": 3, "đầu nghiêng nhẹ": 1},
}  # fmt: skip


def ramp(value: float, zero: float, one: float) -> float:
    """0 tại [zero], 1 tại [one], thẳng ở giữa."""
    return float(np.clip((value - zero) / (one - zero), 0, 1))


def tilt(left: np.ndarray, right: np.ndarray) -> float:
    """Độ dốc của đường nối hai điểm, -90..90, không phụ thuộc người quay mặt hay quay lưng."""
    a, b = (left, right) if left[0] < right[0] else (right, left)
    return float(np.degrees(np.arctan2(b[1] - a[1], b[0] - a[0] + 1e-9)))


def flaws(person: Candidate, posture: str) -> list[str]:
    """Lỗi nặng khiến dáng bị loại hẳn."""
    points, torso = person.points, person.torso
    found = []
    shoulders = person.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
    hips = person.middle(Joint.LEFT_HIP, Joint.RIGHT_HIP)
    knees = [angle(points[s[3]], points[s[4]], points[s[5]]) for s in SIDES.values()]
    stance = abs(points[Joint.LEFT_ANKLE][0] - points[Joint.RIGHT_ANKLE][0]) / torso
    if posture == "standing":
        lean = np.degrees(np.arctan2(abs(shoulders[0] - hips[0]), hips[1] - shoulders[1]))
        if lean > 14:
            found.append("người đổ nghiêng")
        if min(knees) < 95:
            found.append("co chân như đang chạy")
        if stance > 1.1:
            found.append("dạng chân rộng")
        if all(knee < 163 for knee in knees):
            found.append("khuỵu cả hai gối")
        lift = abs(points[Joint.LEFT_ANKLE][1] - points[Joint.RIGHT_ANKLE][1]) / torso
        if lift > 0.2 and stance > 0.55:
            found.append("vung chân")
    wrists = [points[Joint.LEFT_WRIST], points[Joint.RIGHT_WRIST]]
    if all(wrist[1] < points[Joint.NOSE][1] for wrist in wrists):
        found.append("giơ cả hai tay")
    if any(abs(wrist[0] - shoulders[0]) > torso for wrist in wrists):
        found.append("dang tay")
    if points[Joint.NOSE][1] > shoulders[1] - 0.18 * torso:
        found.append("cúi gằm")
    return found


def hand_purpose(person: Candidate, side: str) -> float:
    """Tay đặt vào đâu đó (hông, túi, ngực, mặt, tay kia) tốt hơn tay buông thẳng."""
    points, torso = person.points, person.torso
    shoulder, elbow, wrist, hip, _, _ = (points[joint] for joint in SIDES[side])
    other_wrist = points[Joint.RIGHT_WRIST if side == "left" else Joint.LEFT_WRIST]
    bend = 180 - angle(shoulder, elbow, wrist)
    near = min(
        np.linalg.norm(wrist - hip),
        np.linalg.norm(wrist - points[Joint.NOSE]),
        np.linalg.norm(wrist - other_wrist),
        # Tay giơ trước ngực hay là đang cầm đồ, nên coi như xa hơn một chút.
        np.linalg.norm(wrist - person.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)) + 0.2 * torso,
    )
    # Tay gập mà lơ lửng xa thân thường là đang làm dở việc gì đó.
    return ramp(bend, 15, 55) * (1 - ramp(near / torso, 0.45, 0.85))


def parts(person: Candidate, posture: str) -> dict[str, float]:
    points, torso = person.points, person.torso
    shoulders = person.middle(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER)
    hips = person.middle(Joint.LEFT_HIP, Joint.RIGHT_HIP)
    knees = [angle(points[s[3]], points[s[4]], points[s[5]]) for s in SIDES.values()]
    elbows = [angle(points[s[0]], points[s[1]], points[s[2]]) for s in SIDES.values()]
    ankles = [points[Joint.LEFT_ANKLE], points[Joint.RIGHT_ANKLE]]

    # Một chân trụ thẳng, một chân chùng: người thả lỏng thay vì đứng nghiêm.
    weight_shift = ramp(max(knees), 160, 170) * ramp(max(knees) - min(knees), 4, 16)

    # Vai và hông nghiêng ngược nhau, hoặc hông đẩy lệch khỏi đường nối vai với chân trụ.
    twist = abs(
        tilt(points[Joint.LEFT_SHOULDER], points[Joint.RIGHT_SHOULDER])
        - tilt(points[Joint.LEFT_HIP], points[Joint.RIGHT_HIP])
    )
    feet = np.mean(ankles, axis=0)
    along = (hips[1] - shoulders[1]) / max(feet[1] - shoulders[1], 1e-6)
    push = abs(hips[0] - (shoulders[0] + along * (feet[0] - shoulders[0]))) / torso
    curve = max(ramp(twist, 3, 11) * (1 - ramp(twist, 25, 40)), ramp(push, 0.04, 0.16))

    purpose = [hand_purpose(person, side) for side in SIDES]
    wrists = [points[Joint.LEFT_WRIST] - shoulders, points[Joint.RIGHT_WRIST] - shoulders]
    uneven = np.linalg.norm(wrists[0] * [-1, 1] - wrists[1]) / torso
    asymmetry = max(ramp(abs(elbows[0] - elbows[1]), 10, 40), ramp(uneven, 0.2, 0.6))

    # Khe hở giữa khuỷu tay và sườn, ở phía hở nhiều hơn.
    gaps = []
    for side in SIDES.values():
        elbow = points[side[1]]
        top, bottom = points[side[0]], points[side[3]]
        at = np.clip((elbow[1] - top[1]) / (bottom[1] - top[1] + 1e-6), 0, 1)
        gaps.append(abs(elbow[0] - (top[0] + at * (bottom[0] - top[0]))) / torso)
    waist = ramp(max(gaps), 0.12, 0.35)

    # Nhìn thẳng thì vai rộng cỡ 0,7 tới 0,8 thân. Xoay chéo làm vai hẹp lại, nghiêng hẳn thì gần bằng 0.
    width = abs(points[Joint.LEFT_SHOULDER][0] - points[Joint.RIGHT_SHOULDER][0]) / torso
    turned = min(ramp(width, 0.08, 0.3), 1 - ramp(width, 0.55, 0.85))

    if posture == "standing":
        stance = abs(ankles[0][0] - ankles[1][0]) / torso
        legs = 1 - ramp(stance, 0.35, 0.85)
    else:
        # Ngồi đẹp khi hai gối khép hoặc bắt chéo, không dạng ra hai bên.
        spread = np.linalg.norm(points[Joint.LEFT_KNEE] - points[Joint.RIGHT_KNEE]) / torso
        legs = 1 - ramp(spread, 0.45, 1.1)

    eyes = tilt(points[Joint.LEFT_EYE], points[Joint.RIGHT_EYE]) if person.visibility[[1, 2]].min() else 0
    head = ramp(abs(eyes), 2, 7) * (1 - ramp(abs(eyes), 18, 30))

    return {
        "dồn trọng tâm": weight_shift,
        "đường cong": curve,
        "tay có việc": 0.65 * max(purpose) + 0.35 * min(purpose),
        "tay không đối xứng": asymmetry,
        "hở eo": waist,
        "xoay người": turned,
        "chân gọn": legs,
        "đầu nghiêng nhẹ": head,
    }


def score(person: Candidate, posture: str) -> tuple[float, dict[str, float]]:
    """Điểm 0..100 và điểm từng nguyên tắc."""
    details = parts(person, posture)
    weights = WEIGHTS[posture]
    total = sum(weights[name] * details[name] for name in weights) / sum(weights.values())
    return 100 * total, {name: round(details[name], 2) for name in weights}
