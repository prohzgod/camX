import numpy as np

from poses import gate, score, select
from poses.coco import image_size
from poses.skeleton import Candidate, Joint, mirrored

# Người lớn đứng nghiêm, nhìn thẳng. Hai trục tính theo phần trăm chiều cao ảnh.
STIFF = {
    Joint.NOSE: (50, 17), Joint.LEFT_EYE: (51, 16), Joint.RIGHT_EYE: (49, 16), Joint.LEFT_EAR: (53, 17),
    Joint.RIGHT_EAR: (47, 17), Joint.LEFT_SHOULDER: (59, 27), Joint.RIGHT_SHOULDER: (41, 27),
    Joint.LEFT_ELBOW: (61, 40), Joint.RIGHT_ELBOW: (39, 40), Joint.LEFT_WRIST: (61, 52),
    Joint.RIGHT_WRIST: (39, 52), Joint.LEFT_HIP: (55, 51), Joint.RIGHT_HIP: (45, 51), Joint.LEFT_KNEE: (55, 70),
    Joint.RIGHT_KNEE: (45, 70), Joint.LEFT_ANKLE: (55, 89), Joint.RIGHT_ANKLE: (45, 89),
}  # fmt: skip

# Dồn trọng tâm vào chân phải, chân trái chùng, tay trái chống hông.
RELAXED = STIFF | {
    Joint.LEFT_SHOULDER: (55, 26), Joint.RIGHT_SHOULDER: (42, 29), Joint.LEFT_ELBOW: (68, 38),
    Joint.LEFT_WRIST: (57, 50), Joint.LEFT_HIP: (52, 52), Joint.RIGHT_HIP: (43, 50), Joint.LEFT_KNEE: (56, 70),
    Joint.LEFT_ANKLE: (49, 87), Joint.RIGHT_KNEE: (44, 70), Joint.RIGHT_ANKLE: (46, 90),
}  # fmt: skip


def person(joints: dict, **changes) -> Candidate:
    points = np.array([joints[joint] for joint in Joint], dtype=float) / 100
    values = {"id": "x", "points": points, "visibility": np.full(17, 2), "aspect": 1.0, "box_height": 0.8} | changes
    return Candidate(**values)


def test_image_size_is_recovered_from_rounded_labels():
    x = np.array([13, 211, 402, 97, 350]) / 427
    y = np.array([640 - 3, 17, 251, 333, 90]) / 640
    assert image_size(x.round(6), y.round(6)) == (427, 640)


def test_gate_keeps_one_fully_visible_adult():
    assert gate.reject_reason(person(STIFF)) is None
    assert gate.reject_reason(person(STIFF, other_heights=(0.6,))) == "có người khác"
    assert gate.reject_reason(person(STIFF, other_heights=(0.1,))) is None
    assert gate.reject_reason(person(STIFF, objects=frozenset({"skis"}))) == "đang chơi hoặc làm việc"
    hidden = np.full(17, 2)
    hidden[Joint.LEFT_ANKLE] = 0
    assert gate.reject_reason(person(STIFF, visibility=hidden)) == "không thấy đủ toàn thân"


def test_relaxed_pose_beats_standing_at_attention():
    stiff, relaxed = person(STIFF), person(RELAXED)
    assert gate.posture(stiff) == gate.posture(relaxed) == "standing"
    assert score.flaws(stiff, "standing") == score.flaws(relaxed, "standing") == []
    assert score.score(stiff, "standing")[0] < 35
    assert score.score(relaxed, "standing")[0] > 60


def test_mirroring_does_not_change_the_score():
    relaxed = person(RELAXED)
    flipped = person(RELAXED, points=mirrored(relaxed.points) + [1, 0])
    assert abs(score.score(relaxed, "standing")[0] - score.score(flipped, "standing")[0]) < 1e-6


def test_pick_skips_mirrored_and_near_duplicates():
    relaxed, stiff = person(RELAXED).points, person(STIFF).points
    points = [relaxed, mirrored(relaxed), relaxed + 0.001, stiff]
    order = select.pick(points, np.array([80, 79, 78, 60]), count=2)
    assert order == [0, 3]
