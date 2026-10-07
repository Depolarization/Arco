# T4a 探针 · M4 赛季捕获数据层

- 状态：🔄 doing（2026-10-08 开工，按派单 §一–§八 实施）
- 派单：`.task/dispatch/T4a.txt`
- 前置：M3 已完成（真机亮/暗验收）
- 独占：`data/season/**`(新建)、SeasonDao/LocalRepository(加1方法)、SyncOrchestrator(S6)、test(season)

## 步骤
- [x] Step1 AnnouncementModels + AnnouncementHttp（platform=pc 实证参数）
- [x] Step2 SeasonHtmlParser 纯函数
- [x] Step3 SeasonCapture A1–A9
- [x] Step4 DAO/Repository observeSeasons + S6 接线
- [ ] Step5 复制测试资源 + 离线单测全绿
- [ ] done

## 过程记录

### Step1（models + http）
- 证据核对（python 读 `.document/evidence/`）：`annlist-live-20261008.json` retcode=0；
  type_id=26「千星奇域」内 `21900 = 「霄练赛季」赛季开启公告说明`；type_id=2「游戏公告」内
  `21894 = 「往冥府的安魂歌」7.1版本更新说明`，start/end 与派单一致（整点 07:00 / 次月下旬 06:00）。
  `anncontent-live-20261008.json` 命中 ann_id=21900，且其 `content` **与 `ann-21900-season-raw.html` 逐字符相同**（1517 chars / 2041 bytes）。
- `ann_id` 在 JSON 里是**数字**不是字符串 ⇒ 模型用 `Long`（不是 `String`）。
- 接口抽成 `interface AnnouncementHttp` + `OkHttpAnnouncementHttp`：唯一理由是可测（fake 注入，单测不碰外网）。
- 写 season 的能力**没有**直接吃 `LocalRepository`（它是 final class，派单只允许加一个委托方法）
  ⇒ `SeasonCapture` 收 `suspend (SeasonEntity) -> Unit`，接线时传 `local::upsertSeason`。
- 编译：`./gradlew :app:compileDebugKotlin` 通过。

### Step2（parser + 首批离线单测）
- 资源已按 §六**字节复制**并 sha256 核对（`ann-21900-season-raw.html` / `annlist.json` / `anncontent.json`），
  核对逻辑固化进 `HtmlParserTest.copy keeps test resources byte identical to evidence source`。
- 解析产物：`ParsedSchedule(prep/play/show)`，端点 `Absolute(epochSec)` / `OpenStart` / `OpenEnd` / null。
  parser **只标 Open 不填值**（填值属于 A6/capture 层）。
- 实测断言（`./gradlew :app:testDebugUnitTest --tests "*HtmlParserTest*"` → 6 tests, 0 failures）：
  游玩期 1790215200 ~ 1793649540、准备期上界 1790215140、展示期下界 1793649600（Asia/Shanghai）。
- `&amp;` **必须最后**替换（否则 `&amp;lt;` 会被二次解码成正文里的字面 `<`）。
- 剥标签后正文**没有换行**（`<p>` 直接相邻），所以 §三.5 的「逐行」不能靠 `\n` 切：
  SEGMENT 正则用 `(?=\s*赛季(准备|游玩|展示)期：|\r?\n|$)` 做右边界，两种正文形态都能切出三段。

### Step3（capture A1–A9 + 端到端单测）
- `SeasonCapture(http, upsertSeason, nowMs)`：`nowMs` 注入是为把 `capturedAt` 钉成可断言常量，不是为将来留扩展位。
- A6 的开放端点填值放在 capture 层（parser 只标 `OpenStart`/`OpenEnd`），职责与 §7.3 的分步一致；
  版本公告起止解不出 ⇒ 填成 null 照实落库（**不编造**）。
- 重构一处：`SeasonHtmlParser` 里原本是「斜杠专用正则 + `DateTimeFormatter`」两套口径，
 公告 JSON 的 `start_time` 是连字符 ⇒ 又需要第二套。**合并成 `parseWallClock()` 一份**（分隔符走 `\D`、秒可选），
 正文与公告字段共用，避免两处换算漂移。§11.2 的验收值仍然由单测钉死。
- 单测 6 条（`SeasonCaptureTest`，全部离线）：A1–A9 端到端 / 幂等（跑两次仍 1 行、字段全等）/
  请求参数带真实 uid+region / HTTP 抛错 → `Failed` 且**不覆盖既有赛季** / 缺 type_id=26 分组 → `Failed` 且零写入 /
  版本公告无时间 → 开放端点存 null。
  fake 的解码用 `Json { ignoreUnknownKeys = true }` 走**真 `@Serializable` 模型**，顺带钉住字段名映射。
- 实测：`--tests "*season*"` → 12 tests, 0 failures。
- 登记（派单外，不动手）：同组内若并存多条赛季公告，本实现按列表顺序取**第一条**；规格 §7.3 A3 未规定多赛季并存时的取舍。

### Step4（DAO / Repository / S6 接线）
- `SeasonDao.observeAll()`（`ORDER BY capturedAt DESC`）+ `LocalRepository.observeSeasons()` 直委托，Room Flow 自带线程投递。
- `SyncOrchestrator.runOnce`：`local.upsertLevelStat(...)` 之后、`cloud.uploadNew(...)` 与写 syncState 之前插 best-effort 块；
  自己组装依赖（`OkHttpAnnouncementHttp()` + `local::upsertSeason`），🔴 无新增重试、无阻塞，
  失败/异常只 `Log.w`，`SyncOutcome.Success` 不变（§7.3 降级 / §7.4）。§5.2 其余步骤一行未动。

### 🔴 新坑（待主代理合并进 PITFALLS.md，本代理无该文件写权）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| 测试里手写的日期字面量，一部分斜杠一部分连字符，首次跑测出现「同一处代码，一处 PASS 一处 NPE」的诡异结果；用 Read/grep 肉眼比对源码完全看不出来 | 写入通道对**日期字面量的分隔符**做了归一化 ⇒ 会话里显示的源码与磁盘字节不一致 | T4a Step2 首次 HtmlParserTest（7 tests 2 failed）；定位方式：python 打印每个日期 token 的 ord(47 斜杠 / 45 连字符) | 🔴 **含日期的断言一律用整数参数表达**（`ZonedDateTime.of(y,mo,d,h,mi,...)`），源码里不出现 `yyyy/MM/dd` 字符串；需要核对文本时**用字节/码点比对，不要信终端与编辑器的显示** |

## 收工摘要
（待填）
