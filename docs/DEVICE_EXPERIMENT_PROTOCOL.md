# Android 真机实验归档规范

## 目录与来源

使用仓库内已被 Git 忽略的 `.local/device-runs/`。探索性采集放入
`exploratory/<日期>-<设备代号>/`，保留原始导出批次和来源说明。正式实验放入
`controlled/<实验编号>/`，每个实验使用独立的 `protocol.md` 和 `manifest.csv`。
`raw/` 存设备原始 CSV，`logcat/` 存经筛选的实验诊断，`analysis/reports/`、
`analysis/tables/` 和 `analysis/plots/` 分别存报告、统计表和图。顶层
`analysis/` 保存跨批次或历史分析，`perfetto/` 保存经过隐私审查的跟踪数据。
正式报告只使用真实设备的受控实验数据。

## 采集与导出

1. 记录设备型号、Android/API、APK 对应 Git commit、ORT 版本、线程配置、实验场景和控制变量。固定机位、朝向和取景，冷启动与预热后的实验分开记录。每种配置至少进行三次独立会话。
2. 每轮在 Live 采集，结束后退出 Live 等待后台写完会话汇总。使用 `adb -s SERIAL shell run-as pro.edgevision.lab ls files/benchmark` 列出文件。SERIAL 仅用于选择设备，无需写入归档。
3. 用 `adb -s SERIAL exec-out run-as pro.edgevision.lab cat files/benchmark/FILE.csv` 读取原始字节。用支持二进制的重定向或 Python subprocess 的二进制 stdout，把它保存为从未存在过的文件。避免使用会重编码文本的 PowerShell 管道或旧版 PowerShell 重定向。帧级 CSV 和对应的 `*.totals.csv` 放在同一目录，保留原名和内部 run_id。只有会话总计的轮次也可归档。
4. 若设备提供 sha256sum，用 `adb -s SERIAL shell run-as pro.edgevision.lab sha256sum files/benchmark/FILE.csv` 核对设备哈希，并与 PC 的 `Get-FileHash -Algorithm SHA256` 比较。迁移历史目录时逐文件比对前后 SHA-256。需要重新导出时使用新批次目录。
5. 只保存性能和配置字段。实验日志仅保留经过检查的项目诊断，跟踪文件仅保留需要的性能事件。人脸图像、回放素材、特征向量、身份信息、设备序列号和凭据不进入归档。导出读取设备文件，无需清理设备。

## 清单字段

`manifest.csv` 使用 UTF-8，每个实际完成或中断且产出 CSV 的 run_id 一行。正式实验开始前只建表头；未知和不适用的值留空。

| 字段 | 定义 |
|---|---|
| run_id | CSV 内的运行标识，清单内唯一 |
| csv_filename | 原始帧级文件名；仅有总计时填写原始 totals 文件名 |
| backend_mode | lowercase local 或 remote |
| scenario | live_face、photo_replay、video_replay 或 multi_face |
| repetition | 从 1 开始的重复轮次 |
| lighting_condition / illuminance_lux | 光照条件与实测照度，未知照度留空 |
| subject_distance_cm / screen_distance_cm | 相机到真人或回放屏幕的测量距离，单位 cm |
| screen_brightness_percent | 回放屏幕设置的亮度百分比 |
| start_time / duration_seconds | 实际开始时间（ISO 8601，带时区）与采集时长（秒） |
| ort_threads / model_version | ORT intra-op 线程数和模型 SHA-256，按 SCRFD/PAD/EdgeFace 顺序用斜杠分隔 |
| device_model / ort_runtime_version | 可选列，设备型号和已独立核实的实际 ORT 版本 |
| notes | 预热、热状态、异常和缺失项等非敏感说明 |

分析器按 run_id 关联，并检查已匹配的原始文件名及双方均提供的配置字段。单批分析可传入清单中的部分 CSV。缺失的清单或 CSV 元数据保持缺失。没有 run_id 的早期帧级 CSV 仍可使用旧版参数分析。

## 分析与统计口径

从项目根目录运行，下例的文件名用实测文件替换。

```powershell
$trial = '.local/device-runs/controlled/EVL-20261130-DIM-01'
$csv = @(Get-ChildItem "$trial/raw" -File -Filter '*.csv').FullName
python benchmark/scripts/analyze.py @csv --manifest "$trial/manifest.csv" --output "$trial/analysis/reports/comparison.json" --chart "$trial/analysis/plots/comparison.svg"
```

- JSON 包含每轮端到端和阶段延迟的平均值、P50、P95、P99，单位 ns。百分位按 `ceil(p × n)` 取最近秩。阶段缺测时使用 null。SVG 对照展示各组每轮 P95 的均值。
- 成功率为会话总计中的 successful_frames / submitted_frames。它衡量处理成功率，正常完成的无脸或多脸检测也计为成功。它无法直接衡量活体准确率或攻击拦截率。
- 全会话丢帧率为 dropped_frames / camera_callbacks；采样窗口丢帧率沿用 dropped_frames / (processed_frames + dropped_frames)。它们只涉及应用侧丢弃，CameraX 内部丢弃未计入。
- 缺少会话总计时，成功率与全会话丢帧率无法获得。有总计但分母为零时，相应比例为 null。
- Local 和 Remote 按运行配置分别成组。提供清单时，场景、光照、距离和屏幕亮度也参与分组。组级统计使用每轮对应指标的等权平均。比较前检查控制变量是否一致，尤其是未知字段。
- 使用 `--output` 和 `--chart` 写入新文件，分析器拒绝覆盖现有目标。JSON 默认输出到 stdout。详见 [Benchmark 方法](BENCHMARK_METHODOLOGY.md)。
