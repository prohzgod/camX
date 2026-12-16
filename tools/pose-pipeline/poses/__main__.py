"""Lọc dáng từ nhãn COCO 2017 và ghi danh sách để người thật chấm.

Chạy trong `tools/pose-pipeline`:
    python -m poses <thư mục chứa hai file zip> ../../pose-data/candidates/coco.json
"""

import argparse
import json
from collections import Counter
from pathlib import Path

import numpy as np

from . import coco, gate, score, select
from .skeleton import normalized

# Điểm tối thiểu và số dáng đưa đi chấm, theo từng tư thế.
SHORTLIST = {"standing": (58, 64), "sitting": (64, 16)}


def shortlist(people: list) -> tuple[list[dict], Counter]:
    funnel: Counter = Counter()
    found = {posture: [] for posture in SHORTLIST}
    for person in people:
        funnel["ảnh có người"] += 1
        if gate.reject_reason(person):
            continue
        funnel["đạt vòng 1"] += 1
        posture = gate.posture(person)
        if posture is None or score.flaws(person, posture):
            continue
        funnel["không có lỗi nặng"] += 1
        total, details = score.score(person, posture)
        if total >= SHORTLIST[posture][0]:
            funnel["đủ điểm"] += 1
            found[posture].append((total, details, person))
    result = []
    for posture, items in found.items():
        order = select.pick([p.points for _, _, p in items], np.array([t for t, _, _ in items]), SHORTLIST[posture][1])
        for index in order:
            total, details, person = items[index]
            result.append(
                {
                    "id": person.id,
                    "posture": posture,
                    "score": round(total),
                    "details": details,
                    # Khớp không có nhãn để null, vì tọa độ của nó vô nghĩa.
                    "points": [
                        point if seen else None
                        for point, seen in zip(normalized(person.points).round(3).tolist(), person.visibility)
                    ],
                    "visibility": person.visibility.tolist(),
                    "source": person.source,
                }
            )
    funnel["đưa đi chấm"] = len(result)
    return result, funnel


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("labels", type=Path, help="thư mục chứa coco2017labels-pose.zip và coco2017labels.zip")
    parser.add_argument("output", type=Path)
    arguments = parser.parse_args()
    people = coco.read(arguments.labels / "coco2017labels-pose.zip", arguments.labels / "coco2017labels.zip")
    result, funnel = shortlist(people)
    arguments.output.parent.mkdir(parents=True, exist_ok=True)
    lines = ",\n".join(json.dumps(pose, ensure_ascii=False, separators=(",", ":")) for pose in result)
    arguments.output.write_text(f"[\n{lines}\n]\n", encoding="utf-8")
    for name, count in funnel.items():
        print(f"{name}: {count}")


if __name__ == "__main__":
    main()
