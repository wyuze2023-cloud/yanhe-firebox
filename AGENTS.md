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

## 《焰盒》Spatial S13

- 已完成平面预览、体积窗烟花与最小 Stage 放映闭环。用 Gradle Wrapper 构建，项目 SDK 固定在 6.2.8，applicationId 为 `app.yanhe.fireworks`。
- `app/src/main/java/app/yanhe/fireworks/Main.kt` 定义平面窗、体积窗和 Mixed Stage。`content/HomePage.kt` 是编辑入口，`content/FireworkStage.kt` 实现场地展开、发射和返回，`platform/LaunchActivity.kt` 是入口。
- UI 使用 SpatialUI 与 `PicoTheme`。Stage 采用应用自有场地缩放与环境遮罩过渡。SDK 6.2.8 当前实物依赖仅提供系统沉浸度读取与监听，应用滑杆控制自有内容。
- Stage 返回用应用生命周期协程关闭 Stage 并以固定 tag `editor` 重开平面窗。共享预览状态保留本次进程内的造型和配色。五次往返已通过，证据见 `.pico/evidence/S6-stage-verification.json`。
- S7 已接通共用三发节目模型、12 秒时钟、基本编排、体积窗与 Stage 播放。支持暂停、继续与重播，默认 1/4/8 秒，实测修改为 1/5/8 秒后两容器参数一致。S7 证据见 `.pico/evidence/S7-program-verification.json`。
- `content/FireworkProgram.kt` 管理节目、时间间隔与快照时钟，`content/ProgramPlayback.kt` 管理共用播放状态、ECS 更新与网格资源。每发 800 个网格槽位，最小间隔 3 秒。
- S8 以 `data/ProgramStore.kt` 保存版本化三发节目，Android AtomicFile 原子写入，单协程按最新快照顺序保存。首次启动生成默认节目，重启恢复。读取失败保留原文件并提供重读或保存当前节目，编辑也会触发保存。保存失败提供重试，证据见 `.pico/evidence/S8-storage-verification.json`。
- S9 支持 1–6 发，最小间隔 3 秒，总时长 12–60 秒。新增发射在末发 3 秒后，继承末发造型、配色和位置并生成种子。存档版本 2 可读取版本 1，节目单以 UTF-8 文本导出到 Downloads/焰盒。模拟器验收见 `.pico/evidence/S9-program-verification.json`。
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
