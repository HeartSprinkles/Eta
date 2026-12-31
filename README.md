# Eta 定制项目

本仓库只维护我们的定制，不保存完整上游源码。GitHub Actions 根据锁定信息拉取 Mangi-11/Eta，应用补丁和自有文件，再运行检查、构建 APK。

上游固定为 4.0.5 的提交 fbeb93f09d3ef51f57021c5e2a1678d6821e52b1；精确 commit 和 tree 见 [upstream.lock.json](upstream.lock.json)。构建不跟随浮动分支。

| 目录 | 内容 |
| --- | --- |
| patches/ | 修改上游现有文件的差异；series 指定应用顺序 |
| overlay/ | 我们新增的 Kotlin、资源、测试及 Gradle 配置 |
| scripts/ | 源码组装、APK 身份校验、完整源码归档 |
| .github/ | 独立项目的验证与签名工作流 |

保留功能：独立安装包名与版本、Fork 公开 Release 更新检查、API 102 小爱识屏热重载。Release 包名为 io.github.mangi.etafork，默认 Debug 为 io.github.mangi.etafork.debug，实现 namespace 保持 io.github.mangi.eta。

## 验证与构建

推送提交、创建 PR 或手动运行 **Eta Custom Check**：

1. 测试组装工具和 APK 校验器，拉取并核验固定上游，应用全部补丁。
2. standard 组运行正式包名 Debug 的 Lint、单测、构建，另构建无签名 Release 并校验安装身份。
3. isolated 组检查默认独立 Debug 包名，上传测试 APK；该 APK 使用测试签名。

构建临时源码位于 build/source，被 Git 忽略。组装过程遇到冲突、上游 SHA 不符或自有文件覆盖上游会失败，不会自动丢弃定制。

本地只检查维护工具和补丁：

    python -m unittest discover -s tests -v
    python scripts/assemble.py

输出目录必须尚不存在，脚本不会删除已有工作。离线检查可加 --source 指向本地含锁定提交的 Git 仓库。

## 修改定制与升级上游

修改新增文件时直接编辑 overlay/。修改上游现有文件时，在临时组装目录编辑，并重新导出相对锁定上游的差异到 patches/，保留 series 顺序。不能只修改 build/source 而忘记更新配方。

升级时同时更新 upstream.lock.json 的 commit、tree 和 version，逐项检查补丁是否适用，运行完整 CI。不要将上游仓库设为本项目的 Git 父历史，也不要恢复 tracking/rebase 自动推送流程。

## 签名与发版

沿用 ETA_RELEASE_KEYSTORE_BASE64、ETA_RELEASE_STORE_PASSWORD、ETA_RELEASE_KEY_ALIAS、ETA_RELEASE_KEY_PASSWORD 四个 Actions Secrets。普通 CI 不读取签名材料。

发版前在 overlay/gradle/fork-debug.gradle 递增 modRevision 和 versionCode；主版本随锁定上游。确认 main 的精确提交通过全部检查后，从该提交创建与实际版本一致的新 v* 标签。标签工作流再次验证，然后签名并校验实际 APK，只创建草稿，不自动公开发布。

草稿同时提供 APK、SHA256SUMS、eta-provenance.json 以及完整对应源码压缩包，源码包包含组装后的上游与定制，以及本仓库的构建配方。GitHub 自动生成的本仓库源码 ZIP 只有定制配方，不能替代完整对应源码。

## 迁移

main 从独立根提交开始，旧分支和旧标签只保留供回滚，不参与新构建。解除 GitHub Fork 标记还需要在仓库 Settings → General → Danger Zone → Leave fork network 操作；源码架构迁移本身不会解除服务端关系。操作后复核 Actions 和四个签名 Secrets，再运行 CI。详见 [迁移说明](docs/MIGRATION.md)。

## 许可与来源

上游 Mangi-11/Eta 与本项目采用 GPL-3.0，见 LICENSE。补丁中的上游上下文保留原始版权。解除 Fork 关系不会改变上游来源和许可义务。
