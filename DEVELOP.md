# 開発の説明

## しくみ

| ファイル | 役割 |
|:--|:--|
| `DriveService.kt` | 案内の本体。フォアグラウンドサービス（通知を出したまま動き続けるしくみ） |
| `PositionSource.kt` | GPSと、お試し走行 |
| `SpotPicker.kt` | 次に案内するスポットの選び方と、最初の一言 |
| `Playback.kt` | 停止・スキップ・一時停止の管理 |
| `Narrator.kt` | 読み上げと、ほかの音との譲り合い |
| `TileMapView.kt` | 地図の表示 |
| `MainActivity.kt` / `SettingsActivity.kt` | 画面 |
| `Version.kt` | 設定画面に出すバージョン情報 |
| `assets/spots.json` | スポットと解説のデータ |

## 作り直し方

JDK 17、Gradle 8.14.3、Android SDKを `AndroidDev` フォルダ（ホームフォルダの直下）に置いた場合の例です。`local.properties` に `sdk.dir` を書いておきます。

配布用のAPKを作る（PowerShell）:

```powershell
$env:JAVA_HOME="$HOME\AndroidDev\jdk17"; & "$HOME\AndroidDev\gradle-8.14.3\bin\gradle.bat" testDebugUnitTest assembleRelease
```

できたAPKは `AndroidDev\build\spotnavi\outputs\apk\release\app-release.apk` に入ります。
スマホとつながらなくなったら、`python tools/pair_phone.py` でペア設定をやり直せます。

### 署名の鍵

配布用の署名（作った人が同じだと証明する印）の鍵は `AndroidDev\keys` に置き、GitHubには上げません。
**この鍵をなくすと、すでに入れた人のアプリを更新できなくなります。** 別の場所にも控えを取ってください。

### 新しい版を出すとき

1. `app/build.gradle.kts` の `versionCode` と `versionName` を1つ上げる
2. `Version.kt` の番号、日付、改善点と、README.md の表をそろえる（番号がずれるとテストが失敗します）
3. 配布用のAPKを作り、`spotnavi.apk` という名前でGitHubのReleasesに付ける（ダウンロードのリンクは変わりません）

配布ページ（<https://shiito2002.github.io/spotnavi/>）は、GitHub Pagesが README.md から自動で作ります。

## スポットのデータを集め直す

Wikipediaの利用制限を守るため、最初からだと1時間近くかかります。

```powershell
python tools/data/1_fetch.py 作業フォルダ
python tools/data/2_build.py 作業フォルダ app/src/main/assets/spots.json
python tools/data/3_check.py 作業フォルダ app/src/main/assets/spots.json   # 座標と市町村名の食い違いを探す
```
