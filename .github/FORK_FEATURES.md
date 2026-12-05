# Fork 独有功能保留清单

下列行为是稳定契约；上游同步时保留最新上游结构，以小钩子接入独立实现。不恢复已被上游删除的旧 UI 或未采用的实验功能。

| 功能 | 独立实现 / 最小接入 | 回归验证 |
| --- | --- | --- |
| 选中的供应商置顶，其余已配置 API Key 或有可用 OAuth 账号的供应商优先，组内顺序及当前选择不变；OAuth 凭据本地写入或删除成功后，以修订信号触发列表重读本地状态，不为此联网 | `ui/screens/providers/ProviderListOrdering.kt`、`ConfiguredProviderUiState.kt`；`agent/auth/ProviderCredentialSessions.kt` 发出进程内修订信号 | `ProviderListOrderingTest` 仅检查排序与配置判定；`ProviderCredentialSessionsTest`、`ConfiguredProviderUiStateTest` 分别检查修订信号和列表状态更新 |
| 用量标题采用 K/M/B 缩写时，明细另列「精确合计」；统计仍只按已加载的数据计算 | `ui/components/chat/TokenAmountFormat.kt`、`ChatStatsPopover.kt` | `TokenAmountFormatTest`、`ExactTokenTotalDetailTest`：缩写阈值、进位与本地化精确合计 |
| 正式 / Debug 安装身份均独立于上游，三者可共存安装 | `core/ForkPackageIdentity.kt`、`gradle/fork-debug.gradle`；清单权限、authority 与安装包标识同步；自身画布路由与 ColorOS 后台设置使用实际包名 | `ForkComponentIdentityTest`、`AssistantBindingTest`、`CanvasRoutingPolicyTest`、`EntrySurfaceGuardTest`；实际 Debug / Release APK 权限、authority、组件类名验证 |
| 只有用户点按完成通知的「继续处理」，才按明确的 `job_id` 向原会话提交纯文本；不消费草稿或附件，不自动读取或附带日志。确认未受理时可再点按，投递结果不明时不盲目重发 | `agent/terminal/TerminalJobWakePrompt.kt`、`BackgroundCommandNotification.kt`；`ui/state/AgentAppState.kt` 负责独立提交 | `TerminalJobWakePromptTest`、`MainActivityLaunchRequestsTest`、`AgentAppStateTerminalJobWakeTest`：任务与会话绑定、草稿隔离、重试与去重 |
| tok/s 按请求配对输出 token 与客户端内容到达时间，不是服务端解码速度；混合口径或缺少可靠到达窗口时，以配对的端到端吞吐显示 `≈`，无可靠配对则不显示 | `agent/model/ModelRequestTiming.kt`、`TurnMetricsAccumulator.kt`；`ui/model/TokenSpeed.kt` | `ModelRequestTimingTest`、`TokenSpeedTest`：到达窗口、混合请求与缺失数据的降级 |

| 文本脱敏设置独立成页：由原内联对话框改为 `AppRoute.PrivacyMasking` 独立页面，标题／返回／滑动返回走既有导航；开关与规则项行为不变，wire 预览仅 Debug 编译期存在 | `ui/screens/settings/PrivacyMaskingScreen.kt`；`ui/navigation/AppRoute.kt` 增 `data object PrivacyMasking`；`ui/app/AgentAppRoot.kt` 挂 entry；`ui/app/AgentAppShell.kt` 的 `titleForRoute` 补分支 | `PrivacyMaskingNavigationTest`：路由为 NavKey、backStack 序列化往返、push/pop、去重；`PrivacyMaskingPrefsTest`：五键读写与 JSON⇄多行兼容 |
| 脱敏记录（Room，仅安全元数据）：时间戳／用途／结果／类别计数／会话短哈希，禁存原文与占位符映射；7 天 TTL、500 条上限、可清空 | `data/db/PrivacyMaskingRecordEntity.kt`、`PrivacyMaskingRecordDao.kt`；`agent/privacy/PrivacyMaskingRecordRepository.kt`、`PrivacyMaskingTypes.kt`、`PrivacyMaskingPurposeMapping.kt`、`PrivacyMaskingRecordUi.kt`；`data/db/EtaDatabase.kt` 升 v32 加 `MIGRATION_31_32`；写入口仅在 `PrivacyMaskingProviderClient` 的 `record()`，DryRun 不写 | `PrivacyMaskingRecorderTest`（安全元数据、倒序、TTL、上限保最新、clearAll、dryRun 不写、短哈希不可逆）、`PrivacyMaskingReportTest`（类别计数聚合、不含原文、空报告） |
| 仅 Debug 的脱敏诊断日志：编译期 `BuildConfig.DEBUG` 门禁 + 可注入 Sink，只输出用途／结果／清理原因／异常类型名，Release 剥离 | `agent/privacy/PrivacyMaskingDiagnostics.kt`；调用点在 `PrivacyMaskingProviderClient.complete()` 的清理出口 | `PrivacyMaskingDiagnosticsTest`：四类安全文案、空报告零产出、failure 只记类型名 |
| 会话生命周期 7 路径清理：完成／异常／取消／超时／会话替换／未解析占位符／签名拒绝统一走 `try/finally`，冲刷缓冲残余防泄漏 | `PrivacyMaskingProviderClient.complete()`；`TextPrivacyMasking.kt` 的 `PrivacyStreamRestorer.clearAll()` | `PrivacyMaskingSessionLifecycleTest`：各路径清理／forget 一次、会话替换清旧会话、`clearAll` 冲刷 |
| 所有发往模型的文本请求在序列化前做本地可逆脱敏：凭据替换为每会话不透明占位符，响应与流式增量在本地还原；协议字段与图片／音频载荷不扫描，签名绑定内容不可改写时拒绝发送而不是明文外发 | `agent\/privacy\/TextPrivacyMasking.kt`（检测、占位符、JSON 遍历、流式还原）、`agent\/privacy\/PrivacyMaskingProviderClient.kt`（Provider 边界与会话映射表）；在 `AgentModelClient`、`ConversationTitleGenerator`、`SpeechTranscriptRefiner` 的 provider 默认值处接入 | `TextPrivacyMaskingTest`：凭据稳定映射与还原、个人信息开关与例外、有界正则拒绝不安全模式、JSON 结构／媒体保留、签名内容拒绝、跨增量占位符拼接、未知占位符与 `clear()` |

Kotlin 文件路径以 `app/src/main/kotlin/io/github/mangi/eta/` 为前缀；对应测试在 `app/src/test/kotlin/io/github/mangi/eta/`。

## 配置与 namespace 边界

- 翻译资源放在各语言目录的 `fork_strings.xml`，不修改上游默认 `strings.xml`，也不定义重复同名资源期待文件顺序覆盖。
- 文本脱敏只覆盖模型推理请求的文本内容。图片、音频等媒体载荷按设计原样放行；生图提示词、TTS 朗读文本、语音识别上传等独立通道尚未接入该边界，属于后续增量，不应被描述为「全部请求已脱敏」。
- 占位符映射只在进程内存中；不持久化、不导出、不写日志。进程重启或会话清理后旧占位符无法还原，响应中出现无法还原的占位符会被判为可疑并拒绝。
- 安装身份和 fork 应用版本由外置 `gradle/fork-debug.gradle` 的 `finalizeDsl` 在上游 `defaultConfig` 后覆盖；Release 为 `io.github.mangi.etafork`，默认 Debug 为 `io.github.mangi.etafork.debug`。上游 `app/build.gradle.kts` 与 `namespace` 保持不变。
- 现有 `-Peta.applicationIdSuffix=.debug` 保持兼容。省略此属性默认 `.debug`；显式空值 `-Peta.applicationIdSuffix=` 仅用于 CI 的正式包名 Debug 测试夹具，不代表可分发的正式 Release。非空值必须是合法点前缀包名后缀，空白或非法值直接失败；此属性不影响 Release。
- CI 的 `standard` 变体使用空后缀验证正式安装身份的 Debug 单测 / Lint / APK，同时构建并校验真正的无签名 Release APK；`isolated` 不传属性验证默认 Debug，并检查显式 `.debug` 兼容性。标准测试产物不能冒充签名正式版；候选验证不读取签名 Secrets。
- Kotlin namespace 和实现类保持 `io.github.mangi.eta.*`。正式助理组件为 `io.github.mangi.etafork/io.github.mangi.eta.agent.voice.EtaVoiceInteractionService`，Debug 为 `io.github.mangi.etafork.debug/io.github.mangi.eta.agent.voice.EtaVoiceInteractionService`，两者均不能使用相对 `.agent...`。
- 清单中的相对实现类由 AGP 以原 namespace 解析；CI 从实际 APK 检查所有本应用组件及语音 XML 的完整类名、包名派生 authority 和签名权限。固定 action / extra / IPC 方法名属于稳定协议，不随安装包名替换。
- 改包名会创建独立应用，不自动继承旧包的数据、权限、默认助理或 LSPosed 启用状态。请先用应用已有备份 / 导出能力保留所需数据，再在新安装中导入和重新授权；本改动不自动安装、卸载或迁移设备数据。
- 可共存安装不意味着可同时激活多个 LSPosed 模块；系统入口与无障碍保护的多模块运行未在本次迁移中验证。
- fork 应用主版本号跟随上游 `defaultConfig` 的默认 `versionName`，fork 修改以 `+mod.<revision>` 构建元数据体现（当前 `4.0.0+mod.2`）；`versionCode` 保持独立日期递增（当前 `2026113004`），只增不减。保留 Debug 的 `-debug`、`Eta Build` 非标签构建的 `+<短提交 SHA>` 和 `Eta-v<versionName>.apk` 文件名约定；标签构建的 Release 文件名为 `Eta-v4.0.0+mod.2.apk`。

## 更新检查与签名发布

- 更新入口按构建类型区分：Debug 打开 [fork Releases](https://github.com/HeartSprinkles/Eta/releases)，不做应用内检查；Release 将已安装版本与本 fork 最新公开正式版比较。页面和 API 地址均由 `.github/fork-maintenance.json` 的 `origin` 派生，不回退到上游。
- Release 检查不包含草稿；HTTP 404 提示无可用更新，其他 HTTP、网络或响应错误仍提示检查失败。版本比较按 SemVer 区分预发布与正式版；除 `+mod.<revision>` 外忽略两端合法构建元数据，双方都带 mod 序号时才按序号比较。`AppUpdateCheckerTest` 检查构建类型路由、配置地址、响应及版本比较。
- 标签工作流在上传前用 `apksigner` 验证签名，再通过 `verify_apk.py io.github.mangi.etafork release --apk <签名 APK>` 对同一个文件校验实际包名、组件、签名权限和 authority；元数据或无签名 CI 夹具不能代替这一步。通过相关检查后仅创建草稿，正式发布由维护者手动执行。参见 [Fork 发版流程](UPSTREAM_SYNC.md#fork-发版)。
