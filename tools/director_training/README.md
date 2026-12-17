# 烟火造梦师整场节目 QLoRA 试验

在项目根目录运行。训练和测评只用本机，模型及生成文件放在 Git 忽略的 .pico/qwen2b 下。Python 3.12，PyTorch 2.9.1+cu128，Transformers 5.22.1，PEFT 0.22.0，Accelerate 1.16.0，bitsandbytes 0.51.0。官方 Qwen/Qwen3.5-2B 的配置、分词器和原始 safetensors 放在 base，脚本核对原始权重 SHA-256。请保留原始模型 LICENSE。

~~~powershell
$py = ".pico/qwen2b/trainenv/Scripts/python.exe"
& $py tools/director_training/corpus.py
& $py tools/director_training/test_protocol.py
& $py tools/director_training/train.py --prepare --run qlora-v1
& $py tools/director_training/evaluate.py --adapter qlora-v1/step-500 --batch 8
& $py tools/director_training/evaluate.py --adapter qlora-v1/step-500 --batch 8 --split legacy
~~~

每次训练用新 run 名，避免覆盖历史结果。省略 --adapter 测同协议的 NF4 基座。评分文件独占创建。模型只在第 12–23 层挂载低秩适配器，首 12 层冻结，目标仅监督回答和结束标记。每 100 步及第 1、25 步保存适配器，未保存优化器状态。开发损失取开发集前 12 条。

输入为系统听写后的文本。输出按 发数|节奏|开场|收尾|中间第1发|… 排列。protocol.parse 校验后将收尾移至末位供旧简谱使用。当前 APK 仍是旧提示词和旧语法，不能直接替换旧 GGUF。接入前需同步修改语法、提示词与 Kotlin 校验，并验证 Android 上的模型部署。

训练集与验收集均为合成数据。100 题验收包含 5 类留出句式，每题明确给出四项约束。valid 要求发数一致、节奏和造型合法、造型不重复。all 要求 valid 且发数、节奏、开场和收尾均正确。中间造型可自由变化，不按参考答案逐字评分。legacy 为历史 12 题，单独报告。两者都不能衡量真实听写、节目审美或硬件速度。

## R2 中文口语纠正

保留原始 R1 目录，从其第 500 步适配器继续训练。优化器重新初始化。下列命令用于首次复现，已有 qlora-v2 时不要覆盖。compare_v2 复用已完整生成的文件，report_v2 重新核对逐条分数。

~~~powershell
$py = ".pico/qwen2b/trainenv/Scripts/python.exe"
& $py tools/director_training/corpus_v2.py
& $py tools/director_training/train.py --init qlora-v1/step-500 --corpus corpus-v2 --run qlora-v2 --batch 6 --steps 400 --lr 0.0001
& $py tools/director_training/grammar_v2.py
& $py tools/director_training/compare_v2.py
& $py tools/director_training/report_v2.py
$env:YANHE_PLAN_REPLAY=(Resolve-Path .pico/qwen2b/qlora-v2/step-400).Path
$env:YANHE_DIRECTOR_REPLAY=(Resolve-Path .pico/qwen2b/r1).Path
./gradlew.bat -PsideBySideDebug=true -PdirectorRuntime=htp testDebugUnitTest --rerun "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
~~~

新题按八类句式各 16 条分组，发数 3 至 6 均衡分布。组内共享句式，不能当作 128 个独立说话人。旧 100 题只作回归。Kotlin 的 ShowDirector.arrangeV2 独立编译新格式，实际运行入口仍使用旧模型和旧提示。候选语法文件放在 qlora-v2 目录下，不参与桌面贪心解码。

## R3 艺术主题与首发改口

保留 R2 第 400 步，继续训练 600 步。R3 复用 V2 节目格式，未改动应用模型选择。用以下命令在未生成过 R3 的工作目录复现。已训练的目录只需重跑 report_v3 和测试。

~~~powershell
$py = ".pico/qwen2b/trainenv/Scripts/python.exe"
& $py tools/director_training/corpus_v3.py
& $py -m unittest discover -s tools/director_training
& $py tools/director_training/train.py --init qlora-v2/step-400 --corpus corpus-v3 --run qlora-v3 --batch 6 --steps 600 --lr 0.000075
& $py tools/director_training/compare_v3.py
& $py -X utf8 tools/director_training/report_v3.py
$env:YANHE_PLAN_REPLAY=(Resolve-Path .pico/qwen2b/qlora-v3/step-600).Path
$env:YANHE_ART_REPLAY="1"
$env:YANHE_DIRECTOR_REPLAY=(Resolve-Path .pico/qwen2b/r1).Path
./gradlew.bat -PsideBySideDebug=true -PdirectorRuntime=htp testDebugUnitTest --rerun "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=GBK"
~~~

训练集包括主题 2048 条、首发改口 352 条、R2 训练集回放 1200 条。每个主题选两条留出描述，交叉 3–6 发和四种约束（仅发数、指定开头、指定节奏、指定结尾），得到 16 题。每类都使用固定的主题标志造型。评估器不要求中间造型与参考完全相同。requests 只看合法性、发数与口述明示条件。palette 按主色冷暖次序计算，双螺旋按主色蓝，棱镜按第一套离线配方的琥珀色。signature 检查标志造型，pace 依据明示要求或设计节奏。all 要求全部通过。这些指标反映与预设编导规则的符合程度，不衡量画面美感。free 只自动核对语法，其余由人工逐条检查。历史 240 题和首发纠正 32 题照旧用协议评分。

ShowPlanV2Test 回放实际模型的 JSONL，检查造型顺序、配色、配方、节奏、居中压轴和拒绝非法输入。新旧模型评分文件随各自适配器存放。更换模型或语料时应使用新目录，避免混用历史结果。
