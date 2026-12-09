# Codex 交接提示词（第四棒）

## 最新接续状态（2026-12-09，S45）

- 已修复普通 Stage 在 0% 展开时底盘难辨认的问题。对照确认平面朝向符合 SDK 文档，临时前移并抬高后，底盘边缘与三个发射点可见。默认收起位置调整为 `(0, 1.15, -1.8)` 米，随展开连续移动到 `(0, 0.92, -2.8)` 米；恢复前方场地复用当前展开量的位置计算。真实桌面路径由锚点继续控制。
- clean 构建、33 项 JVM 测试和实验 API 检查通过。APK SHA-256 为 `F093F31C8E6AA88454F55A2A36CD6D777895D1B8EFAAE9F51296F406A0D7F57E`，已安装于 `emulator-5554`。0% 可见、展开 100%、普通 17 秒五发节目、收回和恢复前方场地、24 秒六发首映及重播、返回编辑均已检查。截图为 `.pico/evidence/S45-stage-zero.png`、`S45-stage-expanded.png` 和 `S45-stage-returned-zero.png`。最终首映重播六发及结束日志已保留，普通节目早期日志已滚出缓冲，仅有本轮命令输出记录。
- 本轮开始应用退出原因明确为 `LOW_MEMORY`，客体可用内存约 50 MiB、交换空间耗尽。重启同一模拟器后可用内存恢复约 3.56 GiB，回归后约 1.60 GiB，长期增长仍需定位。系统 crash buffer 含启动期间 `com.picovr.settings` 的旧崩溃，当前应用 PID 6128 无 crash 记录。Inspector 临时位置已恢复且 lease 已释放。
- 相机 reset 曾返回失败，后续 camera get 确认 identity / injected=false，新版截图已恢复正前方视角。最终模拟器保持运行，编辑页显示已保存的 17 秒节目，存档 SHA-256 与基线一致。性能 runner 仍因 summary 模板缺失跳过，未采样。详见 `.pico/evidence/S45-stage-placement-verification.json`。
- 下一步优先验证展开过程的连续观看舒适度及 12 月 11 日真机联测。坐标调整的模拟器效果已确认，实际房间遮挡、双目、手势、锚定和性能继续待真机证据。

## 最新接续状态（2026-12-08，S44）

- S44 当前安装 APK SHA-256 为 `9F25C13EFB2224F4E12062A7BD33B53D3CDECCF0AF04C64D53D6A3D12DC5B6DB`，运行目标为 `Pico_Emulator_6_2` / `emulator-5554`，最终 PID 6982 存活，回到编辑页并显示已保存的 17 秒节目。以下 S43 版本号保留为历史记录。
- 用户要求优化“星河入室”的蓝黑黄纯色底盘。`FireworkField` 改为程序生成的半透明柔边底盘、细引导环与三个发射光点，底盘核心随展开淡出，45% 展开时完全透明，首映全展开时只保留低亮光环。火星绘制顺序调整为环境罩 0、场地 1、火星 2。纹理、材质和网格在幂等关闭时释放并清空引用。
- 中间版 `TRANSPARENT` 混合产生浅色矩形伪影，已采用 `FADE`、显式 SRGB、关闭深度写入与色调映射修复。展开首映画面与体积窗节目底盘已视觉复核，见 `.pico/evidence/S44-showcase-spatial.png` 和 `S44-volume-program-framed.png`。旧 `S44-volume-program.png` 取景未完整覆盖底盘，采用后者作为本项证据。
- clean 构建通过，当前 XML 报告为 10 组、31 项 JVM 测试全部通过（新增 3 项底盘外观边界测试），`git diff --check` 通过。存档哈希仍为 `0e994edce4f4afd2b0fed3554a94c3fa52ee16d0ea3176df38f6460627553ba3`，当前 PID crash buffer 为空，相机已归位，模拟器保持运行。
- **接续优先处理普通 Stage 在 0% 展开时底盘辨识度不足。** 语义状态确认为 0%，默认视角截图中底盘无法清晰辨认，未将此项记为视觉通过。首映展开场地和体积窗节目已通过本轮底盘视觉检查。性能 runner 因随插件提供的 summary 模板缺失跳过采样，未取得 FPS。验收详情见 `.pico/evidence/S44-spatial-base-verification.json`。前半轮首映实播日志已滚出客体缓冲，保留日志只覆盖最后 Stage 返回与释放，后续需要计数时应及时保存目标标签日志。

- 当前安装版本 SHA-256 为 `ACBCE7507D1B4C100AF4D618CEA84FBEC45B5F368BB5CF8B88BFC7FDF9C614B7`。下方第四棒正文保留其历史日期，当前工作区已有多轮未提交改动，以最新源码、规划书 S38–S43、`.pico/evidence/S41-runtime-memory-comparison.json`、`S42-lifecycle-repair-verification.json` 和 `S43-demo-polish-verification.json` 为接续依据。
- 已修复 Stage 存活时系统重开主窗后，体积窗持续暂停的问题。异常路径两次、正常返回、心形单发、17 秒五发节目实播通过。有效动态图源为 `.pico/evidence/S37-heart-program.mp4`，关键帧为 `S37-heart-program-keyframes.png`。
- clean 构建与 26 项 JVM 测试通过，实验 API 和独立 SpatialUI 样式检查通过，三个 A11Y 组件分场景审计通过。完整校验器仍报告既有分层结构问题，性能检查器未取得 FPS。
- S38 将音频 controller 改为每发开始时按需准备、结束时释放，复用统一烟花上升曲线定位声音源。修改前后各四轮窗口往返已完成，场景音频创建和关闭成对，新版单发预演期间未准备 controller。Stage 两次与体积窗一次 17 秒节目完成，15 次准备与释放配对，暂停继续、同变体连发、重播和静音切换通过。
- S39 在 Stage 播放中和体积窗暂停时分别执行应用强停重启，系统退出原因均为 `USER REQUESTED / FORCE STOP`。四次存档哈希核对一致，恢复后 Stage 五发有声节目完整结束并返回编辑。该测试覆盖进程中断恢复，设备系统界面关闭体验继续待验。
- S40 连续运行 632.99 秒，Stage 十场、体积窗十场、一百发烟花全部结束，二十次窗口往返完成。一百次 controller 准备与释放、二十次场景音频创建与关闭配对，进程及节目存档保持一致。应用 PSS 采样范围为 262198–276410 KiB，结束为 270054 KiB。Spatial Runtime 中段到结束的 PSS 增加约 277 MiB，场景及换页状态不同，继续做同场景对照与闲置回收采样。
- S41 在同一编辑流程中完成基线、闲置、三次窗口往返、三次节目回归及两次闲置回收对照。应用 PSS 在 265119–277132 KiB 波动，Spatial Runtime PSS 从 2443891 增至 2739029 KiB，增加约 288.2 MiB，闲置后未回到基线。该结果只支持 Runtime 侧缓存、Native 延迟回收或 SDK 生命周期行为的候选解释，不能证明 SDK 泄漏或归因于应用代码。证据为 `.pico/evidence/S41-runtime-memory-comparison.json`。
- S41 同时补强 `StageScene.close()`、`VolumeScene.dispose()` 和 `FireworkField.close()` 的幂等保护与资源引用清空。clean build、JVM 单测、实验 API、implementation scan、SpatialUI 样式检查通过，APK 已重新安装并启动于 `emulator-5554`，进程存活且无新增应用级崩溃。
- S42 完成生命周期修复与 `AiFireworkStudio` 协程取消透传（`CancellationException`）后的模拟器回归：新 APK 已安装并启动于 `emulator-5554`（PID 3813），Stage 展开 100% 播放 17 秒五发节目并返回编辑（5 次音频 controller 准备/释放配对、`stage closed`、`Stage scene disposed`），体积窗播放 17 秒五发节目并返回编辑（5 次准备/释放配对、`volume closed`），最终恢复主编排窗与 17 秒存档（`program.json` SHA-256 不变），crash buffer 为空。证据为 `.pico/evidence/S42-lifecycle-repair-verification.json`。
- S43 补齐真机演示短板：为五种手持烟花接入按需准备的空间音效（`handheld_sparkle.wav` / `handheld_salvo.wav`，跟随发射口位姿与静音开关）、提升体积窗控制条可读性（`titleSmall` / `bodyMedium` 与留白），并在 AI 创作面板加入三套通过校验的离线灵感示例（云阶初明、星涡破晓、沧海流萤）同时保留自有 Key 实时生成。`clean assembleDebug testDebugUnitTest` 通过，新 APK 已安装并启动于 `emulator-5554`（PID 6513），验证了 AI 离线示例入口、Stage（`handheld ready clips=2` / `handheld closed` / `stage closed` / `Stage scene disposed`）与体积窗（`volume ready` / `YanheBurst` / `volume closed`）往返及 17 秒存档无损恢复，crash buffer 为空。证据为 `.pico/evidence/S43-demo-polish-verification.json`。
- 系统资源管理器曾明确记录为释放 326.55 MB 终止应用，随后重启客体恢复。长期增长来源仍待定位。收尾时模拟器运行、应用 PID 11199、主编排窗显示已保存 17 秒节目，crash buffer 为空，SDK 错误级诊断仍存在。下次刷新进程与内存状态，优先继续运行时资源对照，再推进真机联测准备。
- 后续运行范围为 `Pico_Emulator_6_2` / `emulator-5554`。12 月 11 日联测继续核对桌面平面、手持输入、双目一致性、空间听感和目标设备性能。

> 更新于 2026-11-27 11:50。上一版（第三棒，写于 S9）已过期。
> 工程在 `E:\VR竞赛`。产品规划见 `docs/焰盒_成品推进规划书.md`。
> **本版最重要的一句话：代码已经赢了，证据还没跟上。**

---

你接手的是一个**功能闭环完整、版本管理干净、但最新一轮视觉改动没有有效验收证据**的工程。

## 一、这是什么

**《焰盒》**——PICO OS 6 空间应用，把一场烟花秀装进一个可以摆在桌上的盒子。参赛作品，赛道 PICO Spatial（Kotlin），**截止 12 月 19 日 09:00**。

三种容器各干一件事：

- **平面窗**：编排（1–6 发）、造型、配色、位置、导出节目单
- **体积窗**（0.9 m³）：桌面微缩场地，按同一时间线预演
- **Stage**（Mixed）：放映、场地展开、爆开、返回编辑

SDK 6.2.8 只提供系统沉浸度的**读取与监听**，应用不能写系统值——所以过渡由应用自有的场地缩放 + 环境遮罩实现。**这是已验证路线，不要改成去写系统值。**

## 二、工程现状（2026-11-27 11:45）

| 项 | 值 |
|---|---|
| 仓库 | `E:\VR竞赛`，**8 个提交，工作区干净** |
| 包名 | `app.yanhe.fireworks` |
| 栈 | AGP 8.13.2 / Kotlin 2.1.20 / Spatial BOM 6.2.8 / compileSdk 35 / minSdk 35 / arm64-v8a |
| 代码 | 14 个 Kotlin 文件，**2275 行** |
| 构建 | `./gradlew.bat assembleDebug` → 通过；**7 项单测全过**；DEX 哈希 4/4 一致 |
| 运行 | PICO Emulator 6.2.1（AVD `Pico_Emulator_6_2`） |
| 资产 | 只有 `box.usdz` 与 1.6 KB 的 `firework_glow.png`——**没有引入任何参考应用的资源** |

### 源码地图

| 文件 | 行数 | 职责 |
|---|---|---|
| `content/ContinuousFirework.kt` | 401 | 火星网格主体：亮核、柔光、两段亮迹、双扩散环、爆闪、余烬 |
| `content/FireworkStage.kt` | 310 | 场地展开、发射、返回、DrawOrderGroup |
| `content/HomePage.kt` | 269 | 编排界面 |
| `content/ProgramPlayback.kt` | 233 | 共用播放状态、ECS 更新、网格资源 |
| `content/FireworkVolume.kt` | 230 | 体积窗场地与预演 |
| `content/PointMesh.kt` | 214 | RawMesh 点云构建 |
| `content/FireworkProgram.kt` | 206 | 节目模型、时间线、快照时钟 |
| `Main.kt` | 130 | 三容器声明与导航 |
| `data/ProgramStore.kt` | 98 | 版本化存档（AtomicFile） |
| `content/PointRing.kt` | 68 | 环形排布 |
| `content/BurstShape.kt` | 52 | 造型枚举 |
| `data/ProgramExport.kt` | 47 | 节目单导出 |

## 三、已验证（有证据）

| 里程碑 | 内容 | 证据文件 |
|---|---|---|
| S5 | 1200 点 P50 1.967 ms / P95 2.556 ms | `S5-perf/` |
| S6 | Stage 往返 5 次 | `S6-stage-verification.json` |
| S7 | 三发 12 秒、两容器参数一致 | `S7-program-verification.json` |
| S8 | 版本化存档、重启恢复 | `S8-storage-verification.json` |
| S9 | 1–6 发、导出、v1 迁移、边界 | `S9-program-verification.json` |
| S12 | 独立编写的火星网格（800 槽含 184 条主轨迹，1200 含 284 条，另留 64 槽爆开层）；Stage 亮背景彩色亮迹 | `S12-firework-verification.json` |
| S13 | Ring 改环面深度分布、Heart 加深浅扭转弧层、1/4 轨迹成中心星壳、放大时线宽按倒数补偿 | `S13-firework-verification.json`（**视觉部分无效**，见下） |

## 四、⚠️ 唯一"绿灯是假的"的地方

`S13-firework-verification.json` 的 status 写的是：

```
build-install-passed_visual-review-inconclusive
```

它自己的 limitations 里写着：

> "No valid emulator view of the revised effects in this round."

原因：录像时**模拟器相机位姿在 Stage 场景之外，整段 29 秒里没有出现烟花**。

也就是说：**S13 的视觉改动（环面深度、心形弧层、星壳、线宽补偿）目前没有任何影像证据证明它好看、甚至证明它存在。** 代码通过、单测通过，但它们验的是逻辑，不是画面。

这是当前第一优先级：**重录一段能看见 Stage 烟花的视频。**

## 五、未验证清单

1. 上面那条——S13 视觉**没有有效录像**
2. 模拟器**系统退出回归**（从系统层退出再回）
3. 默认观看尺寸与场地展开后的**两侧取景**
4. 独立 **30° 斜侧**造型辨识 + **双眼一致性**
5. **没有任何 PICO Space 真机数据**：帧率、热、光学、输入延迟全部空白

## 六、已知的坑（都踩过）

| 坑 | 处理 |
|---|---|
| 增量打包导致 APK 内 DEX 陈旧（中间 DEX 已更新但安装后代码没生效） | `clean assembleDebug`；先比中间 DEX 与 APK DEX 哈希 |
| Stage 内环境罩会吃掉火星亮度 | 同一 `DrawOrderGroup` 内环境罩 order=0、火星 order=1 |
| 中文路径下单测报错 | 加 `-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK` |
| `Stage` 常驻声明会开机直接进场景 | 按需创建 + 显式 `openStage` |
| 运行时改材质颜色不生效 | 配色走顶点色 |

## 七、剩余时间

| 日期 | 事项 |
|---|---|
| 12/12 | 核心验收（规划书） |
| **12/15** | **功能冻结** |
| 12/16–12/18 | 成片、仓库整理、提交材料 |
| **12/19 09:00** | 截止 |

按当前进度，功能已远超规划书。**剩下的风险全在"证据"和"材料"，不在代码。**

## 八、下一步优先级

1. **重录 S13 视觉**：把相机放到能看见 Stage 的位置，录 20–30 秒，确认环面深度与心形弧层真的成立。不成立就回退到 S12 的参数（S12 有有效证据）。
2. 系统退出回归 + 两侧取景 + 30° 斜视。
3. **演示片**（约 75 秒，分镜见规划书 §6）——初筛只看提交材料，这一步的权重高于任何代码改动。
4. 提交材料：构建说明、设备兼容范围**必须写明"模拟器验证，真机待测"**、资产与音效授权清单。

## 九、约束

- 全部 UI 中文；包名不改
- 仓库 12/18 前保持 private
- 音效必须 CC0/可商用；字体只用 NotoSansSC
- **不得引入 `E:\APK测试\心跳\` 里的任何资产**——参数与结构可以学，图不能进工程
- 提交信息英文，与现有风格一致

## 十、环境命令

```bash
./gradlew.bat assembleDebug
powershell -File .pico/pico-emulator.ps1 start --avd Pico_Emulator_6_2
pico-cli app install
pico-cli app launch
```

单测（中文路径必须加参数）：

```bash
./gradlew.bat assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
```

---

**一句话交接**：功能和版本管理都已经过关，现在唯一"看起来完成、其实没验"的是 S13 的视觉改动。先把那段录像补上，再谈片子。
