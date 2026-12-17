# 拾光牌桌

拾光牌桌提供斗地主、麻将、德州扑克、21 点、百家乐、轮盘、双色球和老虎机。后端使用 Java 21、Spring Boot 3.5 和 17 个 Maven 子模块。Vue 3 门户、斗地主牌桌和运营后台分别构建。八款游戏共享账号、蛙币钱包、游戏目录和规则版本管理。

## 目录

```
backend/                 Maven 多模块后端
  platform-common/       统一响应、异常、JWT 抽象、雪花 ID
  platform-auth/         注册登录、验证码、找回密码、鉴权过滤器
  platform-ddzz/         斗地主规则与状态机
  platform-deal/         发牌、种子承诺、置换策略
  platform-ai/           机器人、手牌特征、胜率表
  platform-bot/          虚拟玩家档案、在线队列、模拟对局与后台管理
  platform-room/         牌桌、匹配、WebSocket、快照恢复
  platform-score/        钱包、充值、签到、游戏目录、规则快照、排行榜
  platform-mahjong/      麻将规则、机器人、实时牌桌与 MySQL 快照
  platform-holdem/       德州扑克
  platform-blackjack/    21 点
  platform-baccarat/     百家乐
  platform-slot/         五线老虎机
  platform-lottery/      双色球期次与开奖
  platform-roulette/     轮盘场次与结算
  platform-admin/        运营后台接口
  platform-stats/        分布监控
  platform-boot/         Spring Boot 启动模块与 Flyway 迁移
frontend/                npm workspaces
  apps/portal/           门户、大厅和除斗地主外的七款游戏（5173）
  packages/ui/           跨应用组件和样式
  apps/table/            牌桌（5174）
  apps/admin/            运营后台（5175）
  e2e/                   Playwright 端到端测试
docs/                    发牌规则、充值系统设计与开放接口说明
scripts/                 WebSocket 压测脚本
```

## V27 运行行为

- 目录由 `GET /api/games` 返回。新增游戏页按 `<GameCode>Game.vue` 命名，目录路径采用 `/games/<slug>`。大厅从目录读取底分和开放状态，斗地主服务端在创建、匹配、加入、准备和开局时检查。已入座的玩家可重连。
- 签到按北京时间零点切换。登录后 `GET /api/wallet/checkin` 查看状态，`POST /api/wallet/checkin` 领取 200 蛙币。重复请求返回当前余额和 `credited=0`。流水类型为 `DAILY_CHECKIN`，业务键包含账号与日期。
- 游戏页每 30 秒向 `POST /api/lobby/presence` 上报活跃状态。`GET /api/lobby/online` 统计近 90 秒每款游戏前台活跃的登录账号，按账号去重。`GET /api/lobby/payouts` 返回过去一天最近 10 笔匿名游戏入账，含本金返还。今日与本周榜取游戏流水净收益为正的账号，总榜按余额排序。
- 财务汇总按实际钱包流水计算。21 点加倍和德州加注计入投入，初投笔数只计算开局投入。斗地主负结算计入投入，正结算与退注计入返还。累计返还率包含已扣款但尚未结算的投注。
- `game_round_rule` 保存游戏编码、局次 ID、版本号、规则 JSON、哈希和赔付上限。版本 0 表示内置规则。升级前核对 V26 已发布配置，升级后这些版本会在新局启用。旧版牌局缺少快照时使用内置参数。详见[规则实施状态](docs/全游戏概率与胜率后台配置设计.md)。
- 斗地主沿用 Redis 恢复。麻将在推送前写入 `mahjong_table_snapshot`，结算、战绩和结算快照在同一 MySQL 事务中保存。重启时恢复房号、座位、手牌、牌墙、响应和截止时间，超过 30 分钟未活动的桌会清理，解散即删档。麻将尚无跨实例归属协调，部署时请确保只有一个麻将实例管理牌桌。

## 环境要求

- JDK 21+
- Maven 3.9+（或使用仓库内 `backend/mvnw`）
- Node.js 20+
- MySQL 8+
- Redis 6+

本地可直接启动依赖：

```bash
docker compose up -d
```

## 配置

后端默认读取 `backend/secrets.properties`（已 gitignore），也可以使用同名环境变量：

```properties
DB_USERNAME=wz
DB_PASSWORD=change-me
platform.mail.resend-api-key=re_xxx
```

常用环境变量：

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `DB_USERNAME` / `DB_PASSWORD` | 数据库账号密码 | 无，必须提供 |
| `JWT_SECRET` | JWT 签名密钥，生产至少 32 字符 | 开发环境有默认值 |
| `ADMIN_USERNAME` / `ADMIN_PASSWORD` | 初始管理员 | 开发环境 `admin/admin123456` |
| `WS_ALLOWED_ORIGINS` | WebSocket 允许来源，逗号分隔 | 本地 5173/5174/5175 |
| `SNAPSHOT_MAX_RESTORE` | 启动时最多恢复多少张牌桌快照 | `100` |
| `SNAPSHOT_MAX_AGE_HOURS` | 超过多少小时的快照不再恢复并定期清理 | `24` |
| `MAHJONG_MAX_RESTORE` | 单实例启动时最多恢复的麻将桌数 | `100` |
| `AI_PLAYERS_SCHEDULER_ENABLED` | 启用后台定时模拟，关闭后仍可手动触发 | `true` |
| `AI_PLAYERS_TICK_MS` | 两轮定时模拟之间的等待时间（毫秒） | `3000` |
| `AI_PLAYERS_INITIAL_DELAY_MS` | 启动后首次定时模拟的等待时间（毫秒） | `10000` |
| `REGISTER_GIFT_COIN` | 新用户注册赠送的蛙币数量 | `1000` |
| `HOLDEM_RAKE_PERCENT` | 德州扑克底池抽水比例（%） | `5` |
| `HOLDEM_MIN_HAND_INTERVAL_MS` | 同一用户两局德州之间的最小间隔（毫秒） | `3000` |
| `HOLDEM_MAX_HANDS_PER_MINUTE` | 同一用户每分钟最多开局手数 | `20` |
| `RECHARGE_ENABLED` | 是否启用合作方充值 | `false` |
| `RECHARGE_MANUAL_ENABLED` | 是否启用站内手工充值申请 | `true` |
| `RECHARGE_CUSTOM_ENABLED` | 是否开放自定义充值金额 | `true` |
| `RECHARGE_CUSTOM_MIN_FEN` / `RECHARGE_CUSTOM_MAX_FEN` | 自定义金额区间，单位分 | `100` / `1000000` |
| `OPEN_API_ENABLED` | 是否启用第三方开放充值接口 | `false` |
| `PARTNER_APP_ID` / `PARTNER_APP_SECRET` | 充值平台分配的合作方凭证 | 无，启用时必填 |
| `PARTNER_API_BASE_URL` | 充值平台接口地址 | `http://10.1.16.29:5173` |
| `PARTNER_PAY_BASE_URL` | 充值平台玩家页地址 | `http://10.1.16.29:5173` |
| `PARTNER_CALLBACK_URL` | 平台支付回调地址，必须平台可达 | `http://127.0.0.1:8081/api/recharge/callback` |
| `PARTNER_RETURN_URL` | 支付完成后返回的站内页面 | `http://127.0.0.1:5173/#/recharge` |
| `TRUST_PROXY` | 是否信任 `X-Forwarded-For`（仅在可信反向代理后开启） | `false` |
| `VITE_PORTAL_ORIGIN` | 门户地址 | `http://127.0.0.1:5173` |
| `VITE_TABLE_ORIGIN` | 牌桌地址 | `http://127.0.0.1:5174` |

生产环境注意：

- 启动时设置 `SPRING_PROFILES_ACTIVE=prod`（或任何非 `dev/test/local` 的 profile），否则会沿用开发默认值。
- 必须设置 `JWT_SECRET`，否则后端拒绝启动；长度不足 32 字符也会拒绝启动。
- 必须覆盖 `ADMIN_PASSWORD`，默认密码在非 dev profile 下会被拒绝。
- 必须配置 `RESEND_API_KEY`（映射 `platform.mail.resend-api-key`），否则非 dev profile 会拒绝启动，避免重置验证码被写入日志。
- 必须把 `WS_ALLOWED_ORIGINS` 改成实际前端域名。
- `application-dev.yml` 中的数据库地址仅用于本地开发，生产请通过环境变量或外部配置覆盖。

## 启动

```bash
# 后端（在 backend 目录打包后启动）
./mvnw -pl platform-boot -am -DskipTests package
java -jar platform-boot/target/platform-boot-1.0.0-SNAPSHOT.jar
```

```bash
# 前端（在 frontend 目录）
npm install
npm run dev:portal   # http://127.0.0.1:5173/portal/
npm run dev:table    # http://127.0.0.1:5174/table/
npm run dev:admin    # http://127.0.0.1:5175/admin/
```

首次启动会由 Flyway 自动建表，并创建配置中的管理员账号。

## 测试

```bash
# 不连接业务库的后端单元测试，Windows 使用 mvnw.cmd
./mvnw -pl '!platform-boot' test

# 斗地主同牌换边对战，分别统计经典与不洗牌模式下困难档担任地主和农民的胜局
./mvnw -pl platform-deal -am test -Dtest=BotDuelTest -Dsurefire.failIfNoSpecifiedTests=false -Dai.duel.deals=2500

# 集成测试会写入并清理测试数据，请使用隔离的 MySQL + Redis
./mvnw -pl platform-boot -am test

# 前端 i18n 词条一致性校验、类型检查与构建
npm run check:i18n
npm run -w @wz/portal typecheck
npm run -w @wz/table typecheck
npm run -w @wz/admin typecheck
npm run build

# 隔离接口响应的端到端回归（不依赖外部支付或真实 MySQL）
npm run e2e -- lobby-data.spec.ts
npm run e2e -- multi-games-smoke.spec.ts
npm run e2e -- recharge-and-bots.spec.ts
npm run e2e -- ai-play.spec.ts table-layout.spec.ts

# 仅在连接到隔离 MySQL 和 Redis 的本地后端上运行，会注册测试用户并完成练习对局
npm run e2e -- practice.spec.ts

# 全量端到端（需要后端已在 8081 启动）
npm run e2e
```

## 对局入口

- 大厅“快速开始”：按目录中斗地主的最低底分加入同底分的等待桌，没有则新建。
- 大厅“输入房号”：输入 6 位房号加入好友桌。
- 大厅“创建好友房”：按目录最低底分新建一张不参与快速匹配的牌桌并立即入座，房号可通过牌桌顶栏邀请链接分享。
- 牌桌顶栏“邀请”：复制门户邀请链接，链接只带房号，不带分享者 token。
- 在大厅“人机练习”右侧选择简单、普通或困难，再点击“人机练习”开桌。首次默认普通，浏览器会记住上一次选择。经典和不洗牌模式都可使用，练习桌自动补两个机器人。

### AI 对局与玩家管理

- 三档 AI 都会先检查能否一手出完。简单档叫分保守，偶尔放过跟牌机会。普通档优先保留对子、三张、炸弹和王炸，配合队友拦截报单、报双的地主。困难档还会结合公开出牌、各家余牌数和自己的手牌评估牌权，手牌不超过 14 张时按点数搜索最少出牌手数。AI 不读取其他玩家的手牌。
- 运营后台“AI 玩家”管理虚拟账号池。分配时优先保留 21 点和德州扑克的未完局，再按开放游戏与玩家偏好分配剩余名额。目标人数是上限，实际在线人数还受可用账号数限制。暂停某款游戏后，未完局保留，重新开启后可继续。斗地主补位玩家的稳健、均衡和激进风格会影响叫分和大牌使用时机。
- “立即模拟一轮”对每款已启用的单人游戏最多触发一次。斗地主和麻将使用牌桌补位流程。面板会列出执行结果和跳过原因，21 点和德州扑克在结算后才计入已模拟局数。手动操作使用最近保存的配置。
- 调度互斥与本次启动的统计在单个服务进程内生效。多实例部署时建议只在一个实例上开启定时模拟，避免重复调度。重启会从数据库恢复虚拟玩家的未完局。

## 牌桌功能

- 扇形手牌与选中抬起，按点数从大到小排列。
- 叫分阶段展示各家叫分气泡，地主/农民身份与底牌公开。
- 顶部实时显示底注、蛙币余额、倍数与炸弹数，结算面板按身份列出本局增减分。
- 蛙币：注册赠送初始蛙币；每局开局扣底注，结算按输赢增减；**凡有机器人参与的牌局（含好友房/匹配桌补位）同样不消耗蛙币，只记虚拟积分**，因为机器人没有钱包，不能承担虚拟输分；仅全真人桌产生真实蛙币收支。后台可发放或扣除并查看收支流水。

## 蛙币充值

### 站内手工充值（默认）

1. 玩家在门户“蛙币充值”选择固定档位，或填写自定义金额（整数元，1 元 = 100 蛙币，默认 1–10000 元），阅读并勾选同意《蛙币充值协议》后提交申请。
2. 申请进入后台“充值管理”，运营人员核对支付情况后点击“通过”，蛙币立即发放到玩家账号；拒绝需填写原因，玩家可在充值页看到。
3. `RECHARGE_MANUAL_ENABLED` 控制是否开放，默认 `true`；`RECHARGE_CUSTOM_ENABLED` 控制自定义金额，默认 `true`，区间由 `RECHARGE_CUSTOM_MIN_FEN` / `RECHARGE_CUSTOM_MAX_FEN` 配置。
4. 权限：`recharge:read` 查看申请（ADMIN/OPERATOR/SUPPORT/AUDITOR），`recharge:manage` 审核发放（ADMIN，SUPER_ADMIN 自动拥有全部权限）。

### 合作方 H5 充值（可选）

接入“爱玩充值平台”的合作方 H5 充值：

1. 在平台后台“合作接入 → 合作游戏”新增合作方，记录 `appId` 与 `appSecret`，回调地址填 `PARTNER_CALLBACK_URL`，建议配置出口 IP 白名单。
2. 在“档位映射”把站内档位编码映射到平台档位：`wz_6` → 60 月亮（¥6）、`wz_30` → 300 月亮（¥30）、`wz_68` → 680 月亮（¥68）、`wz_98` → 1090 月亮（¥98）。
3. 后端配置 `RECHARGE_ENABLED=true`、`PARTNER_APP_ID`、`PARTNER_APP_SECRET` 和平台可达的 `PARTNER_CALLBACK_URL`。
4. 玩家在门户“蛙币充值”选择档位，后端签名创建平台订单并申请一次性 ticket，跳转平台充值页；支付成功后平台回调 `/api/recharge/callback`，验签、按 `eventId` 幂等加蛙币，并回执 `/api/partner/delivery`。

`appSecret` 只放在环境变量或 `secrets.properties`，不要提交到仓库。平台要求生产环境使用 HTTPS。

### 第三方平台开放充值（可选）

第三方平台可在自己的页面卖蛙币，支付成功后调用本站 `/api/open/v1/*` 给已绑定账号加蛙币；门户现有充值页不变。

配置 `OPEN_API_ENABLED=true`，并在 `platform.open-api.apps` 下按 appId 配置 `secret`。签名算法、绑定/余额/发货/订单查询接口、错误码和联调步骤见 `docs/开放充值接口.md`。
- “提示”：服务端按当前牌局计算可出牌方案，同一回合内可连续点击轮换。
- “托管”：对局中可随时交给机器人策略，随时结束托管收回操作权。
- “记牌器”：根据我的手牌与全部出牌流水计算各点数剩余张数。
- 对局流水：叫分、出牌、不出均写入 `play_record`，并记录来源（玩家/托管/超时）和时间；后台复盘可逐步查看。
- “快捷语”：仅开放预设短语与表情，服务端白名单校验后广播到同桌。
- 牌型播报：顺子、连对、飞机、炸弹、王炸等特殊牌型会在牌桌中央短暂播报，炸弹与王炸附带轻量震屏效果（可在系统设置中关闭动画）。
- “我的战绩”：门户新增个人战绩页，按地主/农民筛选最近 40 局，展示胜率、最高倍数、累计增减与每局明细。


## 权限与角色

后台采用数据库 RBAC：用户通过 `rbac_user_role` 关联多个角色，角色通过 `rbac_role_permission` 关联权限。接口使用 `@RequirePermission` 校验，未标注权限的后台接口默认拒绝。

- 默认角色：`SUPER_ADMIN`、`ADMIN`、`OPERATOR`、`AUDITOR`、`SUPPORT`、`PLAYER`
- 敏感权限：`user:role`、`system:config`、`role:manage` 仅 `SUPER_ADMIN` 可持有
- 后台“角色权限”页可新建自定义角色、勾选权限；内置角色不可删除，`SUPER_ADMIN` 权限固定为全集
- 用户详情支持分配多个角色；角色变更后旧 token 立即按新权限生效
- 现有 ADMIN 默认保留策略、对局、审计、告警、统计和系统状态权限，不再拥有干预总开关
- 充值权限：`recharge:read`（ADMIN/OPERATOR/SUPPORT/AUDITOR）、`recharge:manage`（ADMIN，SUPER_ADMIN 自动拥有）

新增后台接口时必须加 `@RequirePermission`，否则会被权限拦截器拒绝。

## 安全说明

- 生产环境缺少或使用过短 `JWT_SECRET` 时拒绝启动。
- 门户跳转牌桌使用 30 秒有效、只能兑换一次的 handoff code，JWT 不再出现在 URL 中；牌桌兑换后会立即从地址栏清除 code。
- 密码重置验证码连续错误 5 次即失效；找回密码接口对账号是否存在返回统一结果，并按 IP 限流。
- 后台重置密码改为向绑定邮箱发送一次性验证码，不再在接口中返回明文临时密码。
- WebSocket 来源通过白名单配置；鉴权日志不会输出 Authorization 头。
- API 响应统一带 `nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`；HTTPS 下追加 HSTS。前端域名建议在网关再配置 CSP。
- 启动时最多恢复 `SNAPSHOT_MAX_RESTORE` 张快照，超过 `SNAPSHOT_MAX_AGE_HOURS` 的快照不再恢复，并每小时清理一次。
- 不要把 `secrets.properties`、数据库备份、构建产物或依赖目录提交到版本库。

## 生产部署（Docker Compose）

仓库内置多阶段构建的 `backend/Dockerfile`（Temurin JDK/JRE 21 非 root 运行）、`frontend/Dockerfile`（Node 20 构建三端静态产物 + Nginx）、`deploy/nginx.conf`（统一托管 `/portal/`、`/table/`、`/admin/`，代理 `/api/` 与 `/ws` 并注入安全响应头）及 `docker-compose.prod.yml`：

```bash
# 1. 复制环境变量模板并填写真实密钥（JWT_SECRET >= 32 位、ADMIN_PASSWORD、RESEND_API_KEY、WS_ALLOWED_ORIGINS 等）
cp .env.prod.example .env.prod

# 2. 校验编排配置
docker compose --env-file .env.prod -f docker-compose.prod.yml config

# 3. 构建并后台启动（后端默认以 SPRING_PROFILES_ACTIVE=prod 运行）
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build
```

生产环境建议在 `deploy/nginx.conf` 中启用文末的 HTTPS / TLS 443 模板并开启 `Strict-Transport-Security`（HSTS）。

## 持续集成

- `.github/workflows/ci.yml`：后端使用 MySQL/Redis service 跑 `platform-boot -am test`，前端执行 `npm run check:i18n`、三个应用 typecheck 和 build。
- `docker-compose.yml`：本地启动 MySQL 8 + Redis 7；`docker-compose.prod.yml`：生产全栈一键部署。
- 后端使用 `backend/mvnw` / `mvnw.cmd`，不依赖本机预装 Maven。
