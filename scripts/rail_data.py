"""国土数値情報の鉄道データ（N02）を、アプリに同梱する小さな形式へ変える。

生データは build/rail/ に落とし、リポジトリには入れない。
書き出す形式は :core の RailNetwork.read が読む。数値はすべてビッグエンディアン。

  "NRL2"
  文字列 出典の版（例 N02-25）
  int 路線の数
    文字列 路線名（表示に使う名前）
    文字列 事業者（JR は会社を分けず「JR」）
    int 線の数
      int 点の数
      int 緯度, int 経度（10 万分の 1 度）
      short 緯度の差, short 経度の差（2 点目から）
  int 駅の数
    文字列 駅名
    int 路線の番号
    int 緯度, int 経度

文字列は int の長さと UTF-8 のバイト列で書く。
"""

import argparse
import io
import json
import math
import os
import re
import struct
import sys
import urllib.request
import zipfile

VERSION = "N02-25"
URL = f"https://nlftp.mlit.go.jp/ksj/gml/data/N02/{VERSION}/{VERSION}_GML.zip"

# 線を間引くときの許容のずれ（メートル）。推測は 100m 単位で比べるので、これで足りる
TOLERANCE_M = 15.0
SCALE = 100_000

# 同じ駅のホームどうしを結ぶのは、端と端がこれより近いときだけ。同じ名前の離れた別の駅を結ばないため
PLATFORM_LINK_MAX_M = 500.0

# 事業者種別コードのうち JR（1 が新幹線、2 が在来線）
JR_CODES = ("1", "2")
SHORT_MAX = 32767

# 事業者を言わないと分からない路線名に付ける、事業者の呼び名。ここにない事業者は正式な名前を付ける
OPERATOR_SHORT = {
    "京成電鉄": "京成",
    "京浜急行電鉄": "京急",
    "阪神電気鉄道": "阪神",
    "函館市": "函館市電",
}

# ふだんの呼び名が路線名と大きく違うもの
OVERRIDES = {
    ("横浜市", "1号線"): "ブルーライン",
    ("横浜市", "3号線"): "ブルーライン",
    ("横浜市", "4号線"): "グリーンライン",
}


def display_name(operator: str, name: str) -> str:
    """路線名を、ふだん呼ぶ形に寄せる。

    「9号線千代田線」「1号線(御堂筋線)」は番号を落とす。
    「丸ノ内線分岐線」は本線と同じ名前にする。
    「本線」のように事業者を言わないと分からない名前には、事業者の名前を付ける（京成電鉄の本線は「京成本線」）。
    """
    name = name.strip()
    if (operator, name) in OVERRIDES:
        return OVERRIDES[(operator, name)]
    m = re.fullmatch(r"\d+号線[(（](.+)[)）]", name)
    if m:
        name = m.group(1)
    m = re.fullmatch(r"\d+号線(.+線)", name)
    if m:
        name = m.group(1)
    if name.endswith("線分岐線"):
        name = name[: -len("分岐線")]
    if name == "本線" or re.fullmatch(r"\d+号線", name):
        name = OPERATOR_SHORT.get(operator, operator) + name
    return name


def to_xy(origin: tuple[float, float], point: tuple[float, float]) -> tuple[float, float]:
    """経度・緯度の組を、[origin] を原点としたメートルの平面に写す。"""
    k = math.cos(math.radians(origin[1]))
    return ((point[0] - origin[0]) * 111_320.0 * k, (point[1] - origin[1]) * 110_540.0)


def simplify(points: list[tuple[float, float]]) -> list[tuple[float, float]]:
    """Douglas-Peucker で間引く。端の点は残す（分かれ目の点を消さないため）。"""
    if len(points) <= 2:
        return points
    xy = [to_xy(points[0], p) for p in points]
    keep = [False] * len(points)
    keep[0] = keep[-1] = True
    stack = [(0, len(points) - 1)]
    while stack:
        a, b = stack.pop()
        ax, ay = xy[a]
        bx, by = xy[b]
        dx, dy = bx - ax, by - ay
        length2 = dx * dx + dy * dy
        worst, index = -1.0, -1
        for i in range(a + 1, b):
            px, py = xy[i]
            if length2 == 0:
                d = math.hypot(px - ax, py - ay)
            else:
                t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / length2))
                d = math.hypot(px - ax - t * dx, py - ay - t * dy)
            if d > worst:
                worst, index = d, i
        if worst > TOLERANCE_M:
            keep[index] = True
            stack.append((a, index))
            stack.append((index, b))
    return [p for p, k in zip(points, keep) if k]


def quantize(points: list[tuple[float, float]]) -> list[tuple[int, int]]:
    """10 万分の 1 度の整数にする。隣との差が short に収まらなければ、間に点を足す。"""
    out: list[tuple[int, int]] = []
    for lon, lat in points:
        q = (round(lat * SCALE), round(lon * SCALE))
        if out and out[-1] == q:
            continue
        if out:
            prev = out[-1]
            steps = math.ceil(max(abs(q[0] - prev[0]), abs(q[1] - prev[1])) / SHORT_MAX)
            for s in range(1, steps):
                out.append((prev[0] + (q[0] - prev[0]) * s // steps, prev[1] + (q[1] - prev[1]) * s // steps))
        out.append(q)
    return out


def chain(sections: list[list[tuple[int, int]]]) -> list[list[tuple[int, int]]]:
    """端が同じ点でつながる区間を 1 本にまとめる。分かれ目のある所では切れたまま残る。"""
    degree: dict[tuple[int, int], int] = {}
    for s in sections:
        for end in (s[0], s[-1]):
            degree[end] = degree.get(end, 0) + 1
    by_start: dict[tuple[int, int], list[int]] = {}
    for i, s in enumerate(sections):
        by_start.setdefault(s[0], []).append(i)
    used = [False] * len(sections)
    out = []
    for i, s in enumerate(sections):
        if used[i]:
            continue
        used[i] = True
        line = list(s)
        while degree.get(line[-1], 0) == 2:
            nexts = [j for j in by_start.get(line[-1], []) if not used[j]]
            if not nexts:
                break
            used[nexts[0]] = True
            line.extend(sections[nexts[0]][1:])
        out.append(line)
    return out


def meters(a: tuple[int, int], b: tuple[int, int]) -> float:
    """10 万分の 1 度の緯度・経度の組の間の、おおよその距離（メートル）。"""
    x, y = to_xy((a[1] / SCALE, a[0] / SCALE), (b[1] / SCALE, b[0] / SCALE))
    return math.hypot(x, y)


def platform_links(
    sections: list[list[tuple[int, int]]], platforms: list[list[tuple[int, int]]]
) -> list[list[tuple[int, int]]]:
    """同じ駅のホームどうしを、近い端と端で結ぶ短い線。

    同じ路線名の中に、並んで走る線路の束が別々にあることがある（地下と地上、支線のホームなど）。
    駅は 1 点にまとめるので、線路の網では、その点に近い束の上の駅として扱われる。
    束が駅の近くでつながっていないと、隣の駅との道のりが、束の合流する所まで回った長さになる。
    ホームを結べば、駅で束を移れる。
    端は線の点のうちいちばん近いものに寄せる。線の点と重ならないと、網の中でつながらないため。
    """
    if len(platforms) < 2:
        return []
    points = {p for s in sections for p in s}
    if not points:
        return []

    def snap(p: tuple[int, int]) -> tuple[int, int]:
        return p if p in points else min(points, key=lambda q: meters(p, q))

    ends = [(snap(p[0]), snap(p[-1])) for p in platforms]
    links = []
    for i in range(len(ends)):
        for j in range(i + 1, len(ends)):
            a, b = min(((a, b) for a in ends[i] for b in ends[j]), key=lambda ab: meters(*ab))
            if a != b and meters(a, b) <= PLATFORM_LINK_MAX_M:
                links.append([a, b])
    return links


def write_str(out: io.BufferedIOBase, text: str) -> None:
    data = text.encode("utf-8")
    out.write(struct.pack(">i", len(data)))
    out.write(data)


def convert(sections_json: dict, stations_json: dict, out: io.BufferedIOBase) -> tuple[int, int, int]:
    # 事業者が違えば別の路線（東武と京急の「大師線」など）。
    # JR は会社の境目で同じ線が切れないよう、会社を分けない（熱海をまたぐ東海道線など）
    lines: dict[tuple[str, str], int] = {}
    geometry: list[list[list[tuple[int, int]]]] = []

    def line_index(props: dict) -> int:
        operator = "JR" if props["N02_002"] in JR_CODES else props["N02_004"]
        key = (operator, display_name(props["N02_004"], props["N02_003"]))
        if key not in lines:
            lines[key] = len(lines)
            geometry.append([])
        return lines[key]

    for feature in sections_json["features"]:
        index = line_index(feature["properties"])
        coords = [tuple(c[:2]) for c in feature["geometry"]["coordinates"]]
        q = quantize(simplify(coords))
        if len(q) >= 2:
            geometry[index].append(q)

    # 同じ路線の同じ名前の駅は 1 つにまとめる（上りと下りで分かれている駅など）
    stations: dict[tuple[int, str], list[tuple[float, float]]] = {}
    platforms: dict[tuple[int, str], list[list[tuple[int, int]]]] = {}
    for feature in stations_json["features"]:
        props = feature["properties"]
        index = line_index(props)
        coords = feature["geometry"]["coordinates"]
        lon = sum(c[0] for c in coords) / len(coords)
        lat = sum(c[1] for c in coords) / len(coords)
        stations.setdefault((index, props["N02_005"]), []).append((lat, lon))
        platforms.setdefault((index, props["N02_005"]), []).append(quantize([tuple(c[:2]) for c in coords]))
    for (index, _), group in sorted(platforms.items()):
        geometry[index].extend(platform_links(geometry[index], group))

    out.write(b"NRL2")
    write_str(out, VERSION)
    keys = sorted(lines, key=lines.get)
    out.write(struct.pack(">i", len(keys)))
    point_count = 0
    for key in keys:
        polylines = chain(geometry[lines[key]])
        write_str(out, key[1])
        write_str(out, key[0])
        out.write(struct.pack(">i", len(polylines)))
        for polyline in polylines:
            point_count += len(polyline)
            out.write(struct.pack(">iii", len(polyline), polyline[0][0], polyline[0][1]))
            for a, b in zip(polyline, polyline[1:]):
                out.write(struct.pack(">hh", b[0] - a[0], b[1] - a[1]))
    out.write(struct.pack(">i", len(stations)))
    for (index, name), places in sorted(stations.items()):
        lat = sum(p[0] for p in places) / len(places)
        lon = sum(p[1] for p in places) / len(places)
        write_str(out, name)
        out.write(struct.pack(">iii", index, round(lat * SCALE), round(lon * SCALE)))
    return len(keys), point_count, len(stations)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--cache", default="build/rail", help="生データを置くディレクトリ")
    parser.add_argument("--out", default="app/src/main/assets/rail.bin", help="書き出すファイル")
    args = parser.parse_args()

    os.makedirs(args.cache, exist_ok=True)
    archive = os.path.join(args.cache, f"{VERSION}_GML.zip")
    if not os.path.exists(archive):
        print(f"{URL} を落としています", file=sys.stderr)
        urllib.request.urlretrieve(URL, archive)
    with zipfile.ZipFile(archive) as z:
        sections = json.loads(z.read(f"{VERSION}_GML/UTF-8/{VERSION}_RailroadSection.geojson"))
        stations = json.loads(z.read(f"{VERSION}_GML/UTF-8/{VERSION}_Station.geojson"))
    with open(args.out, "wb") as f:
        line_count, point_count, station_count = convert(sections, stations, f)
    size = os.path.getsize(args.out)
    print(f"路線 {line_count}、点 {point_count}、駅 {station_count}、{size / 1024:.0f} KB", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
