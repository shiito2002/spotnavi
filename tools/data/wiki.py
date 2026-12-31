"""日本語版WikipediaのAPIを、利用の決まりを守って呼び出す共通部品

決まり（2026年時点）: 連絡先を名乗らない利用は1分10回まで。429が返ったら指示された秒数だけ待つ。
https://www.mediawiki.org/wiki/Wikimedia_APIs/Rate_limits
取得した結果は保存しておき、同じ内容を二度取りに行かない。
"""
import hashlib
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

UA = {"User-Agent": "spot-navi-data-builder/1.0"}
INTERVAL = 6.5  # 秒
CACHE = None  # 保存先フォルダ（呼び出す側で設定する）
_last = 0.0


def call(params):
    global _last
    params = dict(params, action="query", format="json", formatversion=2)
    body = urllib.parse.urlencode(sorted(params.items())).encode()
    path = os.path.join(CACHE, hashlib.sha1(body).hexdigest() + ".json")
    if os.path.exists(path):
        return json.load(open(path, encoding="utf-8"))
    for _ in range(8):
        time.sleep(max(0, _last + INTERVAL - time.time()))
        _last = time.time()
        try:
            with urllib.request.urlopen(urllib.request.Request("https://ja.wikipedia.org/w/api.php", data=body, headers=UA), timeout=60) as r:
                d = json.load(r)
            if "error" in d:
                raise RuntimeError(d["error"])
            json.dump(d, open(path, "w", encoding="utf-8"), ensure_ascii=False)
            return d
        except urllib.error.HTTPError as e:
            if e.code not in (429, 503):
                raise
            time.sleep(int(e.headers.get("Retry-After") or 10) + 1)
        except (urllib.error.URLError, TimeoutError) as e:
            print("再試行", e, flush=True)
    raise RuntimeError("Wikipediaから取得できませんでした")


def pages(**params):
    """続きがあるものも最後まで取得し、記事ごとにまとめて返す"""
    out, cont = {}, {}
    while True:
        d = call({**params, **cont})
        for p in d.get("query", {}).get("pages", []):
            o = out.setdefault(p["title"], {})
            for k, v in p.items():
                if isinstance(v, list) and isinstance(o.get(k), list):
                    o[k] = o[k] + v
                elif v not in (None, [], {}):
                    o[k] = v
        if "continue" not in d:
            return out
        cont = d["continue"]
