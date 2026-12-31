"""手順1: 日本語版Wikipediaから、北海道の観光スポットの記事を集める。

使い方: python 1_fetch.py <作業フォルダ>
結果: 作業フォルダの articles.json（名前・位置・種類・閲覧数・本文）
"""
import glob
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

import wiki

# アプリ内の種類 → Wikipediaのカテゴリ。上にあるものほど優先する
KINDS = {
    "michinoeki": ["北海道の道の駅"],
    "onsen": ["北海道の温泉"],
    "water": ["北海道の滝", "北海道の湖沼"],
    "coast": ["北海道の岬", "北海道の灯台", "北海道の島", "北海道の無人島", "北海道の湾"],
    "shrine": ["北海道の神社", "札幌市の神社", "函館市の神社", "北海道の寺", "札幌市の寺", "北海道にあるキリスト教の教会"],
    "museum": ["北海道の博物館", "北海道の美術館", "北海道の科学館", "札幌市の博物館", "札幌市の美術館", "函館市の博物館"],
    "leisure": ["北海道のテーマパーク", "北海道の遊園地", "北海道のスキー場", "札幌市のスキー場", "北海道のキャンプ場", "北海道のワインメーカー"],
    "park": ["北海道の公園", "札幌市の公園", "函館市の公園", "北海道にある庭園", "北海道にある日本庭園", "北海道の牧場"],
    "structure": ["北海道の橋", "札幌市の橋", "北海道のダム"],
    "history": ["北海道の城", "北海道の考古遺跡", "北海道にある国指定の史跡", "北海道の重要文化財", "札幌市の重要文化財",
                "北海道の登録有形文化財", "北海道指定有形文化財", "北海道の景観重要建造物", "北海道の民家", "鰊番屋", "北海道の鉱山"],
    "mountain": ["北海道の峠", "北海道の火山", "北海道の山"],
    "nature": ["北海道の自然景勝地", "北海道にある国指定の名勝", "北海道にある国指定の天然記念物", "北海道指定天然記念物", "釧路湿原", "知床"],
    "sight": ["札幌市の観光地", "函館市の観光地", "旭川市の観光地", "北海道遺産", "北海道の観光地"],
}
# 記事名で除くもの（観光で立ち寄る場所ではないもの）
SKIP = re.compile(r"一覧|駅$|駅 \(|警察|消防|役所|役場|学校|大学$|病院|郵便局|農業協同組合|株式会社|変電所|発電所$|自衛隊|駐屯地|線$|線 \(|国道\d|高速|自動車道|"
                  r"^北海道$|^北海道の|^北海道さっぽろ|文化財一覧|ジオパーク|支庁|振興局|事件|事故|ユースホステル|ホテル|旅館|マンション|空港$|飛行場|[市町村郡]$|[市町村] \(|地方$|球場|競技場|体育館")
# カテゴリからは拾えないが、入れておきたい場所
EXTRA = {"幸福駅": "sight", "愛国駅": "sight", "幸福駅 (帯広市)": "sight", "愛国駅 (帯広市)": "sight", "民族共生象徴空間": "museum", "天使の聖母トラピスチヌ修道院": "history", "トラピスト修道院": "history", "厳律シトー会灯台の聖母大修道院": "history",
         "銀河の滝": "water", "流星の滝": "water", "二風谷": "sight", "池田ワイン城": "leisure", "川村カ子トアイヌ記念館": "museum",
         "帯広競馬場": "leisure", "摩周岳": "mountain"}
# 位置を補うときに、場所とはみなさないもの
NOT_PLACE = re.compile(r"川$|路$|街道|山道|戦争|旅情|ラーメン|館群|文化$|号$|協会|運動|競走|料理|市電|自然遺産|国定公園|国立公園|道立自然公園|八景|山地|山脈|山系|連峰|平野|丘陵$|炭田|鉄道")


def in_hokkaido(lat, lon):
    """青森県の北端（大間・下北・竜飛など）が混ざらないようにする"""
    return 41.33 < lat < 45.6 and 139.2 < lon < 146.0 and not (lat < 41.65 and lon > 140.5)


def main():
    work = sys.argv[1]
    wiki.CACHE = os.path.join(work, "cache")
    os.makedirs(wiki.CACHE, exist_ok=True)
    found = {}
    cats = [(c, k) for k, cs in KINDS.items() for c in cs]
    for i in range(0, len(cats), 12):
        group = [c for c, _ in cats[i:i + 12]]
        for t, p in wiki.pages(generator="search", gsrsearch='incategory:"' + "|".join(group) + '"', gsrnamespace=0, gsrlimit=500,
                               prop="coordinates|categories|info", coprimary="primary", colimit=500, cllimit=500,
                               clcategories="|".join("Category:" + c for c in group)).items():
            o = found.setdefault(t, {"cats": []})
            o["cats"] += [c["title"].split(":", 1)[1] for c in p.get("categories", [])]
            for k in ("pageid", "length", "coordinates"):
                if k in p:
                    o[k] = p[k]
        print("カテゴリ", min(i + 12, len(cats)), "/", len(cats), " 記事", len(found), flush=True)

    rank = list(KINDS)
    kind_of = dict(cats)
    use, no_pos = [], []
    for t, o in found.items():
        if SKIP.search(t) or not o["cats"]:
            continue
        kind = min((kind_of[x] for x in o["cats"]), key=rank.index)
        # 短すぎる記事は、読み上げるほどの内容がない
        if o.get("length", 0) < (2500 if kind == "mountain" else 1500):
            continue
        item = {"id": o["pageid"], "title": t, "kind": kind}
        c = o.get("coordinates")
        if c:
            use.append({**item, "lat": c[0]["lat"], "lon": c[0]["lon"]})
        elif not NOT_PLACE.search(t):
            no_pos.append(item)
    use += rescue(no_pos)
    use = [x for x in use if in_hokkaido(x["lat"], x["lon"])]
    print("位置が分かり、内容のある記事:", len(use), flush=True)

    # すでに取得した応答から、本文と閲覧数を拾う
    text, views = {}, {}
    for f in glob.glob(os.path.join(wiki.CACHE, "*.json")):
        for p in json.load(open(f, encoding="utf-8")).get("query", {}).get("pages", []):
            keep(p, text, views)

    def save():
        json.dump([{**x, "views": views.get(x["title"], 0), "wikitext": text.get(x["title"], "")} for x in use],
                  open(os.path.join(work, "articles.json"), "w", encoding="utf-8"), ensure_ascii=False)

    # 閲覧数は1回に数件ずつしか返らず時間がかかるので、先に本文だけをそろえて保存する
    todo = [x["title"] for x in use if x["title"] not in text]
    for i in range(0, len(todo), 50):
        for p in wiki.pages(prop="revisions", rvprop="content", rvslots="main", titles="|".join(todo[i:i + 50])).values():
            keep(p, text, views)
        print("本文 残り", max(0, len(todo) - i - 50), flush=True)
    save()
    todo = [x["title"] for x in use if x["title"] not in views]
    for i in range(0, len(todo), 50):
        for p in wiki.pages(prop="pageviews", pvipdays=60, titles="|".join(todo[i:i + 50])).values():
            keep(p, text, views)
        print("閲覧数 残り", max(0, len(todo) - i - 50), flush=True)
        save()
    print("完了")


def keep(p, text, views):
    if p.get("revisions"):
        text[p["title"]] = p["revisions"][0]["slots"]["main"]["content"]
    if p.get("pageviews"):
        views[p["title"]] = sum(v or 0 for v in p["pageviews"].values())


def rescue(items):
    """代表の位置が登録されていない記事の位置を、補助の座標か地名検索で補う"""
    got, found = {}, []
    names = [x["title"] for x in items]
    for i in range(0, len(names), 50):
        got.update(wiki.pages(prop="coordinates", coprimary="all", colimit=500, titles="|".join(names[i:i + 50])))
    extra = wiki.pages(prop="coordinates|info", coprimary="all", colimit=500, redirects=1, titles="|".join(EXTRA))
    for t, p in extra.items():
        if "pageid" in p:
            got[t] = p
            items = items + [{"id": p["pageid"], "title": t, "kind": EXTRA.get(t, "sight")}]
        else:
            print("記事なし:", t)
    for x in items:
        c = got.get(x["title"], {}).get("coordinates") or []
        # 複数あるときは、互いに近い（約3km以内）場合だけ1か所の場所とみなす
        if c and max(abs(k["lat"] - c[0]["lat"]) + abs(k["lon"] - c[0]["lon"]) for k in c) < 0.04:
            found.append({**x, "lat": c[0]["lat"], "lon": c[0]["lon"], "pos": "補助座標"})
        elif not c and (g := gsi_search(re.sub(r"\s*\(.*\)$", "", x["title"]))):
            found.append({**x, "lat": g[0], "lon": g[1], "pos": "地名検索"})
    for how in ("補助座標", "地名検索"):
        print(how, "、".join(x["title"] for x in found if x["pos"] == how))
    names = {x["title"] for x in found}
    print("位置不明のまま", "、".join(x["title"] for x in items if x["title"] not in names), flush=True)
    return found


def gsi_search(name):
    """国土地理院の地名検索。名前が完全に一致し、北海道に1か所だけあるときに位置を返す"""
    path = os.path.join(wiki.CACHE, "gsi_" + urllib.parse.quote(name, safe="")[:120] + ".txt")
    if not os.path.exists(path):
        time.sleep(1)
        url = "https://msearch.gsi.go.jp/address-search/AddressSearch?" + urllib.parse.urlencode({"q": name})
        with urllib.request.urlopen(urllib.request.Request(url, headers=wiki.UA), timeout=30) as r:
            open(path, "w", encoding="utf-8").write(r.read().decode())
    hit = [f["geometry"]["coordinates"] for f in json.load(open(path, encoding="utf-8")) if f["properties"]["title"] == name]
    hit = [(lat, lon) for lon, lat in hit if in_hokkaido(lat, lon)]
    if hit and max(abs(h[0] - hit[0][0]) + abs(h[1] - hit[0][1]) for h in hit) < 0.04:
        return hit[0]
    return None


if __name__ == "__main__":
    main()
