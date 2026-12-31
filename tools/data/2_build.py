"""手順2: 集めた記事から読み上げ用の解説を作り、アプリに入れる spots.json を書き出す。

使い方: python 2_build.py <作業フォルダ> <spots.jsonの保存先>
解説 = 記事の導入文 + 本文から選んだ豆知識の文（合わせて300〜450字くらい）
"""
import collections
import json
import os
import re
import sys

LEAD_MAX, TOTAL_MAX = 240, 430

# 使わない章
SKIP_SECTION = re.compile(r"脚注|注釈|出典|参考|関連|外部|ギャラリー|画像|アクセス|交通|利用|営業|料金|駐車|周辺|隣接|近隣|所在地|テナント|店舗|歴代|年表|一覧|受賞|"
                          r"登場|舞台|ロケ|メディア|路線|バス|登山道|ルート|コース|泉質|温泉街|宿|イベント|行事|諸元|データ|事件|事故|遭難|裁判|問題|不祥事")
# 豆知識らしい言葉と点数
TRIVIA = [(r"日本一|世界一|日本最|世界最|国内最|道内最|北海道最|東洋一|日本で唯一|唯一|日本初|世界初|道内初|初めて", 4),
          (r"伝説|言い伝え|神話|カムイ|アイヌ語|由来|名付け|と呼ばれ|意味する|語源", 4),
          (r"珍しい|不思議|謎|奇跡|幻の|絶景|見られる|眺望|一望|見渡|見頃|名物|親しまれ|シンボル", 2),
          (r"透明度|凍|結氷|流氷|雲海|夕日|夕陽|紅葉|桜|ラベンダー|群生|生息|タンチョウ|ヒグマ|マリモ|火口|噴火|カルデラ|溶岩|湧", 3),
          (r"国宝|重要文化財|史跡|天然記念物|世界遺産|百選|百名山|北海道遺産|名勝|三景|三大", 2),
          (r"明治|大正|江戸|幕末|開拓|戦時|炭鉱|金山|ニシン|鰊|屯田兵|囚人", 1)]
# 前の文がないと意味が通らない・読み上げに向かない文
DANGLING = re.compile(r"^(この|その|これ|それ|こう|そう|同|当|ただし|しかし|だが|一方|このため|そのため|よって|さらに|後に|のち|翌|他|ここ|そこ|以上|以下|他方|後者|前者|彼|が、|は、|両|いずれ|うち|やがて|現在は|当初|なかでも|特に)")
MARKUP = re.compile(r"[\[\]{}|=<>*#_▲▼◎]|https?:|この項目")
BAD = re.compile(r"[\[\]{}|=<>*#_]|https?:|上記|下記|前述|後述|参照|次の通り|以下の|右図|左図|写真|画像|ISBN|死亡|自殺|殺|遺体|逮捕|被害者|遭難|要出典|いつ\?|誰\?|この項目|本項|記載している|記述する|詳述|事務管理コード|電報略号|[▲▼◎○●★☆※]|"
                 r"指定管理者|代表取締役|アナウンス|課題も|ガイドツアー|事業所は|管理棟")

# 今も開いている施設の解説では、閉鎖や休業の話を豆知識に選ばない
CLOSED = re.compile(r"閉園|閉館|廃業|閉鎖|休業|休館|解体|営業を終了|営業を休止|倒産|破産|売却")
OPERATING = {"leisure", "museum", "onsen", "park", "michinoeki"}
CLOSED_CATEGORY = re.compile(r"\[\[Category:[^\]|]*(廃止|現存しない|閉園|閉館|閉鎖|かつて)", re.I)
# 点検して外したもの（閉館した施設、危険な場所、観光で立ち寄る場所ではないもの）
EXCLUDE = {"有毒温泉", "函館市企業局交通部", "北島三郎記念館", "真駒内スキー場", "白老温泉", "支笏湖いとう温泉", "室蘭市青少年科学館",
           "北欧館パン博物館", "朝日温泉", "奥美利河温泉", "ミカサ・モダンアートミュージアム",
           "定山渓熊牧場", "北大雪スキー場", "国際染織美術館",
           # 地名検索が礼文島の「知床」を拾ってしまう。知床半島・知床五湖などは別に入っている
           "知床"}
# 記事の座標が緯度1度ずれているもの（3_check.py で見つけ、国土地理院の地名検索と標高で確かめた）
FIX_POS = {"喜茂別岳": (42.88501, 141.04266), "中岳 (札幌市・京極町)": (42.91348, 141.02660)}


def strip_templates(s):
    """{{…}} を内側から順に外す。読みがななど、文に必要なものは中身を残す"""
    def repl(m):
        parts = [p.strip() for p in m.group(1).split("|")]
        name, args = parts[0].lower().replace("_", " "), [p for p in parts[1:] if not re.match(r"^\w+\s*=", p)]
        if name.startswith(("読み仮名", "ふりがな")) and len(args) >= 2:
            return f"{args[0]}（{args[1]}）"
        if name in ("ruby", "ルビ", "仮リンク", "small", "nowrap", "nobr", "補助漢字フォント", "jis2004フォント", "jis90フォント", "要出典範囲", "color", "font") and args:
            return args[-1] if name in ("color", "font") else args[0]
        if name == "lang" and len(args) >= 2:
            return args[1]
        if name.startswith("lang-") and args:
            return args[0]
        if name in ("convert", "cvt") and len(args) >= 2:
            return args[0] + args[1]
        return ""
    for _ in range(12):
        t = re.sub(r"\{\{((?:(?!\{\{|\}\}).)*)\}\}", repl, s, flags=re.S)
        if t == s:
            break
        s = t
    return s


def plain(s):
    """Wikipediaの記法を外して、ふつうの文章にする"""
    s = re.sub(r"<!--.*?-->", "", s, flags=re.S)
    s = re.sub(r"<ref[^>/]*/>", "", s)
    s = re.sub(r"<ref[^>]*>.*?</ref>", "", s, flags=re.S | re.I)
    s = re.sub(r"<(gallery|math|timeline|table)[^>]*>.*?</\1>", "", s, flags=re.S | re.I)
    s = re.sub(r"<br\s*/?>", "", s)
    s = strip_templates(s)
    for _ in range(4):
        s = re.sub(r"\{\|(?:(?!\{\|).)*?\n\|\}", "", s, flags=re.S)
    # 画像は説明文の中にリンクがあるので、内側のリンクを先に外す
    for _ in range(4):
        s = re.sub(r"\[\[(?!(?:ファイル|画像|File|Image|Category|カテゴリ)\s*:)([^\[\]|]*)\|([^\[\]|]*)\]\]", r"\2", s, flags=re.I)
        s = re.sub(r"\[\[(?!(?:ファイル|画像|File|Image|Category|カテゴリ)\s*:)([^\[\]|]*)\]\]", r"\1", s, flags=re.I)
        s = re.sub(r"\[\[(?:ファイル|画像|File|Image|Category|カテゴリ)\s*:[^\[\]]*\]\]", "", s, flags=re.I)
    s = re.sub(r"\[https?://\S+\s*([^\]]*)\]", r"\1", s)
    s = re.sub(r"</?[a-zA-Z][^>]*>", "", s)
    s = s.replace("'''", "").replace("''", "").replace("&nbsp;", "").replace("&thinsp;", "").replace("&ndash;", "～")
    return re.sub(r"__\w+__", "", s)


def no_paren(s):
    """読み上げのじゃまになる（…）を外す"""
    for _ in range(4):
        s = re.sub(r"（[^（）]*）|\([^()]*\)|〔[^〔〕]*〕", "", s)
    return s


def speakable(s):
    """数字や単位を、声に出して読める形にする"""
    s = re.sub(r"(?<=\d),(?=\d{3})", "", s)
    s = s.translate(str.maketrans("０１２３４５６７８９．", "0123456789."))
    for a, b in [(r"km2|km²|km\^2|㎢", "平方キロメートル"), (r"m2|m²|㎡", "平方メートル"), (r"m3|m³|㎥", "立方メートル"), (r"km|㎞|ｋｍ", "キロメートル"),
                 (r"cm|㎝", "センチメートル"), (r"mm|㎜", "ミリメートル"), (r"ha", "ヘクタール"), (r"m|ｍ", "メートル"), (r"℃|°C", "度"), (r"kW", "キロワット"), (r"t", "トン")]:
        s = re.sub(rf"(?<=[\d万億])\s*(?:{a})(?![a-zA-Z])", b, s, flags=re.I if a.startswith(("km|", "cm")) else 0)
    s = re.sub(r"(?<=\d)\s*[-−–〜～]\s*(?=\d)", "から", s)
    s = re.sub(r"\s+", " ", s)
    s = re.sub(r"(?<=[^\x00-\x7f]) | (?=[^\x00-\x7f])", "", s)
    return re.sub(r"、、+", "、", s).replace("。。", "。").strip(" 、")


def sentences(block):
    """箇条書きや見出しを除き、文ごとに分ける"""
    lines = [l.strip() for l in block.split("\n")]
    text = "\n".join(l for l in lines if l and not re.match(r"^[*#:;|!=\-]", l))
    out = []
    for s in re.findall(r"[^。\n]+。", no_paren(text)):
        s = speakable(s)
        if s.count("「") == s.count("」") and s.count("『") == s.count("』") and not re.search(r"[（）()]", s):
            out.append(s)
    return out


def clean_name(title):
    return re.sub(r"\s*[（(][^（）()]*[）)]$", "", title)


def find_yomi(lead, name):
    m = re.search(r"[（(]\s*([ぁ-ゖー・\s　]{2,40})\s*[、,，）);；:：/]", lead[:400])
    if not m:
        return ""
    y = re.sub(r"[\s　・]", "", m.group(1))
    # 名前と長さが釣り合わない読みは、別の言葉の読みとみなす
    return y if len(name) * 0.8 <= len(y) <= len(name) * 3.2 else ""


def trivia_score(s):
    return sum(p for r, p in TRIVIA if re.search(r, s))


def similar(a, b):
    """2文字ずつに区切って比べ、半分近く重なれば似た文とみなす"""
    x, y = ({t[i:i + 2] for i in range(len(t) - 1)} for t in (a, b))
    return len(x & y) >= 0.45 * min(len(x), len(y))


def narrate(wt, kind=""):
    """解説文と、読みがなを探すための導入部を返す"""
    text = plain(wt)
    parts = re.split(r"^(=+)\s*(.*?)\s*\1\s*$", text, flags=re.M)
    lead_raw = parts[0]
    lead, n = [], 0
    for s in sentences(lead_raw):
        # 1文目は「どこにある何か」を伝える文なので、記号が残っていない限り使う
        if not lead:
            if MARKUP.search(s):
                continue
        elif BAD.search(s) or (DANGLING.match(s) and not re.match(r"^(この|その)", s)) or (kind in OPERATING and CLOSED.search(s)):
            continue
        if lead and n + len(s) > LEAD_MAX:
            break
        lead.append(s)
        n += len(s)
    cands, skip_level = [], 9
    for i in range(1, len(parts) - 2, 3):
        level, title, body = len(parts[i]), parts[i + 1], parts[i + 2]
        if level <= skip_level:
            skip_level = level if SKIP_SECTION.search(title) else 9
        if skip_level != 9:
            continue
        for s in sentences(body):
            s = re.sub(r"^(また|なお|そして|ちなみに)、", "", s)
            if 18 <= len(s) <= 130 and not BAD.search(s) and not DANGLING.match(s) and not (kind in OPERATING and CLOSED.search(s)):
                cands.append((trivia_score(s), -len(cands), s))
    picked = []
    for score, order, s in sorted(cands, reverse=True):
        if score < 2 and n >= 160:
            break
        if n + len(s) > TOTAL_MAX or any(similar(s, t) for t in lead + [t for _, t in picked]):
            continue
        picked.append((order, s))
        n += len(s)
    return "".join(lead + [s for _, s in sorted(picked, reverse=True)]), lead_raw


def main():
    work, dst = sys.argv[1:3]
    arts = json.load(open(os.path.join(work, "articles.json"), encoding="utf-8"))
    out, dropped = [], []
    for a in {a["id"]: a for a in arts}.values():  # 同じ記事が重なっていたら1つにする
        text, lead = narrate(a["wikitext"], a["kind"])
        name = clean_name(a["title"])
        if name in EXCLUDE or (a["kind"] in OPERATING and CLOSED_CATEGORY.search(a["wikitext"])):
            dropped.append(a["title"])
            continue
        first = re.match(r"[^。]*。", text)
        gone = first and re.search(r"(あった|していた|存在した|された|閉園した|閉館した)[^、。]{0,12}。$", first.group(0))
        if len(text) < 30 or (gone and a["kind"] in OPERATING):
            dropped.append(a["title"])
            continue
        lat, lon = FIX_POS.get(a["title"], (a["lat"], a["lon"]))
        out.append({"id": a["id"], "name": name, "yomi": find_yomi(no_ref(lead), name), "title": a["title"], "lat": lat, "lon": lon,
                    "kind": a["kind"], "views": a["views"], "text": text})
    # 知名度は、記事の閲覧数の順位で決める
    out.sort(key=lambda x: -x["views"])
    for i, x in enumerate(out):
        x["fame"] = 3 if i < len(out) * 0.08 else 2 if i < len(out) * 0.35 else 1
    json.dump([{k: v for k, v in x.items() if k != "views"} for x in out], open(dst, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    ln = sorted(len(x["text"]) for x in out)
    print(f"収録 {len(out)} 件 / 除外 {len(dropped)} 件 / 読みがなあり {sum(bool(x['yomi']) for x in out)} 件 / {os.path.getsize(dst) // 1024} KB")
    print("解説の長さ: 最短", ln[0], "中央", ln[len(ln) // 2], "最長", ln[-1], "/ 種類:", dict(collections.Counter(x["kind"] for x in out)))
    json.dump({"dropped": dropped, "views": {x["title"]: x["views"] for x in out}}, open(os.path.join(work, "report.json"), "w", encoding="utf-8"), ensure_ascii=False)


def no_ref(s):
    return re.sub(r"\s+", "", s)


if __name__ == "__main__":
    main()
