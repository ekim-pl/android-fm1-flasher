# ekiM interface comparison

[Acceptance report](../ekim-ui-verification.md) · [Design plan](../superpowers/plans/2026-12-13-ekim-ui.md)

The right column shows API 34 emulator screenshots from InstallReviewUiTest. The shared Compose interface used a test backend with one identified FM-1, four offers and two local packages. The historical screenshots use Polish, 100% font scaling and a 440 dp screen. Android draws the clock and gesture bar. Names and covers are fixtures. The factory firmware entry uses a placeholder icon.

### Library, dark theme

| Reference | Compose, Android 14 |
|---|---|
| [![Reference dark](../../design/ui-concepts/png/ekim/biblioteka-ciemny.png)](../../design/ui-concepts/png/ekim/biblioteka-ciemny.png) | [![Render dark](biblioteka-ciemny.png)](biblioteka-ciemny.png) |

### Library, light theme

| Reference | Compose, Android 14 |
|---|---|
| [![Reference light](../../design/ui-concepts/png/ekim/biblioteka-jasny.png)](../../design/ui-concepts/png/ekim/biblioteka-jasny.png) | [![Render light](biblioteka-jasny.png)](biblioteka-jasny.png) |

### Installation review, dark theme

| Reference | Compose, Android 14 |
|---|---|
| [![Reference dark](../../design/ui-concepts/png/ekim/instalacja-ciemny.png)](../../design/ui-concepts/png/ekim/instalacja-ciemny.png) | [![Render dark](instalacja-ciemny.png)](instalacja-ciemny.png) |

### Installation review, light theme

| Reference | Compose, Android 14 |
|---|---|
| [![Reference light](../../design/ui-concepts/png/ekim/instalacja-jasny.png)](../../design/ui-concepts/png/ekim/instalacja-jasny.png) | [![Render light](instalacja-jasny.png)](instalacja-jasny.png) |

## Measurement method

Both originals retain their full height. Coordinates were divided by the image width in pixels and multiplied by 440. The reference measures 1320 × 2700 px and the emulator measures 1080 × 2400 px, approximately 440 × 978 dp. Content positions are relative to the top of the instrument card. Navigation is relative to the bottom of the app area. System bars, window height and antialiasing affect pixel comparisons.

| Measurement in dp | Reference | Compose |
|---|---:|---:|
| Instrument card height across screens and themes | 117.0 | 116.9 |
| Top of card to first package in dark Library | 283.6 | 283.2 |
| First package height in dark Library | 79.0 | 79.0 |
| Top of card to lime button on both review screens | 523.0 | 522.7 |

Measurements used continuous panel color at x = 209 dp and button color at x = 60 dp. These samples were within 4 dp. They cover selected distances only. The first comparison led to a smaller list gap, aligned search field, download icon background and adjusted review header and control insets.

## Intentional differences

- The fourth tab uses a keyboard icon. A count badge appears by the title. Narrower side margins and scrolling keep the last item accessible at larger text sizes.
- Inter, the waveform and the logo are local assets. A custom FM-1 illustration replaces the manufacturer photo. Compose shadows depend on the renderer. Card edges are stronger in light mode.
- Inactive hearts and a separate refresh action remain visible. Connection labels omit unconfirmed port numbers.
- Android adds a task to the plan. Single-device mode opens confirmation. Local status means a file exists. Comparing metadata alone does not reread the bytes.

## Android 16 after catalog integration

Additional API 36 captures measure 1080 × 2340 px at 440 dp and 100% text in Polish. Four distinct SHA-256 values keep the four offers separate.

| Screen | Light | Dark |
|---|---|---|
| Library | [PNG](api36/biblioteka-jasny.png) | [PNG](api36/biblioteka-ciemny.png) |
| Installation review | [PNG](api36/instalacja-jasny.png) | [PNG](api36/instalacja-ciemny.png) |

Normalized card height was 116.9 dp across both screens and themes. The first dark Library row measured 79.0 dp. Both review buttons started 522.7 dp from the top of the card. Window height and system bars account for the overall offset from API 34.
