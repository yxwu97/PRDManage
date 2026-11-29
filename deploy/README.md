# PRDManage 本机初始化与部署

启动前核对端口、独立数据库、Redis 和附件目录。日期与事件时间分别使用 `Asia/Shanghai` 和 UTC。

## 版本与修订记录

| 版本 | 日期 | 修订内容 |
| --- | --- | --- |
| 1.0.0 | 2026-11-27 | 建立部署文档版本记录，补充 OA 同步地址、资源限制及异常批次恢复步骤。 |
| 1.1.0 | 2026-11-27 | 增加本机发布脚本、版本说明、停机快照及运行中实例切换与回退。 |
| 1.2.0 | 2026-11-28 | 增加管理驾驶舱工单超级预警阈值和部署配置说明。 |
| 1.3.0 | 2026-11-28 | 更新初始化管理员登录账号、存量账号查询及编号迁移回退说明。 |
| 1.4.0 | 2026-11-28 | 更新原管理员登录账号和全拼迁移后的回退说明。 |
| 1.5.0 | 2026-11-28 | 更新 V11 首次本地设密、升级前快照及回退要求。 |

## StackPilot 本机运行

工作区 ID 为 `prdmanage`，清单为 [system.yaml](../.stackpilot/system.yaml)。本机 MySQL、Redis、数据库迁移、后端和静态 Web 均由 StackPilot 管理。浏览器入口为 `http://127.0.0.1:15127`，后端、MySQL、Redis 隔离使用回环端口 `18027`、`13327`、`16327`。

- 已配置的工作区用 `stackpilot up prdmanage --wait` 启动，用 `stackpilot down prdmanage --wait` 停止。数据库、Redis 和私有附件保存在 `.local/stackpilot/` 下的各自数据目录。后端数据库密码、迁移密码、Redis 密码和 JWT 密钥通过 StackPilot Secret 配置。
- 本机运行使用 `.local/stackpilot/tools/` 中的原生 MySQL 8.0.46 和 Redis 6.2.24。后端和迁移使用 `release/current/application.jar`，Vite preview 提供同一目录的 `web/`。
- 代码修改完成后同步递增 Maven、前端及前端锁文件版本，在前端 `package.json` 的 `releaseInfo.changes` 填写用户可见更新。运行 `python3 deploy/publish-local.py`，脚本生成北京时间发布戳，打包并校验，发布清单见 `release/v<版本>/versions.json`。可用 `STACKPILOT_BIN` 指定本机 CLI。
- 已运行的工作区经 StackPilot 停机，完成 MySQL 和私有文件的同批冷备份后切换 `release/current`，再启动及核对新实例、前端版本和后端就绪状态。原先已停止的工作区仅切换版本。
- `--build-only` 仅创建发布包；`--activate-only` 启用已构建的当前版本。首次从固定 JAR 路径迁入时，为原版准备同目录的 `application.jar` 符号链接和解包的 `web/`，将 `current` 指向原版，在 StackPilot 管理台刷新一次工作区清单。
- 备份及 SHA-256 在 `.local/stackpilot/backups/`，其中包括停机时的完整 MySQL 数据目录、binlog 和私有文件。可在独立目录解包后用相同版本 MySQL 校验。启动或检查失败时脚本尝试恢复原版本指针和原运行状态；数据库修复依照下文备份与回退要求。

## 独立部署

1. 准备 Java 21、Maven、符合前端 `package.json` 约束的 Node.js、MySQL 8.0.16 或更高的 8.0 小版本以及专用 Redis 实例或命名空间。建立一个 `utf8mb4`、`utf8mb4_0900_ai_ci` 的空库。
2. 按运维规则创建分开的迁移与应用账号。迁移账号需要该库的 `SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES` 权限。应用账号只授业务库的 `SELECT, INSERT, UPDATE, DELETE`。用受限权限的本地环境文件或部署系统注入 `.env.example` 所列配置。
3. 从源码构建时，在项目根目录运行 `mvn -f prdmanage-backend/pom.xml -B -ntp package`。使用发布包时，以同目录 `versions.json` 核对产物的 SHA-256。用迁移账号将所选后端 JAR 路径传给 `deploy/migrate.sh`，再检查 `flyway_schema_history` 中对应的版本、校验和及成功状态。
4. 为应用进程准备独立且仅运行用户可读写的 `PRD_FILES_ROOT`。配置应用账号，通过 `java -jar` 启动已用于迁移的后端 JAR。访问 `http://127.0.0.1:18027/actuator/health` 和 `/actuator/health/readiness` 核对服务就绪。
5. 在 `prdmanage-frontend` 执行 `npm ci`、`npm run build`。开发入口由 `npm run dev` 在 `127.0.0.1:15127` 启动。部署时将 `dist` 作为静态根目录，根据实际后端地址配置 `nginx.conf`。
   若代理在前端终止 HTTPS 或转发后来源与上游协议不同，将浏览器使用的完整来源加入 `PRD_CORS_ORIGINS`。多个来源用英文逗号分隔。
6. 发布时按 `versions.example.json` 登记前端产物、后端 JAR、Flyway 校验和，以及对应的数据库和私有目录快照。后续版本升级按总体设计和数据库设计执行回退演练。

首个系统管理员登录账号为 `admin`。已有密码沿用。全新数据库完成全部迁移后，运维在本地终端注入迁移连接配置并运行 `deploy/bootstrap-admin.sh <后端 JAR 路径>`，在无回显提示中输入并确认一次管理员密码。命令只允许为历史 ADMIN 映射所指的原管理员设密，要求账号启用、哈希为空且会话代次为零。成功后可直接登录。迁移和应用环境应独立保存，敏感变量只交给实际使用它的进程。

需要跨应用实例或在重启后保留会话时，从运维密钥存储中配置同一 `PRD_JWT_SECRET`。可用 `openssl rand -base64 32` 生成签名密钥。缺省密钥仅在当前进程有效。确认后端只接受可信环回反代，且代理覆盖客户端的 `X-Real-IP` 时，将 `PRD_TRUST_LOOPBACK_PROXY` 设为 `true`。本机直连使用连接来源进行限流。

## OA 工单同步

使用单实例后端执行手动同步。V4 迁移后配置初始关闭，归档查询起始日为迁移当天的北京时间日期。用 `PRD_OA_ALLOWED_URLS` 设置部署批准的完整接口地址，多地址使用英文逗号分隔。默认值为 `http://oa.invengo.cn/TuShu/getWorkflowInfo`。应用按协议、主机、有效端口和固定路径 `/TuShu/getWorkflowInfo` 核验页面保存的地址。请将同步环境的实际 OA 接口加入此清单，再由管理员在「系统管理 → OA 同步配置」中保存。

连接超时由 `PRD_OA_CONNECT_TIMEOUT` 设置，默认 `10s`。完整响应体上限由 `PRD_OA_MAX_RESPONSE_BYTES` 设置，默认 `33554432` 字节（32 MiB）。管理员可在页面设置整次请求超时 5 至 600 秒，默认 180 秒；建单优先级初值为 `ISSUE_PRIORITY/MEDIUM`。先在近期窗口核对批次的原始行、总处理项与各分类计数，再根据任务调整归档查询起始日。

发现错误写入时先关闭同步，停止活动批次并等其进入终态。保存批次号、库快照和 binlog。按下节方法在独立库还原，通过写入同一事务的批次计数识别受影响项，比较字段的写前值、后续人工编辑及当前工单版本，仅回补可确认的错误字段并复核工单详情。

## 管理驾驶舱

`PRD_COCKPIT_ISSUE_SUPER_OVERDUE_DAYS` 设置工单超级预警阈值，默认 7 天。配置值须为正整数，逾期天数超过阈值才触发超级预警。独立部署可注入后端进程环境，StackPilot 可在清单的 `services.backend.environment` 中设置。重启后端后生效。

## 备份与回退

v1.8.0 的 V11 会转换原待激活账号并停发旧凭据。升级前暂停业务写入、OA 同步与文件回收，核对数据库和私有文件同批快照。需要回到 V11 之前的写入或登录规则时，保全故障库和升级后写入，再从升级前快照恢复到独立目标，复核账号、权限、工单及附件后切换应用和数据路径。

v1.7.0 的 V10 更新已有账号。需要恢复 V10 之前的登录规则时，使用 v1.7.0 升级前的同批数据库和私有文件快照，并对账升级后写入。

v1.6.0 升级后，切回旧发布包时数据库仍使用新编号。若要恢复旧编号与旧版写入规则，需要使用升级前同批数据库与私有文件快照，并按下文核对升级后新增写入。

遇到迁移失败、健康检查失败、关键链路异常或数据对账差异时，登记出错版本、请求编号与影响范围。兼容迁移后的应用故障，优先按版本组合登记切回上一兼容前端与 JAR，或关闭出错入口。保留已成功迁移的兼容列、后续写入和私有文件，复验健康、核心链路和记录数。切回版本必须支持当前约束，包括 Bug 转需求时清空产品模块。

从已有设备图片或交付任务附件的版本切回 v1.0.0 时，将 `PRD_FILE_CLEANUP_INTERVAL` 设为长于计划回切窗口的时长，并在代理暂停 `/api/files/cleanup`。恢复支持这些文件用途的应用版本后，恢复常规清理配置和入口，再按原租期检查文件。

需要恢复数据时，先隔离应用写入和文件回收。将当前故障库、源快照位置之后的 binlog 和新增私有文件保存为同一取证批次，再从已校验的备份恢复到独立环境。复开前按源快照和故障批次核对账号、项目、评论、文档版本、附件可读性及快照后写入的去向。按序列键核对 `t_number_sequence.next_value`，在停写状态下将恢复水位补到已封存的取号水位及已使用编号之后，然后验证续发编号。

- `deploy/snapshot.sh create <备份批次目录>` 同批保存数据库、私有文件、binlog 位置和 SHA-256 清单。执行前暂停应用写入和文件回收。使用 MySQL 8.0 的 `mysqldump`。可以用 `PRD_MYSQLDUMP_BIN` 指定同版本客户端。备份账号通过 `PRD_SNAPSHOT_USER`、`PRD_SNAPSHOT_PASSWORD` 单独注入。备份账号读取库表，并使用获取一致位置所需的 `RELOAD`、`REPLICATION CLIENT` 权限。
- `deploy/snapshot.sh verify <备份批次目录>` 核对批次文件和 binlog 位置。
- `deploy/snapshot.sh restore <备份批次目录>` 将校验后的批次恢复到 `PRD_RESTORE_DB_NAME` 指定的独立空库和 `PRD_RESTORE_FILES_ROOT` 指定的新目录。恢复账号通过 `PRD_RESTORE_USER`、`PRD_RESTORE_PASSWORD` 注入。恢复时按目标环境配置连接参数。
