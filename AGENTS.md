# nikki で作業するエージェントへ

nikki は、位置・写真・歩数から 1 日のタイムラインを自動で組み立てる Android アプリである。
配布はしない。
仕様書は `docs/spec.md` にある。
リポジトリは公開している。手元のパスや個人の事情は書かない。

## 構成

- **`:core`**：Android に依存しない Kotlin/JVM のモジュール。滞在の判定（`StayDetector`）、タイムラインの組み立て（`Timeline`）、歩数の割り当て（`Steps`）、移動手段の判定（`MoveModes`）、記録の間隔（`Tracking`）、地名の選び方（`PlaceNames`）、画面に出す書き方（`Format`）を置く。
- **`:app`**：Android のモジュール。画面（Compose）、保存（素の SQLite）、位置の記録（`LocationService`）、Health Connect・MediaStore・Geocoder の読み取りを受け持ち、判断は `:core` に任せる。

## よく使うコマンド

```bash
mise run test      # 単体テスト
mise run coverage  # core の網羅率（下限 90%）
mise run lint      # Android lint、ktlint、ワークフローの検査
mise run format    # ktlint で書式を直す
mise run build     # デバッグ版とリリース版の APK
```

変更を終えたら、この 5 つ（format を除く）が通ることを確かめる。
Android lint は警告もエラーとして扱う。Kotlin のコンパイラの警告もエラーにしている。

## CI と依存の更新

CI（`.github/workflows/ci.yml`）は、test・coverage・android-lint・ktlint・actionlint・build を別々のジョブで走らせる。
main の ruleset では、この 6 つのジョブを必須のチェックにしている。
PR は CI が通ったら自動でマージしてよい。

依存の更新は Renovate が PR にする（`renovate.json`）。
メジャー以外は人が見ずにマージされるので、壊れたら CI のどれかが落ちるようにテストを保つ。
`:core` の振る舞いを変えるときは、先にテストを書いて落ちることを確かめてから実装する。

## 決まりごと

### 1 日の区切り

1 日は 4 時から翌日の 4 時までとする（`DayClock`）。
夜中の時刻は「25:30」のように 24 を足して書く。

### 区間

タイムラインは、前後 12 時間の点も読んで区間を判定し、その日の範囲で切り取る。
日をまたぐ滞在を、日の境目で 2 つに分けて判定しないためである。

滞在の判定の数値は `StayRules` にまとめてある。
半径 100m・10 分以上で滞在、5 分以内に戻る外れ値は無視、半径の 2 倍より遠くへ行っていなければ前後の滞在をまとめる。

写真と一言は、時刻を含む区間に入れる。区間のすき間に落ちたものは、時刻のいちばん近い区間に入れる。
滞在に書いた一言は、滞在の始まりの時刻で保存する。区間は開くたびに判定し直すので、区間の ID は持たない。

### 位置の記録

`LocationService` は foreground service（種類は location）で動く。
Activity Recognition が止まったと知らせたら 10 分おき、動き出したと知らせたら 1 分おきに取る（`Tracking`）。
止まっている間も点を取り続けるのは、滞在がいつまで続いたかを残すためである。
休んでいる間に、前の点から（精度の分を引いても）100m 以上離れたら、知らせを待たずに細かく取る。
動いている間に 5 分ほど 50m 以内にいたら休む。ただし、Activity Recognition が動いていると知らせている間は休まない。
渋滞で止まった車の中などで休むと、動き出しても知らせが来ないためである。

再起動のあとは `BootReceiver` が記録を再開する。裏で位置を取る許可（常に許可）がないと再開できない。

### 地名と地図

名前付きの場所（`place` の表）に当たらない滞在には、`PlaceNamer` が次の順で名前を付ける。

1. 取り込んだ Google の滞在（`imported_visit` の表）の場所 ID から、Places API の Place Details で施設の名前を引く。滞在との対応は `:core` の `ImportedVisits` が決める
2. Places API の Nearby Search で、中心から 60m 以内のいちばん近い施設の場所 ID を引き、その名前を引く
3. Geocoder で町名か住所を付ける

**Places API の規約で、端末に無期限に保存してよいのは場所 ID だけである。施設の名前や候補は保存しない。**
滞在の場所がどの施設かは、場所 ID で `place_ref` の表に保存する（鍵は `PlaceNames.placeKey` で、およそ 20m 四方）。近くに施設がなかったことも空文字で保存する。
名前は開くたびに引き、アプリを開いている間だけメモリに覚える。
問い合わせに失敗したときは保存せず、次に開いたときに引き直す。消えた場所 ID（404）は、アプリを開いている間は引き直さない。キーが使えないとき（403）は、アプリを開いている間は Places API を使わない。
Geocoder の地名は Places API ではないので、`geocode` の表に保存する（鍵は `PlaceNames.cacheKey` で、およそ 100m 四方）。

滞在のシートでは、近くの店や施設（150m 以内、最大 10 件）を候補として並べる。候補はシートを開いたときだけ引き、アプリを開いている間だけ覚える。
候補を選んで保存すると、名前付きの場所になる。名前付きの場所の名前は、本人が付けたものとして保存する。

地図は Maps SDK のライトモードで描く。一覧のスクロールを邪魔しないためである。
API キーは環境変数 `GOOGLE_MAPS_API_KEY` か、`local.properties` の `maps.apiKey` から読み、地図と Places API の両方に使う。
キーがなければ、地図の代わりに案内を出し、名前は Geocoder だけで付ける。
キーは Android アプリに制限する前提なので、Places API にはパッケージ名と署名の SHA-1 をヘッダーで送る（`PlacesClient`）。

### 保存

DB の形を変えるときは、`Db` の版を上げ、`onUpgrade` に前の版からの変え方を足す。
位置の記録はクラウドのバックアップに載せない（`data_extraction_rules.xml`）。機種変更のときの端末間の移行だけは許す。
点と動きの知らせには出どころ（`source`）があり、`SOURCE_RECORDED` が nikki 自身の記録、`SOURCE_IMPORTED` が取り込んだものである。

### タイムラインの取り込み

Google マップのタイムラインの JSON は数十 MB になるので、`TimelineImporter` は `JsonReader` で区間ごとに順に読む。
区間を nikki の記録に変えるのは `:core` の `GoogleTimeline` で、滞在を 10 分おきの点にして、自分で記録した日と同じ `StayDetector` で区間に分ける。
取り込みは、前に取り込んだ分を消して入れ直す 1 つのトランザクションで行う。nikki 自身が記録を始めた時刻より後は取り込まない。
書き出しの形式は公開されていないので、形が変わったら実物の JSON を見て `TimelineImporter` を合わせる。
テストの見本は架空の座標で作る。本物の書き出しは位置の履歴なので、リポジトリに入れない。

### 文章

コードのコメント、コミットメッセージ、PR の本文は日本語で書く。
コミットメッセージの 1 行目は `feat:` `fix:` `refactor:` などの種別で始める。
日記を書くよう催促する通知は出さない。

## 動作確認

エミュレーターでは、`adb emu geo fix <経度> <緯度>` で位置を動かせる。
