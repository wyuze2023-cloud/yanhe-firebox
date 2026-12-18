# 烟火造梦师 · 1.3

![烟火造梦师 · 把你的梦，放上夜空](release-assets/competition/landscape.jpg)

[历史版 RC4 下载（旧名称）](https://github.com/wyuze2023-cloud/yanhe-firebox/releases/download/v1.1.0-rc4/yanhe-1.1-rc4-arm64.apk) · [版本与校验文件](https://github.com/wyuze2023-cloud/yanhe-firebox/releases/tag/v1.1.0-rc4) · [一图看懂玩法](release-assets/competition/intro.jpg) · [比赛美术](release-assets/competition/)

《烟火造梦师》是面向 PICO Space Pro 的空间烟花观赏应用。挑一场精选节目或说出心里的画面，让烟花在桌上的透明盒里预演，再把它带入夜空。

## 安装和本地 AI 编排

1. 从 PICO Vibe Lab 安装 1.3 应用即可使用精选节目与本机 AI 编排，无需另行下载模型。应用为 ARM64、Android API 35 及以上的 PICO 空间应用，安装包约 1.28 GB。
2. 安装包直接内置压缩的 R3 模型。首次在原生 ARM64 头显打开首页，会在后台离线解压并校验，安装应用后另需约 1.3 GB 可用空间。期间可以先看精选节目，取消后可点「启用 AI 编排」重新解压。已有完整 R3 模型会沿用。模拟器 x86 环境仅显示精选节目。
3. 用键盘听写或输入「海上日出，最后三发金色齐射」，点「AI 编排并预演」。模型只做本机节目编排，系统听写的联网需求由头显决定。无需配置云端 API Key。

## 体验路径

首次打开时，首页会按模型安装状态介绍听写编排或精选节目。点「试填示例」只填写空白输入框，点「AI 编排并预演」才开始本机推理。首页可点「跳过引导」，之后用「空间指引」重新开启。升级时保留原有跳过记录。

- 在主窗选精选节目或填入一句话，提示随输入、编排、微调和草稿状态变化。
- 预演时在花开的一刻点「暂停节目」，侧身观察火星纵深。盒顶提示会显示如何继续播放、恢复外壳或放映主窗里的最新节目。
- 沉浸放映时，控制栏的四条提示分别介绍夜空、指尖、节目切换和桌面放置。可以翻页或收起，自动精简后点「展开」继续阅读。

1. 首页可直接选择《星河入室》《潮生万象》等五场节目。《潮生万象》共 84 秒、16 轮、32 发，包含扇形齐射、左右追逐和三发收尾。
2. 在「微调」中选暖金、冰蓝、锶红、钡绿、铜蓝、钠黄、钙橙、紫罗兰或银白，也可交换左右或调整收尾。精选和本地生成结果先作为草稿预演。「另存节目」写入节目库，「回到原节目」放弃草稿。进程退出时未保存的草稿会丢失。
3. 「桌上预演」打开主窗右侧的亚克力体积窗。播放使用启动时的快照。若主窗已修改节目，体积窗会提示「放映最新节目」。
4. 「沉浸放映」从头播放所选节目。控制栏自动精简后，点「展开」即可选择「现实房间」「荒原银河」或「无灯草原」。切换保留播放进度和暂停状态。两片夜空会随爆炸映亮，房间模式只显示虚拟场地和烟雾的光效。
5. 允许手部追踪后，选择一种指尖效果，先松开选中时的手势，再捏合发射、松开停止。面板会显示追踪状态。真实桌面放置另需空间数据权限和可识别的水平桌面。点「返回首页」退出放映。
6. 「我的节目」管理多组本地存档。逐发调整支持 1–60 发、最长 180 秒、每轮最多 3 发，同轮位置各不相同。

正式放映与桌上整场预演共用三个主发射口和两个低空副口。RC10 将五口间距增加 25%，沉浸场地完全展开时相邻两口相距约 1.31 米，最左至最右共 5.25 米。界面封面和面板切换加快，节目发射与爆开时序不变。单发轮次里，喷泉与主口同发，三拍罗马烛左右交替，药柱在主花爆开时接力。追逐时副口穿插在相邻主口之间，三发齐射时五口镜像同步。副口自然熄灭，不额外爆炸，也不占节目发数。单发预览仍可独立观察主花型。

副口各有独立空间声源，喷泉用细碎的火星声，罗马烛每拍一次短促的出膛声，药柱用短喷气声。三种音效共七段原创单声道素材，主烟花爆开时副口自动降低音量。执行 `python tools/generate_firework_audio.py --program-only` 可重新合成节目音效并保留手持音频。依赖见 `tools/requirements-audio.txt`。

正式放映完全展开时，发射场地距默认观赏位置 10 米，平排爆点约高 7.27 米。相对 RC8，副口喷射高度增加约 36%，主花半径和发射台离地高度不变。两侧火星自由扩散，爱心和圆环整体朝向默认观赏位置。真实桌面锚定和亚克力盒沿用原有距离。

造型参考 [美国烟火协会的术语表](https://www.americanpyro.com/glossary-of-pyrotechnic-terms)，配色参考 [Compound Interest 的烟花颜色介绍](https://www.compoundchem.com/2013/12/30/the-chemistry-of-fireworks/)。颜色按加色渲染下的可辨度调整，为屏幕近似色。旧节目可直接读取，使用新增配色保存后请用 RC7 或更新版本打开。

## 构建

Windows 环境使用 JDK 17、Android SDK 35 和 Gradle Wrapper。PICO Spatial SDK 固定为 6.2.8，最低 Android API 35，目标 ABI 为 arm64-v8a。将 Android SDK 路径写入本机 local.properties 的 sdk.dir，或使用 ANDROID_HOME。若还设置了 ANDROID_SDK_ROOT，两者应指向同一目录。

```powershell
./gradlew.bat -PsideBySideDebug=true assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
```

输出为 `app/build/outputs/apk/debug/app-debug.apk`。调试包 `app.yanhe.fireworks.debug` 可与商店包 `app.yanhe.fireworks` 并存。常规构建可直接使用精选节目、微调、预演、放映和节目库。三项模型回放测试需要本机实验数据，未配置时自动跳过。

### 内置模型与本地推理运行库

安装包直接内置本机 AI 编排模型与 ARM64 CPU 推理库，用户安装后无需联网下载模型。首次在头显打开首页时，应用会在后台把压缩模型解压到应用外部文件目录并做 SHA-256 校验，需预留约 1.3 GB 可用空间；可在首页取消后重新点击“启用 AI 编排”。

`app/src/main/jniLibs/arm64-v8a/` 随仓库保存 15 个预编译 ARM64 原生库，许可文件位于 `app/src/main/assets/licenses/`。模型权重与压缩包仍不进入 Git：`prepareOfflineDirector` Gradle 任务会在构建时读取 `.pico/qwen2b/yanhe-r3.zip`（本地已准备时），否则并行下载 [RC4 公开分段](https://github.com/wyuze2023-cloud/yanhe-firebox/releases/tag/v1.1.0-rc4) 的 18 个分片并拼装，校验 SHA-256 为 `1396280961966da6d67f7b7411fe9ee2c929290a02c8fb5816304efdb9bfcddf` 后以未二次压缩形式写入 APK。构建时先尝试 `gh-proxy.com` 等公共 GitHub 下载镜像前缀，镜像失败或速度过低时回退 GitHub 官方地址，所有来源最终按同一 SHA-256 校验。分片缓存位于 `app/build/offlineModelParts/`，中断后可续传或用 `-PforceOfflineModelDownload=true` 强制走下载流程。模型来源、许可与权重校验值见 [R3 说明](distribution/model/README.md)。

~~~powershell
./gradlew.bat -PsideBySideDebug=true assembleRelease testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
~~~

Release 包输出为 `app/build/outputs/apk/release/app-release-unsigned.apk`，由商店平台统一签名。本地侧载调试可使用：

~~~powershell
./gradlew.bat -PsideBySideDebug=true assemblePreview
~~~

预览包输出为 `app/build/outputs/apk/preview/app-preview.apk`，之前带 `-PdirectorRuntime=cpu` 的构建方式已合并为默认构建流程。preview 使用 release 配置、关闭可调试标记、使用本机测试证书签名并保留 `.debug` 包名；不同电脑的默认测试证书不同，正式商店包需由平台签名。调试时可使用 assembleDebug，同样会下载/打包模型。

## 模拟器验证

先用 `pico-cli emulator status --format json` 确认运行状态。需要时用 `pico-cli emulator start --avd Pico_Emulator_6_2 --format json` 启动已安装的 AVD。确认设备 ID 和启动状态后执行以下命令，示例仅针对 emulator-5554。

```powershell
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device emulator-5554 --replace
pico-cli app launch app.yanhe.fireworks.debug --device emulator-5554
```

RC8 在 PICO Emulator 6.2.1 完整播放《星河入室》和《潮生万象》，共 40 发主烟花、22 轮副烟花。《星河入室》第 6 秒可看左右错拍，第 11 秒主花爆开时药柱接力，第 26 秒五口同步。《潮生万象》第 19、31 秒可对照两个方向的追逐，第 49 秒可观察蓝环与红心。Space Pro 的双眼视觉和真实房间遮挡仍待复测。

RC7 在 PICO Emulator 6.2.1 实播《星河入室》30 秒，记录 6 轮副喷射和 8 发主烟花。第 1、6、11 秒分别展示短喷泉、三拍罗马烛和药柱，第 26 秒以锶红心形和两翼钠黄垂柳收尾。双眼边缘、亮度及空间纵深仍需在头显验证。

RC6 在 PICO Emulator 6.2.1 上验证了首页直达放映和「桌上预演 → 沉浸放映 → 返回首页」。用《潮生万象》从荒原银河切到现实房间，第 51 秒暂停，切换无灯草原后仍停在第 51 秒。继续播放后共发射 32 发，在第 84 秒结束。模拟器采用预设房间背景。

Space Pro 复测时，先检查首次授权后的捏合、左右手切换、遮挡和后台恢复，再检查真实房间透视、桌面锚定、双眼边缘与空间听感。夜空中观察单发和齐射时的地形反光，爆开后应逐渐退回原来的暗度。

## 素材

夜空来自 Greg Zaal 在 Poly Haven 发布的两幅 CC0 全景，暗调版本的来源和校验值见 [夜空清单](app/src/main/assets/night/manifest.csv)。烟雾和主烟火音频生成工具位于 [tools](tools/)。

## 许可与验证范围

项目采用 [Apache License 2.0](LICENSE)。本地编排使用经项目微调和量化的 Qwen3.5-2B，遵循附带的 Apache License 2.0。llama.cpp 的 MIT 许可随启用推理运行库的 APK 提供。程序化绘制的宣传画与模拟器截图见 [比赛美术说明](release-assets/competition/README.md)。

RC9 在 Space Pro 上完成内置模型解压与 SHA-256 校验。使用 ARM64 CPU 运行库输入「海上日出，最后三发金色齐射」，得到 17 秒节目。唤醒状态下，桌上预演和沉浸放映日志均记录 6 发主花、4 轮副花，第 13 秒为金色三发齐射。该测试使用文本输入，未覆盖系统听写。休眠期间出现过漏发，双眼观感与听感仍需佩戴验收。
