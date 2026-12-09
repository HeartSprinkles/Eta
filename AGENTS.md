# Eta mod 项目协作说明

## 项目与工作区

- 本项目维护 [HeartSprinkles/Eta](https://github.com/HeartSprinkles/Eta)，上游为 [Mangi-11/Eta](https://github.com/Mangi-11/Eta)。在 Eta 的 `eta-mod` 项目目录中，主仓库位于 `Eta/`；用 `git rev-parse --show-toplevel` 确认当前操作的是主仓库还是独立工作树。
- 仓库之外的工作树、产物、运维脚本、备份与日志分目录存放。不要把这些目录、迁移清单、应用数据库、原始对话、签名材料或凭据加入公开仓库。
- 已授权且参数明确的步骤继续推进，不要求用户反复回复“继续”。遇到破坏性迁移、冲突取舍、签名异常或公开发布确认时再问。分别报告源码、CI、发版和真机状态。

## Git 与上游同步

- 开始前检查工作区、分支、远端和工作树，保留现有未提交改动。只向 fork 的 `origin` 推送；`upstream` 只 fetch。
- `upstream-tracking` 仅快进跟踪上游默认分支；`custom-main` 是 fork 默认分支；普通开发从它建立 `feature/*`，验证通过再推进主线。
- 同步时先快进 tracking，再在独立候选中把定制 rebase 到新上游，复用 rerere；定制优先放在独立文件，尽量减少对上游文件的改动。冲突按上游优先：保留上游手动供应商排序和协议实现，不恢复已移除的 fork 文本脱敏或 COUI。遇到数据库版本号相同但 schema 不同，检查旧 fork 升级路径并补迁移回归测试，不只消除 Git 冲突。
- 候选 CI 通过且远端基线未变，才更新主线。禁止普通 force push；确需改写专用主线时，先确认归属、备份旧主线并记录远端旧 SHA，再使用绑定该 SHA 的精确 `--force-with-lease`。冲突过大或基线变化时暂停主线更新。

## 构建、验证与发布

- 手机本地只做源码编辑、轻量检查和 Git 操作；构建、测试、打包、签名和发布走 GitHub Actions。查看 Fork Check 的维护安全、standard、isolated 三项结果；需要发布时复验 `custom-main` 的精确提交。
- 版本遵循 SemVer 2.0.0：核心版本随上游，fork 发布用 `+mod.N`；Android `versionCode` 独立按日期和当日序号递增。标签、版本名、APK 名称和变更记录应一致，不复用上游标签。
- Release 包名为 `io.github.mangi.etafork`，默认 Debug 为 `io.github.mangi.etafork.debug`，实现命名空间仍是 `io.github.mangi.eta`。不要把 CI 用的同包名 Debug 当成可发布 APK。更新检查只查 fork 的公开 Release。
- 标签只能指向已通过检查的主线精确提交。发布工作流先核验签名、实际 APK 包名和校验和，再创建草稿；只有明确收到发布指令才转公开。下载后核对 SHA-256 并报告保存路径；不得把构建、下载或 CI 成功视为已安装。未经当前任务明确授权，不自行安装、覆盖或卸载 APK，不用正式应用测试会中断当前会话的改动。

## libxposed 与热重载

- Eta 使用 modern libxposed API/service `102.0.0`，最低及目标 API 为 102；不要混入旧的 `de.robv.android.xposed`。通过 `detach()` 停掉无关进程的生命周期回调，给 Hook 使用稳定 ID。开关即时生效来自 RemotePreferences，不代表模块代码热重载。
- `feature/api102-hot-reload` 是独立候选，不能把分支实现或 CI 验证当作主线、已发布版本或真机已启用。候选只允许已成功安装识屏 Hook 的小爱进程热重载。新版重新接入配置，通过 `replaceHook()` 原子接管；框架不会重放初始化或包加载回调。
- 首次从不支持热重载的版本升级，仍要重启目标进程。随后用两版同签名 APK 验证更新前后 PID 不变、新 Hook 实际生效，并确认其他作用域未被热替换。不要直接放开 `system_server`、SystemUI 等范围；先审计线程、监听器和一次性启动副作用。
