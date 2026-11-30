# Fork 变更记录

应用发布与维护工具独立编号；下列应用说明用于准备发布，不代表版本已公开。

## 应用发布说明

### 4.1.0（拟发布，相对 `v4.0.0`）

本版本包含多项兼容新增功能，因此按 SemVer 递增次版本；Android `versionCode` 为 `2026113001`。

- 供应商列表将当前选中项置顶，其余已配置 API Key 或可用 OAuth 的供应商紧随其后，不改变组内顺序或当前选择。
- 用量总数按 K/M/B 紧凑显示，明细保留精确数值；缓冲式响应显示带 `≈` 的端到端 token 吞吐，避免将其误作解码速度。
- 后台命令完成通知新增「继续处理」，点按可回到原会话继续处理任务。
- Release（`io.github.mangi.etafork`）和默认 Debug（`io.github.mangi.etafork.debug`）独立于上游安装。换用新包名不会自动继承旧应用的数据或系统授权。
- 应用内更新只检查本 fork 的公开正式 Release；没有可用的公开正式 Release 时提示无更新，草稿不会被检查到。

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
