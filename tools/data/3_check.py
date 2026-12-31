"""座標から分かる市町村と、記事に書かれた市町村を照らし合わせて、位置の誤りを探す。

使い方: python 3_check.py 作業フォルダ spots.json
国土地理院の逆ジオコーダ（座標から市町村を返すサービス）を、同時4件までで使う。
結果は 作業フォルダ/muni.json に残し、次からは新しい座標だけを問い合わせる。
"""
import json
import os
import re
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor

UA = {"User-Agent": "spot-data-check/1.0"}


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=20).read().decode("utf-8")


def main():
    work, path = sys.argv[1], sys.argv[2]
    spots = json.load(open(path, encoding="utf-8"))
    arts = {a["title"]: a for a in json.load(open(f"{work}/articles.json", encoding="utf-8"))}
    cache_path = f"{work}/muni.json"
    cache = json.load(open(cache_path, encoding="utf-8")) if os.path.exists(cache_path) else {}
    # 市町村の番号と名前の対応表
    table = {int(c): n.split("\u3000")[0] for c, n in re.findall(r"'\d+,[^,]+,(\d+),([^']+)'", get("https://maps.gsi.go.jp/js/muni.js"))}
    print("対応表", len(table), "件")
    left = list(dict.fromkeys((x["lat"], x["lon"]) for x in spots if f'{x["lat"]},{x["lon"]}' not in cache))

    def ask(pos):
        time.sleep(0.1)
        try:
            r = json.loads(get(f"https://mreversegeocoder.gsi.go.jp/reverse-geocoder/LonLatToAddress?lat={pos[0]}&lon={pos[1]}"))
            code = str((r.get("results") or {}).get("muniCd") or "")
            # 海の上や、市町村の境が決まっていない湖の上では番号が返らない
            return pos, table.get(int(code), "不明") if code.isdigit() else "海など"
        except Exception as e:
            return pos, type(e).__name__

    # 相手に負担をかけないよう同時4件まで。途中で止めても続きから再開できるよう、100件ごとに保存する
    fails = 0
    for i in range(0, len(left), 100):
        with ThreadPoolExecutor(4) as pool:
            for pos, muni in pool.map(ask, left[i:i + 100]):
                if muni.isascii():
                    fails += 1
                else:
                    cache[f"{pos[0]},{pos[1]}"] = muni
        json.dump(cache, open(cache_path, "w", encoding="utf-8"), ensure_ascii=False)
        print("照合ずみ", len(cache), "失敗", fails, flush=True)
        if fails > 20:
            print("失敗が多いので中断します")
            break
    for x in spots:
        muni = cache.get(f'{x["lat"]},{x["lon"]}', "未照合")
        raw = arts[x["title"]]["wikitext"]
        # 記事の前半に、座標の市町村が出てくれば合っているとみなす
        if muni not in raw[:6000]:
            named = list(dict.fromkeys(re.findall(r"[一-龥ァ-ヶ]{1,5}?[市町村]", re.sub(r"[一-龥]+郡|北海道|[一-龥]+(?:振興局|支庁)", " ", x["text"]))))[:4]
            print(f'要確認\t{muni}\t{x["name"]}\t{arts[x["title"]].get("pos", "代表座標")}\t{x["lat"]:.4f},{x["lon"]:.4f}\t{named}')
    print("照合おわり")


if __name__ == "__main__":
    main()
