# 烟火造梦师 · 节目编排模型 R3

基于 Qwen 团队的 [Qwen3.5-2B](https://huggingface.co/Qwen/Qwen3.5-2B/tree/15852e8c16360a2fea060d615a32b45270f8a8fc)。原模型和本次修改按随附的 Apache License 2.0 提供。

烟火造梦师项目对文本部分进行了面向烟花节目编排的 QLoRA 微调（v3 第 600 步），合并适配器并转为 Q4_0 GGUF。该衍生模型由烟火造梦师项目提供，未经上游团队评测。输出面向应用内受限节目格式，需经过应用校验。仅用于节目编排，不包含听写引擎。

解压后的 yanhe-r3.gguf 为 1,202,490,336 字节。SHA-256 为 adf6e3034736dfd2de31ff3bebc56208b028c0baba216f764a3a2530f21e0387。

在支持的 ARM64 设备点击「安装 AI 编排」。也可将完整的 yanhe-r3.zip 放入应用外部文件目录，点击同一按钮从本地安装。调试版路径为 /sdcard/Android/data/app.yanhe.fireworks.debug/files/ 。无需手工解压。
