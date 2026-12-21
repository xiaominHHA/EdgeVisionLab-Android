# 三模型 ONNX 图结构审查

从本地模型读取主图元数据，记录 SHA-256、opset、输入输出及算子数量。已用 Netron 9.3.9 在本机渲染下表四份模型图，并逐一核对模型名。表中数量来自主图元数据。权重、详细清单和本地渲染记录保存在 `.local`。

| 模型 | Opset | 输入 → 输出 | 主图节点 | 主图算子 |
| --- | ---: | --- | ---: | --- |
| SCRFD 500M | 11 | 动态 H/W 的 RGB 张量 → 9 个输出，分三档 stride 的分数、框与五点 | 146 | 60 Conv，41 Relu |
| MiniFASNetV2 | 17 | `[batch,3,80,80]` → `[batch,3]` | 98 | 49 Conv，33 PRelu |
| EdgeFace XXS | 17 | `[1,3,112,112]` → `[1,512]` | 516 | 136 Constant，45 Transpose，36 MatMul |
| EdgeFace 基本图优化候选 | 17 | `[1,3,112,112]` → `[1,512]` | 342 | 保留相同输入输出契约 |

SCRFD 文件的动态输入维度与安卓版现有 640×640 输入、输出布局要分别核对。直接改变输入大小会涉及锚点与后处理验收。MiniFASNetV2 的三分类输出及边缘裁剪决定活体实验的输入契约。EdgeFace 候选主图减少 174 个节点，但模型体积只少 1829 字节，两次主机延迟对照的方向相反。节点数记录图结构变化，设备延迟和精度需要独立测量。[优化对照记录](PERFORMANCE_REVIEW_CN.md)

```sh
python tools/model_validation/inspect_onnx.py .local/models/det_500m.onnx .local/models/MiniFASNetV2.onnx .local/models/edgeface_xxs.onnx --output .local/model-graphs.json
netron .local/models/edgeface_xxs.onnx
```

本次清单使用 `onnx==1.17.0`，与模型导出环境的版本一致。Netron 可展开节点、张量和子图。[Netron](https://github.com/lutzroeder/netron)

## Android 同机 A/B

测试 APK 通过应用现用的 EdgeFace 推理封装运行两份模型。将原图和候选图放到 app 私有 `files/edgeface-ab/baseline.onnx` 与 `candidate.onnx`。在同目录的 `inputs/` 中提供已对齐的 112×112 packed RGB 字节流，每文件 37,632 字节，扩展名 `.rgb`。可选的 `pairs.tsv` 表头为 `left<TAB>right<TAB>kind`，后续用输入文件名标识配对，kind 为 `genuine` 或 `impostor`。实验目录与应用默认模型目录分开。

```sh
adb shell am instrument -r -w -e edgeFaceComparison true -e rounds 40 pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation
```

也可从主机一条命令运行。装好同一次构建的 Debug 与测试 APK 后，脚本将模型和输入写入一次性 app 私有缓存，保存 JSON 后删除该次缓存。

```sh
python tools/model_validation/compare_edgeface_android.py --serial DEVICE_SERIAL --pairs .local/pairs.tsv --output .local/edgeface-ab.json BASELINE.onnx CANDIDATE.onnx INPUT_A.rgb INPUT_B.rgb
```

每个模型预热 12 次。测量阶段对同一输入交替执行两模型并轮换先后次序，轮数至少是输入数的两倍。归档 instrumentation 的 JSON 与成功退出状态。JSON 包含设备、线程、ORT 版本、两份模型哈希和大小、P50/P95、最小向量余弦相似度。提供带标签配对时，还输出两份模型使用同一应用阈值的 FAR、FRR、分子分母与决策翻转次数。对齐图、配对和嵌入不进入 Git。本实验覆盖识别模型调用和对齐输入上的配对决策，PAD 与整条摄像头路径由独立的真机协议覆盖。

API 36 x86_64 模拟器使用 ORT 1.24.3、两个线程和三个本地烟测输入，每模型测量 24 次。首次 P50 为 2.544→2.484 ms，P95 为 2.732→2.978 ms。通过主机入口重复后，P50 为 2.469→2.494 ms，P95 为 3.130→2.958 ms。两轮最小嵌入余弦均为 1，两个构造配对的决策均未翻转。由于延迟变化方向未复现，默认继续使用原图。真实标签集的识别误差与真机延迟需要另外报告。
