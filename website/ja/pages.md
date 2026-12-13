# GitHub Pages でプロジェクトサイトを公開する

Android 版の使い方、ファームウェアのソースの設定方法、プロジェクトのポリシーを掲載しています。

サイト、文書、プライバシーポリシーはこのリポジトリから生成します。ナビゲーション、公開手順、ライセンス訳を含む全ページが英語、ポーランド語、簡体字中国語、日本語に対応しています。**English**、**Polski**、**简体中文**、**日本語** で同じページの言語を切り替えます。

## 初回のデプロイ

1. `.github/workflows/pages.yml`、`website/`、`scripts/build_site.py` を含むプロジェクトを GitHub にプッシュします。
2. **Settings → Pages → Build and deployment → Source** で **GitHub Actions** を選びます。
3. **Actions → GitHub Pages → Run workflow** でデフォルトブランチを選びます。以後そのブランチの変更は自動でデプロイされます。
4. 公開先は [ekim-pl.github.io/android-fm1-flasher](https://ekim-pl.github.io/android-fm1-flasher/) です。フォークでは通常 `https://LOGIN.github.io/REPOSITORY/` です。デプロイ結果または **Settings → Pages** で確認してください。

`github-pages` 環境でデプロイ元を制限している場合はデフォルトブランチを許可します。プルリクエストとほかのブランチでもビルドしますが、デプロイ元はデフォルトブランチです。アプリのシークレットや Google Play へのアクセスは不要です。

## 言語と固定アドレス

- `en/`：英語版。既存リンク用にルートでも提供します。
- `pl/`：ポーランド語版。
- `zh-CN/`：簡体字中国語版。
- `ja/`：日本語版。

各言語にホーム、技術ガイド、開発者ガイド、アプリについて、プライバシーポリシー、ライセンス、公開用資料、Google Play 設定手順、サイト公開手順があります。切り替えても閲覧中のページが保たれ、ナビゲーション、アクセシビリティラベル、タイトル、説明、フッターも切り替わります。

`documentation.html`、`about/pl.html`、`privacy/en/` などの既存リンクも有効です。Play Console には `privacy/pl/`、`privacy/en/`、`privacy/zh-CN/`、`privacy/ja/` の公開 URL を使用できます。

## ローカルビルド

リポジトリのルートで実行します。

```sh
python3 -m venv .venv-pages
.venv-pages/bin/pip install -r website/requirements.txt
.venv-pages/bin/python scripts/build_site.py
.venv-pages/bin/python scripts/check_site.py
```

`build/site/index.html` を開きます。相対パスは Pages のリポジトリ名を含むパスでも動作します。出力には公開文書とサイトの素材だけが含まれます。

CI は `GITHUB_SERVER_URL`、`GITHUB_REPOSITORY`、`GITHUB_REF_NAME` からソースリンクを生成します。ローカルでも同じ変数を設定すると GitHub のソースとリリースへのリンクが有効になります。

## 内容の編集

- `docs/user-guide.md`、`website/index.md`、`website/pages.md`：英語の詳細ガイド、ホーム、公開手順。既存の `README.md` リンクは引き続き詳細ガイドを開きます。
- `publication/README.txt` と `publication/github-actions.txt`：英語の公開・Google Play 手順。
- `website/pl/`、`website/zh-CN/`、`website/ja/`：ライセンスとプライバシーポリシーを含むサイトの翻訳。
- `about/README*.md`：サイトの「アプリについて」。アプリ同梱版は `about/app*.md` です。
- `PRIVACY_POLICY.md`：英語のプライバシーポリシー。翻訳は `publication/privacy/` の静的コピーとアプリのリソースに整合させます。
- `LICENSE.md`：英語のライセンス原文。翻訳は参考用で、原文が優先されます。
- `website/style.css`：共通スタイル。

共通の内容を変更するときは4言語すべてを更新してください。翻訳がないと英語に置き換えずビルドが失敗します。リンクチェッカーはファイルとアンカーに加え、ページの言語と切り替え先を検証します。

リポジトリの文書は英語です。アプリの説明文、リソース、ストア掲載情報はそれぞれの対応言語で保持します。

## F-Droid リポジトリとの同時デプロイ

GitHub Pages で有効なデプロイはリポジトリごとに1つです。設定すると Pages ワークフローは成果物のアップロード前に `build/site/` 内に `fdroid/repo/` を作成します。APK だけをデプロイするとサイトが置き換わり、サイトだけでは APK リポジトリが消えるので、両方を同時にデプロイします。署名済みリポジトリを含める設定は [リポジトリ設定手順](../../publication/fdroid/repository.md)をご覧ください。
