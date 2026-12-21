# EdgeVisionLab

[English](README.md) · [系统架构](docs/ARCHITECTURE.md) · [真机实验](docs/BACKPRESSURE_DEVICE_CN.md) · [模型部署](docs/MODEL_VALIDATION.md) · [贡献指南](CONTRIBUTING.md)

**用 Android 前置相机观察操作系统如何影响实时推理。** EdgeVisionLab 在手机上完成检测、活体判定和本地人脸匹配。你可以切换线程与进程配置，观察每一帧在哪里等待、何时被丢弃，以及结果到达时画面已经过去了多久。

## 为什么处理的帧更多，响应却更慢？

同一台手机上，无界 FIFO 每秒完成 7.89 帧，但推理线程一直在处理积压的旧画面。默认策略只允许一帧进入处理流程，线程忙时在像素转换前丢弃新帧。两组的平均排队时间分别为 **1,167 毫秒和 0.12 毫秒**。

| 应用层策略 | 窗口内完成帧/秒 | 响应 P95 均值 | 停止投递后平均排空时间 |
| --- | ---: | ---: | ---: |
| 无界 FIFO | 7.89 | 2,335.44 ms | 2,384.39 ms |
| 固定单许可（默认） | 6.11 | **164.26 ms** | 91.84 ms |
| 动态采样＋单许可 | 6.33 | 169.99 ms | 88.07 ms |

数据来自一台 22021211RC（Android 12，ONNX Runtime 1.24.3），单人、单进程，每组 3 轮，每轮接收 3 秒回调。响应从相机分析回调计到推理结束，含排空期完成的帧，不含传感器和界面绘制。该实验不读写身份库。不同策略收到的回调数不同，结果仅描述这次短时负载。

[逐轮记录、模型 SHA-256、失败批次与复现命令](docs/BACKPRESSURE_DEVICE_CN.md) · [背压回放](docs/BACKPRESSURE_REPLAY_CN.md) · [首次匹配与持续性](docs/IDENTITY_RESPONSE_CN.md)

## 一帧画面经过哪些步骤

```mermaid
flowchart TD
    C[CameraX 前摄] --> Q{允许处理这一帧吗}
    Q -->|忙或跳过| X[释放图像]
    Q -->|是| D[YUV 转换与 SCRFD 检测]
    D --> V[预览叠加]
    D --> F[裁剪与五点对齐]
    F -->|本进程| L[本地推理]
    F -->|AIDL 传递裁剪图| R[私有 Binder 进程]
    L --> P[MiniFASNetV2 活体判定]
    R --> P
    P -->|通过| E[EdgeFace XXS 特征提取]
    E --> M[主进程连续帧匹配]
    T[本机加密模板] --> M
```

| 想观察什么 | 从哪里开始 | 实现入口 |
| --- | --- | --- |
| 忙时丢帧、镜像和预览框 | 实时页观察前摄，系统页切换动态调频 | [CameraFeed](app/src/main/java/pro/edgevision/lab/CameraFeed.kt) · [视觉模块](core/vision) |
| 同一人转头后能否持续匹配 | 人员页按[三角度注册指南](docs/MULTI_VIEW_IDENTITY.md)采集 | [推理模块](core/inference) · [模板存储](app/src/main/java/pro/edgevision/lab/FaceIdentityStore.kt) |
| 跨进程调用和故障恢复 | 系统页切换本地与远程，观察 PID 和 IPC 耗时 | [Binder 实现](core/ipc) · [进程与线程](docs/PROCESS_AND_THREAD_MODEL.md) |
| 哪个阶段拖慢了响应 | 实验页导出计时表，按[实验方法](docs/BENCHMARK_METHODOLOGY.md)分析 | [帧记录](core/benchmark) · [分析脚本](benchmark/scripts) |

## 快速运行

准备 JDK 21、Android SDK 36、Build Tools 35.0.0 和 platform-tools。项目自带 Gradle 8.14 Wrapper，使用 AGP 8.13.1。设备需 Android 9（API 28）或更高版本，带前置相机并开启 USB 调试。以下命令在仓库根目录运行。macOS 和 Linux 将 `.\gradlew.bat` 换成 `./gradlew`。

**先看预览。** 无需下载模型。将 `DEVICE_SERIAL` 换成第一条命令显示的设备序列号。

```powershell
adb devices
.\gradlew.bat :app:assembleDebug
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

打开应用并授予相机权限。此时可以看到前摄预览和模型状态。缺少权重时无法检测、注册或匹配。

**再启用推理。** 阅读[各模型使用条件](docs/PRIVACY_AND_LICENSES.md)，按[部署指南](docs/MODEL_VALIDATION.md)使用 Python 3.12 下载并转换模型。安装脚本只负责将本地文件复制到 Debug 应用，完成后需重新打开应用。

```powershell
python tools/model_validation/install_android_models.py --serial DEVICE_SERIAL
```

只让一位同意参与的人入镜。进入人员页，输入化名，选择场景并开始多角度注册。依次正对、转向一侧、再转向另一侧。回到实时页观察连续帧匹配，实验结束后可在人员页删除模板。

## 验证与适用范围

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :core:vision:test :core:inference:test :core:benchmark:test
python -m unittest discover -s benchmark/tests -v
python tools/check_distribution.py --apk app/build/outputs/apk/debug/app-debug.apk
```

[CI](.github/workflows/android-ci.yml) 在无模型环境下运行构建、静态检查、单元测试和 API 31 模拟器检查。真机精度需另测。已有[单人戴镜观察](docs/EYEWEAR_DEVICE_CN.md)，独立未注册者测试和跨设备校准仍待完成。项目用于教学和研究，请勿用于门禁、支付或解锁。[精度实验设计](docs/ACCURACY_EXPERIMENT.md) · [设备验收清单](docs/DEVICE_VALIDATION_CHECKLIST.md)

## 隐私与许可

应用不申请联网权限。模板保存在本机，密钥由 Android Keystore 管理。实验导出可能包含设备信息和相似度分数，请将原始记录、媒体和特征留在本地。

项目原创代码、文档和矢量图标采用 [Apache-2.0](LICENSE)。第三方组件保留各自的许可。仓库不提供模型权重，源码许可不授予模型的商业使用或再分发权。详见[第三方声明](NOTICE)与[模型及数据说明](docs/PRIVACY_AND_LICENSES.md)。
