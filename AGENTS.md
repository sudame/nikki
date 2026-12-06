# nikki で作業するエージェントへ

nikki は、位置・写真・歩数から 1 日のタイムラインを自動で組み立てる Android アプリである。
配布はしない。
仕様書は `docs/spec.md` にある。
リポジトリは公開している。手元のパスや個人の事情は書かない。

## 構成

- **`:core`**：Android に依存しない Kotlin/JVM のモジュール。滞在の判定（`StayDetector`）、タイムラインの組み立て（`Timeline`）、歩数の割り当て（`Steps`）、移動手段の判定（`MoveModes`）、電車の路線の推測（`RailGuess`・`RailNetwork`）、記録の間隔（`Tracking`）、記録を始めるかどうか（`TrackingStart`）、地名の選び方（`PlaceNames`）、はじめて来た場所の判定（`FirstVisit`）、1 年前の今日の日付と中身の選び方（`YearsAgo`）、自動で当てる施設の選び方と Jev への問い（`AutoPlace`）、カレンダーの予定と滞在の対応づけ（`CalendarEvents`）、1 日のまとめ（`DayDigests`）、祝日（`Holidays`）、日の出と日の入り（`SunTimes`）、天気の言葉・座標の丸め・保存の判断（`Weathers`）、画面に出す書き方（`Format`）を置く。
- **`:app`**：Android のモジュール。画面（Compose）、保存（素の SQLite）、位置の記録（`LocationService`）、Health Connect・MediaStore・カレンダー・Geocoder の読み取り、天気の問い合わせ（`WeatherClient`）を受け持ち、判断は `:core` に任せる。

## よく使うコマンド

```bash
mise run test      # 単体テストと、画面のスクリーンショットの比較
mise run screenshot:record # 画面のスクリーンショットの基準の画像を作り直す
mise run coverage  # core の網羅率（下限 90%）
mise run lint      # Android lint、ktlint、ワークフローの検査
mise run format    # ktlint で書式を直す
mise run build     # デバッグ版とリリース版の APK
mise run rail-data # 鉄道データを落として app/src/main/assets/rail.bin を作り直す
```

変更を終えたら、test・coverage・lint・build が通ることを確かめる。
Android lint は警告もエラーとして扱う。Kotlin のコンパイラの警告もエラーにしている。

## CI と依存の更新

CI（`.github/workflows/ci.yml`）は、test・coverage・android-lint・ktlint・actionlint・build を別々のジョブで走らせる。
スクリーンショットの比較は test のジョブの中で走る。
main の ruleset では、この 6 つのジョブを必須のチェックにしている。
PR は CI が通ったら自動でマージしてよい。

依存の更新は Renovate が PR にする（`renovate.json`）。
メジャー以外は人が見ずにマージされるので、壊れたら CI のどれかが落ちるようにテストを保つ。
`:core` の振る舞いを変えるときは、先にテストを書いて落ちることを確かめてから実装する。

## 画面のテスト

画面は、エミュレーターを使わずに Robolectric の上でテストする。UI テストは `ui-test-junit4`、スクリーンショットは Roborazzi で撮る。
画面に関わる変更には、UI テストとスクリーンショットを付ける。

- **置き場所**：テストは `app/src/test/java/net/sudame/nikki/ui/` に置く（例 `TodayScreenTest`・`TodayScreenshotTest`）。基準の画像は `app/src/test/screenshots/` に置き、リポジトリに入れる。
- **クラスの頭**：`@RunWith(RobolectricTestRunner::class)`、`@GraphicsMode(GraphicsMode.Mode.NATIVE)`、`@Config(sdk = [35], application = Application::class, qualifiers = SCREEN_QUALIFIERS)` を付ける。ルールは `androidx.compose.ui.test.junit4.v2.createComposeRule()` を使う（v1 は非推奨で、警告がエラーになる）。
- **偽の状態**：ViewModel や DB は通さず、`UiState` や `DayState` を組み立てて composable に渡す。見本は `FakeDays` にある。場所・時刻・予定名は架空にする。表示する日を `today` と別の日にすると、「いまここ」の判定が実際の時計に左右されない（`FakeDays.state`）。見出しの歩数の合計は、区間の歩数ではなく `hourlySteps` の和から出る。区間に歩数を書いたら、`FakeDays.timeline` に渡す `hourly` にも同じだけ入れて合計をそろえる。
- **描き方**：`compose.setScreen { … }`（`ScreenTest.kt`）で描く。アプリと同じテーマと地の色を付け、地図を灰色の枠に差し替える。
- **撮り方**：`compose.onRoot().captureRoboImage("today/today_normal_day.png")` のように、`app/src/test/screenshots/` からの相対パスで名前を付ける。ファイル名は画面名で始める（`today/today_…`、`calendar/calendar_…`）。違ったときの画像はサブディレクトリを外したファイル名だけで出るので、画面名がないと別の画面の画像と上書きし合い、どの画面のものかも分からなくなる。シートやダイアログは別の窓に出るので、`captureScreenRoboImage(…)` で画面全体を撮る。
- **縦に長い画面**：縦を伸ばすときは、テストのメソッドに `@Config(qualifiers = "w360dp-h2000dp-xhdpi")` のように付ける。ただし縦に長い画像は Read で開くと縮んで文字が読みにくいので、縦は 1320dp（`SCREEN_QUALIFIERS`）くらいまでにする。それより長い日は、`compose.onNode(hasScrollAction()).performScrollToNode(hasText("…"))` でスクロールして、2 枚に分けて撮る。
- **基準の作り直し**：見た目を変えたとき、新しく撮るときは `mise run screenshot:record` で作り直す。1 つのテストだけ撮り直すときは `./gradlew :app:recordRoborazziDebug --tests 'net.sudame.nikki.ui.TodayScreenshotTest.busyDay'` のように絞る。`mise run test` は基準と比べ、違えば落ちる。違ったときの画像（`*_actual.png` と、並べて差分に色を付けた `*_compare.png`）は `app/build/outputs/roborazzi/` に出て、CI では成果物 `screenshot-diffs` に残る。
- **基準の画像の競合**：2 つの PR が同じ基準の画像を変えたら、画像は手で混ぜられない。main を取り込んでコードの競合を直したあと、`mise run screenshot:record` で撮り直し、画像を Read で開いて両方の変更が入っているか確かめる。
- **版を上げたとき**：Robolectric や Roborazzi の版を上げたあとに CI だけ落ちたら、成果物の差分の画像を開いて、見た目の変化ではなく描画のずれ（文字の縁などのわずかな差）かを確かめる。描画のずれなら撮り直す。
- **自分の目で見る**：撮った PNG は Read で開いて、真っ白でないか、文字が出ているか、崩れていないかを確かめる。テストが通っただけでは、基準ごと崩れていても気づけない。
- **PR**：基準の画像を足したり変えたりしたら、PR に含める。GitHub の差分で前後の画像を並べて見られるので、本文でどの画像がなぜ変わったかを書く。

描けないもの：

- **地図**：Maps SDK は Robolectric の上で描けない。テストでは `LocalMapStandIn` で灰色の枠に差し替わる。地図の中身はテストできない。
- **写真**：サムネイルは `NikkiApp` を通して MediaStore から読むので、偽の状態に写真を入れても描けない。
- 端末の大きさは `SCREEN_QUALIFIERS`（幅 360dp、縦長）に固定している。`LazyColumn` は画面に入る分しか描かないので、行が多いときは縦を伸ばすか、スクロールしてから撮る。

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

### はじめて来た場所と 1 年前の今日

はじめて来た場所の判定は `FirstVisit` にある。滞在の中心（名前付きの場所に当たればその場所の中心）から 50m 以内に、滞在に入る 10 分前より前の、精度 100m 以内の点が 1 つでもあれば、前に来たことがある。
記録のいちばん古い点（取り込んだ分を含む）から 30 日の間の滞在には印を付けない。
点は `point_spot` の索引（緯度・経度・時刻・精度）で近くだけを読み、当たる点が見つかったところでやめる（`Repository.visitedBefore`）。この索引は `INDEXED BY` で指すので、DB を開くたびにあることを確かめる（`Db.onOpen`）。
過去の点は記録を続けても増えないので、結果はアプリを開いている間だけ覚え、取り込んだら忘れる。

1 年前の今日は `YearsAgo` が日付と中身を選ぶ。2 月 29 日から見ると閏年でない年は 2 月 28 日にする（`LocalDate.minusYears` のまま）。
過去の日のタイムラインは、点・写真（位置なし）・名前付きの場所だけで組み立て、日付と写真の許可の範囲ごとにアプリを開いている間だけ覚える。取り込みや場所の編集で忘れる。忘れたあとに、その前に読み始めた結果を書き戻さないよう、覚えには世代を持たせる。
日をまたぐ滞在は、次の日では始まりが 4 時に切り詰められて渡るので、その前の点はすべて数える（`FirstVisit.probe` の `dayStartMs`）。
滞在の名前はその日を開いたときと同じ決め方（`PlaceNamer`、Jev を含む）で付ける。名前は「1年前」の行が画面に出たときに初めて引き、引き終えるまでは名前の代わりに「…」を出す。見ている日の名前と同時に引かないよう、名前を引くのは 1 つずつ（`MainViewModel.autoName` の `Mutex`）。
はじめての判定と 1 年前の今日は、失敗しても印やふり返りを出さないだけにし、タイムラインは出す。

画面の印は控えめにする。「はじめて」は名前の横の小さな灰色の文字だけで、バッジ・色・アイコン・動きは付けない。1 年前の今日も、カードにせず小さな文字と小さなサムネイルだけにする。

### 位置の記録

`LocationService` は foreground service（種類は location）で動く。
Activity Recognition が止まったと知らせたら 10 分おき、動き出したと知らせたら 1 分おきに取る（`Tracking`）。
止まっている間も点を取り続けるのは、滞在がいつまで続いたかを残すためである。
休んでいる間に、前の点から（精度の分を引いても）100m 以上離れたら、知らせを待たずに細かく取る。
動いている間に 5 分ほど 50m 以内にいたら休む。ただし、Activity Recognition が動いていると知らせている間は休まない。
渋滞で止まった車の中などで休むと、動き出しても知らせが来ないためである。

再起動のあとは `BootReceiver` が記録を再開する。裏で位置を取る許可（常に許可）がないと再開できない。

#### 裏から記録を始めるとき

Android 12 以降は、裏から foreground service を始められるのは決まった契機だけで、それ以外は `ForegroundServiceStartNotAllowedException` になる。
nikki で使える契機は、画面を開いたとき、`BOOT_COMPLETED`・`MY_PACKAGE_REPLACED` を受けたとき、Activity Recognition の知らせを受けたときである。
さらに Android 14 以降は、位置の foreground service を裏で作ると、常に許可がない限り `SecurityException` になる。上の契機でも同じである。
システムが `START_STICKY` で裏から立ち上げ直したときは、この契機に当たらないことがあり、そのまま `startForeground` を呼ぶと落ちる。
通知の許可は要らない。許可がなければ、記録中の表示が通知欄に出ないだけである。

そのため、次のようにしている。

- 始めるかどうかは `:core` の `TrackingStart` が契機と許可で決める。裏の契機（再起動と動きの知らせ）では、常に許可があるときだけ始める。
- `LocationService` は `onStartCommand` で foreground に上げる。上げられなければ（例外のほか、バックグラウンドで制限されたアプリでは例外にならず黙って foreground にならない）、落ちずに自分を止め、`START_NOT_STICKY` を返して立ち上げ直しを止める。位置の許可がないときも、いったん上げてから止める。`startForegroundService` で届いた起動を、`startForeground` を呼ばずに止めると落ちるためである。止めるのは失敗した起動だけで（`stopSelfResult`）、その間に届いた起動は止めない。上げられたら `START_STICKY` を返し、許される場面で立ち上げ直されたときは記録を続ける。
- 止まったときは通知（`StoppedNotice`）を出す。日記を書くよう促す通知ではない。題はどの理由でも「記録が止まっています」にそろえる。折り畳んだ表示で切れても止まったことが読めるよう、題は短く保つ。理由と押したときの行き先は本文で分け、本文は広げれば全部読めるようにする（`BigTextStyle`）。
  - 裏から始めてよい場面でなかったとき：本文を「アプリを開くと記録を再開します」にする。押すとアプリが開き、開いた画面から記録を始め直す。再起動のあとに常に許可がないときも、これを出す。
  - 位置の許可がない、または「おおよそ」に下げられたとき：本文を「位置の許可がありません。押すと許可の一覧を開きます」にする。開いても再開しないので、押すと設定のタブ（許可の一覧）を開く。
- Activity Recognition の知らせを受けたとき、記録が止まっていて常に許可があれば、そこで始め直す。止まったまま動き出しても、次の知らせで記録が戻る。
- 画面を開いたら、止まっていた通知を消して記録を始める。

### 地名と地図

本人が名前を付けた場所（`place` の表）に当たらない滞在には、`PlaceNamer` が次の順で名前を付ける。

1. 取り込んだ Google の滞在（`imported_visit` の表）の場所 ID から、Places API の Place Details で施設の名前を引く。滞在との対応は `:core` の `ImportedVisits` が決める
2. Places API の Nearby Search で、まず 150m 以内の鉄道の駅だけを探し（`includedTypes`）、あれば駅を、なければ 60m 以内のいちばん近い施設を選んで、その名前を引く（`PlaceCandidates.best`）。駅の中の売店ではなく駅を当てるためである。大きな駅の構内は店が多く、近い順の一覧には駅が入らないことがあるので、駅は別に探す。駅の種類は `train_station`・`subway_station`・`light_rail_station` で、バス停も含みうる `transit_station` は入れない。この規則で決めにくいときは、Jev に選ばせる（下の「Jev に施設を選ばせる」）
3. Geocoder で町名か住所を付ける

**Places API の規約で、端末に無期限に保存してよいのは場所 ID だけである。施設の名前や候補は保存しない。**
滞在の場所がどの施設かは、場所 ID で `place_ref` の表に保存する（鍵は `PlaceNames.placeKey` で、およそ 20m 四方）。近くに施設がなかったことも空文字で保存する。
名前は開くたびに引き、アプリを開いている間だけメモリに覚える。
問い合わせに失敗したときは保存せず、次に開いたときに引き直す。場所 ID で引いて 400 か 404 が返ったら、その場所 ID は消えたとみなし、アプリを開いている間は引き直さない。`place_ref` に保存した場所 ID が消えていたら、その覚えを消し、次に開いたときに近くの施設を探し直す。
キーが使えないとき（403、または本文に API_KEY を含む 400。無効なキーにも 400 が返る）は、アプリを開いている間は Places API を使わない。
Geocoder の地名は Places API ではないので、`geocode` の表に保存する（鍵は `PlaceNames.cacheKey` で、およそ 100m 四方）。

滞在のシートでは、近くの店や施設（150m 以内、最大 10 件）を候補として並べる。150m 以内の駅を先に、そのあとを近い順に並べる。候補はシートを開いたときだけ引き、アプリを開いている間だけ覚える。
候補を選んで名前を変えずに保存すると、名前付きの場所に名前ではなく場所 ID を保存し、名前は表示のたびに引く。名前を自分で書き換えたときだけ、本人が付けた名前として保存する。
Places API から引いた名前を出すときは、規約どおり「Google Maps」の帰属を添える（`GoogleMapsAttribution`）。地図の Google のロゴがない場所で必要になる。

名前付きの場所は、中心から 30m 以内の滞在に当たる。近くにいくつかあれば、いちばん近い場所を当てる（`Timeline.matchPlace`）。
駅と近くの店のように隣り合う場所を分けられるよう、名前付きの場所に当たった滞在で名前を変えるときは、シートで「別の場所として登録する」か「その場所の名前を変える」かを選ぶ。滞在の中心がその場所から 15m より離れていれば、最初から「別の場所として登録する」を選んでおく（`PlaceChoice`）。

地図は Maps SDK のライトモードで描く。一覧のスクロールを邪魔しないためである。
API キーは環境変数 `GOOGLE_MAPS_API_KEY` か、`local.properties` の `maps.apiKey` から読み、地図と Places API の両方に使う。
キーがなければ、地図の代わりに案内を出し、名前は Geocoder だけで付ける。
キーは Android アプリに制限する前提なので、Places API にはパッケージ名と署名の SHA-1 をヘッダーで送る（`PlacesClient`）。
Jev のキーは環境変数 `TYPESAFE_API_KEY` か、`local.properties` の `typesafe.apiKey` から読む。なければ Jev に問わない。キーの値は表示もログ出力もしない。

#### Jev に施設を選ばせる

`place_ref` にまだ覚えのない滞在で、近くの施設の候補を規則で決めにくいときだけ、TypeSafe AI の判断モデル Jev（System One API の `choice` の問い）に選ばせる（`AutoPlace`、呼ぶのは `PlaceNamer`、送るのは `JevClient`）。
候補は、150m 以内の駅（3 件まで）と 60m 以内の施設を近い順に合わせて 8 件まで。場所 ID のない施設は入れない。

**外に送るもの**：各候補の種類（Places の `primaryType` と `types`。どの施設にも付く `point_of_interest` と `establishment` は除く）、滞在の中心からの距離（5m 単位）、駅かどうか、滞在の曜日・開始の時刻（何時台と時間帯）・長さ（5 分単位）、同じ場所（中心から 50m 以内）に過去 1 年に 10 分以上いた日数と、時間帯ごとの日数。候補は「候補1」「候補2」…の番号で区別する。
**送らないもの**：施設名、場所 ID、座標、写真、一言、日付。施設を特定できる Places API の中身（名前・場所 ID・位置）を Google 以外に渡さないためと、私的な情報を減らすためである。種類と距離は Places API の応答から作るが、それだけではどの施設か分からない。

**呼ばない**（規則で決める）とき：候補が 1 つ以下、150m 以内に駅があって滞在が 30 分以下（乗り換えや待ち合わせとみなして駅）、駅がなくいちばん近い施設が 20m 以内で次の施設がそれより 30m 以上遠い、Jev のキーがない、滞在の時刻が分からない、アプリを開いている間にその場所（`placeKey`）でもう問うた、Jev のキーが拒まれた（401・403）あと、滞在がまだ続いている（最後の点から 20 分たっていない、`AutoPlace.ONGOING_MS`）。
続いている滞在は長さが決まらないので、規則で仮に当てるだけで `place_ref` に保存せず、終わったあとに開いたときに選び直す。
駅のそばでも 30 分を超える滞在で Jev のキーがあるときだけ、近くの施設も Nearby Search で探して候補に入れる。それ以外は Places API への問い合わせを増やさない。

**規則（`PlaceCandidates.best`）に戻る**とき：通信の失敗・時間切れ（接続 5 秒、読み取り 10 秒）・200 以外の応答、答えの形が崩れている（番号が問いと合わない、確率が 0〜1 に収まらない）、いちばん高い確率が `AutoPlace.MIN_PROBABILITY`（0.67）未満。
選んだ施設は、規則で選んだときと同じく場所 ID として `place_ref` に保存し、次からは問わない。
ただし、一時的に答えられなかったとき（通信の失敗、時間切れ、429、5xx。混雑の 529 を含む）は、Places API の失敗と同じく保存しない。規則で仮に当てて表示し、次に開いたときに問い直す。
キーの拒否（401・403）、問いが受け付けられなかった（400・422 など）、答えの形の崩れ、しきい値未満のときは、規則の結果を保存する。Jev の答えの中身と候補名はディスクにもログにも残さない。
本人が付けた名前（`place` の表）に当たる滞在には、Jev も Places API の自動の選択も使わない。候補から選んだだけの場所で施設が消えていたときは、規則で近くの施設を補うが、Jev には問わない。
モデルは版（`AutoPlace.MODEL`）を固定する。版を上げるときは、しきい値が合っているか確かめる。
`place_ref` にすでにある覚えは、選び直さない（DB の migration で消さない）。過去に取り込んだ日を一斉に問わないためで、Jev に選ばせるのは新しく覚える場所だけである。

### 電車の路線

電車の路線名は、国土数値情報の鉄道データ（N02）を `scripts/rail_data.py` で絞った `app/src/main/assets/rail.bin` から、`:core` の `RailGuess` が推測する。
生データ（数十 MB）はリポジトリに入れない。`mise run rail-data` が `build/rail/` に落として変換する。新しい年度に替えるときは、スクリプトの `VERSION` と設定の画面の出典の URL を変える。
路線名は、ふだん呼ぶ形に寄せる（「9号線千代田線」は「千代田線」、京成電鉄の「本線」は「京成本線」）。寄せ方はスクリプトの `display_name` にある。
N02 の 2020 年以降のデータは CC BY 4.0（国土数値情報利用規約）なので、同梱と公開はできるが、出典と加工したことを書く。設定の画面（`PlacesScreen` の `DataSources`）と README に書いてある。

推測は、乗る前と降りた後の点の近くの駅を候補にし、つなぐ路線の乗り継ぎ（乗り換え 2 回まで）を、点と線路の近さ・乗り換えの回数・遠回りの度合いで比べる。
間違った路線名を出すより出さない方を選ぶ。次の乗り継ぎとの差が小さいとき、点が線路から離れているときは null を返す。
N02 の JR は正式な線名（東京から品川は東海道線）で、会社の境目で切れないよう、変換では JR の会社を分けない。同じ名前の駅で JR の在来線どうしを乗り継ぐ候補が最もよければ、運転系統の境目とみなして null を返す。数値は `RailGuess` の頭にまとめてある。
`RailDataTest` は同梱したデータで実際の駅を使って確かめる。データを作り直して落ちたら、路線名の寄せ方か推測の数値を見直す。

### カレンダーの予定

`CalendarSource` が `CalendarContract.Instances` から、表示中のカレンダーの予定を読む。読むだけで書き換えず、予定の中身は DB に保存しない（開くたびに読む）。外にも送らない。
滞在への添え方は `:core` の `CalendarEvents.arrange` が決める。時刻の重なりがいちばん長い滞在に添え、重なる滞在がなければ日の見出しの下に出す。終日の予定も見出しの下に出す。
終日の予定は、カレンダーの決まりで UTC の 0 時の時刻で入っているので、UTC のまま日付に直す。端末の時刻帯で日付に直すと、日本より西では前の日にずれる。
読む範囲は、その日の前後 1 日ずつ広げる。終日の予定が時刻帯の分だけ範囲の外に落ちないためである。
取り消された予定（`STATUS_CANCELED`）と、自分が辞退した予定（`SELF_ATTENDEE_STATUS` が `ATTENDEE_STATUS_DECLINED`）は出さない。
Google カレンダーの祝日のカレンダー（所有者が `…#holiday@group.v.calendar.google.com`）は読まない。祝日はアプリの中で別に出すので、重ならないようにするためである。

### 天気・祝日・日の出と日の入り

天気は Open-Meteo から引く（問うのは `WeatherClient`、保存と覚え方は `WeatherSource`、判断は `:core` の `Weathers`）。
**外に送るもの**：滞在の中心を `WeatherSpot` で小数 2 桁（約 1km）に丸めた座標、日付、時刻帯。細かい座標・地名・時刻は送らない。
1 日に問う地点は、いた時間の長い順に `Weathers.MAX_SPOTS`（8）まで。複数の地点は 1 回の問い合わせにまとめる。
7 日前より最近の日は予報の API（`api.open-meteo.com/v1/forecast` の `start_date`）、それより前は過去の天気の API（`archive-api.open-meteo.com/v1/archive`）に問う（`Weathers.apiFor`）。過去の天気の再解析は 5 日ほど遅れて入るためである。
4 時区切りの日は翌日の夜中にかかるので、翌日の分も頼み、4 時から翌 4 時までの時刻を残す。時刻は `timeformat=unixtime` で受け取る。

Open-Meteo の無料の API は非商用に限る。nikki は配布しない個人用なので、この条件に収まる。データは CC BY 4.0 で、保存も認められている。
保存するのは、おととい以前で 1 日分（4 時から翌 4 時までの時刻。夏時間の変わる日は 23 か 25）がそろった天気だけ（`Weathers.storable`、表は `weather_day` と `weather_hour`）。保存した日は二度と問わない。きのうときょうの分は値が変わりうるので保存せず、`WeatherSource` がアプリを開いている間に 30 分だけ覚える。
帰属は、天気を出す見出しの下に「天気 Open-Meteo.com」（押すと Open-Meteo のページ）と出し、設定の画面（`PlacesScreen` の `DataSources`）にライセンスと加工したことを書く。

祝日（`Holidays`）は祝日法の施行日からの移り変わりも含めてコードにしてある。新しい祝日や一度きりの休日が決まったら、`Holidays` と `HolidaysTest` に足す。春分と秋分は近似式なので、2100 年以降は出さない。
見出しの天気と日の出・日の入り（`SunTimes`、NOAA の近似式）は、その日 1 回でいちばん長くいた滞在（`Weathers.mainStay`）の地点で求める。`Weathers.spots` はこの地点を先頭に置く。

### 保存

DB の形を変えるときは、`Db` の版を上げ、`onUpgrade` に前の版からの変え方を足す。
位置の記録はクラウドのバックアップに載せない（`data_extraction_rules.xml`）。機種変更のときの端末間の移行だけは許す。
点と動きの知らせには出どころ（`source`）があり、`SOURCE_RECORDED` が nikki 自身の記録、`SOURCE_IMPORTED` が取り込んだものである。

### タイムラインの取り込み

Google マップのタイムラインの JSON は数十 MB になるので、`TimelineImporter` は `JsonReader` で区間ごとに順に読む。
区間を nikki の記録に変えるのは `:core` の `GoogleTimeline` で、滞在を 10 分おきの点にして、自分で記録した日と同じ `StayDetector` で区間に分ける。
移動の手段は、電車・バス・車を `ActivityKind` の `IN_TRAIN`・`IN_BUS`・`IN_CAR` として残す。Activity Recognition はこの区別を知らせないので、自分で記録した日の乗り物は `IN_VEHICLE` のままである。
取り込みは、前に取り込んだ分を消して入れ直す 1 つのトランザクションで行う。nikki 自身が記録を始めた時刻より後は取り込まない。
書き出しの形式は公開されていないので、形が変わったら実物の JSON を見て `TimelineImporter` を合わせる。
テストの見本は架空の座標で作る。本物の書き出しは位置の履歴なので、リポジトリに入れない。

### 文章

コードのコメント、コミットメッセージ、PR の本文は日本語で書く。
コミットメッセージの 1 行目は `feat:` `fix:` `refactor:` などの種別で始める。
日記を書くよう催促する通知は出さない。

## 動作確認

エミュレーターでは、`adb emu geo fix <経度> <緯度>` で位置を動かせる。
