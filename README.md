# 焰盒

《焰盒》是一款基于 PICO Spatial SDK 的空间烟花编排与放映应用。用户可在空间主窗编辑一场多发烟花秀，在体积窗预演选中的烟花与节目，再进入 Mixed Stage 以沉浸视角放映并返回继续编辑。

## 产品体验

- **平面编排窗**：创建和编辑 1–6 发节目，设置发射时间、造型、配色和位置。节目自动保存，可导出文本节目单。
- **主窗烟花预览**：默认播放当前造型与配色的烟花示例，并停留在绽放画面；切换造型或配色后自动更新，点击“发射”可重新播放。
- **体积预演窗**：从主窗打开时默认出现在焦点窗口右侧，在桌面比例场地查看选中烟花或整场节目。主窗编辑器打开时，选中烟花的单发预演会随编辑更新。节目播放按开始时的完整节目快照运行。
- **Mixed Stage**：展开放映场地、播放和暂停节目、使用五种手持烟花并返回编辑。可选开启真实桌面检测，将场地放到识别到的水平桌面上。
- **AI 创作**：支持兼容 OpenAI Chat Completions 的 HTTPS 服务、自定义模型和个人 API Key。通过默认中文提示词生成受限的烟花节目结构，再由本地渲染器呈现。

## 技术与兼容性

- PICO Spatial SDK 6.2.8，Kotlin、Jetpack Compose 和 Android Gradle Plugin
- `applicationId` 为 `app.yanhe.fireworks`
- `minSdk` 为 35，`compileSdk` 和 `targetSdk` 为 35，APK 当前仅打包 `arm64-v8a`
- 竞赛目标为 PICO Space Pro / PICO OS 6
- 截至 2026 年 12 月 6 日，已在 PICO Emulator 6.2.1 上构建、安装和运行验证。Space Pro 实机完整验收尚未完成

## 构建和测试

在 Windows 安装 JDK 17、Android SDK 35 和 PICO Spatial SDK 6.2.8，并从仓库根目录运行 Gradle Wrapper。

```powershell
./gradlew.bat assembleDebug
```

Debug APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。

中文工作目录下运行 JVM 与连接测试时显式设置 GBK 文件编码。

```powershell
./gradlew.bat testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
./gradlew.bat connectedDebugAndroidTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
```

## 模拟器运行

先确认指定 AVD 当前状态，`Pico_Emulator_6_2` 的系统版本为 6.2.1。

```powershell
pico-cli emulator status --adb-device emulator-5554 --format json
```

模拟器未运行时启动该 AVD，然后安装 APK 并打开应用。

```powershell
pico-cli emulator start --avd Pico_Emulator_6_2 --format json -y
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device emulator-5554
pico-cli app launch app.yanhe.fireworks --activity .platform.LaunchActivity --device emulator-5554
```

## 操作流程

1. 在平面编排窗选择一个节目条目，调整发射时间、造型、配色或位置。修改会自动保存。
2. 打开“3D 烟花”体积窗。编辑器打开时，体积窗显示当前选中的节目烟花。使用节目播放控件可预演整场节目。
3. 回到主窗并选择“放映”进入 Mixed Stage。可展开场地、播放节目、暂停或重播。
4. 选择手持烟花后，按界面提示授权手部追踪并进行捏合操作。也可选择“识别桌面并放置”，授权空间数据后查找真实桌面。
5. 选择“返回编辑”结束 Stage，修改仍保留在当前节目中。

## AI 服务配置

打开“AI 创作”面板，填写服务商提供的 HTTPS API Base URL、模型 ID 和 API Key。保存后可输入创作提示词并生成节目。API Key 使用 Android Keystore 加密保存，移除 Key 可在面板中清除。没有有效服务配置时不会发出线上生成请求，仓库测试使用模拟响应。

## 当前验证范围

- 2026 年 12 月 6 日 S31 clean build 与 26 项 JVM 测试通过。新 APK 已安装并启动于 PICO Emulator 6.2.1，运行截图显示主窗烟花预览，证据见 `.pico/evidence/S31-auto-preview-home-final.png` 和 `.pico/evidence/S31-firework-preview-verification.json`
- S32 通过语义控件切换圆环与冰蓝配色，截图确认预览画布同步变化；测试后已恢复球形与暖金，节目仍为已保存的 17 秒五发。证据见 `.pico/evidence/S32-preview-control-verification.json`
- S34 clean build 与 26 项 JVM 测试通过。模拟器空间视角显示主编排窗与体积预演窗分列左右，窗口间不重叠；体积窗显示同步预演提示及 `0 / 17 秒`。APK SHA256 为 `373D07FE334B77B3946FAED938E5B5E1B76727632C7C3D35A3C1029FA8636239`，证据见 `.pico/evidence/S34-window-placement-verification.json`
- 7 项 PICO Emulator 6.2.1 连接测试最近一次在 S28 通过。本轮 UI 预览改动后未重复运行连接测试
- 模拟器验证覆盖程序编辑和存档恢复、AI 模拟服务链路、烟花播放与基础窗口启动
- Shared Space 双窗编辑同步已通过状态逻辑单测，但尚未通过模拟器手动空间输入验证
- 模拟器没有真实房间平面和手部追踪数据。真实桌面锚定、双窗空间操作、捏合输入、Space Pro 性能与实际空间听感需要在目标设备上复核
- 用户已预约 2026 年 12 月 11 日进行真机调试。现场记录单见 `docs/12-11真机联测记录单.md`，阶段证据见 `.pico/evidence/`

## 许可证与参赛提交

源码仓库包含 Apache License 2.0。当前 GitHub 远端为 [wyuze2023-cloud/yanhe-firebox](https://github.com/wyuze2023-cloud/yanhe-firebox)。提交时需同时指定参赛版本的 Commit ID、可安装 APK、操作说明和作品介绍。宣传图应按赛事平台的尺寸与文件格式规范另行准备。源码引用或采用其他作品的粒子资产需遵守相应许可，当前项目未复用参考应用《心跳》的代码或素材。
