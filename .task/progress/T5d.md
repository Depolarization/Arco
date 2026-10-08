# T5d 云端层 PG/PostgREST 适配

状态：done

- 派单：.task/dispatch/T5d.txt
- 目标：文档命令 → PostgREST；uid 取 sub；4 表蛇形列；赛季上云

## 验收结果

| 项 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | **96 tests / 0 failed**（基线 95 - CloudCommands 8 + HttpImpl 9 = 96） |
| `:app:assembleDebug` | BUILD SUCCESSFUL |

## 3 commits

1. `e49dc10` — M5: 云端 HTTP 层改 PostgREST（pgInsert/pgSelect；uid 取 sub；Content-Range 计新增；mockwebserver 测试依赖）+ 单测
2. `988ec66` — M5: 网关与 CloudDataMapper 改 PG 蛇形关系表，删 CloudCommands，R3-R7 分页语义保留 + 单测
3. `8a29f85` — M5: 赛季经 arco_seasons 上云（D-04：annId 非空且 parsedBy>=1），SeasonDao.listAll + 单测

## 测试明细

| 测试类 | 数量 |
|---|---|
| CloudBaseGatewayTest | 11 |
| CloudBaseHttpImplTest（新增） | 9 |
| CloudDataMapperTest | 20 |
| CloudCredentialsTest | 11 |
| CloudWhiteListTest | 4 |
| 其余（domain/season/backup） | 41 |
| **合计** | **96** |
