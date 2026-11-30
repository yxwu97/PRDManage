# 迁至本机 MySQL

## 背景与现状

PRDManage 本机工作区当前由 StackPilot（`.stackpilot/system.yaml` 与 `.stackpilot/storage.mjs`）独立拉起一套隔离的 MySQL `8.0.46` 实例，监听 `127.0.0.1:13327` 及 `.local/stackpilot/mysql.sock`，数据存放在 `.local/stackpilot/mysql-data`。

本机 MySQL Workbench 中的「本机 MySQL」连接指向系统全局安装的 MySQL Community Server `8.4.13 LTS`（监听 `127.0.0.1:3306`，数据目录 `/usr/local/mysql/data/`）。由于两套 MySQL 进程与数据目录相互隔离，`prdmanage` 数据库无法直接列在「本机 MySQL」下与其他本机数据库统一查看和管理。

## 需求目标

1. 将 PRDManage 的 `prdmanage` 数据库从项目独立隔离实例（`13327` / MySQL `8.0.46`）完整迁移至本机全局 MySQL（`3306` / MySQL `8.4.13 LTS`），实现 `prdmanage` 与其他本机数据库在 MySQL Workbench「本机 MySQL」中列在一起。
2. 保持既有数据库账号与最小权限模型（`prdmanage_app@127.0.0.1`、`prdmanage_migration@127.0.0.1`），密码继续沿用 StackPilot 托管凭据，不修改业务功能代码。
3. 调整本机工作区编排配置（`.stackpilot/system.yaml`）和本地发布快照脚本（`deploy/publish-local.py`），不再启动独立 `13327` MySQL 进程，并将升级前数据库冷备调整为面向本机 `3306` 的 `prdmanage` 逻辑快照备份，确保后续本地发布流程正常工作。
4. 清理 MySQL Workbench 中临时添加的独立连接 `PRDManage (本机 MySQL)` 及对应 Keychain 凭据，复核在「本机 MySQL」下可直接访问 `prdmanage` 全部表数据。

## 约束与注意事项

- 本机全局 MySQL 为 `8.4.13 LTS`，高于设计基线 `8.0`，迁移后须实测 Flyway 迁移校验、JDBC 连接、健康探针及核心页面访问。
- 迁移操作须在 PRDManage 应用停机无写入状态下进行，保留完整冷备与表行数对账记录，确保异常时可无损回退至原 `13327` 隔离实例。
- 迁移完成后暂保留 `.local/stackpilot/mysql-data` 作为回退备份，待新环境稳定运行并经用户确认后再清理。
