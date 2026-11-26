# Codex 交接提示词（第三棒）

> 更新于 2026-11-26 22:20。上一版（第二棒，写于 S1 阶段）已完全过期，不要再用。
> 工程在 `E:\VR竞赛`。当前唯一的产品规划见 `docs/焰盒_成品推进规划书.md`。

---

你接手的是一个**主链路已经跑通**的工程。不要再从头搭，也不要重写已验证的模块。

## 一、这是什么

**《焰盒》**——跑在 PICO OS 6 上的空间应用，把"一场烟花秀"装进一个可以摆在桌上的盒子。参赛作品，赛道 PICO Spatial（Kotlin），**截止 12 月 19 日 09:00**。

三种容器各干一件事：

- **平面窗**：编排（1–6 发）、造型、配色、位置、导出节目单
- **体积窗**（0.9 m³ Volumetric）：桌面微缩场地，按同一时间线预演
- **Stage**（Mixed）：放映，场地展开、爆开、返回编辑

产品的魂是**连续过渡**：桌上的微缩场地在同一空间参照下展开成真实场地。SDK 6.2.8 的实物依赖只提供系统沉浸度的**读取与监听**，应用不能写系统沉浸度——所以过渡由应用自有的场地缩放 + 环境遮罩实现，**这是已验证可行的路线，不要改成去写系统值。**

## 二、工程现状（2026-11-26 22:20）

| 项 | 值 |
|---|---|
| 仓库 | `E:\VR竞赛`，有 `origin`；**4 个提交，最后一次在 11-26 00:35** |
| ⚠️ 未提交 | **15 个文件、约 2100 行**，含 data 层与测试 |
| 包名 | `app.yanhe.fireworks` |
| 栈 | AGP 8.13.2 / Kotlin 2.1.20 / Spatial BOM 6.2.8 / compileSdk 35 / minSdk 35 / arm64-v8a |
| 代码 | 14 个 Kotlin 文件，**2135 行** |
| 构建 | `./gradlew.bat assembleDebug` → 34 MB APK，**通过**（22:09 构建） |
| 运行 | PICO Emulator 6.2.1（AVD `Pico_Emulator_6_2`） |

### 源码地图

```
app/src/main/java/app/yanhe/fireworks/
├── Main.kt                  三容器声明、窗口/Stage 导航
├── content/
│   ├── HomePage.kt          编排界面（节目编辑、造型/配色/位置、导出）
│   ├── FireworkProgram.kt   节目模型、时间间隔、快照时钟
│   ├── ProgramPlayback.kt   共用播放状态、ECS 更新、网格资源
│   ├── FireworkVolume.kt    体积窗内场地与预演
│   ├── FireworkStage.kt     场地展开、发射、返回编辑
│   ├── ContinuousFirework.kt 粒子/网格的连续更新
│   ├── PointMesh.kt         点云网格构建（RawMesh）
│   ├── PointRing.kt         环形排布
│   └── BurstShape.kt        造型枚举（球/环/心）
└── data/
    ├── ProgramStore.kt      版本化存档，AtomicFile 原子写
    └── ProgramExport.kt     节目单导出（UTF-8 → Downloads/焰盒）
```

## 三、已验证（有证据）

| 里程碑 | 内容 | 证据 |
|---|---|---|
| **S5** | 1200 点四档各 1000 帧：CPU P50 **1.967 ms**、P95 **2.556 ms** | `S5-perf/spatial-perf-trace.json`、`S5-show-centered-10s.mp4` |
| **S6** | Stage 往返 5 次，expansion 0.2→1.0 全通过 | `S6-stage-verification.json`、`stage-roundtrips.json` |
| **S7** | 三发节目 12 秒、体积窗与 Stage 参数一致、暂停/继续/重播 | `S7-program-verification.json` |
| **S8** | 版本化存档、原子写、重启恢复、失败重试 | `S8-storage-verification.json` |
| **S9** | 1–6 发、最小间隔 3 秒、12–60 秒、导出、六发上限、删到一发、v1 迁移 | `S9-program-verification.json` |
| **S10** | 视觉样本、播放帧、预览视频 | `s10-final-preview.mp4`、`s10-preview-grid.jpg` |

S9 的验收清单很硬：构建 + 4 个单测 + 4 个 instrumented 测试（含 v1 迁移）+ 导出字段核对 + 重启恢复 + 边界检查 + 无障碍审计 + 风格审计 + `git diff --check`。

## 四、未验证（必须在提交前处理或写明）

1. **没有任何真机数据。** PICO Space 尚未上市。帧率、热、功耗、输入延迟全部未测。
2. **模拟器 ABI 限制**：完整 instrumented 测试在模拟器上受 x86_64 / ARM64 运行时限制，`ProgramStoreTest` 是单独跑的。崩溃缓冲里有一条 20:34 的 SIGABRT 属于这个原因，之后无复现。
3. **亮背景对比度**未调（passthrough 白天场景）。
4. **Stage 取景与 30° 斜视造型辨识**未复核。
5. **系统退出回归**（从系统层退出应用再回来）未做。

## 五、剩余时间与硬节点

| 日期 | 事项 |
|---|---|
| 12/12 | 核心验收（规划书） |
| 12/15 | **功能冻结** |
| 12/16–12/18 | 成片、仓库整理、提交材料 |
| **12/19 09:00** | 截止 |

按当前进度，编排/持久化/导出已经提前完成，**真正的风险不在功能，在“演示材料”和“真机数据缺失”。**

## 六、下一步优先级

1. **先提交。** 15 个未提交文件是当前最大风险，一次误操作能抹掉一整天。
2. 亮背景对比度 + Stage 取景 + 30° 造型复核（S10 已开工，收口）。
3. 系统退出回归。
4. 演示片（约 75 秒，分镜见规划书 §6）。
5. 提交材料：构建说明、设备兼容范围（**必须写明“模拟器验证，真机待测”**）、资产与音效授权清单。

## 七、约束（不要破）

- 全部 UI 中文；包名 `app.yanhe.fireworks` 不改
- 仓库 12/18 前保持 private，提交日再决定公开
- 音效必须 CC0/可商用；字体只用 NotoSansSC
- 不得混入其他项目的资产或代码
- 提交信息英文，与现有风格一致
- `docs/` 被 gitignore（除 `decisions.md`）——文档不进库，但本地可读

## 八、环境命令

```bash
./gradlew.bat assembleDebug
powershell -File .pico/pico-emulator.ps1 start --avd Pico_Emulator_6_2
pico-cli app install
pico-cli app launch
```

中文路径下单测需加参数：

```bash
./gradlew.bat assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
```

---

**一句话交接**：主链路通了，钱在“演示材料”和“真机风险”上，不在代码上。先把 15 个文件提交掉。
