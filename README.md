# 烟火造梦师 · 1.1 RC6

![烟火造梦师 · 把你的梦，放上夜空](release-assets/competition/landscape.jpg)

[历史版 RC4 下载（旧名称）](https://github.com/wyuze2023-cloud/yanhe-firebox/releases/download/v1.1.0-rc4/yanhe-1.1-rc4-arm64.apk) · [版本与校验文件](https://github.com/wyuze2023-cloud/yanhe-firebox/releases/tag/v1.1.0-rc4) · [比赛美术](release-assets/competition/)

《烟火造梦师》是面向 PICO Space Pro 的空间烟花观赏应用。挑一场精选节目或说出心里的画面，让烟花在桌上的透明盒里预演，再把它带入夜空。

## 安装和本地 AI 编排

1. 安装下方构建的 RC6 预览 APK 即可使用精选节目。此包为 ARM64、Android API 35 及以上的 PICO 空间应用，与商店版分开安装，沿用调试包的应用 ID 和本机测试签名。若已安装同签名的调试包，会原位更新。请保留自己的节目存档。
2. 支持原生 ARM64 推理的设备首次点击「安装 AI 编排」，应用从 GitHub 分段下载约 1.15 GB，自动解压并验证模型。请预留 2.5 GB 空间。可以暂停，重试会复用完整分段。安装后本机保留约 1.20 GB 权重，自动下载的临时压缩包会删除。模拟器 x86 环境仅显示精选节目。
3. 用键盘听写或输入「海上日出，最后三发金色齐射」，点「AI 编排并预演」。模型只做本机节目编排，系统听写的联网需求由头显决定。无需配置云端 API Key。

头显无法连接 GitHub 时，可在电脑下载同一版本的 18 个模型分段到一个空目录，按文件名从 .001 到 .018 依次合并。将合并后的 yanhe-r3.zip 复制到头显的 `/sdcard/Android/data/app.yanhe.fireworks.debug/files/`，再点「安装 AI 编排」。应用会优先使用这个本地包，成功后可自行移走。合并示例在该目录执行。

~~~powershell
python -c "from pathlib import Path; import shutil; out=open('yanhe-r3.zip','xb'); [shutil.copyfileobj(Path(f'yanhe-r3.zip.{i:03}').open('rb'),out) for i in range(1,19)]; out.close()"
~~~

ZIP 的 SHA-256 为 `1396280961966da6d67f7b7411fe9ee2c929290a02c8fb5816304efdb9bfcddf`。分段清单见 [parts.txt](app/src/main/assets/director/parts.txt)，模型来源、许可与权重校验值见 [R3 说明](distribution/model/README.md)。

## 体验路径

首次打开时，首页会按模型安装状态介绍听写编排或精选节目。点「试填示例」只填写空白输入框，点「AI 编排并预演」才开始本机推理。亚克力盒上方和夜空控制栏各有一次操作提示，顺序不限。首页可点「跳过引导」，之后用「空间指引」重新开启。

1. 首页可直接选择《星河入室》《潮生万象》等五场节目。《潮生万象》共 84 秒、16 轮、32 发，包含扇形齐射、左右追逐和三发收尾。
2. 可在「微调」中改色、交换左右或调整收尾。精选和本地生成结果先作为草稿预演。「另存节目」写入节目库，「回到原节目」放弃草稿。进程退出时未保存的草稿会丢失。
3. 「桌上预演」打开主窗右侧的亚克力体积窗。播放使用启动时的快照。若主窗已修改节目，体积窗会提示「放映最新节目」。
4. 「沉浸放映」从头播放所选节目。控制栏自动精简后，点「展开」即可选择「现实房间」「荒原银河」或「无灯草原」。切换保留播放进度和暂停状态。两片夜空会随爆炸映亮，房间模式只显示虚拟场地和烟雾的光效。
5. 允许手部追踪后，选择一种指尖效果，先松开选中时的手势，再捏合发射、松开停止。面板会显示追踪状态。真实桌面放置另需空间数据权限和可识别的水平桌面。点「返回首页」退出放映。
6. 「我的节目」管理多组本地存档。逐发调整支持 1–60 发、最长 180 秒、每轮最多 3 发，同轮位置各不相同。

## 构建

Windows 环境使用 JDK 17、Android SDK 35 和 Gradle Wrapper。PICO Spatial SDK 固定为 6.2.8，最低 Android API 35，目标 ABI 为 arm64-v8a。将 Android SDK 路径写入本机 local.properties 的 sdk.dir，或使用 ANDROID_HOME。若还设置了 ANDROID_SDK_ROOT，两者应指向同一目录。

```powershell
./gradlew.bat -PsideBySideDebug=true assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
```

输出为 `app/build/outputs/apk/debug/app-debug.apk`。调试包 `app.yanhe.fireworks.debug` 可与商店包 `app.yanhe.fireworks` 并存。常规构建可直接使用精选节目、微调、预演、放映和节目库。三项模型回放测试需要本机实验数据，未配置时自动跳过。

### 构建含本地推理运行库的预览包

用 Python 3.11 或以上运行准备脚本，下载并核对固定版本的 llama.cpp Android 运行库。

~~~powershell
python tools/prepare_director.py
./gradlew.bat -PsideBySideDebug=true -PdirectorRuntime=htp assemblePreview
~~~

输出为 `app/build/outputs/apk/preview/app-preview.apk`。preview 使用 release 配置、关闭可调试标记，使用本机测试证书签名，保留 .debug 包名。不同电脑的默认测试证书不同。正式商店包需独立签名。调试时可使用 assembleDebug 和相同的 Gradle 属性。推理默认使用 CPU，HTP 仅在调试版提供试验开关。

GGUF 权重不进入 Git 或 APK。训练工具见 [tools/director_training](tools/director_training/)，已有对应 R3 权重时可运行 python tools/package_director.py 校验并复现压缩分段。

## 模拟器验证

先用 `pico-cli emulator status --format json` 确认运行状态。需要时用 `pico-cli emulator start --avd Pico_Emulator_6_2 --format json` 启动已安装的 AVD。确认设备 ID 和启动状态后执行以下命令，示例仅针对 emulator-5554。

```powershell
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device emulator-5554 --replace
pico-cli app launch app.yanhe.fireworks.debug --device emulator-5554
```

RC6 在 PICO Emulator 6.2.1 上验证了首页直达放映和「桌上预演 → 沉浸放映 → 返回首页」。用《潮生万象》从荒原银河切到现实房间，第 51 秒暂停，切换无灯草原后仍停在第 51 秒。继续播放后共发射 32 发，在第 84 秒结束。模拟器采用预设房间背景。

Space Pro 复测时，先检查首次授权后的捏合、左右手切换、遮挡和后台恢复，再检查真实房间透视、桌面锚定、双眼边缘与空间听感。夜空中观察单发和齐射时的地形反光，爆开后应逐渐退回原来的暗度。

## 素材

夜空来自 Greg Zaal 在 Poly Haven 发布的两幅 CC0 全景，暗调版本的来源和校验值见 [夜空清单](app/src/main/assets/night/manifest.csv)。烟雾和主烟火音频生成工具位于 [tools](tools/)。

## 许可与验证范围

项目采用 [Apache License 2.0](LICENSE)。本地编排使用经项目微调和量化的 Qwen3.5-2B，遵循附带的 Apache License 2.0。llama.cpp 的 MIT 许可随启用推理运行库的 APK 提供。程序化绘制的宣传画与模拟器截图见 [比赛美术说明](release-assets/competition/README.md)。

RC4 在 PICO Emulator 6.2.1 上完成启用推理运行库的安装、启动、存储和完整本地压缩包解压测试。Space Pro 的实际听写、端侧推理、手势、听感和性能仍需真机验收。
