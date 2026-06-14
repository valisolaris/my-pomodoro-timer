<div align="center">

# ⏱️ My Pomodolo Timer

**縦置きタブレットで「置きっぱなし」にして使う、カスタマイズ自在なポモドーロ / インターバルタイマー**

作業と休憩を好きな順に並べてループ。机の上で常時表示し、色とアラーム音だけで集中の波をつくる Android アプリです。

<br />

![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![Material](https://img.shields.io/badge/Design-Material%203-757575?logo=materialdesign&logoColor=white)
![minSdk](https://img.shields.io/badge/minSdk-24-blue)
![targetSdk](https://img.shields.io/badge/targetSdk-36-blue)

</div>

---

## 📖 概要

タブレットを縦置きにして机に立てかけ、勉強や作業のお供に常時表示しておくことを想定したタイマーです。
「25分作業 → 5分休憩 ×4」のような定番ポモドーロはもちろん、`[作業0:30 → 休憩0:05] ×50回` のような細かいインターバルも自由に組めます。

- 🎨 **ひと目で状態がわかる** — 作業中は青(寒色)、休憩中は暖色。残り時間とともに減る円形リング。
- 🔁 **並べて繰り返すだけ** — 作業 / 休憩ステップを好きな順に並べ、繰り返し回数を指定すれば自動で巡回。
- 🔔 **耳でも気づける** — ステップ切り替えやカウントダウンを合成アラーム音で通知。
- 💾 **プリセットで使い分け** — 用途ごとに名前を付けて保存し、ワンタップで切り替え。

## 📸 スクリーンショット

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/timer.png" alt="タイマー画面" width="260" /><br />
      <b>タイマー画面</b><br />
      <sub>残り時間・現在/次のステップ・操作</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/presets.png" alt="プリセット一覧" width="260" /><br />
      <b>プリセット一覧</b><br />
      <sub>選択・編集・新規作成</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/edit.png" alt="プリセット編集" width="260" /><br />
      <b>プリセット編集</b><br />
      <sub>ステップ追加・並べ替え・分:秒入力</sub>
    </td>
  </tr>
</table>

## ✨ 主な機能

- ⏳ **柔軟なステップ構成** — 作業 / 休憩を任意の順に並べ、各ステップを「分:秒」(秒単位対応)で設定
- 🔢 **繰り返し** — プリセットごとに 1〜99 回のループ
- 🤖 **全自動進行** — ステップを上から順に自動消化し、全工程を終えると「おつかれさま」で停止
- 🎛️ **操作** — スタート / 一時停止 / リセット / 次ステップへスキップ
- 🌗 **常時表示に最適なダークテーマ** — 大画面でも見やすい大きな残り時間表示
- 🔇 **マナーモードでも安心** — 音が鳴らない環境では画面のフラッシュで切り替えを補完
- 📌 **スリープ防止** — タイマー動作中だけ画面を点けたままに
- 🗂️ **プリセット管理** — 最大 20 個 / 1 プリセット最大 30 ステップを端末内に保存

## 🛠️ 設計のこだわり

見た目以上に、タイマーアプリならではの「ズレない・落ちない・うるさくない」を丁寧に作り込んでいます。

| テーマ | 取り組み |
| --- | --- |
| ⌚ **時間精度** | tick の積み上げではなく `elapsedRealtime` 基準で残り時間を算出。ドリフトしない |
| 🔄 **ライフサイクル連動** | 画面が非表示の間は tick を停止し、復帰時に経過分をまとめて消化。回転・構成変更でも状態を保持 |
| 💥 **プロセス死からの復元** | `SavedStateHandle` に進行状態とプリセットを退避し、OS にkillされても続きから |
| 🔊 **合成サウンド** | 正弦波 PCM を生成して `SoundPool`(`USAGE_ALARM`)で再生。カウントダウン・切替・完了で音色を出し分け、頭切れ・取りこぼしに強い |
| 🧩 **無駄な再描画の抑制** | 毎秒の更新で画面全体が再コンポーズされないよう状態ホイスティングを徹底 |
| ✅ **入力バリデーション** | 上限(プリセット20 / ステップ30 / 繰り返し99)や 0 秒ステップを保存時・編集時にガードし、純粋関数にユニットテスト |

## 🧱 技術スタック

- **言語**: Kotlin
- **UI**: Jetpack Compose + Material 3
- **画面遷移**: Navigation Compose
- **状態管理**: ViewModel + Kotlin Flow / Lifecycle (`repeatOnLifecycle`)
- **永続化**: DataStore (Preferences) + kotlinx.serialization
- **音声**: SoundPool(合成 PCM → WAV を一時生成して再生)
- **対応バージョン**: minSdk 24 / targetSdk 36

## 📁 構成

```
app/src/main/java/com/example/my_pomodolo_timer/
├── MainActivity.kt
├── model/      # Preset / Step などのドメインモデルとバリデーション
├── data/       # 永続化(Repository / Serializer)と純粋関数の更新ロジック
├── timer/      # タイマーの中核 ViewModel と SoundPlayer
├── presets/    # プリセット一覧 / 編集の ViewModel
└── ui/         # Compose 画面(Timer / Presets / EditPreset)と theme
```

## 🚀 ビルド & 実行

```bash
# クローン
git clone https://github.com/valisolaris/my-pomodoro-timer.git
cd my-pomodoro-timer

# デバッグビルド
./gradlew assembleDebug

# 接続中の端末 / エミュレータへインストール
./gradlew installDebug
```

> **Note**
> Android Studio で開けばそのままビルド・実行できます。CLI から実行する場合は、Android Studio 同梱の JBR を `JAVA_HOME` に設定してください。

## 🗺️ 開発状況

| ステップ | 内容 | 状態 |
| --- | --- | --- |
| 1 | タイマー画面の土台(円形リング・色分け・コアロジック) | ✅ 完了 |
| 2 | 通知まわり(合成アラーム音・スリープ防止・状態復元) | ✅ 完了 |
| 3 | 設定とプリセット(編集・保存・切り替え) | ✅ 完了 |
| 4 | 仕上げ(完了画面・アプリアイコン・実機最終確認) | 🚧 進行中 |

詳しい仕様・設計判断・レビュー履歴は [`PLAN.md`](PLAN.md) にまとめています。
本プロジェクトは、各ステップごとにコードレビューを挟みながら **AI 支援で段階的に開発** を進めています。

---

<div align="center">
<sub>個人開発のホビープロジェクトです 🍅</sub>
</div>
