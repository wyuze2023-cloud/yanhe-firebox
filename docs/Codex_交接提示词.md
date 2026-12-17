# Codex 交接提示词（第五棒 · 2026-12-16 RC4）

## 当前状态

- 截止 **12/19 09:00**；**12/18 真机验收**（已约到 Space Pro）。所有真机项仍未验，模拟器只证明流程与安装。
- 工作区干净，HEAD `12e1d2d`（标签 `v1.1.0-rc4`）后再加一个提交 `0342e98`（只改 `vibelab.yaml` 联系邮箱）。`main` 与 `origin/main` 同步。
- GitHub Release `v1.1.0-rc4`（prerelease）：公开预览包 `yanhe-1.1-rc4-arm64.apk`（124,084,298 字节，SHA-256 `481905d0…`）、18 个模型分段、比赛美术包、SHA256SUMS。
- Vibe Lab **1.1 已提交审核**（版本 ID `7719829330859343912`，基于提交 `0342e98`），用 `pico-release-cli-cn state` 查进度；线上仍是 1.0。
- 测试：151 项 JVM、8 项模拟器连接测试、`assemblePreview` 通过。性能采样本轮 SKIPPED。

## 产品与架构（别推翻）

- 平面窗编排/节目库/导出；体积窗是桌上的亚克力盒；Stage 是 Mixed 真实放映，场地展开成夜空；系统沉浸度只读，过渡用自有场地缩放 + 环境罩。
- 5 场精选节目：《星河入室》《潮生万象》等；逐发调整上限已扩到 60 发 / 180 秒 / 每轮 3 发。
- 端侧编排：微调量化后的 Qwen3.5-2B（R3），应用内「安装 AI 编排」从 GitHub Release 分段下载并解压，x86 模拟器不跑；不依赖云端 Key。
- 指尖烟花五种、空间音效、双夜景、首次引导、亚克力盒、动态夜空照明。
- 包名 `app.yanhe.fireworks`；侧置调试/预览包 `app.yanhe.fireworks.debug`（`-PsideBySideDebug=true`）。

## 常用命令与坑

- 构建：`./gradlew.bat -PsideBySideDebug=true assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"`；预览包 `-PdirectorRuntime=htp assemblePreview`（先 `python tools/prepare_director.py`）。
- 模拟器：`./.pico/pico-emulator.ps1 start --avd Pico_Emulator_6_2`，用 `pico-cli app install/launch --device emulator-5554`。
- 中文路径下 Git Bash 调 adb 需要 `MSYS_NO_PATHCONV=1`；`-PsideBySideDebug=true` 不加会直接覆盖主包。
- 陈旧 DEX：安装后代码没生效时先比中间 DEX 与 APK 内 DEX，再 `clean assembleDebug`。
- 模拟器性能探针恒空，性能看每帧 CPU 或真机读秒表/GUI。
- 本机 ffmpeg 在 `C:\Users\W\.workbuddy\binaries\python\versions\3.13.12\Lib\site-packages\imageio_ffmpeg\binaries\ffmpeg-win-x86_64-v9.0.2.exe`，无 ffprobe。

## 红线

- UI 全中文；不改包名；不引入《心跳》或参考应用的任何资产/代码；夜空全景是 Poly Haven CC0，模型是 Qwen3.5-2B Apache 2.0（许可随包）。
- 不得为了指标删掉已验收的造型、尾迹、星芒、音频层次；存档兼容要保留。
- 报完成前先看证据：模拟器 ≠ 真机。真机验收记录写进 `docs/`，证据留 `.pico/`，别放进仓库。
- 文档改完就提交，别让交接文档再次落后于包。

## 下一步

1. 盯 Vibe Lab 1.1 审核结果（`pico-release-cli-cn state`），被驳就修。
2. 12/18 按 `docs/烟火造梦师_RC5提交检查与12月18日真机验收.md` 逐项测：离线节目 → 旋钮 → 盒体/锚定 → 指尖烟花与音频 → 引导与端侧推理（失败回退精选）。
3. 12/19 09:00 前交比赛表单与 Vibe Lab 状态。
4. 文档索引：`docs/decisions.md`（决策）、`docs/reference/`（参考研究）、`docs/archive/`（旧迭代记录，只读不回填）。
