# Fork 变更记录

应用发布与维护工具独立编号；下列应用说明用于准备发布，不代表版本已公开。

## 应用发布说明

### 4.0.2+mod.5（未发布）

Android `versionCode=2026122201`。本版从 `Mangi-11/Eta` 的 4.0.2 上游基线干净重建，定制内容按线性提交重新落盘，不沿用旧 fork 历史。

- 恢复 fork 安装身份与版本配置：Release 为 `io.github.mangi.etafork`，默认 Debug 为 `io.github.mangi.etafork.debug`；版本名为 `4.0.2+mod.5`。
- 更新检查只跟随 fork 的公开 Release；按 SemVer 比较预发布与正式版，并在双方都带合法 `+mod.<revision>` 时比较该序号。
- API 102 小爱识屏热重载：仅已成功安装识屏 Hook 的 `com.miui.voiceassist` 进程可按 `onHotReloading` 白名单原子接管；支持热重载的模块升级后无需先重启目标进程。
- 补齐 fork 工具链、维护工作流与项目文档。真机同签名双版本热重载验证尚未执行。

## 维护工具与协议

### 1.2.0

- 新增签名 Release 身份闸门：上传前，对同一个实际 APK 验证签名，并校验正式包名 `io.github.mangi.etafork`、组件命名空间、权限和 authority。
- `verify_apk.py` 新增可选 `--apk` 来绑定待验证的实际文件；原位置参数调用方式保持兼容。
- 明确从已验证的 `custom-main` 精确 SHA 创建新发版标签的流程；标签工作流在检查通过后仅创建草稿，不替代维护者手动发布。

### 1.1.0

- 新增 fork 安装身份配置：Release 为 `io.github.mangi.etafork`，Debug 默认 `io.github.mangi.etafork.debug`；外置 overlay 在上游 DSL 完成后覆盖，namespace 与完整实现类名保持原值。
- 保持显式 `.debug` 后缀兼容，增加显式空后缀的 CI 专用正式包名 Debug 夹具；校验默认 Debug 和真正的无签名 Release APK，候选不接触发布签名 Secrets。
- 增强实际 APK 所有组件、语音 XML、签名权限和 authority 隔离验证，并增加验证器回归测试。

### 1.0.0

- 建立 `upstream-tracking` / `custom-main` / `feature/*` 三层分支职责；跟踪分支只快进，定制线性 rebase。
- 新增只读双变体验证、快进/rebase/冲突/精确 lease 安全测试与每周同步工作流。
- 提升定制前保留远端备份；旧分支、原 SHA 和备份 tag 留作回滚。
- 新增本地 Git hooks 与服务端 tracking 规则。
