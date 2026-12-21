# EdgeVisionLab 深化范围

课程 PDF 的六项实验是基础验收。项目记录设计依据、复现入口和未采用方案的证据。同条件原始数据仅保存在本地。下面的进度以代码和验证结果为准。

| 范围 | 当前证据与完成条件 |
| --- | --- |
| 三模型基线与精度 | 模拟器已有三模型一致性检查，活体与识别已有按试次标注和统计的入口。真机仍需重复基线，并用独立标签集报告实际错误率。[真机精度实验](ACCURACY_EXPERIMENT.md) |
| 模型与内存 | 已有 EdgeFace 图优化、三模型图结构清单和 SCRFD 输入张量复用。EdgeFace Android A/B 支持同机交替运行、向量一致性和带标签配对的错误率汇总。SCRFD 继续使用批量复制。[模型图审查](MODEL_GRAPH_REVIEW_CN.md) · [性能对照](PERFORMANCE_REVIEW_CN.md) |
| 图像处理 | 已有相机转换逐像素测试与模拟器微基准。在原设备测转换和等待后，再做 SIMD 候选的端到端复验，覆盖 stride、奇数裁剪、旋转、色彩舍入及下游模型输出。 |
| 进程、线程和背压 | 模拟器已验证空闲恢复和确定性在途故障、许可归还及新 PID 回复，两种 CameraX 策略均通过冒烟。真机继续在持续负载下逐一改变后端、线程数和背压，测 RTT、帧龄、CPU/PSS 和丢帧。 |
| I/O 与卡顿 | Perfetto 分析器将应用绘制与 CSV 请求匹配，并按进程统计 FrameTimeline 呈现状态和卡顿分类。模拟器录制已读回，真机解释仍需固定场景和刷新率。 |
| 工程测试与报告 | API 36 x86_64 模拟器已覆盖 uiautomator2 定时实验、三份 CSV 归档、Home 后恢复控件、撤销及恢复相机授权、往返旋转和 60 秒连续回调。现有分析器校验归档，Plotly 输出离线报告。真机待复测，持续运行验收采用更长窗口。 |
| 开源发布 | 原创源码、文档和矢量图标采用 [Apache-2.0](../LICENSE)。第三方组件见 [NOTICE](../NOTICE)。模型权重、媒体、张量 fixture、数据库及凭证保存在 Git 之外。[贡献说明](../CONTRIBUTING.md) |

## 上游实现入口

- **libyuv** 的 Android YUV 转换可作为原生 A/B 候选。需核对取整、裁剪、平面 stride 和旋转语义，然后才评估 JNI 接入收益。[转换接口与 BSD 许可声明](https://chromium.googlesource.com/libyuv/libyuv/+/refs/heads/main/include/libyuv/convert_argb.h)
- **ONNX Runtime** 的 Java 张量接口是输入缓冲复用的直接入口。实现时按项目实际使用的 1.24.3 检查缓冲所有权和生命周期。[OnnxTensor 上游源码](https://github.com/microsoft/onnxruntime/blob/main/java/src/main/java/ai/onnxruntime/OnnxTensor.java)
- **CameraX** 已实现保留最新帧和帧关闭后的调度。用该源码界定哪些丢帧发生在应用回调之前。[ImageAnalysisNonBlockingAnalyzer 上游源码](https://github.com/androidx/androidx/blob/androidx-main/camera/camera-core/src/main/java/androidx/camera/core/ImageAnalysisNonBlockingAnalyzer.java)
- **uiautomator2、Plotly、Netron、pytest、Hyperfine** 分别对应设备交互、离线图表、模型图审查、主机侧回归和主机命令计时。当前代码已使用前两项。[uiautomator2](https://github.com/openatx/uiautomator2) · [Plotly](https://github.com/plotly/plotly.py) · [Netron](https://github.com/lutzroeder/netron) · [pytest](https://github.com/pytest-dev/pytest) · [Hyperfine](https://github.com/sharkdp/hyperfine)

## CI 与发布

分支推送和 PR 运行 Android 构建、Lint、JVM 测试、Python 测试和 API 31 模拟器的逐像素检查。工作流提供 Debug APK、SHA-256、测试 APK 及测试日志。像素测试使用生成数据，性能与精度验收使用项目的真机实验协议。

分支、PR 和版本标签均只触发验证，工作流没有发布权限。Debug APK 和测试 APK 作为短期 CI 产物用于验证。源码发行包不包含 APK 或模型。[工作流](../.github/workflows/android-ci.yml) · [模拟器 Action](https://github.com/ReactiveCircus/android-emulator-runner)
