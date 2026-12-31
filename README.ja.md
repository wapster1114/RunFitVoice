# RunFitVoice

[English](README.md) | [日本語](README.ja.md)

ランニング中に Bluetooth イヤホンの「前の曲」ボタン操作だけで、Fitbit のワークアウト通知（**距離・経過時間・心拍数**）および**現在時刻**を音声読み上げする Android アプリです（英語・日本語対応）。

YouTube Music などの音楽再生を妨げず、かつ**屋外ワークアウト中（Fitbit の `Connected GPS` 通知が出ている間）のみ稼働する省電力設計**になっています。インターネット権限を持たず、すべての処理は端末内のみで完結します。

---

## 主な機能

- **オンデマンド音声読み上げ**：イヤホンの「前の曲」操作（`KEYCODE_MEDIA_PREVIOUS`）で、その時点の最新データを「**距離 → 経過時間 → 心拍数（任意） → 現在時刻（任意）**」の順に、各要素の間に 0.5 秒の間（ポーズ）を置いて読み上げます。
- **読み上げ項目のカスタマイズ**：アプリ画面のチェックボックスから以下を即時切り替えできます。
  - **心拍数を読み上げる**（初期値：ON）
  - **現在時刻を読み上げる（24時間表記）**（初期値：OFF／例：「現在、19時15分」）
- **英語・日本語マルチリンガル対応**：端末のロケールに応じてアプリ UI と TTS 言語（`Locale.US` / `Locale.JAPAN`）を自動で切り替えます。英語版・日本語版どちらの Fitbit ワークアウト通知にも対応し、距離単位は `km`・`mi`（マイル）の両方を読み上げ可能です。
- **セットアップ支援 GUI & 動作確認**：
  - 必要な 4 つの権限・設定の許可状態を自動判定するチェックリストを搭載し、各 OS 設定画面へスムーズに誘導します。
  - サービスの現在の状態（休眠中／稼働中）の確認や、走り出す前の**読み上げテスト**が可能です。
- **YouTube Music との完全共存**：
  - 読み上げ中だけ音楽を自動で一時停止し、発話完了後に自動再開します。
  - 「再生／一時停止」「次の曲」ボタンはそのまま音楽アプリへ中継（パススルー）します。
- **画面消灯時への対応**：画面が消えている状態でボタンを押した場合のみ一時的に画面を点灯させ、Fitbit のカスタムビューが再描画された瞬間にデータを抽出して読み上げます（読み取り直後に WakeLock を解放し、ロック画面の短い自動消灯に任せます）。
- **ワークアウト中のみ稼働（誤起動防止＆待機電力ゼロ）**：Fitbit の `Connected GPS` 通知が出現したときだけフォアグラウンドサービスとボタン監視を起動し、通知が消えると完全休眠します。歩数達成や運動後の自動検出通知などでは起動しません。

---

## 前提条件・制限事項

- **Connected GPS 利用前提**：稼働・休眠の判定に Fitbit の `Connected GPS` 通知（`connected gps` を含む通知）を使用しています。トレッドミルなどの屋内ワークアウトや、トラッカー内蔵 GPS のみを使うモード（Connected GPS 通知が出ない状態）では自動起動しません。
- **対応環境**：英語（デフォルト）・日本語の両ロケールに対応しています。端末のロケールに応じて UI と TTS 言語（`Locale.US` / `Locale.JAPAN`）を自動切り替えし、英語版・日本語版の Fitbit アプリ（`com.fitbit.FitbitMobile`）のワークアウト通知（`km` / `mi` 対応）を解析できます。Android 14+ 端末（Samsung Galaxy）で動作確認しています。

---

## 仕組み（アーキテクチャ）

設定・状態表示を担う `MainActivity` と、常駐監視を担う `FitbitReaderService`（`NotificationListenerService`）の 2 クラスで構成されています。

1. **Connected GPS 通知をフラグにした稼働管理と凍結防止**
   - `onNotificationPosted` / `onNotificationRemoved` で Fitbit の `Connected GPS` 通知の有無を監視します。この通知は画面消灯中も `Extras` テキストが維持されるため、ワークアウトの開始から終了まで安定して状態を追跡できます。
   - 稼働中のみ `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK` でフォアグラウンドサービス化し、画面消灯時の OS（Doze モード）によるプロセス凍結を防ぎます。
2. **80ms 無音パルスによるメディアボタン優先権の奪還と中継**
   - 稼働中のみ、16KB の無音データを `AudioTrack`（`MODE_STATIC`）でループ再生し、`MediaSessionCompat` をアクティブに保ちます。
   - YouTube Music の再生開始や曲送り（`MediaController.Callback`）を検知すると、無音トラックを一度 `pause()` して **80ms 後に `play()`** することで、OS のメディアボタン送信先トップに再浮上します。
   - 受け取ったボタンイベントのうち `PREVIOUS` のみを読み上げに割り当て、`NEXT` / `PLAY_PAUSE` は `MediaSessionManager` 経由で外部の音楽アプリへ転送します。
3. **画面点灯とカスタムビュー（`RemoteViews`）のオンデマンド解析**
   - 画面消灯中は Fitbit 側がワークアウト通知の `RemoteViews` 更新を停止するため、ボタン押下時に `SCREEN_BRIGHT_WAKE_LOCK or ACQUIRE_CAUSES_WAKEUP` で一時的に画面を起こし、通知の再送を最大 1.5 秒待機します。
   - Fitbit 通知の `RemoteViews` を仮想 `FrameLayout` 上に展開（`rv.apply()`）し、`DateTimeView`（通知時刻の誤認防止）を除外した上で、`contentDescription` → `TextView` → `Extras` の優先順でテキストを抽出・正規表現で整形します。
4. **音楽の一時停止・TTS 発話・自動再開**
   - `SharedPreferences` の設定に応じて読み上げ項目を組み立て、発話前に外部音楽が再生中であれば `pause()`、完了フック（`UtteranceProgressListener.onDone`）で自動 `play()` します。読み上げが長くなっても、発話開始ごとに延長される安全タイマーにより途中再開を防ぎ、コールバックが漏れた場合も最後の発話開始から 8 秒後に復帰します。

---

## 必要な権限（`AndroidManifest.xml`）

本アプリは `INTERNET` 権限およびバッテリー最適化の直接リクエスト権限（`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）を要求しません。

| 権限 | 用途 |
| :--- | :--- |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Fitbit の通知監視・読み取り、および `MediaSessionManager` による音楽アプリの操作 |
| `POST_NOTIFICATIONS` | Android 13+ でフォアグラウンド通知を表示し、画面点灯（WakeLock）動作を安定させるため |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | ワークアウト中のみフォアグラウンドサービスとして稼働させ、OS による凍結を防ぐため |
| `WAKE_LOCK` | 画面消灯時に一時的にディスプレイを起こすため |
| `TURN_SCREEN_ON` | Android 14+ でバックグラウンドから画面を点灯させるための特別権限 |

---

## セットアップ手順

[Releases](https://github.com/wapster1114/RunFitVoice/releases) ページから最新のビルド済み APK をダウンロードして端末にインストールしてください。

APK をインストール後、アプリ一覧から **RunFitVoice** を起動し、画面に表示される **4 つの初期設定** を上から順に「完了」にしてください（各設定画面からアプリへ戻ると自動で再判定されます）。

1. **アプリの通知を許可**
   - アプリ内の「通知を許可する」ボタンから許可します。
2. **通知へのアクセスを許可**
   - 説明ダイアログ確認後、OS の「通知へのアクセス」一覧で **RunFitVoice** をオンにします（オンにした瞬間に起動音声が流れます）。
   - ※サイドロード（APK 直接インストール）でスイッチがグレーアウトしている場合は、アプリ画面下部の **「アプリ情報」** を開き、右上のメニュー（︙）から **「制限付き設定を許可」** を先に実行してください。
3. **画面をオンにするを許可**
   - 「画面オン設定を開く」から **特別なアクセス → 画面をオンにする** を開き、**RunFitVoice** をオンにします。
4. **バッテリーを「制限なし」にする**
   - 「バッテリー設定を開く」から **バッテリー → 制限なし** を選択します（長期休眠時のスリープ停止を防止）。

上部ステータスカードが **「● 準備完了」** になったら、下部の **「読み上げテスト」** ボタンで音声と読み上げ項目を確認してセットアップ完了です。

### 推奨の本体設定（Galaxy 端末向け・任意）
- **ロック画面の通知内容を表示**：**設定 → ロック画面と AOD → ロック画面の通知** が「詳細を表示」（または Fitbit の通知内容を表示）になっていること。
- **ポケット・ポーチ内の誤タップ防止**：**設定 → ディスプレイ → 誤操作防止フィルター** をオンにしておくと、一時的な画面点灯時の誤操作を防げます。

---

## カスタマイズ

### アプリ画面からの設定
アプリを開いてチェックボックスを切り替えるだけで即時反映されます。
- 心拍数を読み上げる（ON / OFF）
- 現在時刻を読み上げる（24時間表記：ON / OFF）

### コード定数の調整
さらに細かなタイミングを調整したい場合は、`FitbitReaderService.kt` の `companion object` を変更します。

```kotlin
const val PAUSE_BETWEEN_SEGMENTS_MS = 500L                // 各要素の間のポーズ時間（ms）
private const val CONNECTED_GPS_KEYWORD = "connected gps" // 稼働トリガーとなる通知キーワード
private const val WAKE_CHECK_FIRST_MS = 600L              // 画面点灯後の1回目チェック待機時間
private const val WAKE_CHECK_FINAL_MS = 1500L             // 画面点灯後の最終タイムアウト
```

読み上げ速度を変更したい場合は、`onInit()` 内の `tts.language = resolveTtsLocale()` の直後に以下を追加します（`resolveTtsLocale()` は端末ロケールが日本語なら `Locale.JAPAN`、それ以外は `Locale.US` を自動選択します）。

```kotlin
tts.setSpeechRate(1.1f) // 1.0f が標準
```

---

## ビルド方法

GitHub Actions（またはローカルの Gradle）でデバッグ APK をビルドします。

```bash
./gradlew :app:assembleDebug
```

生成先：`app/build/outputs/apk/debug/app-debug.apk`

---

## 免責事項・ライセンス

- 個人環境（Samsung Galaxy / Fitbit アプリ）向けに作成した非公式ツールです。Fitbit アプリや Android OS のアップデートにより動作しなくなる場合があります。
- [MIT License](LICENSE)
