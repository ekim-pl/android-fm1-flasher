# FM-1 Flasher

独立的 **M-VAVE FM-1** 固件管理器。需要 Android 14 或更高版本、USB Host/OTG、MIDI、数据线和稳定电源。建议使用独立供电的集线器。

在**固件库**中下载固件，或选择**导入 FWSC 文件…**打开本地文件。Android 会检查文件内容，并保存一份可离线安装的副本。SMK-37 Pro 和 Elite 仅支持导入与型号匹配的官方 V016 和 OPEN V01 固件包。

点按 Ekim 标志可打开[发布者网站](https://ekim-pl.github.io/)。在 **DX7 音色库**中可以整理和编辑音色，并保存 A–D 音色库组合。

## 安装固件

1. 在[固件库](app://library)中下载兼容的软件包，检查来源及其与设备内存类型的兼容性。
2. 连接并在[设备](app://devices)中读取每台乐器。确认实物身份，选择内存类型和软件包，然后加入计划。
3. 在[任务](app://tasks)中检查名称、版本和哈希值，然后启动计划。每次只向一台乐器写入固件。

验证完成前请保持电源和 USB 连接。固件可能更改设置；更新不会自动备份。选择“完成当前设备后停止”会完成当前操作并保留其余队列。操作中断后，当前任务的结果为未确认，不会自动继续。

## 多台乐器

在 **设备 → 详情 → 乐器颜色** 中选择六种颜色之一，也适用于已断开的已保存设备。颜色标记用于列表、任务及进度条。选择颜色会记住设备，重启和手动配对后仍保留。历史任务保持加入队列时的颜色。应用忙碌或设备有排队/运行任务时不可编辑。颜色不能证明硬件身份。

计划中的重启后，在任务卡片上配对返回的乐器。其他连接必须保持连续。设备无法区分或连接丢失时，后续写入会停止。名称和 USB 地址不能证明实物身份。成功结果只验证返回后的固件身份，并非完整的闪存回读。

## 来源和工具

默认启用 Awesome FM-1、Awesome M-VAVE、Awesome The Firmware Hub 和 Awesome Mutant。可在[设置 → 固件来源](app://settings/sources)中配置其他来源。离线模式使用已保存的软件包，无法发现新的撤回信息。哈希值本身不能证明发布者身份。可选的来源凭据在设备上加密保存。

启用 [Mutant Cloud](https://mutant.cloud/) 后，应用直接从该网站获取目录。上下移动来源可调整优先级。每个固件包只显示一次，默认采用第一个符合筛选条件的来源。可在详情中选择其他来源。应用会筛选和合并 [Awesome FM-1 贡献者](https://github.com/ekim-pl/awesome-fm1) 的原创目录元数据和 [The Firmware Hub](https://thefirmwarehub.com/) 的固件列表，两者均采用 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 许可。

启用**设置 → 实验功能**可使用闪存诊断、扇区图、完整备份、备份导入和 MIDI 日志。ROM 操作要求仅连接一台处于下载模式的受支持设备。MBOOT 诊断和备份要求选择运行受支持引导程序的 MIDI 设备。

打开**设备 → 乐器工具**，选择**安装固件**、**备份**、**恢复备份**或**引导程序**。从手机或固件库选择 FWSC，核对主板、哈希、扇区变化与资源警告。写入前应用会在私有存储中保存并验证完整备份。确认一次后保持供电。可导出 ZIP 或 Linux BIN + JSON。分别检查闪存验证结果与 MIDI 端口是否重新出现，再测试声音。

普通 ROM 固件安装会保留当前引导程序。完整恢复默认包含备份中的引导程序，也可选择保留当前版本。请核对 UID 和出厂数据变更。引导程序选项包括对应主板的 3.1 版本、自定义 .boot 和兼容 FWSC 中的原厂引导程序。写入失败可能需要硬件维修，实机验收仍待完成。

在**设置 → 固件来源 → 详情 → 来源颜色**中，为每个来源选择八种颜色之一或“自动”。来源名称旁的圆点标记固件库、已下载固件包及详情中的固件。颜色保存在本设备，可离线更改。

## 隐私和许可

应用无需账户且无广告。F-Droid 稳定版不包含分析 SDK。Android Nightly 使用 Firebase 测试项目。Nightly 和 Google Play 版本默认从首次联网启动起收集使用统计。您可随时在“设置 → 使用统计”中关闭。固件库、设备名称和任务历史保存在本地。目录和下载服务器会收到连接元数据。参阅[隐私政策](../PRIVACY_POLICY.md)和 [MIT 许可证](../LICENSE.md)；固件和第三方组件遵循各自的许可。

可选分析 SDK 条款：[Firebase 声明](../third_party/firebase-analytics-NOTICE.md)。

发布者：[Ekim](https://ekim-pl.github.io/) · [联系](mailto:ekim.pl@gmail.com) · [第三方许可证](../third_party/README.md)。免费且开源。

[Android (Apache 2.0)](../third_party/Apache-2.0.txt) · [m-flasher (MIT)](../third_party/m-flasher-LICENSE.txt)

## 致谢

感谢 **Julius Vitkauskas** 开发的 [M-Flasher](https://github.com/jvitkauskas/m-flasher) 和 [m-bootloader](https://github.com/jvitkauskas/m-bootloader)。这些项目的开放源代码、协议文档及加载程序为本应用的闪存诊断、引导程序管理和恢复工具提供了基础。移植代码和内置二进制保留 MIT 署名；参阅[组件声明](../third_party/m-flasher-NOTICE.md)与[许可证](../third_party/m-flasher-LICENSE.txt)。

感谢 [Quixotic7](https://github.com/Quixotic7/MvaveFM1Unbricker) 提供 FM-1 V15 恢复参考，感谢 [KingParamount](https://github.com/KingParamount/fm1-factory-presets) 恢复出厂 DX7 音色库。[CC0 声明](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md)仅涵盖恢复工作，不包括原始音色参数。

感谢 **Sven (zvenson)** 和 [The Firmware Hub](https://thefirmwarehub.com/) 团队维护固件目录，感谢 **David Konsumer (konsumer)** 和 [Mutant Cloud](https://mutant.cloud/) 团队发布 FM-1 和 SMK-37 固件包目录。

感谢 [M-VAVE](https://open.m-vave.com/) 发布 OPEN 和出厂固件，感谢 [2bbb](https://github.com/2bbb/fm1-firmware-collection) 和 [aroum](https://github.com/aroum/fm1-custom-fw) 整理社区项目，也感谢 [Inter](../third_party/Inter-OFL.txt) 团队提供字体。

感谢 FM-1 和 SMK-37 社区的固件作者、维护者、测试者和音乐人分享版本、记录解决方法并帮助新用户。

## SMK-37 Pro 和 Elite 实验支持

在 Android 上使用 **固件库 → 筛选与排序 → 设备型号**，并核对设备卡片与机身标识。Android 实验性支持官方 V016 ↔ OPEN V01 更新。启动队列前先导出备份，重启后在 **任务** 页面确认是同一台设备。向共用加载程序发送数据之前，应用会检查连接连续性。

OPEN 的 MIDI 备份包含当前工作区、DX7 A–D 音色库和独立采样库。恢复之后，请将工作区保存到项目槽。两个型号均已通过模拟验证，仍待实机验收。

[安装与恢复指南](https://github.com/ekim-pl/android-fm1-flasher/blob/main/docs/user-guide.md#experimental-smk-37-pro-and-elite)
