<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

## 《烟火造梦师》Spatial S13

- 已完成平面预览、体积窗烟花与最小 Stage 放映闭环。用 Gradle Wrapper 构建，项目 SDK 固定在 6.2.8，applicationId 为 `app.yanhe.fireworks`。
- `app/src/main/java/app/yanhe/fireworks/Main.kt` 定义平面窗、体积窗和 Mixed Stage。`content/HomePage.kt` 是编辑入口，`content/FireworkStage.kt` 实现场地展开、发射和返回，`platform/LaunchActivity.kt` 是入口。
- UI 使用 SpatialUI 与 `PicoTheme`。Stage 采用应用自有场地缩放与环境遮罩过渡。SDK 6.2.8 当前实物依赖仅提供系统沉浸度读取与监听，应用滑杆控制自有内容。
- Stage 返回用应用生命周期协程关闭 Stage 并以固定 tag `editor` 重开平面窗。共享预览状态保留本次进程内的造型和配色。五次往返已通过，证据见 `.pico/evidence/S6-stage-verification.json`。
- S7 已接通共用三发节目模型、12 秒时钟、基本编排、体积窗与 Stage 播放。支持暂停、继续与重播，默认 1/4/8 秒，实测修改为 1/5/8 秒后两容器参数一致。S7 证据见 `.pico/evidence/S7-program-verification.json`。
- `content/FireworkProgram.kt` 管理节目、时间间隔与快照时钟，`content/ProgramPlayback.kt` 管理共用播放状态、ECS 更新与网格资源。每发 800 个网格槽位，最小间隔 3 秒。
- S8 以 `data/ProgramStore.kt` 保存版本化三发节目，Android AtomicFile 原子写入，单协程按最新快照顺序保存。首次启动生成默认节目，重启恢复。读取失败保留原文件并提供重读或保存当前节目，编辑也会触发保存。保存失败提供重试，证据见 `.pico/evidence/S8-storage-verification.json`。
- S9 支持 1–6 发，最小间隔 3 秒，总时长 12–60 秒。新增发射在末发 3 秒后，继承末发造型、配色和位置并生成种子。存档版本 2 可读取版本 1，节目单以 UTF-8 文本导出到 Downloads/烟火造梦师。模拟器验收见 `.pico/evidence/S9-program-verification.json`。
- S12 已完成亮背景下的圆环、心形和 Stage 彩色亮迹检查。待复核模拟器系统退出、默认观看尺寸、展开场地两侧取景，以及独立 30° 斜侧造型与双眼一致性。
- 用户确认赛事目标为尚未发布的 PICO Space，当前无实机。S7/S8 在 OS 6.2.1 模拟器验收，设备可用后复核兼容性、输入、性能及系统退出。此前 Neo 3 为 Android API 29，低于工程 minSdk 35。
- 在项目根目录运行 `./gradlew.bat assembleDebug`。启动现成的 S1 AVD 用 `./.pico/pico-emulator.ps1 start --avd Pico_Emulator_6_2`，然后通过 `pico-cli app install` 和 `pico-cli app launch` 指定模拟器设备。

- 本机中文路径下执行单测需使用 `./gradlew.bat assembleDebug testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"`。普通 `assembleDebug` 无需该参数。

- S12 普通单发、节目和连续放映共用独立编写的火星网格，包含亮核、柔光、两段亮迹、双扩散环、爆闪与下落余烬。800 槽位含 184 条主轨迹，1200 槽位含 284 条，另留 64 槽位绘制爆开层。没有引入参考应用资源。
- SDK 6.2.8 / OS 6.2.1 模拟器实测，Stage 同一 DrawOrderGroup 内环境罩 order=0、火星 order=1 可保留彩色亮度。该结果只覆盖此版本组合。证据见 `.pico/evidence/S12-firework-verification.json`。
- 本轮曾遇到中间 DEX 已更新、APK 内 DEX 陈旧的增量打包问题，通过 `clean assembleDebug` 恢复。再次遇到安装后代码未生效时，比较中间 DEX 与 APK DEX 哈希，再清理重构建。

- S13 将 Ring 改为具有深度管径的环面分布，Heart 保留识别曲线并使用前后扭转弧层，二者另有四分之一轨迹组成中心星壳。Stage 放大场地时，粒子半径按场地缩放倒数补偿，保持亮核与亮迹清晰。视觉结构参考美国烟火协会术语，不复用资源。详见 `docs/参考_心跳粒子视觉研究.md`。
- S13 clean build 和 7 项单测通过。首次 Stage 录像视角偏离舞台，后续已在居中视角完成 3.2 倍展开回归，见最新 S13 验收记录。PICO Space 实机及斜侧纵深仍待验证。
- S13 后续回归将 Stage 最大缩放系数由 4.6 降为 3.2，并保留粒子尺寸逆缩放。OS 6.2.1 模拟器居中视角短录制中，亮核和拖尾清晰，四发节目完成；正面心形仍偏放射花束，斜侧纵深继续待调。证据见 `.pico/evidence/S13-firework-verification.json`。

- S14 对 Heart 爆裂轨迹改为三道前后分离并轻微扭转的轮廓壳，降低轮廓抖动，保留内层星壳。clean build 与 7 项单测通过，并安装启动于 OS 6.2.1 模拟器。代码在 content/ContinuousFirework.kt，当前斜侧视觉复核仍待完成，证据见 .pico/evidence/S14-heart-depth-verification.json。Space Pro 无实机，模拟器与 PICO 4 Ultra 只能提供开发观察证据。

- S14 补入心形专属低重力，重力从 0.061 降至 0.018 m/s²，余烬按 80% 下坠，球形保持原参数。clean build 与 7 项单测通过，模拟器重新启动后 APK 安装、启动、17 秒节目完成。斜侧展开画面已取证，但心形仍呈宽弧状下坠火星，轮廓可读性未通过，需继续调心形显形占比与时间曲线。证据 .pico/evidence/S14-heart-depth-verification.json 和 .pico/evidence/s14-heart-live-v4.png。模拟器内存压力会杀 Launcher，当前通过 R:\\6.2 ASCII 映射路径可正常启动，勿用中文工作目录作为 emulator --location。

- S14 后续迭代将心形展开延迟降至 0.14 秒、火星寿命调为 3.0–3.2 秒、重力降至 0.008 m/s²，球形参数不变。最新 clean build、7 项单测、模拟器安装启动均通过。OS 6.2.1 模拟器展开场地的斜侧关键帧显示更完整的立体心形拱壳和下端尖点，但上半轮廓仍偏稀疏弧线，视觉只部分通过。最新图 .pico/evidence/s14-heart-fast-bloom.png，日志 .pico/evidence/S14-runtime-playback-final.log，总验收 .pico/evidence/S14-heart-depth-verification.json。

- S15 节目烟花网格提升到 1200 槽位，连续轨迹采样每条心形壳约 73 点，旧版约 46 点。加速心形展开、延长亮迹并降低重力的 S14 参数保留。实验 API 检查、clean build、7 项单测、安装启动和 17 秒五发节目均通过；四发心形完整绘制，应用运行稳定。OS 6.2.1 模拟器斜侧帧显示壳层更连续，心尖仍被下坠拖尾软化。记录 .pico/evidence/S15-program-density-verification.json、.pico/evidence/s15-heart-1200.png 和 .pico/evidence/S15-runtime-playback.log。1200 槽位仅在模拟器验证，不代表 Space Pro 性能验收。

- S17 使用 `HeartContour.kt` 的 1024 段累计弧长表均匀采样三层心形轮廓，每层约 84 个轮廓点。`FireworkTiming.kt` 共用 0.65 秒上升与 2.23 秒爆开后窗口，心形末段平滑衰减至零，修复明亮轮廓被播放器提前隐藏。clean build、11 项单测与展开 Stage 实播通过，见 `.pico/evidence/S17-heart-contour-verification.json`。
- S18 将 Stage 火星尺寸补偿改为 `1 / sqrt(scale)`，最大 3.2 倍展开时世界空间火星半径约为上一版 1.79 倍。播放前时长显示采用当前节目时长，17 秒存档显示 `0 / 17 秒`。最终 APK 的 Stage 与体积窗五发节目、暂停继续及返回编辑通过，11 项单测、SpatialUI 检查与三个组件的分场景无障碍审计通过。见 `.pico/evidence/S18-visual-playback-verification.json` 和 `s18-final-stage-heart.png`。
- 取景证据纠正，原地转头只证明取景变化。S17 已横移 0.8 米观察视差，独立目标相对 30° 侧视与双目检查仍待完成。S18 体积窗心形完整可见，但默认观看尺度偏小，后续优先改善体积窗尺度与布局，再接入原创空间音效。模拟器验收覆盖 SDK 6.2.8 / OS 6.2.1，Space Pro 实机性能与输入继续待验。

- S19 将体积窗改为 `WorldScale.Dynamic`，为体积窗与 Stage 正式节目接入原创合成空间音效及开关。音频为 48 kHz 单声道、2.88 秒，爆裂点与视觉共用 0.65 秒时序，每发重新准备 controller，场景内复用 AudioResource。手动单发及连续实验模式尚待接入。默认体积窗控制区阅读尺度仍待改善。
- S19 返回编辑先移除 Stage 控制面板并等待两个 Compose 帧，再通过应用级协程关闭 Stage。最终 APK `34c0d547cce44660be75bdf5c007918b7a49f61d1ecd4b408bdd2f5f44e940bf` 构建、11 项单测、SpatialUI 和三组件分场景无障碍审计通过。体积窗及展开 Stage 五发节目、重播、暂停继续、静音和播放中/暂停后返回通过，所查返回日志未复现 WindowLeaked。首轮返回曾出现一次 SDK 资源查找错误，后续返回未再捕获，长时稳定性继续待验。见 `.pico/evidence/S19-visual-audio-verification.json`。
- S19 运行期间模拟器客体可用内存降至约 239 MiB、交换空间耗尽，应用两次收到 SIGKILL。重启客体后恢复至约 3.7 GiB，完成回归后仍约 3.2 GiB，应用存活。确切终止来源尚未确认，勿将其直接归因为应用异常或已证实的 OOM。当前模拟器保留运行，实际空间听感和 Space Pro 实机验收仍待完成。

- S20 新增原创“星河入室”24 秒六发空间首映，按 1/6/11/15/18/21 秒交替展示球形、圆环、心形及两种配色，自动展开后播放独立节目快照。编辑造型与配色已传入体积窗单发预览，单发网格共用 1200 槽位。实验模式默认折叠，入口限调试版本。
- S20 构建、13 项单测、SpatialUI 和三组件分场景无障碍审计通过。OS 6.2.1 模拟器六发首映、重播、暂停继续、普通 17 秒节目、播放中及暂停后返回通过。首映前后用户节目内容一致，Heart/Blue 预览有日志与录像证据。最终 APK SHA256 为 `263a34b67e17009002a85195700fcac0b1928b43ed28bb79957af614864aa340`，见 `.pico/evidence/S20-showcase-preview-verification.json`，正面心形图 `s20-showcase-heart-held.png`。
- S20 默认体积窗偏右、正前方视野裁切及控制区阅读尺度偏小仍需修复。预览录像仅原地右转 45°，独立目标相对侧视及双眼一致性继续待验。首次体积窗审计在单发模式遇到节目场地隐藏，切正式节目后通过。日志保留 SDK 场景检查及播放器销毁错误级输出，所查缓冲区未出现应用崩溃、WindowLeaked 或播放失败。回归后应用 PID 3790 存活，客体可用内存约 2.83 GiB。模拟器保留运行并回到编辑页。
- S21 完成五种手持烟花与 AI 创作链路的代码审计。手持类型为仙女棒、加特林、火焰折扇、流光光绘棒和星瀑权杖，均在 Stage 中按捏合触发并使用独立原创轨迹。AI 入口支持兼容 OpenAI Chat Completions 的 HTTPS 地址、模型、用户提示词和本机 Key，响应只接受 3–6 发受限配方，校验颜色、轨迹参数、时间范围、递增顺序和 3 秒最小间隔。Key 由 Android Keystore AES-GCM 加密，配置偏好文件已排除自动备份。真实服务调用仍待用户提供有效服务配置。
- S21 `assembleDebug`、16 项 JVM 单测、5 项 `connectedDebugAndroidTest`、实验 API 检查、SpatialUI 样式审计均通过。模拟器 `Pico_Emulator_6_2`（OS 6.2.1，`emulator-5554`）安装、启动和进程存活通过，首页空间截图为 `.pico/evidence/s21-ai-home-final.png`，最终 APK SHA256 为 `66B69898407BB132E9F257F34308901A9789DA35BD3F474FC810AAAA5589E100`。本轮没有把同时在线的 PICO 4 Ultra 当作 Space Pro 验收，模拟器不提供手部数据，手势和真实 AI 请求仍需后续设备与服务配置复核。环境诊断显示 Spatial SDK 6.2.8 与 PICO 知识库 6.2 对齐，CLI/插件可更新提示未执行升级。
- S22 模拟器运行回归：首映完成后通过 ROM 无障碍节点触发“重播节目”，时钟由 24/24 重置并进入播放，9 秒时日志已出现新一轮 `stage start` 与前两发；该轮六发再次按 1/6/11/15/18/21 秒完整播放，24 秒自然结束，造型、配色、位置和种子一致。随后返回编辑成功，仍显示已保存的 17 秒五发节目。AI 创作配置面板可打开并展示 HTTPS 地址、模型、Key、默认提示词、保存和生成控件，当前没有服务配置，因此只完成面板冒烟检查；成功模拟响应、结果解析与字段校验已有 JVM 覆盖，Android Keystore 保存/清除已有连接测试覆盖。现有 clean build、JVM 与 6 项连接测试记录均通过，本轮未重复运行。证据 `.pico/evidence/S22-replay-ai-verification.json`。模拟器不提供手部数据，五种道具的捏合输入尚未验证。按用户本轮范围，本项目后续运行验收只操作 `Pico_Emulator_6_2`（`emulator-5554`），不切换到 PICO 4 Ultra 或其他实机。
- S23 为 `AiFireworkStudio` 注入可替换网关，生产默认仍使用 HTTPS Chat Completions 网关。新增 Android 连接测试串起加密 Key 保存和读取、内存模拟 HTTPS 响应、配方校验、生成节目与打开编辑状态。clean build、22 项 JVM 单测、模拟器上的 2 项 `AiFireworkStudioTest` 均通过。最新 APK SHA256 `7EBE33727C8E8DFD754243D9E3B8D1742FA60B2AA53FE4D501B5F6FB3BC4F5BB`，已启动并显示已保存的 17 秒五发节目。增量连接测试曾加载陈旧 DEX 并报 `NoSuchMethodError`，clean 构建后复跑通过。证据 `.pico/evidence/S23-ai-mock-e2e.json`。未发出外网请求。
- S24 将五种手持烟花的发射参数提取为独立 profile，并将流光光绘棒发射间隔从 22 ms 调为 34 ms。其 3 个轨迹桥接火星计入后，最大寿命估算峰值为 236/256 个火星槽位；旧参数峰值估算约 364，会覆盖仍处于寿命期内的旧火星。新增容量边界 JVM 测试。clean build、23 项 JVM 单测、实验 API 检查通过；APK 已装到 `emulator-5554` 并启动，17 秒五发节目仍显示，所查 `AndroidRuntime` 错误为 0。APK SHA256 `86E4D94E3875E1EA9922819287438F0EDC490F0995C602ACE3CC8AB35AB19EA9`。证据 `.pico/evidence/S24-handheld-buffer-verification.json`。
- 工具链现为 public `pico-cli` 1.0.0、通用插件 1.0.0、Spatial 项目插件 1.0.0。项目配置为 Spatial，SDK 6.2.8，固定知识选择为 Spatial 6.2，知识图文件存在；知识服务的 `graph_stats` 启动探测在 20 秒超时，当前 Codex 会话也未暴露 `pico-dev-knowledge` MCP 工具。插件更新要求新 Codex 会话才能加载新 Skill。1.0.0 的 eye-hand Host 输入要求 Emulator 6.3.0+，当前 AVD 为 6.2.1，因此本轮未尝试或声称验证手部捏合输入。
- S25 对 AI 生成链路做了针对性代码复核，并用《天梯》的黎明、上升与光阶意象构造六发原创主题节目“云阶初明”。来源采用蔡国强官网项目档案，记录其作品约 100 秒、500 × 5.5 米及火药／引线／氦气球等信息；生成配方没有复刻实体梯形构造、尺寸、现场燃放序列或源图像。Android 模拟 AI Studio 端到端测试通过，提示词、六个 3–6 秒间隔时间、图案类型、配方校验与节目编辑器载入均通过。2026-12-06 复跑 clean build、23 项 JVM 测试及 7 项 AiFireworkStudioTest Android 测试。APK 安装并启动后首页仍显示用户原 17 秒五发节目，截图 `.pico/evidence/s25-home-final.png`，APK SHA256 `86E4D94E3875E1EA9922819287438F0EDC490F0995C602ACE3CC8AB35AB19EA9`。证据 `.pico/evidence/S25-sky-ladder-inspired-ai-trial.json`。没有外部服务配置，故这是模拟模型响应验证，不代表真实 AI 服务调用或六发视觉实播验收。
- S26 调高节目烟花上升终点：`FireworkTiming.LaunchRiseMeters` 为 0.55 m，普通发射起点 -0.15 m 时爆点到约 0.40 m，较先前约 0.255 m 上移约 0.46 m。加入四段原创合成音效，按每发 seed 伪随机选取，重播保持一致；Stage 播放日志报告四种资源就绪并播放过变体 0、2、3。模拟器首发画面 `.pico/evidence/s26-raised-first-shot.png` 可见爆点位于场地与背景画框上方。`assembleDebug` 与 25 项 JVM 测试通过，APK SHA256 `617EF6B5BB0CB10463E6BE334660810A3D9472490571CF1C0140A657846DF798`，已安装并启动于 `Pico_Emulator_6_2`（OS 6.2.1，`emulator-5554`）；当前存档恢复为 17 秒五发节目。记录见 `.pico/evidence/S26-firework-verification.json`。模拟器能验证音频资源加载、变体选择和播放器状态，空间听感及 Space Pro 设备表现仍待实机开放后确认。
- S27 新增 Stage 可选真实桌面放置入口。仅接受 PICO Spatial SDK 6.2.8 平面检测返回的水平向上 TABLE 平面，申请 `SPATIAL_DATA` 动态权限；识别到的锚点位姿在场景更新中转换到 Stage 根坐标，原有前方虚拟场地可随时恢复。Shared Space 主编排窗和体积预演窗的入口关系保留，Full Space 放映继续复用 Stage。clean `assembleDebug`、25 项 JVM 测试和 `Pico_Emulator_6_2` 上 7 项 AI/存储连接测试通过。最终 APK SHA256 `646D0520C2D614109A579A268CB6CCE0D38DD3BDED7381ACE89BE893ECC74121` 已安装并启动于 `emulator-5554`，进程 PID 6926，17 秒五发节目从本地存档恢复。证据 `.pico/evidence/S27-tabletop-spatial-readiness.json`。该模拟器没有真实房间桌面，锚点识别和稳定性未验；用户已预约 2026-12-11 真机调试，届时复核空间权限、桌面识别及移动视差，并确认主窗与体积预演并行及进出 Stage 闭环。
- S28 改善 Shared Space 主编排窗与体积预演窗协同：编辑器打开时，体积窗显示当前选中的节目烟花，编辑造型、配色、位置或时间会让单发预演更新；节目播放继续使用播放开始时的独立快照，并由窗口状态文字说明两种模式。新增选择／编辑联动单测。`assembleDebug`、26 项 JVM 测试和模拟器上既有 7 项 AI／存档连接测试通过。最终 APK SHA256 `218CBE6C71E070847DFCAA37E17BB8FD6C331BD40B5F975014AC8FF373623801`，已安装并启动于 `Pico_Emulator_6_2`（`emulator-5554`）；日志确认平面主窗首帧和 17 秒五发本地存档恢复，进程 PID 9316 存活。连接测试未覆盖本次的 Spatial 双窗口编辑交互，模拟器界面操作实播仍待真机 12 月 11 日联测。证据 `.pico/evidence/S28-shared-preview-sync.json`。
- S29 用 PICO CLI 来宾截图核实应用主编排窗实际显示在 `Pico_Emulator_6_2` 前台，画面见 `.pico/evidence/S29-runtime-home-inspection.png`。此前 Windows 窗口自动化截图曾错误显示桌面上的另一款游戏，已停止该桌面窗口输入并改走 emulator-5554 ADB 截图。PICO A11Y project-audit 为 0 error／0 warning；完整 Contract runtime-audit 在仅打开主窗时未发现 3 个 Stage／体积窗 Spatial 节点，因此不据此宣称这些表面交互通过或失败。同步修订 75 秒路演脚本与中国区评分映射：先呈现编排，再并列预演，最后 Mixed Stage 放映和回编辑闭环。12 月 11 日真机联测前，桌面锚定、双窗编辑同步和手势交互继续标为待验。
