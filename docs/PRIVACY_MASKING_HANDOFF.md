# 文本脱敏后续开发交接

更新时间：2026-12-05

这份文档用于在电脑上继续 Eta fork 的文本脱敏开发。当前正式版已经发布；本文把已完成证据、当前边界和下一阶段实现顺序分开记录。

## 当前仓库状态

- 仓库：`HeartSprinkles/Eta`
- 上游：`Mangi-11/Eta`
- 当前集成分支：`custom-main`
- 正式发布提交：`5c7b49dc`
- 正式标签：`v4.0.0+mod.1`
- 正式版本：`4.0.0+mod.1`
- 正式包名：`io.github.mangi.etafork`
- 当前正式 Release：<https://github.com/HeartSprinkles/Eta/releases/tag/v4.0.0%2Bmod.1>
- 正式 APK：`Eta-v4.0.0+mod.1.apk`
- 正式 APK SHA-256：`963b101a925159d548a2f5bf1a5bdc9498e32f244198874d12817a693ce50c26`
- `versionCode`：`2026113003`
- Debug 包名：`io.github.mangi.etafork.debug`

当前工作区以文档提交为目标继续推进。正式标签仍固定指向发布提交 `5c7b49dc`。之前一次未通过标签候选的提交 `71a71e41` 已保留为：

```text
backup/release-v4.0.0-mod.1-failed-71a71e41111eabfdc...
```

不要移动或删除这个备份标签。

## 已完成的脱敏功能

核心实现位于：

- `app/src/main/kotlin/io/github/mangi/eta/agent/privacy/TextPrivacyMasking.kt`
- `app/src/main/kotlin/io/github/mangi/eta/agent/privacy/PrivacyMaskingRequestProtector.kt`
- `app/src/main/kotlin/io/github/mangi/eta/agent/privacy/PrivacyMaskingProviderClient.kt`
- `app/src/main/kotlin/io/github/mangi/eta/agent/privacy/PrivacyMaskingDryRun.kt`

已覆盖的文本请求入口包括：

- 普通聊天请求。
- 上下文压缩请求。
- 对话标题生成。
- 语音转写纠错文本请求。
- 子智能体文本模型请求。

当前行为：

- 高置信度凭据默认检测并替换为每会话不透明占位符，例如 `{{ETA_API_KEY_<32hex>}}`。
- 可选检测邮箱和中国大陆手机号。
- 支持自定义词、自定义有界正则和例外词。
- 响应及流式增量在本地还原占位符。
- 图片、音频、视频、Base64 等媒体字段按设计原样放行。
- `signature`、`thought_signature`、`encrypted_content` 等签名或不透明字段不改写；若其中包含需要脱敏的内容，则阻止请求。
- 脱敏失败不会退回明文发送。
- 映射只存在进程内存，不写入会话历史、导出、日志或备份。
- 会话映射有容量限制、TTL 和清理逻辑。

现有设置键位于 `app/src/main/kotlin/io/github/mangi/eta/config/Prefs.kt`：

```text
AGENT_PRIVACY_MASKING_ENABLED
AGENT_PRIVACY_PERSONAL_DATA_ENABLED
AGENT_PRIVACY_MASKING_TERMS_JSON
AGENT_PRIVACY_MASKING_REGEX_JSON
AGENT_PRIVACY_MASKING_ALLOW_JSON
```

## 真机和 CI 验证证据

已完成的真机验证使用独立 Debug 包和本地 OpenAI-compatible 模拟服务，未修改正式版 provider 配置。

验证过：

- Debug wire 预览不再崩溃。
- Android ICU 正则兼容性问题已修复。
- 真实 `POST /v1/chat/completions` 请求成功到达本地模拟服务。
- 原始 API Key 未进入请求体。
- 原始邮箱未进入请求体。
- 原始中国大陆手机号未进入请求体。
- 自定义词未进入请求体。
- 有界正则 `订单号[A-Z]{3}-\\d{4}` 能替换 `ABC-1234`。
- 例外词独立填写到“保持原样的词”字段后保持原文。
- 模拟服务通过 SSE 回显消息，客户端成功还原响应内容。
- 模拟服务和手机操作权已释放。

### Android ICU 崩溃修复

提交 `71a71e41` 修复了 Android 真机才暴露的正则问题：

```text
PatternSyntaxException
\{\{ETA_[A-Z0-9_]+_[0-9a-f]{32}}}
```

Android 的 ICU 正则要求字面量 `}` 显式转义，JVM 单元测试没有捕获这个差异。修复涉及：

- 占位符正则。
- 有界重复正则。

不要把这个修复回退。

### 相关 Actions

- `Fork Check 47507197405`：`custom-main` 的 standard、isolated、维护安全检查通过。
- `Fork Check 47509321259`：测试稳定性修复后的 standard、isolated、维护安全检查通过。
- `Eta Build 47510572674`：正式标签构建通过。
  - Lint 与单元测试通过。
  - 签名 Debug/Release 构建通过。
  - `apksigner` 验证通过。
  - 正式包名和 APK 身份校验通过。
  - Release 草稿创建成功，之后已人工公开。

## 下一阶段目标：独立脱敏页面

当前规则编辑仍在 `SettingsScreen.kt` 的 `PrivacyMaskingSettingsDialog` 中。下一阶段应将它改成独立页面，类似 Magpie 的脱敏管理和记录页面。

建议新增：

```text
app/src/main/kotlin/io/github/mangi/eta/ui/screens/privacy/PrivacyMaskingScreen.kt
```

需要修改：

- `ui/navigation/AppRoute.kt`
- `ui/navigation/AgentNavigator.kt`
- `ui/app/AgentAppRoot.kt`
- `ui/screens/settings/SettingsScreen.kt`
- 三份 `fork_strings.xml`

页面建议结构：

```text
文本脱敏
├─ 脱敏发往 AI 模型的文本       开关
├─ 脱敏常见个人信息             开关
├─ 脱敏规则
│  ├─ 自定义词
│  ├─ 自定义正则
│  └─ 保持原样的词
├─ 本地预览
├─ Debug：生成 wire 预览
├─ 脱敏记录
└─ 清空记录
```

现有 Prefs 键必须保持兼容，不要因为换页面而更换配置格式。

Release 页面可以显示安全的聚合记录，但 Debug wire 预览入口必须继续限制在 `BuildConfig.DEBUG`。

## 下一阶段目标：脱敏记录

“脱敏记录”只记录安全元数据，不保存原文。推荐使用 Room，不要把历史记录放进 SharedPreferences。

建议新增：

```text
data/db/PrivacyMaskingRecordEntity.kt
data/db/PrivacyMaskingRecordDao.kt
data/repository/PrivacyMaskingRecordRepository.kt
ui/model/PrivacyMaskingRecordUi.kt
```

并修改 `EtaDatabase.kt` 增加迁移。

推荐记录字段：

```kotlin
data class PrivacyMaskingRecord(
    val id: Long,
    val createdAtMs: Long,
    val purpose: PrivacyMaskingPurpose,
    val categories: Map<PrivacyMaskingCategory, Int>,
    val outcome: PrivacyMaskingOutcome,
)
```

建议用途枚举：

- `CHAT`
- `CONTEXT_COMPACTION`
- `TITLE_GENERATION`
- `ASR_REFINEMENT`
- `SUB_AGENT`
- `OTHER_TEXT_REQUEST`

建议类别枚举：

- `API_KEY`
- `JWT`
- `BEARER`
- `PRIVATE_KEY`
- `SECRET`
- `EMAIL`
- `CN_PHONE`
- `CUSTOM`
- `TERM`

建议结果枚举：

- `MASKED`
- `REJECTED_SIGNED_CONTENT`
- `UNRESOLVED_TOKEN`
- `CONFIG_ERROR`
- `REQUEST_FAILED`

记录中禁止保存：

- 原始匹配值。
- 完整请求或响应。
- 占位符到原文的映射。
- 完整 session ID、conversation ID 或 run ID。
- 自定义词和正则正文。
- 异常消息原文。

建议保留策略：

- 默认保留 7 天。
- 最多保留 500 条。
- 超限删除最旧记录。
- 页面提供一键清空。
- 默认不进入普通备份和导出。

## 脱敏报告抽象

不要让 `TextPrivacyMaskingSession` 直接操作数据库。建议由请求保护层生成不含原文的报告：

```kotlin
data class PrivacyMaskingReport(
    val totalReplacements: Int,
    val countsByCategory: Map<PrivacyMaskingCategory, Int>,
)
```

建议流程：

1. `TextPrivacyMaskingSession` 负责匹配、占位符和还原。
2. `PrivacyMaskingRequestProtector` 生成类别计数报告。
3. `PrivacyMaskingProviderClient` 在请求完成、失败或拒绝时提交记录。
4. `PrivacyMaskingDryRun` 不写入历史记录。
5. 流式响应在最后一个块还原完成后再记录和清理。

## 测试版脱敏日志

新增集中式诊断类，例如：

```text
app/src/main/kotlin/io/github/mangi/eta/agent/privacy/PrivacyMaskingDiagnostics.kt
```

只在 Debug 构建输出日志。允许记录：

```text
privacy request=CHAT categories=API_KEY:2,EMAIL:1
privacy result=MASKED
privacy result=REJECTED_SIGNED_CONTENT
privacy session_cleanup reason=COMPLETED
```

禁止记录：

- 用户原文。
- 原始密钥、邮箱、手机号。
- 完整 JSON。
- 占位符映射表。
- 自定义词和正则内容。
- 完整 session ID。
- 异常消息原文。

不要只依赖 `AndroidAgentLogger.debug` 的注释；新诊断逻辑应有明确的 `BuildConfig.DEBUG` 编译门禁，并使用现有 `LogSafety`、`LogThrottle` 和 `safeLogType()`。

## 会话生命周期需要补查

重点核对并补齐以下路径：

- Provider 正常完成。
- Provider 异常。
- 用户取消。
- 超时。
- Runtime 任务被替换。
- 标题生成失败。
- 流式响应结束。
- 未解析占位符。
- 签名内容拒绝发送。

建议统一使用：

```kotlin
try {
    // 保护请求、发送、流式还原
} finally {
    forgetPrivacyMaskingSession(sessionId)
}
```

同时为 `PrivacyStreamRestorer` 增加异常和取消路径的显式清理。

## 建议测试清单

新增或扩展：

- `PrivacyMaskingReportTest`
  - 类别计数。
  - 多类别聚合。
  - 报告不含原文。

- `PrivacyMaskingRecorderTest`
  - Room 写入、排序、TTL、上限、清空。
  - Debug dry-run 不写记录。

- `PrivacyMaskingDiagnosticsTest`
  - Debug 生成日志。
  - Release 不生成日志。
  - 日志不含原文和凭据。

- `PrivacyMaskingSessionLifecycleTest`
  - 正常完成、取消、超时、异常都清理映射。

- `PrivacyMaskingNavigationTest`
  - 独立页面导航、返回栈、页面重建。

- `PrivacyMaskingPrefsTest`
  - 旧 Prefs 配置格式继续可读。
  - 新页面保存后 Provider 立即使用新规则。

- 模拟 Provider 集成测试
  - 非流式响应。
  - 流式响应。
  - API Key、邮箱、手机号。
  - 自定义词、有界正则、例外词。
  - 签名字段阻止发送。
  - Provider 失败、取消和超时。

## 下一版本发布规则

当前正式版是 `4.0.0+mod.1`。独立页面、记录和 Debug 日志属于兼容性新增，下一版建议：

- `modRevision` 从 1 递增到 2。
- `versionCode` 递增，不能回退。
- 版本名使用 `4.0.0+mod.2`。
- 更新 `.github/FORK_CHANGELOG.md`、`.github/FORK_FEATURES.md` 和三份语言资源。
- 先跑 Debug Lint、单元测试和真机验证。
- 再跑 standard/isolated Fork Check。
- 创建签名 Release 草稿。
- 核对 APK 身份、签名、SHA-256、权限和日志行为。
- 最后公开 Release。

不要在电脑上本地编译 Android APK；当前项目约定由 GitHub Actions 执行构建、测试、签名和发布。

## 电脑端接手命令

```bash
git clone https://github.com/HeartSprinkles/Eta.git
cd Eta
git fetch origin --prune
git switch custom-main
git pull --ff-only origin custom-main

# 查看正式版
gh release view 'v4.0.0+mod.1' -R HeartSprinkles/Eta

# 查看当前实现
git log --oneline --decorate -8
rg -n "PrivacyMasking|privacy_masking|脱敏" app/src .github
```

开始下一阶段前，先创建独立功能分支：

```bash
git switch -c feature/privacy-mask-dashboard
```

完成后不要直接修改正式标签，也不要覆盖 `v4.0.0+mod.1`。