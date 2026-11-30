# 迁至本机 MySQL 实施计划

当前版本 `1.0.0`。创建日期 2026-11-29。待执行。

依据[迁至本机 MySQL](../prompt/prompt-20261129-迁至本机MySQL.md)、[数据库设计](../design/数据库设计.md)和[项目协作规范](../AGENTS.md)。本计划将 PRDManage 本机工作区数据库由 StackPilot 托管的隔离 MySQL `8.0.46`（`127.0.0.1:13327`）迁移至系统全局 MySQL `8.4.13 LTS`（`127.0.0.1:3306`），使 `prdmanage` 直接出现在 MySQL Workbench 的「本机 MySQL」连接下。

## 目标、范围与顺序

| 目标 | 可观察结果 | 任务 | 验收 |
| --- | --- | --- | --- |
| 数据无损迁移 | 本机 `3306` MySQL 中建立 `prdmanage` 库并完整导入全部 44 张表与 `flyway_schema_history`，逐表行数与源库完全一致；`prdmanage_app@127.0.0.1` 与 `prdmanage_migration@127.0.0.1` 账号、密码与权限与源库一致。 | T01、T02 | V01、V02 |
| 工作区与发布脚本切换 | `.stackpilot/system.yaml` 不再拉起独立 `13327` MySQL 进程，`migrate` 与 `backend` 直连 `127.0.0.1:3306`；`deploy/publish-local.py` 的升级前快照改为对 `3306` 的 `prdmanage` 执行 `mysqldump` 逻辑快照并继续打包 `private-files`。 | T03 | V03、V04 |
| 运行与 Workbench 复核 | `stackpilot up prdmanage --wait` 启动正常，Flyway 与 `/actuator/health/readiness` 为 `UP`，`13327` 端口已释放；MySQL Workbench 清理独立连接后，在「本机 MySQL」中可直接查看并查询 `prdmanage` 全部表。 | T04、T05、T06 | V04、V05 |

执行顺序为严格串行：`T01 → T02 → T03 → T04 → T05 → T06`。

## 环境基线与实施口径

| 项目 | 源环境（当前） | 目标环境（迁移后） |
| --- | --- | --- |
| MySQL 实例 | StackPilot 独立托管（`.local/stackpilot/tools/mysql`） | 系统全局 MySQL Community Server |
| MySQL 版本 | `8.0.46` | `8.4.13 LTS` |
| 连接入口 | `127.0.0.1:13327` / `.local/stackpilot/mysql.sock` | `127.0.0.1:3306` / `/tmp/mysql.sock` |
| 数据目录 | `.local/stackpilot/mysql-data` | `/usr/local/mysql/data/` |
| 数据库名 | `prdmanage`（44 张表） | `prdmanage`（44 张表） |
| 业务与迁移账号 | `prdmanage_app@127.0.0.1`、`prdmanage_migration@127.0.0.1` | 保持同名账号、密码与最小权限 |
| Redis 与私有文件 | 保持不变（Redis `16327`、`.local/stackpilot/private-files`） | 保持不变 |

## 实施任务

### T01 前置核对、停机与源库备份

- [ ] 执行 T01：核对目标实例状态、停止工作区写入并生成源库备份与对账基线（验证：V01）

1. 核对本机 `3306` MySQL 服务处于运行状态，确认其中**不存在**同名 `prdmanage` 库及冲突的 `prdmanage_app` / `prdmanage_migration` 账号（若存在则先暂停并与用户确认处理方式）。
2. 在源实例导出 `prdmanage_app@127.0.0.1` 与 `prdmanage_migration@127.0.0.1` 的 `SHOW CREATE USER` 与 `SHOW GRANTS` 定义，以及 `prdmanage` 库全部表的精确行数和 `flyway_schema_history` 最新版本摘要。
3. 执行 `stackpilot down prdmanage --wait` 停止运行中的 PRDManage 工作区（关闭后端与前端，阻断一切业务写入）。
4. 对 `.local/stackpilot/mysql-data` 保留原样不改，并在临时起停或离线前导出完整逻辑转储 `prdmanage-migration-20261129.sql`（使用 `--single-transaction --routines --triggers --events --hex-blob --set-gtid-purged=OFF`，避免携带源库不兼容选项），计算并记录 `.sql` 的 SHA-256。

### T02 目标库导入与账号权限重建

- [ ] 执行 T02：在本机 `3306` MySQL 中建库、导入数据并重建最小权限账号（验证：V01、V02）

1. 以本机 `3306` `root` 创建数据库：`CREATE DATABASE prdmanage CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;`。
2. 导入 `prdmanage-migration-20261129.sql` 至本机 `3306` 的 `prdmanage` 库，核对导入过程无报错。
3. 在本机 `3306` 重建 `prdmanage_app@127.0.0.1` 与 `prdmanage_migration@127.0.0.1`，复用原密码（通过认证哈希或 StackPilot 托管密钥），按源库 `SHOW GRANTS` 授予完全一致的最小权限并执行 `FLUSH PRIVILEGES`。
4. 逐表对比源库与目标库（`3306`）的表数量（44 张）、每张表 `COUNT(*)` 及 `flyway_schema_history` 记录，确认 100% 一致；分别用 `prdmanage_app` 与 `prdmanage_migration` 测试 TCP 直连 `127.0.0.1:3306`。

### T03 编排配置与本地发布脚本适配

- [ ] 执行 T03：更新 StackPilot 编排与发布前快照逻辑（验证：V03）

| 文件 | 变更内容 |
| --- | --- |
| `.stackpilot/system.yaml` | 移除 `ports.mysql` 与 `services.mysql` 托管进程；`migrate` 与 `backend` 环境变量显式设置 `PRD_DB_HOST: "127.0.0.1"`、`PRD_DB_PORT: "3306"`；`migrate` 不再 `dependsOn: {mysql: ready}`，改为直接校验并连接本机 `3306`（可在执行前做端口连通性检查或由 Flyway/Hikari 直接连接）。 |
| `deploy/publish-local.py` | 调整 `snapshot(previous, destination)`：不再打包 `.local/stackpilot/mysql-data`，改为调用 `mysqldump` 对 `127.0.0.1:3306` 的 `prdmanage` 库执行单事务逻辑导出（`db.sql`），与 `private-files` 一并打包至 `.local/stackpilot/backups/<prev>-before-<next>-<stamp>.tar.gz` 并生成 `.sha256`；确保升级前备份自校验逻辑继续有效。 |
| `.stackpilot/storage.mjs` | 保留 `redis` 托管逻辑不变（`mysql` 分支可保留兼容或标注停用，避免误删影响回退）。 |

### T04 启动工作区与全链路验证

- [ ] 执行 T04：启动 PRDManage 并验证 MySQL `8.4.13` 兼容性与服务健康（验证：V04）

1. 执行 `stackpilot up prdmanage --wait` 启动工作区。
2. 检查 `migrate`（Flyway）日志，确认在 MySQL `8.4.13` 上完成校验且退出码为 `0`（无不支持版本或校验和错误）。
3. 核对 `http://127.0.0.1:18027/actuator/health/readiness` 返回 `UP`、`http://127.0.0.1:15127/version.json` 与 `/login` 正常响应。
4. 通过登录入口或 API 抽测关键页面（研发项目、集成项目、需求与 Bug 清单及统计数据），核对数据与迁移前一致。
5. 核对 `13327` 端口已无监听进程，系统不再运行独立的 `.local/stackpilot/tools/mysql/bin/mysqld`。
6. 演练一次 `deploy/publish-local.py` 的新快照逻辑（或独立验证 `snapshot` 产出包可读、校验通过且包含完整 `db.sql` 与 `private-files`）。

### T05 MySQL Workbench 清理与复核

- [ ] 执行 T05：清理独立连接并在「本机 MySQL」中复核 `prdmanage`（验证：V05）

1. 从 MySQL Workbench 的 `mysqlsh_gui_backend.sqlite3` 中删除此前临时添加的独立连接 `PRDManage (本机 MySQL)` 及其在 `profile_has_db_connection` 中的关联行。
2. 通过 `mysqlsh` 删除对应的临时 Keychain 凭据（`root@/Users%2Fsoftware%2FPRDManage%2F.local%2Fstackpilot%2Fmysql.sock`）。
3. 重启 MySQL Workbench，在「本机 MySQL（`127.0.0.1:3306`）」连接下验证 `prdmanage` 与其他本机数据库列在一起，且可正常展开表结构与执行查询。

### T06 回退预案与旧数据保留

- [ ] 执行 T06：确认回退路径与临时文件清理（验证：V04）

1. **回退预案**：若迁移或 MySQL `8.4.13` 兼容验证中发现阻断性问题，执行 `stackpilot down prdmanage --wait`，还原 `.stackpilot/system.yaml` 与 `deploy/publish-local.py`，执行 `stackpilot up prdmanage --wait` 即可无损切回原 `13327` 隔离实例（源 `.local/stackpilot/mysql-data` 迁移全程只读未修改）。
2. **清理策略**：删除迁移过程中产生的临时 SQL 文件（保留一份归档备份在 `.local/stackpilot/backups/` 下）；原 `.local/stackpilot/mysql-data` 与 `.local/stackpilot/tools/mysql` 暂保留作为回退保障，待稳定运行后经用户明确确认再清理。

## 验收清单

| 编号 | 验收项 | 验证方式与通过标准 | 状态 |
| --- | --- | --- | --- |
| V01 | 数据完整性对账 | 源库与本机 `3306` 目标库均为 44 张表，逐表 `COUNT(*)` 与 `flyway_schema_history` 最新记录 100% 一致。 | 待验收 |
| V02 | 账号最小权限 | `prdmanage_app@127.0.0.1` 与 `prdmanage_migration@127.0.0.1` 可通过 `127.0.0.1:3306` 正常登录，权限范围与原库一致。 | 待验收 |
| V03 | 编排与快照适配 | `.stackpilot/system.yaml` 不再启动 `13327` MySQL；`deploy/publish-local.py` 新快照逻辑可生成完整 `db.sql` + `private-files` 归档及 `.sha256` 并通过自检。 | 待验收 |
| V04 | 应用运行与兼容性 | `stackpilot up prdmanage --wait` 成功，Flyway 在 MySQL `8.4.13` 下通过，`/actuator/health/readiness` 为 `UP`，前端入口与核心清单数据正常，`13327` 端口已释放。 | 待验收 |
| V05 | Workbench 展示 | MySQL Workbench 中已移除独立连接，打开「本机 MySQL」即可与其他本机库并列看到 `prdmanage` 并正常查询。 | 待验收 |

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-11-29 | 编制 PRDManage 数据库迁至本机全局 MySQL（3306）的实施计划、快照适配方案、回退预案与验收清单。 |
