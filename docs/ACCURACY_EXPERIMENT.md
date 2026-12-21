# 活体与身份识别的真机实验

每个定时 Benchmark 会话只放入一次呈现和一名参与者。各轮使用相同设备、版本、配置、采集时长、距离与光照。先预热，再以交错顺序采集真人、打印照片、屏幕静态照片和屏幕视频。用经同意的参与者与本地素材，固定注册库并分别测试已注册和未注册真人。每轮完成后记录结果类别，图片、特征、参与者身份和注册库留在本地。

帧表和 totals 放在同一目录。新建本地 `labels.csv`，首行为 `run_id,presentation,identity,observed_match`，每个 run 恰好一行。

| 字段 | 取值 |
| --- | --- |
| run_id | 定时实验导出中的标识 |
| presentation | `live`、`printed_photo`、`screen_photo`、`screen_video` |
| identity | 真人识别试次填 `enrolled` 或 `unenrolled`，其余填 `na` |
| observed_match | `none`、`correct`、`wrong`、`correct_and_wrong` 或 `na`。测试员观察应用显示并记录类别，省略身份名称。未注册者出现匹配时填 `wrong`。 |

真人选择 `live_face`。打印与静态屏幕选择 `photo_replay`，两种介质由标签进一步区分。屏幕视频选择 `video_replay`。使用同组固定时长和明确的开始、结束规则。遇到缺帧、未检测、模型故障或判定不充分时，保留整轮数据及原因。

```powershell
$study = '.local/device-runs/controlled/accuracy-01'
$frames = @(Get-ChildItem "$study/raw" -File -Filter '*.csv' |
    Where-Object Name -NotMatch '\.(totals|resources)\.csv$').FullName
python benchmark/scripts/analyze_accuracy.py @frames --labels "$study/labels.csv" --output "$study/accuracy.json"
```

- **PAD。** 每轮中出现一次已确认活体即记为通过。完整导出中仅有明确拒绝时才记为拒绝，其他未确认试次记为 inconclusive。报告分别给出打印、静态屏幕和视频的误通过数，以及真人误拒数。APCER/BPCER 字段使用各组可判定试次作为分母，同时报告 inconclusive 数量。这是本项目的试次级口径。
- **身份识别。** 分母只包含具有匹配或低于阈值证据的真人试次。未注册者的任意匹配计为误接受，已注册者无正确匹配与曾匹配错误身份分开报告。PAD 未通过、模板或存储异常及缺少有效证据的试次另计，并保留失败计数。
- **记录边界。** 工具要求完整的 run 标签集合、定时实验标记、会话总计、三模型 SHA-256 和 ORT 版本。报告按运行配置分开。测试员的识别记录与匿名 MATCHED 诊断交叉核对。

真机标签集、正式样本量和结果仍待录入。已有模拟器记录仅用于验证导出与统计流程。[真机验收](DEVICE_VALIDATION_CHECKLIST.md)

## 固定单身份库的验证曲线

保持同一 APK、设备、模型、模板、时长和场景。注册者和未注册者分别单独入镜，每人多次采集，分开校准集与留出测试集，不要把同一人的帧随机拆分。每轮一个计时导出，按上文标注，不允许多人混入。使用 --single-identity 表明已人工核实这些条件，工具无法从匿名文件推断参与者。

~~~powershell
python benchmark/scripts/verification_roc.py @frames --labels "$study/labels.csv" --single-identity --out "$study/verification-01"
~~~

report.json 的 results 包含应用实际试次误接受、未正确匹配、错误身份和不可判定数。ROC 单独评估连续两帧分数。每轮取相邻帧较低分的最大值，无分数或间隔超过 750 ms 断开。无有效对的试次列在 no_pair。此代理分数不能完整重放内存中的特征连续性检查。两组均有有效试次才生成 roc.svg 和 AUC。未注册样本不足时不推断安全性，不自动改变线上阈值。
