# USB panel protocol compatibility

Source comparison and synthetic test vectors, 13 December 2026. Times indicate test order, not measured latency. Each variant uses a separate session. See [hardware verification](../verification.md#usb-panel) for the FOMAJAM capture and outstanding checks.

## Sources and detection

- [Big Screen v1](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/BIG_SCREEN.md) and [sender](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/screen_mirror/screen_mirror.c). Rows, columns and colors start with the low bits. The header is FS. An echoed request contains only six bytes. Rows and LEDs do not advertise input support. Select Remote Panel explicitly for an FM-1. After three seconds without a keepalive, the firmware should end streaming and release remote inputs.
- [Big Screen v2](https://github.com/konsumer/foma/blob/885100f027356014b42a1d9c7d9902eb3ac41801/bigscreen/bigscreen.h). The BS protocol uses up to 256 bytes. INFO announces 240 × 240 RGB565. RECT carries runs and a local 64-color palette. New colors start with the high bits. SYNC commits the frame even under load. There are no control commands. Auto tries three requests at one-second intervals before falling back to v1. The stream ends after three seconds of host silence.
- [fm1-base](https://github.com/charlesvestal/fm1-base/blob/f5e3afdd4fe2162fc8ec5f362ecf053d7add8fcc/device/mirror.c). The seven-bit packed SysEx envelope contains 00 59, a command, a little-endian 24-bit length, payload and complementary payload checksum. Request 50 uses 02 to refresh, 01 to keep alive and 00 to stop and release inputs. The four response bytes give the version, state and dimensions minus one. A 988-byte buffer can produce 1,132 bytes. Commands 51 and 52 carry compressed or solid rectangles, modulo-256 sequence numbers and big-endian colors. Gaps trigger refresh. Command 53 includes LED masks and 54 carries acknowledged events. Enable mirroring for versions 2–5. After 300 ms without acknowledgment the sender retries the same number for up to five attempts in total. The firmware stops after six seconds without requests or when disconnected.
- [FRASIL Viewer](https://viewer.frasilsynth.com/) uses fm1-base. Engine 71b41ea9, HTML SHA-256 `2524a97be36ff5d371e5d696bb082e674f89100bac18fbf2daf5e8a010a923ce`. The viewer reuses selected ports or looks for a FRASIL input and prefers a matching output. Both variants advertise FRASIL FM-1 SMK-37 in source. Verify Android port names and numbers on hardware. The app selects one pair on one device and sends no display probes to other ports.

## SMK‑37 Pro and Elite

| Model | FRASIL release | Mapping and fm1-base sources | Physical test |
| --- | --- | --- | --- |
| Pro | 3.4.1 | [labels](https://github.com/styvesgoupil/frasil/blob/dd3cd7d11ce16b1cf345daf6b8d06a9cc7d31697/app/controls.h), [mirror](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/device/mirror.c) | pending |
| Elite | 3.4.1 | [role](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/include/plat.h), [keyboard](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/device/plat_smk37.c) | pending |
| Pro | 3.5 | [labels](https://github.com/styvesgoupil/frasil/blob/caf52c70cf71a96765976b0e668b9f6a3e1fbbc2/app/controls.h), [mirror](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/device/mirror.c) | pending |
| Elite | 3.5 | [role](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/include/plat.h), [keyboard](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/device/plat_smk37.c) | pending |

Both models share the same roles in both releases. IDs below are decimal.

- Buttons 0–15 are FX, SCALE, CHORD, NOTE REPEAT, PARA, GLOBE, PATCH, BT, ARP, SEQ, SEQ PLAY, SEQ REC, OCT−, OCT+, KNOB BANK and FADER BANK. Mirror stores 16 bits, so arrows 16 and 17 are excluded even when acknowledged. The button LED mask covers the first 14.
- K1–K7 use roles 3, 4, 5, 6, 2, 0 and 1. K8 is a separate instrument encoder with no remote rotation role. FM-1 MASTER scales 0–1023 to 0–4096. This route is disabled for SMK.
- Keys 5–31 of 0–36 map to remote keys 0–26 (F3–G5), without velocity control. Other keys, pads, faders and wheels require MIDI mappings. No compatible remote panel has been established for V016 or OPEN V01.

## Test vectors

| Variant | ms | Direction | SysEx in hex | Result |
| --- | ---: | --- | --- | --- |
| v1 | 0 | to device | F0 7D 46 53 01 F7 | full frame |
| v1 | 10 | from device | F0 7D 46 53 01 6F 01 6F 01 01 00 70 03 F7 | red pixel (239,239) |
| v1 | 20 | from device | F0 7D 46 53 05 01 00 00 20 00 02 F7 | keys 0 and 26 and HOME lit |
| v1 Remote | 30 | to device | F0 7D 46 53 07 08 01 F7 | HOME down |
| v1 Remote | 80 | to device | F0 7D 46 53 07 08 00 F7 | HOME up |
| v1 | 1000 | to device | F0 7D 46 53 00 F7 | keepalive |
| v2 | 0 | to device | F0 7D 42 53 00 02 01 F7 | full frame |
| v2 | 10 | from device | F0 7D 42 53 01 02 70 01 70 01 00 F7 | INFO |
| v2 | 20 | from device | F0 7D 42 53 02 20 01 60 01 50 00 10 00 69 5E 73 70 00 F7 | last rectangle |
| v2 | 30 | from device | F0 7D 42 53 03 F7 | frame committed |
| fm1-base | 0 | to device | F0 00 32 41 0A 00 00 00 01 7D 01 F7 | full frame |
| fm1-base | 10 | from device | F0 00 32 41 22 00 00 00 02 01 5E 3F 67 01 F7 | mirror v4 active |
| fm1-base | 20 | from device | F0 00 32 45 42 00 00 40 77 6F 03 04 78 0F 18 3E 00 68 00 F7 | red pixel (239,239) |
| fm1-base | 30 | to device | F0 00 32 51 2A 00 00 40 00 01 0C 04 00 60 1E F7 | HOME on FM‑1 or PATCH on SMK |

The v1 vector was written by hand. The C sender in bigscreen.h generated INFO, the last rectangle and SYNC for a black 240 × 240 buffer ending in F800. The table omits 44 black rectangles. The fm1-base vectors use mrRequest, mrRemote and mrPack7 from the FRASIL client under Node. Its createMirror decoder confirmed the frame. PanelProtocolReplayTest compares the SHA-256 for chunks of 1, 3, 5, 16 and 512 bytes. Pixels are row-major from the top left, RGB565 high byte first. Reference digest `253d658dbe18f3949a603906a849f6d02242854b435df0cd3f653529d7b1e014`.

## References

The implementation uses protocol descriptions and locally generated vectors. [screen_mirror](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/screen_mirror/LICENSE) — MIT, © 2026 Patrick F. Kellogg. [bigscreen.h](https://github.com/konsumer/foma/blob/885100f027356014b42a1d9c7d9902eb3ac41801/bigscreen/bigscreen.h) — MIT, © 2026 David Konsumer. [fm1-base](https://github.com/charlesvestal/fm1-base/blob/f5e3afdd4fe2162fc8ec5f362ecf053d7add8fcc/LICENSING.md) and [FRASIL](https://github.com/styvesgoupil/frasil/blob/caf52c70cf71a96765976b0e668b9f6a3e1fbbc2/LICENSING.md) — MPL‑2.0 with per-file exceptions. Reference files remain external. The app does not link them or include the binary instrument SDK.
