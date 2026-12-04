# Several FM-1 instruments. One installation plan.

FM-1 Flasher includes a local firmware library and sequential installation tasks. Back up and restore banks, settings, sequences and presets under **Devices → MIDI and backups**. Experimental tools support bootloader management, ROM firmware installation and same-device flash restoration.

Android 0.12.0 adds experimental support for **SMK-37 Pro and Elite**. See the [installation and recovery guide](../docs/user-guide.md#experimental-smk-37-pro-and-elite).


[Read the current guide](../docs/user-guide.md) · [About](../about/README.md) · [Release history](https://github.com/ekim-pl/android-fm1-flasher/releases)

## Getting started

[Installation and daily use](../docs/user-guide.md#getting-started)

## Devices · Library · Tasks

- **Devices:** read each instrument, name it and assign its own downloaded firmware.
- **Library:** search multiple sources, keep favorites and use verified local packages offline.
- **Tasks:** review one plan, install sequentially and keep individual results. Stop after the current instrument without interrupting its write.

<!-- end-quick-start -->

## Returning after a restart

Multiple instruments require inline pairing of the unique returning unit. A lost neighbor, ambiguous return or hub reset blocks further writing. USB addresses are not physical socket numbers, and automatic multi-device matching is disabled pending hardware tests. Interrupted writes never resume automatically.

Use data cables and stable power; a powered hub is recommended. The app cannot certify power quality. A port to iOS is planned for the future. There is no iOS release or announced release date.

## For developers

Building firmware for the M-VAVE FM-1? Submit your project to the Awesome FM-1 community catalog or share your own source directly with selected users.

To join Awesome FM-1, fork the repository, add a short project proposal and open a pull request. For private distribution, publish `.fwsc` files as GitHub Release assets and add the repository in **Settings → Firmware sources** using your own access token. Each recipient needs their own repository access and token.

[Submit a project to Awesome FM-1](https://github.com/ekim-pl/awesome-fm1#contributing) · [Developer guide](developers.md)

## Documentation

- [Several instruments through a hub](../docs/user-guide.md#multiple-fm1-devices-on-a-hub)
- [Build and tests](../docs/user-guide.md#building-and-testing)
- [Architecture and platform boundaries](../MIGRATION.md)
- [Release notes and APKs](https://github.com/ekim-pl/android-fm1-flasher/releases)
- [Publication status and workflow limitations](../publication/README.txt)
- [Building this website](pages.md)

## Privacy and open source

No account or advertising. The F-Droid distribution has no analytics SDK; Google Play builds collect usage statistics by default; you can turn them off in Settings → Usage statistics. The library, instrument names, observed serials and task history remain local. External catalog/download services receive connection metadata.

[Privacy policy](../PRIVACY_POLICY.md) · [MIT license](../LICENSE.md) · [CommonMark license](../third_party/commonmark-LICENSE.txt)

Contact: [ekim.pl@gmail.com](mailto:ekim.pl@gmail.com).

## Latest video

<iframe src="https://www.youtube-nocookie.com/embed/VHEe8KECsPo" title="Latest video" loading="lazy" allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share" allowfullscreen style="width: 100%; max-width: 720px; aspect-ratio: 16 / 9; border: 0;"></iframe>

## Google Play

Coming soon to Google Play! I'm looking for beta testers — [get in touch](mailto:ekim.pl@gmail.com) if you'd like to join.

## F-Droid

[![Get it on F-Droid](https://img.shields.io/badge/Get%20it%20on-F--Droid-1976D2?style=for-the-badge&logo=fdroid&logoColor=white)](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/)
![Google Play — coming soon](https://img.shields.io/badge/Google%20Play-Coming%20soon-777777?style=for-the-badge&logo=googleplay&logoColor=cccccc)

Add the [project repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) to an F-Droid client to install and update FM-1 Flasher. APKs are also available in [GitHub releases](https://github.com/ekim-pl/android-fm1-flasher/releases). This repository is separate from the official F-Droid catalog; switching distributions requires compatible signing certificates.
