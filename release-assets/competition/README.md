# 烟火造梦师 · 把你的梦，放上夜空

![三朵烟花在湖面和远山上空升起，一只小船停在灯影里](landscape.jpg)

[方形海报](poster-1024.jpg) · [竖版玩法介绍](intro.jpg) · [无字横图](landscape-clean.jpg) · [宣传图标](icon.png) · [空间启动图标](app-icon/icon_preview.png)

| 素材 | 像素 | 使用场景 |
| --- | --- | --- |
| poster-1024.jpg | 1024 × 1024 | 方形海报 |
| intro.jpg | 1600 × 2600 | 单页介绍，含本机编排、桌上预演与沉浸放映 |
| icon.png | 1024 × 1024 | 方形宣传图标，sRGB |
| landscape.jpg、landscape-clean.jpg | 2560 × 1440 | 横版主视觉、无字底图 |
| detail-01.jpg 至 detail-05.jpg | 2560 × 1440 | 精选与编排、预演盒、高低接力、环境照明、对称齐射 |
| app-icon/ | 1024 × 1024 | Display P3 圆形图标底层、烟花前景与合成预览 |

[比赛配置](../../vibelab.yaml) 引用方形宣传图标、带标题横图与五张详情图。

## 画面来源

湖面、纸灯、小船和烟花均为程序绘制的海报意象。应用内可切换现实房间、荒原银河和无灯草原。详情图右侧与介绍长图下方取自本项目的 PICO 模拟器，保留在[画面源文件](../art-source/)中。首页和预演盒来自上一版详情图中已更新名称与按钮文字的历史截图。火柱、绿花和金柳红心来自 RC8。裁切与排版用于介绍玩法，旧版界面和发射间距与 RC10 有差异。

## 重新绘制

在项目根目录使用 Windows、Python 3.12、Pillow、NumPy、OpenCV，保留仓库内的分层底图以读取 Display P3 色彩配置。排版使用本机华文宋体、等线和 Times New Roman，仓库未附字体。绘图过程不请求图像服务。

~~~powershell
python tools/competition_art.py
python tools/dream_icon.py
~~~

[海报脚本](../../tools/competition_art.py) 分别构图，模拟分层烟花的衰减轨迹、辉光和水面折射。[图标脚本](../../tools/dream_icon.py) 按 4 倍采样绘制圆形蒙版和圆头光迹，再用面积平均缩小，转换到 Display P3。程序重绘后如需同步应用启动图标，在项目根目录执行下列命令。提交时保留生成的 Android 资源，常规构建无需重画。

~~~powershell
$icons = (Resolve-Path release-assets/competition/app-icon).Path
pico-cli project icon create --dir "$PWD" --target-module :app --image "$icons/icon_bg.png" --image "$icons/icon_fg2.png" --format json
~~~

图标以 PICO 设计参考 R16 的右下渐亮方向和 R19 的放射布局为参照，前景借鉴 C3 玻璃边光。深色背景从靛蓝过渡到湖青，沿约 24° 斜轴渐亮。背景三个采样点的 P3 值为 (20,16,66)、(24,27,80)、(32,75,104)，OKLCH 色相分别约 280°、274°、235°。中段与 R16 相差约 7°，末段转向湖水色以呼应海报。金红花冠和青色倒影共用一个前景，保持相对位置。已核对亮暗底色上的轮廓、主体留白、两层透明度和合成结果。
