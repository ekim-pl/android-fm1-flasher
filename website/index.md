<span id="fm-1-flasher-for-android"></span>
<span id="fm-1-flasher-for-android-and-iphone"></span>

[Stable · 0.30.0](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.30.0){.release #0300-stable}

# Update your<span translate="no" class="notranslate"> FM-1 </span>over USB MIDI

Choose firmware for each M-VAVE FM-1, save a copy offline and follow the update from your phone.

[Download Android APK](https://github.com/ekim-pl/android-fm1-flasher/releases/download/v0.30.0/fm1-flasher-v0.30.0-fdroid.apk){.button} [iPhone setup →](../docs/ios/iphone.md){.secondary}
{: .actions}

Android 14+ · [F-Droid repository](https://ekim-pl.github.io/android-fm1-flasher/fdroid/repo/) · [Checksums](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.30.0)
{: .meta}

<!-- end-hero -->

<div class="start" markdown="1">

## Getting started

<span id="devices-library-tasks"></span>

1. **Save a package**<br>
   Open **Library** to download firmware or import a local `.fwsc` file. Back up your instrument data before updating.
2. **Check the instrument**<br>
   Connect a USB data cable, open **Devices** and tap **Read instrument**. Match the package to the model and flash memory.
3. **Review and install**<br>
   Add the package to your plan. Check the version and checksum in **Tasks**. Keep power and USB connected through verification.

[Full installation guide →](../docs/user-guide.md#getting-started) · [Troubleshoot USB access](../docs/faq.md) · [Watch the demos](#latest-video)

</div>

<section class="feature" markdown="1">
<div markdown="1">

## Play two parameters with one finger

On Android, enable **Experimental features** and open **Devices → Touch panel → X/Y · MIDI CC**. Assign a control to each axis and move your finger across the grid.

[Set up the X/Y controller →](../docs/user-guide.md#xy-midi-controller)

</div>

[![X/Y pad sending Cutoff and Resonance on MIDI channel 1](../assets/xy/controller.png)](../docs/user-guide.md#xy-midi-controller)

</section>

<div class="topics" markdown="1">
<section markdown="1">

## Connect several instruments

Use a powered USB hub to update one instrument at a time. For live playback, the experimental Android MIDI Hub sends a shared clock to up to three USB or Bluetooth LE outputs.

[Plan a group update](../docs/user-guide.md#multiple-instruments-on-a-hub) · [Set up MIDI Hub](../docs/user-guide.md#midi-hub-experimental-android-14)

### Returning after a restart

Confirm which instrument returned before continuing. If another unit disappears or the hub resets, stop and check the connections. Interrupted writes never resume automatically.

</section>
<section markdown="1">

## Explore more tools

[Organize DX7 banks](../docs/dx7-banks.md) to search voices offline, edit copies and export sets. Check [hardware test results](../docs/verification.md) before trying experimental transfers.

### iPhone

The experimental iOS 15+ build requires [local signing](../docs/ios/iphone.md). Keep the app open during transfers. The USB touch panel, ROM recovery and [SMK-37 Pro and Elite installation](../docs/user-guide.md#experimental-smk-37-pro-and-elite) require Android.

</section>
<section markdown="1">

## For developers

[Publish a firmware source](developers.md), share a private release or [submit a project to Awesome FM-1](https://github.com/ekim-pl/awesome-fm1#contributing).

### Documentation

[Build and test the app](../docs/user-guide.md#building-and-testing) · [Compare release channels](distribution.md) · [Build this website](pages.md)

</section>
<section markdown="1">

## Privacy and open source

The stable F-Droid build and unsigned IPA contain no analytics SDK. Your library, instrument names and task history stay on your device.

[Privacy policy](../PRIVACY_POLICY.md) · [MIT license](../LICENSE.md) · [Acknowledgements](../about/README.md#acknowledgements) · [Contact Ekim](mailto:ekim.pl@gmail.com)

</section>
</div>

<span id="google-play"></span>
<span id="f-droid"></span>

[Compare Android downloads and Google Play availability →](distribution.md)

<section class="videos" markdown="1" aria-labelledby="latest-video">

## FM-1 Flasher videos {#latest-video}

<div class="video-grid">
  <figure>
    <iframe src="https://www.youtube-nocookie.com/embed/BNluoral0fU" title="Explore 17 firmware builds" loading="lazy" allow="encrypted-media; picture-in-picture; web-share" allowfullscreen></iframe>
    <figcaption><a href="https://www.youtube.com/watch?v=BNluoral0fU">Explore 17 firmware builds</a> <span translate="no">2:01</span></figcaption>
  </figure>
  <figure>
    <iframe src="https://www.youtube-nocookie.com/embed/VHEe8KECsPo" title="Back up and flash your FM-1" loading="lazy" allow="encrypted-media; picture-in-picture; web-share" allowfullscreen></iframe>
    <figcaption><a href="https://www.youtube.com/watch?v=VHEe8KECsPo">Back up and flash your FM-1</a> <span translate="no">0:46</span></figcaption>
  </figure>
  <figure>
    <iframe src="https://www.youtube-nocookie.com/embed/UsjvYn6Yjjo" title="Top 10 FM-1 firmwares on Android" loading="lazy" allow="encrypted-media; picture-in-picture; web-share" allowfullscreen></iframe>
    <figcaption><a href="https://www.youtube.com/watch?v=UsjvYn6Yjjo">Top 10 FM-1 firmwares on Android</a> <span translate="no">2:20</span></figcaption>
  </figure>
  <figure>
    <iframe src="https://www.youtube-nocookie.com/embed/0mCsxZayMhk" title="Meet ChoralRoot, SHRUB and SLOOP" loading="lazy" allow="encrypted-media; picture-in-picture; web-share" allowfullscreen></iframe>
    <figcaption><a href="https://www.youtube.com/watch?v=0mCsxZayMhk">Meet ChoralRoot, SHRUB and SLOOP</a> <span translate="no">0:31</span></figcaption>
  </figure>
</div>

**Installation Shorts** · [ChoralRoot](https://www.youtube.com/shorts/As2ouS9CZiI) · [SHRUB](https://www.youtube.com/shorts/z9VDK7fnq0I) · [SLOOP](https://www.youtube.com/shorts/1gBzKoBhB_Q)

[More from Ekim on YouTube →](https://www.youtube.com/@ekim-pl/videos)

</section>
