# T4a 探针 · M4 赛季捕获数据层

- 状态：🔄 doing（2026-10-08 开工，按派单 §一–§八 实施）
- 派单：`.task/dispatch/T4a.txt`
- 前置：M3 已完成（真机亮/暗验收）
- 独占：`data/season/**`(新建)、SeasonDao/LocalRepository(加1方法)、SyncOrchestrator(S6)、test(season)

## 步骤
- [x] Step1 AnnouncementModels + AnnouncementHttp（platform=pc 实证参数）
- [ ] Step2 SeasonHtmlParser 纯函数
- [ ] Step3 SeasonCapture A1–A9
- [ ] Step4 DAO/Repository observeSeasons + S6 接线
- [ ] Step5 复制测试资源 + 离线单测全绿
- [ ] done

## 过程记录

### Step1（models + http）
- 证据核对（python 读 `.document/evidence/`）：`annlist-live-20261008.json` retcode=0；
  type_id=26「千星奇域」内 `21900 = 「霄练赛季」赛季开启公告说明`；type_id=2「游戏公告」内
  `21894 = 「往冥府的安魂歌」7.1版本更新说明`，start/end = 2026-09-23 07:00:00 / 2026-11-04 06:00:00（与派单一致）。
  `anncontent-live-20261008.json` 命中 ann_id=21900，且其 `content` **与 `ann-21900-season-raw.html` 逐字符相同**（1517 chars / 2041 bytes）。
- `ann_id` 在 JSON 里是**数字**不是字符串 ⇒ 模型用 `Long`（不是 `String`）。
- 接口抽成 `interface AnnouncementHttp` + `OkHttpAnnouncementHttp`：唯一理由是可测（fake 注入，单测不碰外网）。
- 写 season 的能力**没有**直接吃 `LocalRepository`（它是 final class，派单只允许加一个委托方法）
  ⇒ `SeasonCapture` 收 `suspend (SeasonEntity) -> Unit`，接线时传 `local::upsertSeason`。
- 编译：`./gradlew :app:compileDebugKotlin` 通过。

## 收工摘要
（待填）
