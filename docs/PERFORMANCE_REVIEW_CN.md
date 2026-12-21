# EdgeVisionLab 性能审查与复验方案

## 性能上限取决于帧经过的完整路径

摄像头生产帧，CameraX 决定交付哪些帧，分析回调持有一张图完成转换，单 worker 串行完成检测与人脸任务，UI 在自己的节奏绘制结果。每个区间都有自己的排队和耗时。系统至少需要同时约束传感器到绘制的帧龄、有效 FPS、CPU/PSS、识别与活体错误率。单项指标的 100 倍变化不能代表整体工程能力。

2026-12-01 小米 22021211RC（API 31）三份本地探索性记录使用 ORT Android 1.24.3 和以下 SHA-256。原始 CSV 位于忽略目录 `.local/device-runs/exploratory/2026-12-01-xiaomi-munch/raw-device-snapshot`。输入记录为 640×640 SCRFD 张量尺寸。

| 模型 | SHA-256 |
| --- | --- |
| SCRFD | `5e4447f50245bbd7966bd6c0fa52938c61474a04ec7def48753668a9d8b4ea3a` |
| MiniFASNetV2 | `b32929adc2d9c34b9486f8c4c7bc97c1b69bc0ea9befefc380e4faae4e463907` |
| EdgeFace | `a3f98679b64bdbfc3872fd71df16cdf5d1f57ceec85cb59c59bde426f6463e2a` |

| Run ID 前缀 | 样本 | 样本 FPS | 回调→worker P50 | worker→决策 P50 | 回调→决策 P50 | SCRFD ORT P50 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `3e8eab98` | 39 | 2.76 | 207.58 ms | 73.19 ms | 281.18 ms | 42.72 ms |
| `90c6a186` | 258 | 3.22 | 201.74 ms | 73.07 ms | 271.46 ms | 41.98 ms |
| `918cbb19` | 19 | 3.72 | 154.25 ms | 71.08 ms | 225.24 ms | 42.15 ms |

从历史 CSV 的 `started_ns - accepted_ns` 得到第一段，从 `finished_ns - started_ns` 得到第二段。P50 按各列独立计算。258 帧的记录包含 212 帧 READY 和 46 帧 NO_FACE。11 月 30 日更早的 Remote 记录中，第一段 P50 约 17–18 ms，检测 P50 约 80–81 ms，但那批 CSV 的 ORT 版本字段缺失。两批条件和路径不同，缺少相同输入与控制变量，无法归因于机型、模式、版本或单个函数。

对 258 帧逐行做理想化减法。原回调→决策 P50/P95 为 271.46/303.16 ms。将回调→worker 区间置零，剩余 73.07/83.32 ms，在其余工作耗时固定的假设下约为 3.71/3.64 倍。只将 SCRFD ORT 置零，剩余 230.29/255.26 ms，约为 1.18/1.19 倍。队列、调度与模型互相影响，因此这些数值是定位优先级的反事实估算。按该记录计算，100 倍意味着 P50 约 2.7 ms，而 SCRFD ORT 一项已约 42 ms。

同一记录中 worker 段平均 72.38 ms，READY 子集平均 77.08 ms。固定各自工作量、串行 worker 始终有输入且忽略导出与调度开销时，服务能力分别约 13.8 和 13.0 帧/秒。这一估算给出了当前路径在该负载下的改进量级，屏幕更新率还由生产者和 UI 共同决定。

## 已实现的改动与测量边界

### SCRFD 输入缓冲对照

在 API 36 x86_64 模拟器上，使用 ORT Android 1.24.3 和上表 SCRFD SHA-256，对 319×479 输入交替执行两条路径。每种路径丢弃 8 次预热并统计 24 组预处理结果，包含缩放、归一化及向 ORT 缓冲写入。输入张量和 9 个输出在普通与居中回退路径逐项一致，交替变更图像尺寸后仍一致。

| 路径 | P50 批量复制 → 逐元素直接写入 | P95 批量复制 → 逐元素直接写入 |
| --- | ---: | ---: |
| 普通 | 6.03 → 73.25 ms | 10.12 → 83.35 ms |
| 居中回退 | 3.90 → 93.70 ms | 5.50 → 103.03 ms |

直接写入的候选省下了一个约 4.69 MiB 的堆数组，但在本环境显著增加了预处理延迟。应用维持批量复制作为默认路径。复跑命令需要预置本地 SCRFD 模型与 `parity.png` fixture。

```sh
adb shell am instrument -r -w -e scrfdBuffer true -e timing true pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation
```

| 改动 | 收益来源 | 验证边界 |
| --- | --- | --- |
| 合并 YUV 转换和直角旋转 | 同一色度水平对复用 U/V 读取及颜色偏移。90°、180°、270° 省掉中间 Bitmap 与第二遍变换，分析线程复用像素数组。 | 像素数组在相机会话内驻留，长度跟随该会话遇到的最大裁剪尺寸。整机 PSS、GC、温度和 FPS 由 A/B 实验确认。 |
| 分开采集转换、提交等待与传感器帧龄 | 帧表追加 `camera_copy_ns`、`worker_queue_ns` 与 `camera_callback_age_ns`。后者要求 Camera2 报告 REALTIME 时钟。 | 总延迟字段仍是回调至决策。CameraX 在回调前合并的帧超出应用回调丢帧计数的范围。 |
| 同 run ID 资源表 | 复用系统页既有约 2 秒采样。导出 CPU、PSS、线程数、PID 与单调时钟。原有分析命令自动关联。 | 仅导出帧表测量窗口内同后端的快照。若决策完成频率低于采样频率，中间快照可能被覆盖。CPU 反映采样差值窗口，PSS 受系统刷新和权限限制。空字段表示缺测。 |
| 首次绘制时间 | Perfetto 记录请求 ID、回调到绘制、决策到绘制及可用的传感器到绘制。 | 指标终点为 overlay Canvas 第一次执行。没有绘制的结果没有该时间点。屏幕呈现另用 FrameTimeline，采集时同时看 Android UI 卡顿。 |
| CameraX 背压对照 | 构建参数 `-PedgeVisionCameraBackpressure=keep-latest`（默认）和 `fifo-2`。帧表和 totals 记录该变量，分析按策略分组。 | FIFO 是深度为 2 的 CameraX 阻塞生产者策略，可能影响预览。比较时保持推理 worker 许可为 1。 |
| EdgeFace 离线图优化 | 基本 ONNX 图优化、哈希/体积、同输入配对延迟、向量误差和可选带标签对验证。 | 候选权重留在本地，应用默认使用仓库模型清单指定的模型。一个 fixture 可证明烟测通过，无法估计识别准确率。 |

以 1920×1080 裁剪为例，旋转帧每次少分配一块约 7.91 MiB 的 IntArray 和一张同等像素体积的中间 Bitmap。该数值是稳态每帧的分配流量估算。会话仍保留一块复用 IntArray，实际峰值与稳态 PSS 需要测量。

API 36 x86_64 模拟器的单项微基准使用生成的 strided YUV 数据，未加载模型。这里的 P50 改善为 29–48%，P95 改善为 21–63%。模拟器的绝对耗时和热状态无法代表手机。

| 裁剪尺寸 | 旋转 | P50 旧→新 | P95 旧→新 |
| --- | ---: | ---: | ---: |
| 640×480 | 0° | 50.56→35.70 ms | 71.93→51.98 ms |
| 640×480 | 90° | 64.51→33.41 ms | 141.62→52.77 ms |
| 1920×1080 | 0° | 334.99→229.13 ms | 470.68→372.11 ms |
| 1920×1080 | 90° | 562.18→331.74 ms | 1221.33→962.78 ms |

EdgeFace 主机实验使用 ORT 1.24.4 CPU、2 个 ORT 线程、1 个已有对齐样本、20 组预热与 200 组交错测量。原图 SHA-256 见上表，候选为 `3f68d418ff514d7c3ba37cf8e37a5c61e4a5b06bb0bab171f2fdffbb99553d9c`。原图 5,104,205 B，候选 5,102,376 B，减少 0.036%。两次 P50 分别为 2.055→2.014 ms 和 2.395→2.439 ms，方向不一致。该样本的归一化向量最大分量差为 0。保留原模型，准确率和 Android 端延迟等候真机与标签集复验。

本次三模型一致性检查最初失败，具体是 PAD fixture 的第 6400 项参考值为 5、Android 为 0。现有 Android 实现会在边缘平移完整上下文窗，Python 参考实现仍直接截断。修正 Python 后重建本地 fixture，SCRFD 输入及 9 个输出、PAD、EdgeFace、Local/Remote 路径均通过。模拟器上的 PAD 协调器、加密存储、Binder 死亡与恢复检查也已通过。

两种背压构建都在模拟器完成采集和导出。默认策略的 `fdf37fb4` 运行包含 62 个结果、382 个已交付回调和 8 个资源采样点，Perfetto 文件包含四项 overlay 计数。FIFO 的 `aebe4461` 是仅 3 个样本的冒烟运行。两次都使用 Android ORT 1.24.3 及上表的三模型哈希。原始记录位于 `.local/performance-avd`，这两次运行只用于确认策略标签与数据链路。

## 真机复验矩阵

1. **对照当前优化。** 同设备、前摄、画面、刷新率、构建类型、三模型哈希、ORT、线程配置及后端，交替运行 `72646d3` 与本次代码。先热身，再每格至少重复 5 次 30–60 秒，保留分轮结果。固定或记录照度、距离、功耗模式和起始热状态。在相同场景分别测对准单人、人脸缺失及近距离，保留 SCRFD 回退和误检统计。
2. **拆解前置等待。** 执行 `python benchmark/scripts/analyze.py FRAME.csv --output REPORT.json --chart REPORT.svg`，同目录存放 totals、resources CSV。对照回调率、窗口 FPS、成功帧率、丢帧率、转换和 worker 等待。仅在传感器时钟确认后报传感器帧龄。用 Perfetto 同时录 `camera_callback`、`frame_copy`、`scrfd_ort`、`face_backend`、`ui_render`、调度事件及 FrameTimeline，核对生产者阻塞、线程等待、跳过绘制的结果和实际呈现。可在各轮前运行 `adb shell dumpsys gfxinfo pro.edgevision.lab reset`，各轮后归档 `adb shell dumpsys gfxinfo pro.edgevision.lab framestats`。
3. **独立改变单个系统变量。** 固定后端和线程后比较 `keep-latest` 与 `fifo-2`。固定背压后比较 `-PedgeVisionProfile=baseline` 与 `single-thread`，再比较 Local 与 Remote。主要评价 P95 帧龄、有效 FPS、CPU/PSS、预览卡顿及丢帧。对双进程另外记录 Binder RTT，运行现有质量 instrumentation，跟踪 worker PID、死亡到重连、请求失败及恢复的首个成功请求。
4. **验证模型与功能。** 在经同意的独立标签集上分别记录识别 genuine/impostor 和真人、打印照片、屏幕活体场景，按类型报告分子、分母与置信区间。运行 `python tools/model_validation/compare_edgeface.py BASE.onnx .local/candidate.onnx INPUT.f32 --pairs PAIRS.csv`。输入使用现有工具产出的 big-endian EdgeFace CHW fixture，pairs 表为 `left,right,kind`，kind 是 `genuine` 或 `impostor`。候选只有在 Android 设备上达到相同识别阈值、活体门控与流程要求，并且可复测地改善延迟或资源占用后，才具备替换条件。
5. **回归验收。** 覆盖权限拒绝与恢复、前后台切换、旋转、快速切换 Local/Remote、注册和删除、Binder 终止及恢复、低光和多人。同步记录冷启动、连续运行、CPU/PSS、热状态、丢帧与 UI 卡顿。以逐像素一致、功能用例通过和同条件性能无退化作为上线依据。

相机单项验证入口是安装 app 与 test APK 后运行 `adb shell am instrument -w -e camera true -e timing true pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation`。逐像素测试覆盖四种直角旋转。耗时测试对 640×480 与 1920×1080 的 0°、90° 路径交替执行旧实现和新实现，丢弃 16 组预热，报告 30 组 P50/P95。该测试只覆盖相机转换，未加载模型。

Perfetto 文本配置包含以下数据源。录制时保持 Live 页面可见，并将 trace 与对应 run 的 CSV 一起保存。

```text
buffers { size_kb: 16384 fill_policy: RING_BUFFER }
duration_ms: 10000
data_sources { config {
  name: "linux.ftrace"
  ftrace_config {
    ftrace_events: "sched/sched_switch"
    ftrace_events: "sched/sched_waking"
    atrace_apps: "pro.edgevision.lab"
  }
} }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
```

在 Perfetto 中用 `overlay_request_id` 关联帧表 `request_id`，同一绘制位置读取 `overlay_callback_to_draw_ns` 和 `overlay_finish_to_draw_ns`。支持传感器时间域时还会出现 `overlay_capture_to_draw_ns`。利用 FrameTimeline 的实际帧轨道检查呈现时间与 jank 分类。
