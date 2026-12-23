USB ROM protocol, board detection, format validation, sector maps and planning
adapted from https://github.com/jvitkauskas/m-flasher (MIT, Copyright (c)
2026 Julius Vitkauskas, see m-flasher-LICENSE.txt). Original references
620c0f4c582d4864e1ae23e6fc4560c64441b138 and v0.12.1
8fbece7348d758ac284325eed455781675ac95ff. Current reference
500cb94c390ab5b25d9b34151f4c15ae8d3dc5a0 (src/jl.rs, usb.rs, boards.rs,
formats.rs, sectormap.rs and ops.rs). The restart routine in jl.rs comes
from pi32v2-isa tools/hwtest/app/reset.S (MIT-0).

Firmware identification, the firmware.tsv test cases, FWSC marker handling
and interrupted backup detection also draw on M-Flasher v0.13.0
(018e3de02f7395f576a5b49f183102e045d09535, src/firmware.rs, src/formats.rs,
src/ops.rs and web/test/firmware.tsv, same MIT license).

Unmodified binaries from https://github.com/jvitkauskas/m-bootloader v3.1
(f71b87f2ff37ac857344f54b6c887e8ac5827985, same author and MIT license).
The two boot images and both RAM loader 1.5 slots match M-Flasher data/
at the current reference. SHA-256 sums follow.

```
9e6dd8b83c0f258e1533bea9a39bf1226a6ff4315bb4b4c730df89f6e3a33393  fm1-uboot-3.1.boot
01ff8ec6694b6bff565d228bc69b6e4c215e4838e49c757d8f9ed04f17637bb7  smk37-uboot-3.1.boot
38736890c513fd7dc53cc99b274b700af07a571c996174c1188c1e670e9c87ef  mflr-loader-a.bin
6f2c31d1376c606a686b9eb1a75b912be342376690ca7a5c5e9cdc0867ea1ae8  mflr-loader-b.bin
```

Limited V15 recovery also draws on Quixotic7/MvaveFM1Unbricker (MIT).
https://github.com/Quixotic7/MvaveFM1Unbricker/blob/main/fm1_unbrick.py

fm1-uboot-2.4.boot is unmodified fm1-uboot.boot from m-bootloader v2.4
(2.4-395e6cc), MIT, Copyright (c) 2026 Julius Vitkauskas.
SHA-256: 677ae52a11721b1811b2688b45f6f0cfae51882810e0a4f4b409da08ce5b49e4

fm1-uboot-3.0.boot is unmodified fm1-uboot.boot from m-bootloader v3.0
(3.0-cd3eecf), MIT, Copyright (c) 2026 Julius Vitkauskas.
SHA-256: ea52dcec2658904c26fb3c9204dfa9437f094fbce341e0184af583954151e02d
Verified against the release SHA256SUMS.
smk37-uboot-3.0.boot is the unmodified SMK-37 build from the same release,
verified against its SHA256SUMS:
29e4df85df53bb8dc9b9e85e245cd1cda7a83e87604ec7de3d3c4ae4d8ed44d8.

MIDI read extensions and the READ_KEY reference vector follow
m-bootloader docs/SPEC.md at 3ac7651a019fa44daba061b05654278496477b64.
