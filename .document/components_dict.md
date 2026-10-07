# 千星奇域 词条详情 component_id 字典（P7B）

- 生成时间: 2026-09-29T11:55:42
- 来源: entries_full.jsonl（有响应的 728/728 条词条）
- component_id 种类数: **4**；component 实例总数: 3394；data 二次解析失败: 0
- outer(组件字段) 与 inner(data 内 component_id 字段) 不一致次数: 0

| component_id | 出现次数 | 涉及词条数 |
|---|---|---|
| `material_base_info` | 2180 | 728 |
| `map_desc` | 732 | 716 |
| `collapse_panel` | 472 | 226 |
| `multi_table` | 10 | 10 |

---

## 各 component_id 字段结构（data 二次解析后；样例值截断）

### `material_base_info`

- 出现次数: 2180；涉及词条数: 728
- 样本词条: `509844` 深蓝山影-男 (千星奇域/衣装套装)
- 结构:

```json
{
 "type": "object",
 "n_keys": 5,
 "keys": {
  "name": {
   "type": "str",
   "len": 4,
   "sample": "深蓝山影"
  },
  "img": {
   "type": "str",
   "len": 123,
   "sample": "https://act-upload.mihoyo.com/wiki-user-upload/2026/09/12/50494840/bf64246817d69d6af0674442c63019ab_2228219364483696387.…(len=123)"
  },
  "star": {
   "type": "number",
   "sample": 4
  },
  "materials": {
   "type": "object",
   "n_keys": 2,
   "keys": {
    "key": {
     "type": "str",
     "len": 4,
     "sample": "缤纷评分"
    },
    "value": {
     "type": "str",
     "len": 10,
     "sample": "<p>120</p>"
    }
   }
  },
  "attr": {
   "type": "list",
   "len": 6,
   "item0": {
    "type": "object",
    "n_keys": 2,
    "keys": {
     "key": {
      "type": "str",
      "len": 4,
      "sample": "部件数量"
     },
     "value": {
      "type": "list",
      "len": 1
     }
    }
   },
   "item0_keys_union": [
    "key",
    "value"
   ]
  }
 }
}
```

### `map_desc`

- 出现次数: 732；涉及词条数: 716
- 样本词条: `509844` 深蓝山影-男 (千星奇域/衣装套装)
- 结构:

```json
{
 "type": "object",
 "n_keys": 1,
 "keys": {
  "list": {
   "type": "list",
   "len": 3,
   "item0": {
    "type": "object",
    "n_keys": 2,
    "keys": {
     "tab_name": {
      "type": "str",
      "len": 7,
      "sample": "套装展示（前）"
     },
     "image": {
      "type": "str",
      "len": 123,
      "sample": "https://act-upload.mihoyo.com/wiki-user-upload/2026/09/12/50494840/a86342b25154fd1a1c84a0e1fdd71c17_7720423485286692989.…(len=123)"
     }
    }
   },
   "item0_keys_union": [
    "image",
    "tab_name"
   ]
  }
 }
}
```

### `collapse_panel`

- 出现次数: 472；涉及词条数: 226
- 样本词条: `509844` 深蓝山影-男 (千星奇域/衣装套装)
- 结构:

```json
{
 "type": "object",
 "n_keys": 4,
 "keys": {
  "rich_text": {
   "type": "str",
   "len": 57,
   "sample": "<h2 class=\"custom-heading-cls\"><strong>部件展示</strong></h2>"
  },
  "switch": {
   "type": "bool",
   "sample": false
  },
  "is_show_switch": {
   "type": "bool",
   "sample": false
  },
  "without_border": {
   "type": "bool",
   "sample": true
  }
 }
}
```

### `multi_table`

- 出现次数: 10；涉及词条数: 10
- 样本词条: `509874` 奇迹剧场·光影幻戏 (千星奇域/典藏模板)
- 结构:

```json
{
 "type": "object",
 "n_keys": 1,
 "keys": {
  "tables": {
   "type": "list",
   "len": 1,
   "item0": {
    "type": "object",
    "n_keys": 3,
    "keys": {
     "tab_name": {
      "type": "str",
      "len": 6,
      "sample": "附属「物件」"
     },
     "header": {
      "type": "list",
      "len": 3
     },
     "row": {
      "type": "list",
      "len": 16
     }
    }
   },
   "item0_keys_union": [
    "header",
    "row",
    "tab_name"
   ]
  }
 }
}
```
