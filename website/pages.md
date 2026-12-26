# Project website on GitHub Pages

The site publishes the Android and iPhone guides, DX7 bank instructions, verification results, firmware source instructions and project policies.

Every page uses the English source and the same GTranslate Globe menu. This includes the privacy policy and both F-Droid repositories.

## First deployment

1. Push the project to GitHub, including `.github/workflows/pages.yml`, `website/` and `scripts/build_site.py`.
2. In **Settings → Pages → Build and deployment → Source**, choose **GitHub Actions**.
3. In **Actions → GitHub Pages → Run workflow**, select the default branch. Subsequent changes to that branch deploy automatically.
4. The published site is [ekim-pl.github.io/android-fm1-flasher](https://ekim-pl.github.io/android-fm1-flasher/). Forks usually use `https://LOGIN.github.io/REPOSITORY/`; check the deployment summary or **Settings → Pages**.

If the `github-pages` environment restricts deployment branches, allow the project's default branch. The workflow builds pull requests and other branches. It deploys from the default branch. Documentation alone needs no signing secrets. Publishing the signed F-Droid repositories requires their configured keys and credentials.

## Languages and stable addresses

Use the same page URL for every language. Choose the globe in the header to change languages. New visitors see English by default. The widget remembers an explicit language choice. If translation is unavailable, use your browser’s Translate command. Check model names, warnings and recovery instructions against the English original.

Older Polish, Simplified Chinese and Japanese URLs open the same English page and respect your selected language. Historical section links are maintained in `scripts/site_sections.py`. The English content remains readable without JavaScript.

GTranslate loads from an external service. Selecting a translation can send page text to the provider and store your choice in the browser. The [app privacy policy](../PRIVACY_POLICY.md) describes the app separately.

## Local build

Run from the project root:

```sh
python3 -m venv .venv-pages
.venv-pages/bin/pip install -r website/requirements.txt
.venv-pages/bin/python scripts/build_site.py
.venv-pages/bin/python scripts/check_site.py
```

Open `build/site/index.html`. Relative paths work under the repository prefix on Pages. The output contains only public documentation and website assets.

CI reads source links from `GITHUB_SERVER_URL`, `GITHUB_REPOSITORY` and `GITHUB_REF_NAME`. Local builds default to the main project on GitHub.

## Editing content

- `docs/user-guide.md`, `website/index.md` and `website/pages.md`: the English detailed guide, home page and deployment guide. Links to the project README resolve to the home page.
- `docs/ios/iphone.md`, `docs/dx7-banks.md` and `docs/verification.md` supply the installation, bank and test pages. The controller screenshots are in `assets/xy/`.
- `website/distribution.md` and `website/workflows.md` cover downloads and publishing.
- `about/README.md` supplies the website About page. The apps bundle `about/app*.md`.
- The website uses `PRIVACY_POLICY.md` for all privacy URLs.
- `LICENSE.md` contains the authoritative English license.
- `website/style.css` controls project styling. The HTML shell and translation selector come from the pinned Pages template in `scripts/pages_template/`.

The checker verifies links, anchors, English content, canonical URLs and widget placement. App resources and store listings retain their own translations.

## Sharing deployment with an F-Droid repository

GitHub Pages has one active site deployment per repository. When configured, the Pages workflow builds `fdroid/repo/` in `build/site/` before uploading the Pages artifact. Deploy the website and APK repositories together. A partial deployment would remove the omitted content. After signing, `python scripts/build_site.py --fdroid-pages` applies the site layout to the generated repository pages and preserves each fingerprinted link and QR code. See the [repository setup guide](../publication/fdroid/repository.md).
