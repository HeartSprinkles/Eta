# 独立定制仓库迁移

迁移日期：2026-12-31。

- 原主线 custom-main：0887eabc7c1ed0d831b5b1ccf25b4f3a97e9e448。
- 原同步候选：194749ec84668b9a62d2f010ae7cd47f0c5f60e3。
- 本配方的上游：fbeb93f09d3ef51f57021c5e2a1678d6821e52b1，版本 4.0.5。
- main 使用独立根提交；旧分支与标签不删除。新构建只依赖 upstream.lock.json、patches、overlay 和独立维护脚本。
- 配方从原同步候选中提取：现有文件保存为差异补丁，新增文件保存为 overlay。旧 Git rebase 自动化、旧上游发布工作流与完整 README 不继续维护。

## GitHub 服务端解除关系

官方说明：https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/working-with-forks/detaching-a-fork

在本仓库 Settings → General → Danger Zone 中选择 Leave fork network，按提示确认仓库名。该步骤由已登录 GitHub 的维护者在网页执行；Git 推送和更换默认分支均不能替代它。

GitHub 官方提示该操作不可逆，并可能不保留原 Fork 的 Issues、PR、Wiki、Stars、Watchers 等元数据。迁移前查询本仓库的 Issues/PR、Stars、Watchers、子 Fork 均为 0，Wiki 未启用。未使用删除重建仓库的方式；完成后需复核 Actions 权限、签名 Secrets、历史 Releases 和分支规则。

## 回滚与验证

必要时可以把默认分支切回保留的 custom-main；这不会让 GitHub 恢复 Fork 网络关系。迁移前另有本地镜像备份，位置见工作区外的迁移报告，不把备份和凭据提交到公开仓库。

维护工具测试、完整源码组装及与原候选的逐文件比较在本地执行。Android 应用验证仍须以 GitHub Actions 的 standard / isolated 两组检查为准；源码一致不等于 Android 构建通过。
