# Fork 构建与维护

- 安装身份由 `gradle/fork-debug.gradle` 在 `finalizeDsl` 中覆盖。Release 为 `io.github.mangi.etafork`，Debug 默认为 `io.github.mangi.etafork.debug`。显式空后缀只用于 CI；namespace 与实现类名保持 `io.github.mangi.eta.*`。
- 上游版本来自根目录 `version.properties`，Fork 的 `versionName` 在上游版本基础上追加 `+mod.<revision>`，`versionCode` 由 Fork 配置独立维护。
- 更新检查使用 `.github/fork-maintenance.json` 配置的 Fork 公开 Release；HTTP 404 表示没有可用更新。SemVer 比较实现见 `AppUpdateVersion.kt`。
- API 102 小爱识屏热重载的范围和真机验证步骤见 [热重载说明](FORK_HOT_RELOAD.md)。
- 分支同步、候选验证、备份和精确 lease 流程见 [维护流程](../.github/UPSTREAM_SYNC.md)，功能范围见 [保留清单](../.github/FORK_FEATURES.md)。候选必须通过维护安全与 Android standard / isolated 检查才能更新主线。
