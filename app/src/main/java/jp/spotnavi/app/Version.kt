package jp.spotnavi.app

/**
 * 設定画面に出すバージョン情報。
 * 新しい版を出すときは、ここと app/build.gradle.kts の versionCode / versionName を一緒に上げる（ずれるとテストが失敗する）
 */
object Version {
    const val NUMBER = 1
    const val DATE = "2027年1月1日"

    /** この版の改善点を一言で */
    const val CHANGE = "Googleマップを使っていても、画面を消していても、声の案内が止まらなくなりました。"

    /** 配布ページ。いつも最新版をダウンロードできる */
    const val PAGE = "https://shiito2002.github.io/spotnavi/"
}
