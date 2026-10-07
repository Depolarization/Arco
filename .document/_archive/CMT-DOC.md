# CMT-DOC — 评论体系文档并入 + 写操作风险评估

status: done

- 任务：把已实测的「评论/点赞体系」并入能力清单（v2.0 → v3.0），并产出写操作风险评估文档
- 交付 1 `.agent_work/UGC_CAPABILITY.md` v3.0：
  - 新增「评论与点赞体系（第二套 API）」章：host/前缀/必需头（含 Accept-Encoding: identity、trust_env=False）、6 只读端点表（含实测参数与字节 + 1 条 404 踩坑）、cursor 分页机制 + 推翻旧判断说明、5 写端点（参数 + 已探明错误码）
  - 脚本清单 +3 行（`cmt_probe.py` / `cmt_result.json` / `cmt_raw/`）；踩坑表 +4 行
  - 章节位置：插在第六章之后；为保全既有八/九编号，本章不参与一~九编号序列
  - 既有章节一~九内容零删改（diff 仅页眉版本行 v2.0→v3.0 与日期前缀，属规格要求）
- 交付 2 `.agent_work/CMT_RISK_ASSESSMENT.md`：五章齐全（结论先行 / 可行性 / 风险分级🔴🟠🟡🟢 / 实施建议 / 决策点）；cookie 原文未入档
- 改前闸门：`.task/evidence/UGC_CAPABILITY_pre.md`（md5 = 原文件 `2e589300e281b9dc03dd3e89688c656c`）
- 副作用核验：`cmt/`、`cmt_raw/`、`cmt_result.json`、`cmt_paging.json`、`cmt_probe.py` 聚合哈希无变化；`.agent_work`、`.task`（排除本探针与门禁备份）聚合哈希无变化
- 验收 ①~⑥：全部满足
  - ① v3.0 ✓，新章 + 6 端点表 ✓；② cursor 分页 + 推翻旧判断 ✓
  - ③ 脚本 +3 行 ✓、踩坑 +4 行 ✓；④ 风险文档五章 ✓
  - ⑤ cookie 40 字符抽查两份文档均无命中 ✓；⑥ 本探针状态唯一收敛 ✓
