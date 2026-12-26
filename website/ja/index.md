# Android 版 FM-1 Flasher

**ライブラリ** でダウンロードするか、**FWSC ファイルをインポート…** で端末にパッケージを保存します。Android では中身を確認し、オフラインでインストールできるようアプリ専用領域にコピーを保存します。SMK-37 Pro と Elite では、各モデル用の公式 V016 または OPEN V01 パッケージと一致するものだけをインポートできます。

Android 0.12.0 から **SMK-37 Pro と Elite** に試験対応しています。[インストールと復旧の手順](documentation.md#experimental-smk-37-pro-and-elite)をご覧ください。

[最新の使い方](documentation.md) · [アプリについて](../../about/README.ja.md) · [リリース履歴](https://github.com/ekim-pl/android-fm1-flasher/releases)

## はじめに

[インストールと日常の使い方](documentation.md#getting-started)

## 機器 · ライブラリ · タスク

- **機器**：各楽器の情報を読み取り、名前を付け、ダウンロード済みのファームウェアを個別に割り当てます。
- **ライブラリ**：複数のソースを検索し、お気に入りを保存し、検証済みのパッケージをオフラインで使えます。
- **タスク**：プランをまとめて確認し、順番にインストールして結果を個別に記録します。書き込みを中断せず、現在の楽器の完了後に停止できます。

<!-- end-quick-start -->

## 再起動後の再接続

複数台の場合、再接続の候補が1台だけであることを確認し、画面上で対応付けます。ほかの楽器の切断、候補の重複、ハブのリセットが起きると以降の書き込みはできません。USB アドレスは物理ポート番号ではありません。実機試験が終わるまで複数台の自動対応付けは無効です。中断した書き込みは自動再開されません。

データ通信対応ケーブルと安定した電源を使ってください。電源付きハブを推奨します。アプリでは電源品質を保証できません。リポジトリには開発中の iOS 版があります。まだリリースされておらず、公開日も未発表です。

## 開発者の方へ

M-VAVE FM-1 のファームウェアを開発している方は、Awesome FM-1 コミュニティカタログにプロジェクトを提案するか、独自のソースを指定の利用者に直接共有できます。

参加するにはリポジトリをフォークし、短い提案を追加してプルリクエストを作成します。非公開で配布するには `.fwsc` を GitHub Release に添付し、**設定 → ファームウェアのソース** で自分のアクセストークンを使ってリポジトリを追加します。利用者ごとにアクセス権とトークンが必要です。

[Awesome FM-1 にプロジェクトを提案](https://github.com/ekim-pl/awesome-fm1#contributing) · [開発者ガイド](developers.md)

## ドキュメント

- [ハブで複数の楽器を接続](documentation.md#multiple-instruments-on-a-hub)
- [ビルドとテスト](documentation.md#building-and-testing)
- [アーキテクチャとプラットフォーム別の制約](../../MIGRATION.md)
- [リリースノートと APK](https://github.com/ekim-pl/android-fm1-flasher/releases)
- [公開状況とワークフローの制約](publication.txt)
- [このサイトのビルド](pages.md)

## プライバシーとオープンソース

アカウント不要で広告はありません。F-Droid 版に解析 SDK はありません。Google Play 版では初期設定で利用統計を収集します。「設定」→「利用統計」で無効にできます。ライブラリ、楽器名、取得したシリアル番号、タスク履歴は端末内に残ります。外部カタログやダウンロード先には接続メタデータが伝わります。

[プライバシーポリシー](privacy.md) · [MIT ライセンス](license.md) · [CommonMark ライセンス](commonmark-license.md)

お問い合わせ：[ekim.pl@gmail.com](mailto:ekim.pl@gmail.com)

## 最新の動画

<iframe src="https://www.youtube-nocookie.com/embed/VHEe8KECsPo" title="最新の動画" loading="lazy" allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share" allowfullscreen style="width: 100%; max-width: 720px; aspect-ratio: 16 / 9; border: 0;"></iframe>

## Google Play

近日公開予定です。ベータテスターを募集しています。参加をご希望の方は[ご連絡ください](mailto:ekim.pl@gmail.com)。

## F-Droid

[![F-Droid で入手](https://img.shields.io/badge/Get%20it%20on-F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)
![Google Play — 近日公開](https://img.shields.io/badge/Google%20Play-Coming%20soon-777777?style=for-the-badge&logo=googleplay&logoColor=cccccc)

F-Droid クライアントに[プロジェクトのリポジトリ](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)を追加してインストールや更新を行えます。[GitHub リリース](https://github.com/ekim-pl/android-fm1-flasher/releases)からも APK を入手できます。このリポジトリは公式 F-Droid カタログとは別です。配布版の切り替えには互換性のある署名証明書が必要です。
