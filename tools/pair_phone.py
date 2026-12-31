"""スマホとPCをWi-Fiデバッグでペア設定し、接続する補助スクリプト。

使い方: python tools/pair_phone.py
スマホの「ペア設定コードによるデバイスのペア設定」画面が見つかるまで待ち、
見つかったら6桁のコードの入力を求める。コードは保存しない。
"""
import subprocess
import sys
import time
from pathlib import Path

ADB = str(Path.home() / "AndroidDev/sdk/platform-tools/adb.exe")
WAIT_SECONDS = 600


def adb(*args, timeout=20):
    """adbを実行して出力を文字列で返す"""
    try:
        r = subprocess.run([ADB, *args], capture_output=True, text=True,
                           encoding="utf-8", errors="replace", timeout=timeout)
        return r.stdout + r.stderr
    except subprocess.TimeoutExpired:
        return ""


def find_service(kind):
    """Wi-Fi上のスマホの待ち受け先(IP:ポート)を探す"""
    for line in adb("mdns", "services").splitlines():
        if kind in line:
            return line.split()[-1]
    return None


def is_connected():
    """接続済みの端末があるか"""
    return any(l.split()[1:2] == ["device"] for l in adb("devices").splitlines()[1:])


def main():
    limit = time.time() + WAIT_SECONDS
    print("スマホで「ワイヤレス デバッグ」→「ペア設定コードによるデバイスのペア設定」を開いてください。")
    print("画面を探しています...", flush=True)
    paired = False
    while time.time() < limit and not paired:
        target = find_service("_adb-tls-pairing")
        if not target:
            time.sleep(1)
            continue
        print(f"\n見つかりました ({target})")
        print("次の行に、いまスマホに出ている6桁の数字を入力して Enter を押してください。", flush=True)
        # 入力はadb自身に任せる（このスクリプトはコードを扱わない）
        paired = subprocess.run([ADB, "pair", target]).returncode == 0
        if not paired:
            print("ペア設定できませんでした。スマホの画面を開き直すと、もう一度試せます。", flush=True)
            time.sleep(3)
    if not paired:
        print("時間切れです。もう一度実行してください。")
        return 1

    print("ペア設定できました。接続しています...", flush=True)
    for _ in range(10):
        if is_connected():
            break
        target = find_service("_adb-tls-connect")
        if target:
            adb("connect", target)
        time.sleep(1)
    print("接続できました。" if is_connected() else "接続はまだ確認できていません。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
