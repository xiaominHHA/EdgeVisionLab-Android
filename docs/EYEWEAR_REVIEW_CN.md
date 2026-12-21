# 眼镜与虹膜方案评审

本轮目标为改善普通前摄下的注册质量和跨外观识别。GitHub 星数取自检索时的项目页快照，可能变化。代码、训练数据、模型文件和演示素材分别审查。

|候选|可借鉴的功能|采用决定|
|---|---|---|
|[GazeTracking](https://github.com/antoinelame/GazeTracking) · 约 2.7k 星 · MIT|瞳孔定位、视线估计|作为眼部定位参考。[实现](https://github.com/antoinelame/GazeTracking/blob/master/gaze_tracking/gaze_tracking.py)依赖 dlib 68 点文件，[dlib 示例](https://dlib.net/face_landmark_detection_ex.cpp.html)提示训练数据有商业使用限制。未引入代码或文件。|
|[Open Iris](https://github.com/worldcoin/open-iris) · 约 427 星 · MIT|从虹膜图像构建识别流程|作为虹膜实验参考。当前输入为整张 112×112 对齐人脸，未验证独立虹膜纹理分辨率，也未核实所有模型再分发范围。|
|[Glasses Detector](https://github.com/mantasu/glasses-detector) · 约 130 星 · MIT|眼镜分类与分割|候选中与眼镜场景最直接。未确认所需权重和数据的再分发条件，未作为运行依赖。|

## 当前实现

应用保留 SCRFD、MiniFASNetV2 和 EdgeFace。眼镜状态由注册者选择。眼区提示来自已有对齐图，不能推断是否戴镜。两块 24×16 眼区中任一块有至少 39 个亮度不低于 245 的像素时提示强光。面部中心区平均亮度低于 40 或高于 225 判为曝光不足或过强，四邻域拉普拉斯均方低于 12 提示模糊。仅作为采集提示及注册筛选，未改变活体或身份阈值。深色镜框、肤色、对焦和光源会影响启发式规则。单元测试只验证合成图上的规则。

## 后续准入

引入新模型前要能锁定来源、版本、哈希和权重许可，核对 Android 算子和内存开销。固定模板和设备，在独立参与者上分别测量戴镜、摘镜、侧光和反光，报告漏提示、误提示、首次匹配、误接受、误拒绝及延迟。现阶段不宣称虹膜认证或商业级生物识别能力。
