# Fork 变更记录

应用发布与维护工具独立编号；下列应用说明用于准备发布，不代表版本已公开。

## 应用发布说明

### 未发布

- 后台命令完成后的续跑只在原会话空闲时启动；原会话正在运行或压缩（任务进行中）时不再进入消息队列，也不自动续跑，任务结束后可再手动点按通知的「继续处理」。

### 4.0.0+mod.4

Android `versionCode=2026121001`。

- Agent 派发后台命令时可命名，运行通知显示任务名，结束通知只报状态。Agent 可按任务选择自动续跑原会话，手动「继续处理」保留。
- 单轮和会话的 tok/s 计算及显示恢复为上游实现；K/M/B 用量缩写和「精确合计」保持不变。
- 接入 API 102 热重载，仅允许已成功安装识屏 Hook 的小爱进程接管；首次从不支持热重载的版本升级仍需重启目标进程。尚未做真机热重载验证。
- 新增项目协作指南 `AGENTS.md`。

### 4.0.0+mod.3（已发布）

版本号为 `4.0.0+mod.3`，`versionCode=2026120901`。

- 同步上游至 `1f9164bf`，加入项目分组和模型级协议、地址覆盖；供应商管理页采用上游手动排序。
- 上游 Room v35 兼容旧 fork v31、v32 和 v33；补齐项目、模型级覆盖、最大输出与思考字段，并清理旧脱敏记录表。
- 移除 fork 添加的模型文本脱敏、设置与预览、脱敏记录和专用诊断。模型文本不再经过 fork 的拦截、替换或还原；上游权限控制和日志保护不变。
- 旧脱敏配置不再读取；迁移不清理其他偏好或应用数据。

### 4.0.0+mod.2（已发布）

主版本号跟随上游默认 `versionName`，fork 修改以 `+mod.<revision>` 构建元数据体现；`versionCode` 独立日期递增至 `2026113004`（上一版 `2026113003`）。本阶段为文本脱敏的界面与可观测性增量，未改变脱敏算法边界。

- 文本脱敏设置由内联对话框拆为独立页面 `PrivacyMaskingScreen`，经 `AppRoute.PrivacyMasking` 接入导航（标题、返回、滑动返回均可用）；行为与开关项与原对话框一致，wire 预览仍只在 Debug 编译期存在。
- 新增脱敏记录（Room 表 `privacy_masking_records`，`EtaDatabase` 升到 v32 并附 `MIGRATION_31_32`）：只记录安全元数据——时间戳、用途、结果、各脱敏类别命中计数、会话短哈希（SHA-256 前 12 字节 hex）；不记录任何原始匹配值、请求／响应正文、占位符映射、完整 session／会话 ID、自定义词或正则正文。默认保留 7 天、最多 500 条、超出删最旧，并支持一键清空；页面新增「脱敏记录」区展示与清空。
- 新增仅 Debug 生效的诊断日志 `PrivacyMaskingDiagnostics`：编译期 `BuildConfig.DEBUG` 门禁，输出只含用途枚举、结果枚举、清理原因、异常类型名（`safeLogType()`），经可注入 Sink 写出，Release 整段剥离。
- 会话生命周期清理统一到 `PrivacyMaskingProviderClient.complete()` 的 `try/finally` 出口：完成（COMPLETED）、异常（FAILED）、取消（CANCELLED）、超时（TIMEOUT）、会话替换（SESSION_REPLACED）、未解析占位符（UNRESOLVED_TOKEN）、签名拒绝（REJECTED_SIGNED_CONTENT）七条路径均清理会话映射；异常／取消／超时路径用 `PrivacyStreamRestorer.clearAll()` 冲刷缓冲中可能含半个占位符的残余，防止会话态泄漏。
- 补齐六类测试：`PrivacyMaskingReportTest`、`PrivacyMaskingRecorderTest`、`PrivacyMaskingDiagnosticsTest`、`PrivacyMaskingSessionLifecycleTest`、`PrivacyMaskingNavigationTest`、`PrivacyMaskingPrefsTest`；Fork Check 的 standard / isolated / 维护安全三 job 全绿。

### 4.0.0+mod.1（已发布）



主版本号跟随上游默认 `versionName`，fork 修改以 `+mod.<revision>` 构建元数据体现；`versionCode` 保持独立日期递增（`2026113003`）。此前 `4.1.0`／`4.1.1` 为旧编号，未公开发布。

- 只有点按完成通知的「继续处理」才按对应任务 ID 向原会话续跑。不消费草稿或附件，不自动读取或附带日志；确认未受理可再次点按，投递结果不明不重发。
- tok/s 只用同一请求配对的输出 token 与客户端内容到达时间，不代表服务端解码速度。混合或缺少可靠到达窗口时显示 `≈` 端到端吞吐；无可靠配对则不显示。
- OAuth 凭据本地写入或删除成功后，用进程内修订信号刷新供应商列表；列表只重读本地状态，不为此联网。
- 用量标题采用 K/M/B 缩写时，明细补「精确合计」，统计范围仍限于已加载的数据。
- Debug 从设置打开 fork Releases；Release 将已安装版本与 fork 最新公开正式版比较，按 SemVer 区分预发布与正式版；除 `+mod.<revision>` 外忽略两端合法构建元数据，双方都带 mod 序号时才按序号比较。
- 新增本地文本脱敏：发往模型服务商的文本请求（聊天、上下文压缩、标题生成、语音转写纠错、子智能体）在序列化前把检测到的凭据替换为不透明占位符，响应与流式增量在本地还原。协议结构字段与图片／音频载荷保持原样；签名绑定的思考块不改写，若其中含需脱敏文本则阻止该请求而不是明文外发；脱敏失败不会退回原文发送。
- 脱敏默认只开启高置信度凭据规则；个人信息检测（邮箱、中国大陆手机号）默认关闭，可另配自定义词、有界正则与例外项，并提供只在本地处理的预览。映射仅存在于进程内存、按会话隔离，不写入历史、导出或日志。
- 修正占位符与有界重复正则中未转义的字面量 `}`：Android 的 ICU 正则会直接拒绝，JVM 单元测试则会放行，因此在真机上会于类初始化阶段崩溃。现已改为显式转义，并在真机复验。

### 4.1.0（对照基线，相对 `v4.0.0`）

本版本包含多项兼容新增功能，因此按 SemVer 递增次版本；Android `versionCode` 为 `2026113001`。

- 供应商列表将当前选中项置顶，其余已配置 API Key 或可用 OAuth 的供应商紧随其后，不改变组内顺序或当前选择。
- 用量标题使用 K/M/B 缩写，明细保留精确数值；新增 token 吞吐读数。
- 后台命令完成通知新增「继续处理」入口。
- Release（`io.github.mangi.etafork`）和默认 Debug（`io.github.mangi.etafork.debug`）独立于上游安装。换用新包名不会自动继承旧应用的数据或系统授权。
- 更新源指向本 fork 的公开正式 Release，不包含草稿。

## 维护工具与协议

### 1.2.0

- 新增签名 Release 身份闸门：上传前，对同一个实际 APK 验证签名，并校验正式包名 `io.github.mangi.etafork`、组件命名空间、权限和 authority。
- `verify_apk.py` 新增可选 `--apk` 来绑定待验证的实际文件，要求它与 Gradle 输出元数据指向同一 APK；原位置参数调用方式保持兼容。
- 明确从已验证的 `custom-main` 精确 SHA 创建新发版标签的流程；标签工作流在检查通过后仅创建草稿，不替代维护者手动发布。

### 1.1.0

- 新增 fork 安装身份配置：Release 为 `io.github.mangi.etafork`，Debug 默认 `io.github.mangi.etafork.debug`；外置 overlay 在上游 DSL 完成后覆盖，namespace 与完整实现类名保持原值。
- 保持显式 `.debug` 后缀兼容，增加显式空后缀的 CI 专用正式包名 Debug 夹具；校验默认 Debug 和真正的无签名 Release APK，候选不接触发布签名 Secrets。
- 增强实际 APK 所有组件、语音 XML、签名权限和 authority 隔离验证，并增加验证器回归测试。
- 自身画布路由、ColorOS 后台设置使用实际安装包名；保留稳定 action / extra / IPC 协议字符串，补充两种 fork 安装身份的组件回归用例。
- 改包名是独立安装，不自动继承旧包数据或系统授权；此次维护协议更新未创建新的应用发版标签。

### 1.0.0

- 建立 `upstream-tracking` / `custom-main` / `feature/*` 三层分支职责；跟踪分支只快进，定制线性 rebase。
- 重建三个独立定制提交，隔离供应商排序、用量格式化与 Debug 安装标识；移除旧 merge 同步方案在新主线中的作用。
- 新增只读双变体验证、快进/rebase/冲突/精确 lease 安全测试与每周同步工作流。
- 提升定制前保留远端备份；旧分支、原 SHA 和备份 tag 留作回滚。
- 新增本地 Git hooks 与服务端 tracking 规则。
