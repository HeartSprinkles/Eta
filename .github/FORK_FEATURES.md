# Fork 独有功能保留清单

下列行为是干净重建后保留的稳定契约；上游同步时保留最新上游结构，以小钩子接入独立实现。

| 功能 | 独立实现 / 最小接入 | 回归验证 |
| --- | --- | --- |
| 正式 / Debug 安装身份均独立于上游，可共存安装 | `core/ForkPackageIdentity.kt`、`gradle/fork-debug.gradle`；清单权限、authority 与安装包标识同步；自身画布路由与 ColorOS 后台设置使用实际包名 | `ForkComponentIdentityTest`、`AssistantBindingTest`、`CanvasRoutingPolicyTest`、`EntrySurfaceGuardTest`；实际 Debug / Release APK 权限、authority、组件类名验证 |
| 应用更新检查跟随 fork 的公开 Release，并按 SemVer 比较 `+mod.<revision>` | `data/update/AppUpdateChecker.kt`、`data/update/AppUpdateVersion.kt`、`ui/screens/settings/SettingsScreen.kt` | `AppUpdateCheckerTest`：构建类型路由、配置地址、响应与 `+mod` 版本比较 |
| API 102 小爱识屏热重载：仅已成功安装识屏 Hook 的 `com.miui.voiceassist` 进程可按 `onHotReloading` 白名单原子接管；支持热重载的模块升级后无需先重启目标进程 | `ModuleMain.kt`、`hook/hyperos/HyperOsScreenSearchHooks.kt`；`module.prop` 设置 `autoHotReload=true` | Fork Check 的 Android standard / isolated 编译与测试；`docs/TECHNICAL.md` 的 API 102 热重载段给出真机验证步骤 |
| Fork 维护工具链：分支同步、APK 身份验证与本地护栏 | `.github/workflows/fork-*.yml`、`scripts/fork/git_sync.py`、`scripts/fork/verify_apk.py`、`scripts/fork/install-hooks.sh`、`scripts/fork/hooks/` | `scripts/fork/tests/test_git_sync.py`、`scripts/fork/tests/test_apk_identity.py` |

Kotlin 文件路径以 `app/src/main/kotlin/io/github/mangi/eta/` 为前缀；对应测试在 `app/src/test/kotlin/io/github/mangi/eta/`。

## 配置与 namespace 边界

- 翻译资源放在各语言目录的 `fork_strings.xml`，不修改上游默认 `strings.xml`，也不定义重复同名资源期待文件顺序覆盖。
- 安装身份和 fork 应用版本由外置 `gradle/fork-debug.gradle` 的 `finalizeDsl` 在上游 `defaultConfig` 后覆盖；Release 为 `io.github.mangi.etafork`，默认 Debug 为 `io.github.mangi.etafork.debug`。上游 `app/build.gradle.kts` 与 `namespace` 保持不变。
- 现有 `-Peta.applicationIdSuffix=.debug` 保持兼容。省略此属性默认 `.debug`；显式空值 `-Peta.applicationIdSuffix=` 仅用于 CI 的正式包名 Debug 测试夹具，不代表可分发的正式 Release。非空值必须是合法点前缀包名后缀，空白或非法值直接失败；此属性不影响 Release。
- CI 的 `standard` 变体使用空后缀验证正式安装身份的 Debug 单测 / Lint / APK，并校验真正的无签名 Release APK；`isolated` 不传属性验证默认 Debug，并检查显式 `.debug` 兼容性。候选验证不读取签名 Secrets。
- Kotlin namespace 和实现类保持 `io.github.mangi.eta.*`。正式助理组件为 `io.github.mangi.etafork/io.github.mangi.eta.agent.voice.EtaVoiceInteractionService`，Debug 为 `io.github.mangi.etafork.debug/io.github.mangi.eta.agent.voice.EtaVoiceInteractionService`，两者均不能使用相对 `.agent...`。
- 改包名会创建独立应用，不自动继承旧包的数据、权限、默认助理或 LSPosed 启用状态。请先用应用已有备份 / 导出能力保留所需数据，再在新安装中导入和重新授权。
- fork 应用主版本号跟随上游 `defaultConfig` 的默认 `versionName`，fork 修改以 `+mod.<revision>` 构建元数据体现（当前 `4.0.2+mod.5`）；`versionCode` 保持独立日期递增（当前 `2026122201`），只增不减。保留 Debug 的 `-debug`、`Eta Build` 非标签构建的 `+<短提交 SHA>` 和 `Eta-v<versionName>.apk` 文件名约定；标签构建的 Release 文件名为 `Eta-v4.0.2+mod.5.apk`。

## 更新检查与签名发布

- 更新入口按构建类型区分：Debug 打开 [fork Releases](https://github.com/HeartSprinkles/Eta/releases)，不做应用内检查；Release 将已安装版本与本 fork 最新公开正式版比较。页面和 API 地址均由 `.github/fork-maintenance.json` 的 `origin` 派生，不回退到上游。
- Release 检查不包含草稿；HTTP 404 提示无可用更新，其他 HTTP、网络或响应错误仍提示检查失败。版本比较按 SemVer 区分预发布与正式版；除 `+mod.<revision>` 外忽略两端合法构建元数据，双方都带 mod 序号时才按序号比较。`AppUpdateCheckerTest` 检查构建类型路由、配置地址、响应及版本比较。
- 标签工作流在上传前用 `apksigner` 验证签名，再通过 `verify_apk.py io.github.mangi.etafork release --apk <签名 APK>` 对同一个文件校验实际包名、组件、签名权限和 authority；元数据或无签名 CI 夹具不能代替这一步。通过相关检查后仅创建草稿，正式发布由维护者手动执行。参见 [Fork 发版流程](UPSTREAM_SYNC.md#fork-发版)。
