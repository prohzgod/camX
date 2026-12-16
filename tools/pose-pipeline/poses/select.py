"""Vòng 3: chọn tập dáng vừa đẹp vừa khác nhau, bằng greedy DPP như InstaPose."""

import numpy as np

from .skeleton import BODY, Joint, mirrored, normalized

# Tay và chân quyết định dáng trông khác nhau hay không, nên nặng hơn vai và hông.
JOINT_WEIGHT = np.array([0.5, 0, 0, 0, 0, 0.5, 0.5, 1, 1, 1.2, 1.2, 0.5, 0.5, 1, 1, 1, 1])


def distances(points: list[np.ndarray]) -> np.ndarray:
    """Khoảng cách trung bình giữa các khớp, tính theo chiều dài thân. Dáng soi gương được coi là một."""
    plain = np.array([normalized(p) for p in points])
    flipped = np.array([mirrored(p) for p in plain])
    used = [Joint.NOSE, *BODY]
    weight = JOINT_WEIGHT[used] / JOINT_WEIGHT[used].sum()

    def between(a: np.ndarray, b: np.ndarray) -> np.ndarray:
        return np.linalg.norm(a[:, None, used] - b[None, :, used], axis=-1) @ weight

    return np.minimum(between(plain, plain), between(plain, flipped))


def pick(
    points: list[np.ndarray], scores: np.ndarray, count: int, spread: float = 0.16, favor: float = 0.05
) -> list[int]:
    """Thứ tự chọn, dáng đáng giữ nhất đứng đầu.

    spread: hai dáng cách nhau cỡ này thì bắt đầu được coi là khác nhau.
    favor: càng lớn thì điểm đẹp càng quan trọng hơn sự đa dạng.
    """
    similarity = np.exp(-((distances(points) / spread) ** 2) / 2)
    quality = np.exp(favor * (np.asarray(scores) - np.max(scores)))
    kernel = quality[:, None] * similarity * quality[None, :]
    gain = np.diag(kernel).copy()
    basis = np.zeros((0, len(points)))
    order: list[int] = []
    while len(order) < min(count, len(points)):
        best = int(gain.argmax())
        if gain[best] < 1e-6:
            break
        row = (kernel[best] - basis[:, best] @ basis) / np.sqrt(gain[best])
        basis = np.vstack([basis, row])
        gain = gain - row**2
        order.append(best)
        gain[order] = -np.inf
    return order
