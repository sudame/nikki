# nikki

位置・写真・歩数から、1 日のタイムラインを自動で組み立てる Android アプリです。
どこにいて、どう移動して、何歩歩いて、何を撮ったかが並び、書きたいときだけ一言を添えられます。
個人用に作っていて、配布はしていません。

記録は端末の中にだけ保存します。
ただし、滞在先に地名を付けるときと地図を描くときは、座標が Google のサーバーに送られます。

## 必要なもの

- [mise](https://mise.jdx.dev/)（JDK と検査用のツールを入れる）
- Android SDK（`ANDROID_HOME` か `local.properties` の `sdk.dir` で場所を指定する）
- 地図を出すなら、Maps SDK for Android を有効にした Google Cloud の API キー

## ビルド

```bash
mise install
mise run build
```

地図を出すときは、環境変数 `GOOGLE_MAPS_API_KEY` に API キーを入れてビルドします。
`local.properties` に書いてもかまいません（環境変数が優先です）。

```properties
maps.apiKey=AIza...
```

滞在に当てる店や施設を TypeSafe AI の Jev に選ばせるときは、環境変数 `TYPESAFE_API_KEY`（または `local.properties` の `typesafe.apiKey`）にキーを入れます。
なくても動き、そのときは距離の規則だけで選びます。

`local.properties` は Git に入れません。

## データの出典

電車の路線名の推測に、「[国土数値情報（鉄道データ）](https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N02-2025.html)」（国土交通省）を加工して作成した `app/src/main/assets/rail.bin` を使っています。
国土数値情報利用規約（CC BY 4.0 互換）に従って同梱しています。作り直すときは `mise run rail-data` を実行します。

天気と気温は [Open-Meteo.com](https://open-meteo.com/)のデータ（CC BY 4.0）を使っています。リポジトリには入れず、アプリが日ごとに問い合わせます。

## 開発

テストと検査のコマンド、設計の決まりごとは `AGENTS.md` に、仕様は `docs/spec.md` にあります。
