# Eta 定制项目协作说明

- 本仓库只保存定制补丁、自有文件、上游锁定信息和构建工具。不要提交完整上游源码或 `build/`。旧 Fork 工作流和 tracking/rebase 分支规则已由本模式替代。
- 上游为 `Mangi-11/Eta`；`upstream.lock.json` 必须固定完整 commit 和 tree SHA。升级上游时手动检查补丁适配，再通过 CI；禁止构建时静默跟随 main/latest。
- 对上游现有文件的修改放在 `patches/`，新增自有文件放在 `overlay/`。`python scripts/assemble.py` 组装源码；冲突必须报错，不自动选择一方。
- 包名、更新检查、API 102 小爱识屏热重载是保留功能。Release 为 `io.github.mangi.etafork`，Debug 默认 `io.github.mangi.etafork.debug`，namespace 仍为 `io.github.mangi.eta`。
- 工具链的轻量测试、补丁应用检查可在本地运行；Android Lint、单元测试、构建和签名通过 GitHub Actions。维护工具测试和 standard / isolated Android 检查均通过后才可声明应用验证成功。
- 签名 Secrets 只交给受信标签的签名 job，PR 和普通验证不读取。发布仅创建草稿，同时附完整对应源码及构建配方；只有用户明确指令才公开发布。
- 不自动安装、卸载应用或操作手机。热重载只允许已成功安装识屏 Hook 的小爱目标，不扩大 system_server / SystemUI 范围。
- 默认分支为 `main`。保留迁移前分支用于回滚；不删除历史、不覆盖旧标签。新架构使用独立根提交，不续接上游提交历史。
