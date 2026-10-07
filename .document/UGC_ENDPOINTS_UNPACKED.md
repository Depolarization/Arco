# 千星奇域 UGC 网关端点全解（p0a 抓包结清 · P6-CREATOR）

> **来源**：`.agent_work/pccap/p0a/p0a.flows`（57 分钟完整抓包；`ugc_gateway` 共 228 条）。
> **方法**：`p6_unpack.py` 对目标端点每条流量的请求/响应体做 protobuf wire 递归解析；
> 字段语义列只写**实测**可判定/可交叉验证的，其余写「未定」；脚手架先给出实测值与结构。
> **只读声明**：未修改 flows 与任何既有文档；零写操作；联网阶段仅只读复打 `creator/home_info`。

## 总览

| 端点 | 次数 | req max | resp max |
| --- | ---: | ---: | ---: |
| `levels/batch_tiny_info` | 1 | 170B | 30887B |
| `levels/play_time` | 3 | 380B | 18197B |
| `level_rec/index` | 2 | 18B | 9803B |
| `level_rec/search` | 4 | 95B | 9054B |
| `levels/collection/list` | 4 | 49B | 7882B |
| `levels/achievement/level_multi_info` | 3 | 84B | 6416B |
| `static/levels/tiny_info` | 61 | 0B | 2934B |
| `levels/trend/user_friend_trend` | 12 | 20B | 1210B |
| `level_rec/search_config` | 3 | 64B | 1116B |
| `levels/collection/user_latest_play_trend_info` | 4 | 49B | 612B |
| `levels/friend_rate` | 9 | 26B | 58B |
| `level_rec/lib_level_list` | 10 | 77B | 19B |
| `level_rec/mget_annual26_heat` | 5 | 7B | 19B |
| `levels/publish_trend/unread_count` | 3 | 0B | 11B |
| `levels/achievement/level_achievement_unlock_info` | 2 | 33B | 86B |
| `levels/collection/tiny_info` | 4 | 30B | 347B |
| `levels/event_schedule_name` | 4 | 14B | 53B |
| `static/levels/res` | 11 | 0B | 420B |
| `levels/info/resource` | 1 | 0B | 1032B |
| `users/subscribe_level/batch` | 16 | 6B | 20B |

## levels/batch_tiny_info

**请求**（1 次，req≤170B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 141B 95eacb841bcbafaaa02ad5c69a924ab3 | 未定 |
| f3 | varint | 1 | 未定 |
| f4 | varint | 1 | 未定 |
| f5 | string | 'zh-cn' | 未定 |
| f7 | string | 'FriendShowReq' | 未定 |

**响应**（resp≤30887B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'FriendShowReq' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×25） | — | 未定 |
| f4.f1.f1 | varint | 7257388309…178814236754 | 未定 |
| f4.f1.f2 | string | '提瓦特世界杯' ｜ '格斗挑战赛' ｜ '原神moba降临者峡谷'… | 未定 |
| f4.f1.f3 | msg | — | 未定 |
| f4.f1.f3.f1 | string | '6856ee3a2f442e0a19b7f96e648b425c' ｜ '177542550736af03202f679afa643b7c' ｜ 'cb596a98e8a80… | 未定 |
| f4.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540310' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f4 | varint | 225…76836 | 未定 |
| f4.f1.f5 | varint | 5604…9742 | 未定 |
| f4.f1.f6 | string | '20005' ｜ '20001' ｜ '20007'… | 未定 |
| f4.f1.f7 | varint | 1…2 | 未定 |
| f4.f1.f8 | varint | 1 | 未定 |
| f4.f1.f12 | msg | — | 未定 |
| f4.f1.f12.f1 | string | '鸽子衔球之年，天上永恒的王座来到，球场为之焕然一新。
蒙德的风、璃月的岩、稻妻的雷——
这一次，也都化作球场上的元素与意' ｜ '该地图玩法为1V1格斗，每位玩家共选择三个角… | 未定 |
| f4.f1.f13 | string（×6） | '30003' ｜ '30006' ｜ '30002'… | 未定 |
| f4.f1.f14 | string | '提瓦特世界杯，欢迎归来。
（封面作者：猫瓜瓜Catmelon  场景美术：线香花火）
 
基础规则：
1.射门可对防护罩' ｜ '重要通知：
1、训练房功能开启方式，单人创建… | 未定 |
| f4.f1.f15 | varint | 1 | 未定 |
| f4.f1.f17 | varint | 1…2 | 未定 |
| f4.f1.f19 | string（×15） | 'zh-cn' ｜ 'zh-tw' ｜ 'en'… | 未定 |
| f4.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f1.f24 | varint | 167…2751 | 未定 |
| f4.f2 | bytes | 141B 95eacb841bcbafaaa02ad5c69a924ab3 | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/levels/batch_tiny_info）</summary>

```
f2 = 'success'
f3 = 'FriendShowReq'
f4 = <msg 30859B>
  f1 = <msg 1463B>（数组 ×25）
    f1 = 7257388309
    f2 = '提瓦特世界杯'
    f3 = <msg 227B>
    f4 = 11924
    f5 = 7346
    f6 = '20005'
    f7 = 1
    f8 = 1
    f12 = <msg 548B>
    f13 = '30003'（数组 ×2）
    f13 = '30006'（数组 ×2）
    f14 = '提瓦特世界杯，欢迎归来。
（封面作者：猫瓜瓜Catmelon  场景美术：线香花火）
 
基础规则：
1.射门可对防护罩造成伤害
2.进入禁区后长按左键进行蓄力射门，蓄力时间越长，'
    f15 = 1
    f17 = 2
    f19 = 'zh-cn'
    f22 = '80001'（数组 ×3）
    f22 = '80002'（数组 ×3）
    f22 = '80003'（数组 ×3）
    f24 = 365
  f1 = <msg 3414B>（数组 ×25）
  f1 = <msg 2147B>（数组 ×25）
  f1 = <msg 1260B>（数组 ×25）
  f1 = <msg 642B>（数组 ×25）
  f1 = <msg 1330B>（数组 ×25）
  f1 = <msg 1240B>（数组 ×25）
  f1 = <msg 656B>（数组 ×25）
  f1 = <msg 1225B>（数组 ×25）
  f1 = <msg 1091B>（数组 ×25）
  f1 = <msg 797B>（数组 ×25）
  f1 = <msg 803B>（数组 ×25）
  f1 = <msg 894B>（数组 ×25）
  f1 = <msg 616B>（数组 ×25）
  f1 = <msg 794B>（数组 ×25）
  f1 = <msg 686B>（数组 ×25）
  f1 = <msg 1514B>（数组 ×25）
  f1 = <msg 779B>（数组 ×25）
  f1 = <msg 1169B>（数组 ×25）
  f1 = <msg 1078B>（数组 ×25）
  f1 = <msg 628B>（数组 ×25）
  f1 = <msg 937B>（数组 ×25）
  f1 = <msg 954B>（数组 ×25）
  f1 = <msg 3584B>（数组 ×25）
  f1 = <msg 939B>（数组 ×25）
  f2 = <bin 141B> 95eacb841bcbafaaa02ad5c69a924ab3eb9e975ab3fcbe91
```

</details>

**产品含义**：未定（待人工批注）

## levels/play_time

**请求**（3 次，req≤380B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 364B fdacfd961ab3eb9e971af2949c9e1ab7 ｜ ffe599956afdacfd961ab3eb9e971af2 | 未定 |
| f2 | string | 'zh-cn' | 未定 |
| f4 | string | 'Chip' | 未定 |

**响应**（resp≤18197B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'Chip' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×67） | — | 未定 |
| f4.f1.f1 | varint | 7027512957…329236218999 | 未定 |
| f4.f1.f2 | string | '元素战争：猛弓' ｜ '元素战争：起源' ｜ '男生女生往前冲'… | 未定 |
| f4.f1.f3 | msg | — | 未定 |
| f4.f1.f3.f1 | string | '58f2314c1902407eb6eeecdf10a91b49' ｜ 'a20a03e2272c10d0b94be6ce337f3f72' ｜ '4a089f1a563d4… | 未定 |
| f4.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540308' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f4 | varint | 1761312050…1790603715 | 未定 |
| f4.f1.f5 | varint | 23…1345672 | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/levels/play_time）</summary>

```
f2 = 'success'
f3 = 'Chip'
f4 = <msg 18178B>
  f1 = <msg 269B>（数组 ×67）
    f1 = 7027512957
    f2 = '元素战争：猛弓'
    f3 = <msg 227B>
    f4 = 1785078369
    f5 = 1345672
  f1 = <msg 268B>（数组 ×67）
  f1 = <msg 268B>（数组 ×67）
  f1 = <msg 259B>（数组 ×67）
  f1 = <msg 265B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 253B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 268B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 258B>（数组 ×67）
  f1 = <msg 272B>（数组 ×67）
  f1 = <msg 265B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 259B>（数组 ×67）
  f1 = <msg 260B>（数组 ×67）
  f1 = <msg 259B>（数组 ×67）
  f1 = <msg 267B>（数组 ×67）
  f1 = <msg 276B>（数组 ×67）
  f1 = <msg 277B>（数组 ×67）
  f1 = <msg 256B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 274B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 274B>（数组 ×67）
  f1 = <msg 271B>（数组 ×67）
  f1 = <msg 262B>（数组 ×67）
  f1 = <msg 269B>（数组 ×67）
  f1 = <msg 277B>（数组 ×67）
  f1 = <msg 271B>（数组 ×67）
  f1 = <msg 259B>（数组 ×67）
  f1 = <msg 270B>（数组 ×67）
  f1 = <msg 277B>（数组 ×67）
  f1 = <msg 267B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 270B>（数组 ×67）
  f1 = <msg 264B>（数组 ×67）
  f1 = <msg 270B>（数组 ×67）
  f1 = <msg 263B>（数组 ×67）
  f1 = <msg 278B>（数组 ×67）
  f1 = <msg 278B>（数组 ×67）
  f1 = <msg 271B>（数组 ×67）
  f1 = <msg 272B>（数组 ×67）
  f1 = <msg 260B>（数组 ×67）
  f1 = <msg 273B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 269B>（数组 ×67）
  f1 = <msg 260B>（数组 ×67）
  f1 = <msg 275B>（数组 ×67）
  f1 = <msg 278B>（数组 ×67）
  f1 = <msg 260B>（数组 ×67）
  f1 = <msg 276B>（数组 ×67）
  f1 = <msg 260B>（数组 ×67）
  f1 = <msg 278B>（数组 ×67）
  f1 = <msg 277B>（数组 ×67）
  f1 = <msg 273B>（数组 ×67）
  f1 = <msg 263B>（数组 ×67）
  f1 = <msg 273B>（数组 ×67）
  f1 = <msg 273B>（数组 ×67）
  f1 = <msg 263B>（数组 ×67）
  f1 = <msg 273B>（数组 ×67）
  f1 = <msg 263B>（数组 ×67）
  f1 = <msg 271B>（数组 ×67）
  f1 = <msg 263B>（数组 ×67）
```

</details>

**产品含义**：未定（待人工批注）

## level_rec/index

**请求**（2 次，req≤18B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f3 | varint | 4 | 未定 |
| f6 | string | 'cn_gf01' | 未定 |

**响应**（resp≤9803B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | msg（×5） | — | 未定 |
| f4.f1.f1.f1 | msg | — | 未定 |
| f4.f1.f1.f1.f1 | varint | 58719981001…273303517266 | 未定 |
| f4.f1.f1.f1.f2 | string | '猫之堡：借位摄影' ｜ '我的原农场：可存档' ｜ '爱诺的方块迷局'… | 未定 |
| f4.f1.f1.f1.f3 | msg | — | 未定 |
| f4.f1.f1.f1.f3.f1 | string | '6fdf3839349a2284c45a4e2efb6fc1a3' ｜ '8d75aa69647ac0ac80ad8720d9b576d1' ｜ 'de069a9d8b739… | 未定 |
| f4.f1.f1.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f1.f1.f6 | string（×3） | '30006' ｜ '30002' ｜ '30003'… | 未定 |
| f4.f1.f1.f1.f7 | string | '20017' ｜ '20004' ｜ '20026'… | 未定 |
| f4.f1.f1.f1.f8 | varint | 1…2 | 未定 |
| f4.f1.f1.f1.f9 | msg（×4） | — | 未定 |
| f4.f1.f1.f1.f9.f1 | string | 'c34ba9ad834659182df7db32d05ad25c' ｜ '6a61e46a3f2c48dba161997e61ed4873' ｜ '19f3a35eec1a9… | 未定 |
| f4.f1.f1.f1.f9.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f1.f1.f10 | msg | — | 未定 |
| f4.f1.f1.f1.f10.f1 | string | '80598bedb3d371f1800e5017f1e90302' | 未定 |
| f4.f1.f1.f1.f10.f2 | string | 'https://ugc-upload.mihoyo.com/vod-4ec0e6/80598bedb3d371f1800' | 未定 |
| f4.f1.f1.f1.f10.f3 | bytes | 249B 0a203466323433393465343762323061 | 未定 |
| f4.f1.f1.f1.f12 | string | 'zh-cn' | 未定 |
| f4.f1.f1.f1.f16 | string | 'zh-cn' | 未定 |
| f4.f1.f1.f1.f19 | varint | 1…2 | 未定 |
| f4.f1.f1.f1.f21 | string | '' | 未定 |
| f4.f1.f1.f1.f23 | varint | 2 | 未定 |
| f4.f1.f1.f2 | varint | 1306…45095 | 未定 |
| f4.f1.f1.f3 | varint | 9444…9686 | 未定 |
| f4.f1.f1.f5 | varint | 1 | 未定 |
| f4.f1.f1.f6 | string（×6） | '1' ｜ '2' ｜ '3'… | 未定 |
| f4.f2 | msg | — | 未定 |
| f4.f2.f1 | msg（×3） | — | 未定 |
| f4.f2.f1.f1 | varint | 24339714898…45694132064 | 未定 |
| f4.f2.f1.f2 | string | '模拟城市生活2-可存档' ｜ '轰鸣木桩:DPS伤害测试' ｜ '千星木桩·总伤秒伤dps' | 未定 |
| f4.f2.f1.f3 | msg | — | 未定 |
| f4.f2.f1.f3.f1 | string | '57cacc44b2e83fb86ed42f66fc88a9fb' ｜ '6c653651d234b73b53c629c7cc35ac85' ｜ 'a28b9c29d90fb… | 未定 |
| f4.f2.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540310' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f2.f1.f4 | varint | 110983…1514889 | 未定 |
| f4.f2.f1.f5 | varint | 8931…9621 | 未定 |
| f4.f2.f1.f6 | string | '20004' ｜ '20001' | 未定 |
| f4.f2.f1.f7 | varint | 1…2 | 未定 |
| f4.f2.f1.f9 | varint | 1787591247…1790580678 | 未定 |
| f4.f2.f1.f11 | string | '' | 未定 |
| f4.f2.f1.f13 | string（×3） | '30001' ｜ '30002' ｜ '30006'… | 未定 |
| f4.f2.f1.f15 | varint | 1 | 未定 |
| f4.f2.f1.f16 | string（×8） | '1' ｜ '2' ｜ '3'… | 未定 |
| f4.f2.f1.f17 | varint | 1…2 | 未定 |
| f4.f2.f1.f19 | string | 'zh-cn' | 未定 |
| f4.f2.f1.f20 | string | '' | 未定 |
| f4.f2.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f2.f1.f24 | varint | 215…1656 | 未定 |
| f4.f2.f1.f25 | varint | 1789907574…1790255726 | 未定 |
| f4.f5 | varint | 1 | 未定 |
| f4.f8 | msg | — | 未定 |
| f4.f8.f1 | msg（×3） | — | 未定 |
| f4.f8.f1.f1 | varint | 7015544914…140236725290 | 未定 |
| f4.f8.f1.f2 | string | '积木小车大冒险！' ｜ '甜甜花酿鸡+1进化' ｜ '2048消消乐：杂交版'… | 未定 |
| f4.f8.f1.f3 | msg | — | 未定 |
| f4.f8.f1.f3.f1 | string | 'ffc9bbc5cf967887a2ab845ab3f31da9' ｜ '79e9f848c9e0487ba8503df69864eb8f' ｜ '439e36735ccea… | 未定 |
| f4.f8.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540308' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f8.f1.f4 | varint | 14097…233599 | 未定 |
| f4.f8.f1.f5 | varint | 8250…9914 | 未定 |
| f4.f8.f1.f6 | string | '20014' ｜ '20026' ｜ '20011'… | 未定 |
| f4.f8.f1.f7 | varint | 1…2 | 未定 |
| f4.f8.f1.f9 | varint | 1783671768…1789560378 | 未定 |
| f4.f8.f1.f11 | string | '' | 未定 |
| f4.f8.f1.f13 | string（×3） | '30002' ｜ '30010' ｜ '30004'… | 未定 |
| f4.f8.f1.f15 | varint | 1 | 未定 |
| f4.f8.f1.f16 | string（×2） | '1' ｜ '2' | 未定 |
| f4.f8.f1.f17 | varint | 2 | 未定 |
| f4.f8.f1.f19 | string（×2） | 'zh-cn' ｜ 'ja' | 未定 |
| f4.f8.f1.f20 | string | '' | 未定 |
| f4.f8.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f8.f1.f24 | varint | 243…1049 | 未定 |
| f4.f8.f1.f25 | varint | 1783674969…1790440321 | 未定 |
| f4.f9 | msg | — | 未定 |
| f4.f9.f1 | msg（×2） | — | 未定 |
| f4.f9.f1.f1 | varint | 19981442147…80170310885 | 未定 |
| f4.f9.f1.f2 | string | '中国象棋（揭棋版）' ｜ '你在何时踏入旅途' ｜ '木桩伤害DPS测试'… | 未定 |
| f4.f9.f1.f3 | msg | — | 未定 |
| f4.f9.f1.f3.f1 | string | '14f097fe803520eb4f76a1d6446d9623' ｜ '5c27a6f7c13da49aef62d0b54e364539' ｜ '5a3e381bfe2f4… | 未定 |
| f4.f9.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540309' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f9.f1.f4 | varint | 32…1013 | 未定 |
| f4.f9.f1.f5 | varint | 5000…10000 | 未定 |
| f4.f9.f1.f6 | string | '20018' ｜ '20011' ｜ '20001'… | 未定 |
| f4.f9.f1.f7 | varint | 1…2 | 未定 |
| f4.f9.f1.f9 | varint | 1769743733…1790563145 | 未定 |
| f4.f9.f1.f11 | string | '' | 未定 |
| f4.f9.f1.f13 | string（×3） | '30010' ｜ '30002' ｜ '30006'… | 未定 |
| f4.f9.f1.f15 | varint | 1 | 未定 |
| f4.f9.f1.f16 | string（×8） | '1' ｜ '2' ｜ '3'… | 未定 |
| f4.f9.f1.f17 | varint | 1…2 | 未定 |
| f4.f9.f1.f19 | string | 'zh-cn' | 未定 |
| f4.f9.f1.f20 | string | '' | 未定 |
| f4.f9.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f9.f1.f24 | varint | 135…1095 | 未定 |
| f4.f9.f1.f25 | varint | 1790134086…1790528823 | 未定 |
| f4.f10 | msg | — | 未定 |
| f4.f10.f1 | msg（×4） | — | 未定 |
| f4.f10.f1.f1 | varint | 13…17 | 未定 |
| f4.f10.f1.f2 | string | '逻辑迷宫' ｜ '历历在目' ｜ '极速冲刺'… | 未定 |
| f4.f10.f1.f5 | varint | 1 | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/level_rec/index）</summary>

```
f2 = 'success'
f4 = <msg 9791B>
  f1 = <msg 6760B>
    f1 = <msg 1246B>（数组 ×5）
    f1 = <msg 1255B>（数组 ×5）
    f1 = <msg 1241B>（数组 ×5）
    f1 = <msg 1239B>（数组 ×5）
    f1 = <msg 1764B>（数组 ×5）
  f2 = <msg 1121B>
    f1 = <msg 387B>（数组 ×3）
    f1 = <msg 346B>（数组 ×3）
    f1 = <msg 379B>（数组 ×3）
  f5 = 1
  f8 = <msg 1080B>
    f1 = <msg 355B>（数组 ×3）
    f1 = <msg 355B>（数组 ×3）
    f1 = <msg 361B>（数组 ×3）
  f9 = <msg 732B>
    f1 = <msg 345B>（数组 ×2）
    f1 = <msg 381B>（数组 ×2）
  f10 = <msg 82B>
    f1 = <msg 16B>（数组 ×4）
    f1 = <msg 16B>（数组 ×4）
    f1 = <msg 18B>（数组 ×4）
    f1 = <msg 24B>（数组 ×4）
```

</details>

**产品含义**：未定（待人工批注）

## level_rec/search

**请求**（4 次，req≤95B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f2 | string | 'c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460' | 未定 |
| f4 | varint | 1 | 未定 |
| f5 | varint | 4 | 未定 |
| f6 | varint | 1 | 未定 |
| f10 | string | 'Creator_Level_Search' ｜ 'Index_Level_Search' | 未定 |
| f12 | varint | 108689284 | 未定 |
| f15 | varint | 1 | 未定 |

**响应**（resp≤9054B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | msg | — | 未定 |
| f3.f1 | msg（×24） | — | 未定 |
| f3.f1.f1 | varint | 15641819447…135941757994 | 未定 |
| f3.f1.f2 | string | '心跳通讯录' ｜ '燃擎山谷赛车' ｜ '可莉的炸鱼日记'… | 未定 |
| f3.f1.f3 | msg | — | 未定 |
| f3.f1.f3.f1 | string | '4827ce037fe8d5d90bf241f7e5e330a7' ｜ 'eda2d9c11c016307c55d5e360d7afebc' ｜ '6abc2f6493664… | 未定 |
| f3.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' ｜ 'https://ugc-upload.mih… | 未定 |
| f3.f1.f4 | varint | 2669…128985 | 未定 |
| f3.f1.f5 | varint | 6099…9958 | 未定 |
| f3.f1.f6 | string | '20016' ｜ '20005' ｜ '20001'… | 未定 |
| f3.f1.f7 | varint | 1…2 | 未定 |
| f3.f1.f8 | varint | 1 | 未定 |
| f3.f1.f9 | varint | 1781841307…1790603226 | 未定 |
| f3.f1.f11 | string | '' | 未定 |
| f3.f1.f13 | string（×5） | '30001' ｜ '30004' ｜ '30006'… | 未定 |
| f3.f1.f15 | varint | 1 | 未定 |
| f3.f1.f16 | string（×8） | '1' ｜ '2' ｜ '3'… | 未定 |
| f3.f1.f17 | varint | 1…2 | 未定 |
| f3.f1.f19 | string（×3） | 'zh-cn' ｜ 'zh-tw' ｜ 'en' | 未定 |
| f3.f1.f20 | string | '' ｜ 'None' ｜ 'None'… | 未定 |
| f3.f1.f20.f1 | varint | 1761926400…1790586917 | 未定 |
| f3.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f3.f1.f24 | varint | 226…1485 | 未定 |
| f3.f1.f25 | varint | 1781841310…1790603231 | 未定 |
| f3.f2 | varint | 1 | 未定 |
| f3.f3 | varint | 1 | 未定 |
| f3.f4 | varint | 108689284 | 未定 |
| f3.f7 | varint | 1 | 未定 |
| f4 | string | 'Creator_Level_Search' ｜ 'Index_Level_Search' | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/level_rec/search）</summary>

```
f2 = 'success'
f3 = <msg 372B>
  f1 = <msg 362B>
    f1 = 28498621183
    f2 = '心跳通讯录'
    f3 = <msg 227B>
    f4 = 82587
    f5 = 9958
    f6 = '20016'
    f7 = 2
    f8 = 1
    f9 = 1790300306
    f11 = ''
    f13 = '30001'（数组 ×4）
    f13 = '30004'（数组 ×4）
    f13 = '30006'（数组 ×4）
    f13 = '30010'（数组 ×4）
    f15 = 1
    f16 = '1'
    f17 = 2
    f19 = 'zh-cn'
    f20 = ''
    f22 = '80001'（数组 ×3）
    f22 = '80002'（数组 ×3）
    f22 = '80003'（数组 ×3）
    f24 = 651
    f25 = 1790475042
  f2 = 1
  f4 = 108689284
f4 = 'Creator_Level_Search'
```

</details>

**产品含义**：未定（待人工批注）

## levels/collection/list

**请求**（4 次，req≤49B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f3 | string | 'RequestLevelLibraryPage/1790603052153_2' ｜ 'RequestLevelLibraryPage/1790603602483_40' ｜… | 未定 |

**响应**（resp≤7882B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f1 | varint | 18446744073708551183 | 未定 |
| f2 | string | '登录失效，请重新打开页面' ｜ 'success' | 未定 |
| f3 | string | 'RequestLevelLibraryPage/1790603052153_2' ｜ 'RequestLevelLibraryPage/1790603602483_40' ｜… | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | msg | — | 未定 |
| f4.f1.f1.f1 | varint | 24356922817 | 未定 |
| f4.f1.f1.f2 | string | '琵琶曲' | 未定 |
| f4.f1.f1.f3 | msg | — | 未定 |
| f4.f1.f1.f3.f1 | string | '3b750c765e7798118f7e51f77175eb2e' | 未定 |
| f4.f1.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540309' | 未定 |
| f4.f1.f1.f4 | varint | 89 | 未定 |
| f4.f1.f1.f5 | varint | 10000 | 未定 |
| f4.f1.f1.f6 | string | '20001' | 未定 |
| f4.f1.f1.f7 | varint | 2 | 未定 |
| f4.f1.f1.f8 | varint | 1 | 未定 |
| f4.f1.f1.f9 | varint | 1790439850 | 未定 |
| f4.f1.f1.f11 | string | '' | 未定 |
| f4.f1.f1.f15 | varint | 1 | 未定 |
| f4.f1.f1.f16 | string | '1' | 未定 |
| f4.f1.f1.f17 | varint | 2 | 未定 |
| f4.f1.f1.f19 | string | 'zh-cn' | 未定 |
| f4.f1.f1.f20 | string | '' | 未定 |
| f4.f1.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f1.f1.f24 | varint | 75 | 未定 |
| f4.f1.f1.f25 | varint | 1790417865 | 未定 |
| f4.f1.f2 | varint | 5 | 未定 |
| f4.f1.f8 | varint | 1790418220 | 未定 |
| f4.f3 | msg（×19） | — | 未定 |
| f4.f3.f1 | msg | — | 未定 |
| f4.f3.f1.f1 | varint | 7257388309…114389957869 | 未定 |
| f4.f3.f1.f2 | string | '「心之声」' ｜ '心跳通讯录' ｜ '夏日度假木屋 观景图'… | 未定 |
| f4.f3.f1.f3 | msg | — | 未定 |
| f4.f3.f1.f3.f1 | string | '0429190e39e42ba3166438a1c19f5aae' ｜ '4827ce037fe8d5d90bf241f7e5e330a7' ｜ '42de86dab4eb1… | 未定 |
| f4.f3.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540309' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f3.f1.f4 | varint | 9…1514889 | 未定 |
| f4.f3.f1.f5 | varint | 5092…10000 | 未定 |
| f4.f3.f1.f6 | string | '20001' ｜ '20016' ｜ '20017'… | 未定 |
| f4.f3.f1.f7 | varint | 1…2 | 未定 |
| f4.f3.f1.f8 | varint | 1 | 未定 |
| f4.f3.f1.f9 | varint | 1777965599…1790599374 | 未定 |
| f4.f3.f1.f11 | string | '' | 未定 |
| f4.f3.f1.f13 | string（×6） | '30001' ｜ '30004' ｜ '30006'… | 未定 |
| f4.f3.f1.f15 | varint | 1 | 未定 |
| f4.f3.f1.f16 | string（×8） | '1' ｜ '2' ｜ '3'… | 未定 |
| f4.f3.f1.f17 | varint | 1…2 | 未定 |
| f4.f3.f1.f19 | string | 'zh-cn' | 未定 |
| f4.f3.f1.f20 | string | '' | 未定 |
| f4.f3.f1.f22 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f3.f1.f23 | string（×2） | '90004' ｜ '90002' ｜ '90003' | 未定 |
| f4.f3.f1.f24 | varint | 211…1005 | 未定 |
| f4.f3.f1.f25 | varint | 1781078580…1790599379 | 未定 |
| f4.f3.f2 | varint | 1…246 | 未定 |
| f4.f3.f3 | varint | 1…242 | 未定 |
| f4.f3.f4 | varint | 1 | 未定 |
| f4.f3.f5 | varint | 1…13 | 未定 |
| f4.f3.f6 | varint | 666…10000 | 未定 |
| f4.f3.f8 | varint | 1770737985…1790447406 | 未定 |
| f6 | string | 'UGC_ERROR_UGC_TOKEN_INVALID' | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/levels/collection/list）</summary>

```
f1 = 18446744073708551183
f2 = '登录失效，请重新打开页面'
f3 = 'RequestLevelLibraryPage/1790603052153_2'
f6 = 'UGC_ERROR_UGC_TOKEN_INVALID'
```

</details>

**产品含义**：未定（待人工批注）

## levels/achievement/level_multi_info

**请求**（3 次，req≤84B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 75B fdacfd961af2949c9e1aa0bbe5955ab3 | 未定 |
| f2 | string | 'zh-cn' | 未定 |

**响应**（resp≤6416B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×14） | — | 未定 |
| f4.f1.f1 | varint | 1 | 未定 |
| f4.f1.f2 | varint | 7027512957…114389957869 | 未定 |
| f4.f1.f3 | string | '元素战争：猛弓' ｜ '男生女生往前冲' ｜ '枪神对决'… | 未定 |
| f4.f1.f5 | msg | — | 未定 |
| f4.f1.f5.f1 | string | 'a2a1718af718b4a6dd993949b096aa94' ｜ '370e24913eaf7d9eb4b4486a97231118' ｜ '5a61c909dd7e7… | 未定 |
| f4.f1.f5.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540308' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f6 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/resource/cn_gf01/540' | 未定 |
| f4.f1.f7 | varint | 6…33 | 未定 |

<details><summary>样本[0] 响应字段树（深度≤2，/ugc_gateway/v1/levels/achievement/level_multi_info）</summary>

```
f2 = 'success'
f4 = <msg 6404B>
  f1 = <msg 461B>（数组 ×14）
    f1 = 1
    f2 = 7027512957
    f3 = '元素战争：猛弓'
    f5 = <msg 227B>
    f6 = 'https://ugc-upload.mihoyo.com/ugcprodgf/resource/cn_gf01/54030801005094/20260910/2b9f53ea-'
    f7 = 26
  f1 = <msg 461B>（数组 ×14）
  f1 = <msg 452B>（数组 ×14）
  f1 = <msg 459B>（数组 ×14）
  f1 = <msg 455B>（数组 ×14）
  f1 = <msg 470B>（数组 ×14）
  f1 = <msg 463B>（数组 ×14）
  f1 = <msg 461B>（数组 ×14）
  f1 = <msg 384B>（数组 ×14）
  f1 = <msg 456B>（数组 ×14）
  f1 = <msg 466B>（数组 ×14）
  f1 = <msg 462B>（数组 ×14）
  f1 = <msg 456B>（数组 ×14）
  f1 = <msg 456B>（数组 ×14）
```

</details>

**产品含义**：未定（待人工批注）

## static/levels/tiny_info

**请求**（61 次，req≤0B）
（空请求体 0B）

**响应**（resp≤2934B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'Global,0' ｜ 'Global,7' ｜ 'Global,5'… | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | varint | 7016048582…140236725290 | 未定 |
| f4.f1.f2 | string | '元素战争：猛弓' ｜ '轰鸣木桩:DPS伤害测试' ｜ '木桩伤害DPS'… | 未定 |
| f4.f1.f3 | msg | — | 未定 |
| f4.f1.f3.f1 | string | '58f2314c1902407eb6eeecdf10a91b49' ｜ '6c653651d234b73b53c629c7cc35ac85' ｜ '875c4d31cdbbf… | 未定 |
| f4.f1.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540308' ｜ 'https://ugc-upload.mih… | 未定 |
| f4.f1.f4 | varint | 89…1514889 | 未定 |
| f4.f1.f5 | varint | 5604…10000 | 未定 |
| f4.f1.f6 | string | '20007' ｜ '20001' ｜ '20017'… | 未定 |
| f4.f1.f7 | varint | 1…2 | 未定 |
| f4.f1.f10 | string | '战斗操作：
①射击：长按普攻（可切换成战绩瞄准+鼠标射击模式）。
②手雷/技能：战技捏雷，普攻丢出，其他技能点按即可。
' ｜ 'Tips：木桩血量百分比、实时抗性等功能，请… | 未定 |
| f4.f1.f11 | varint | 36…1656 | 未定 |
| f4.f1.f13 | string | '《猛弓》为第三人称死斗占点玩法。
第一准备阶段，选择好职业与出门装，然后设计准备标靶准备即可。
第二阶战斗阶段，会随时间' ｜ '欢迎来到「轰鸣木桩」:你的专属战斗数据实验室… | 未定 |
| f4.f1.f14 | varint | 1 | 未定 |
| f4.f1.f15 | string（×3） | '80001' ｜ '80002' ｜ '80003' | 未定 |
| f4.f1.f16 | varint | 1…2 | 未定 |
| f4.f1.f19 | varint | 3261…10000 | 未定 |
| f4.f1.f20 | varint | 1 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/static/levels/tiny_info?raw_body=CP2s%2fZYaEgdjbl9nZjAxGgV6aC1jb）</summary>

```
f2 = 'success'
f3 = 'Global,0'
f4 = <msg 2911B>
  f1 = <msg 2908B>
    f1 = 7027512957
    f2 = '元素战争：猛弓'
    f3 = <msg 227B>
      f1 = '58f2314c1902407eb6eeecdf10a91b49'
      f2 = 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/54030801005094/20260108/fc49cd21-284'
    f4 = 682
    f5 = 6806
    f6 = '20007'
    f7 = 2
    f10 = '战斗操作：
①射击：长按普攻（可切换成战绩瞄准+鼠标射击模式）。
②手雷/技能：战技捏雷，普攻丢出，其他技能点按即可。
③刺刀：近战技能，倍率较高的物理伤害。
④换弹：填充消耗的子'
    f11 = 419
    f13 = '《猛弓》为第三人称死斗占点玩法。
第一准备阶段，选择好职业与出门装，然后设计准备标靶准备即可。
第二阶战斗阶段，会随时间依次随机开启四座地脉镇石，并向四周释放元素，进入元素领域即可'
    f14 = 1
    f15 = '80001'（数组 ×3）
    f15 = '80002'（数组 ×3）
    f15 = '80003'（数组 ×3）
    f16 = 2
    f19 = 6667
```

</details>

**产品含义**：未定（待人工批注）

## levels/trend/user_friend_trend

**请求**（12 次，req≤20B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | varint | 24356922817…28651890113 | 未定 |
| f2 | string | 'zh-cn' | 未定 |
| f4 | varint | 1…3 | 未定 |
| f5 | varint | 10 | 未定 |
| f7 | string | '1' ｜ '2' ｜ '3' | 未定 |

**响应**（resp≤1210B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | '1' ｜ '2' ｜ '3' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | varint | 24356922817…28651890113 | 未定 |
| f4.f2 | msg（×6） | — | 未定 |
| f4.f2.f1 | string | '2026-09-28' ｜ '2026-09-27' ｜ '2026-09-26'… | 未定 |
| f4.f2.f2 | msg（×3） | — | 未定 |
| f4.f2.f2.f1 | msg | — | 未定 |
| f4.f2.f2.f1.f1 | varint | 187271049…292031017 | 未定 |
| f4.f2.f2.f2 | varint | 3…5 | 未定 |
| f4.f2.f2.f5 | msg | — | 未定 |
| f4.f2.f2.f5.f1 | varint | 3…5 | 未定 |
| f4.f2.f2.f5.f7 | varint | 1 | 未定 |
| f4.f2.f2.f5.f11 | varint | 1 | 未定 |
| f4.f2.f2.f6 | msg | — | 未定 |
| f4.f2.f2.f6.f1 | varint | 1 | 未定 |
| f4.f2.f2.f6.f4 | msg | — | 未定 |
| f4.f2.f2.f6.f4.f1 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' | 未定 |
| f4.f2.f2.f6.f4.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' | 未定 |
| f4.f2.f2.f7 | varint | 1 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/trend/user_friend_trend）</summary>

```
f2 = 'success'
f3 = '1'
f4 = <msg 115B>
  f1 = 24356922817
  f2 = <msg 26B>（数组 ×3）
    f1 = '2026-09-28'
    f2 = <msg 12B>
      f1 = <msg 6B>
        f1 = 277195128
      f2 = 5
      f7 = 1
  f2 = <msg 52B>（数组 ×3）
  f2 = <msg 25B>（数组 ×3）
```

</details>

**产品含义**：未定（待人工批注）

## level_rec/search_config

**请求**（3 次，req≤64B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f2 | string | 'c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460' | 未定 |
| f3 | varint | 4 | 未定 |

**响应**（resp≤1116B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×8） | — | 未定 |
| f4.f1.f1 | varint | 2…10 | 未定 |
| f4.f1.f2 | msg（×26） | — | 未定 |
| f4.f1.f2.f1 | varint | 20001…100002 | 未定 |
| f4.f1.f2.f2 | string | '键盘鼠标' ｜ '触屏' ｜ '手柄'… | 未定 |
| f4.f1.f3 | string | '支持控制设备' ｜ '奇域模式' ｜ '特殊体验'… | 未定 |
| f4.f2 | varint | 30 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/level_rec/search_config）</summary>

```
f2 = 'success'
f4 = <msg 1104B>
  f1 = <msg 70B>（数组 ×8）
    f1 = 8
    f2 = <msg 18B>（数组 ×3）
      f1 = 80001
      f2 = '键盘鼠标'
    f2 = <msg 12B>（数组 ×3）
    f2 = <msg 12B>（数组 ×3）
    f3 = '支持控制设备'
  f1 = <msg 56B>（数组 ×8）
  f1 = <msg 34B>（数组 ×8）
  f1 = <msg 485B>（数组 ×8）
  f1 = <msg 183B>（数组 ×8）
  f1 = <msg 52B>（数组 ×8）
  f1 = <msg 94B>（数组 ×8）
  f1 = <msg 110B>（数组 ×8）
  f2 = 30
```

</details>

**产品含义**：未定（待人工批注）

## levels/collection/user_latest_play_trend_info

**请求**（4 次，req≤49B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f3 | string | 'RequestLevelLibraryPage/1790603052153_2' ｜ 'RequestLevelLibraryPage/1790603602483_40' ｜… | 未定 |

**响应**（resp≤612B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f1 | varint | 18446744073708551183 | 未定 |
| f2 | string | '登录失效，请重新打开页面' ｜ 'success' | 未定 |
| f3 | string | 'RequestLevelLibraryPage/1790603052153_2' ｜ 'RequestLevelLibraryPage/1790603602483_40' ｜… | 未定 |
| f5 | string | 'UGC_ERROR_UGC_TOKEN_INVALID' | 未定 |
| f6 | msg | — | 未定 |
| f6.f1 | msg | — | 未定 |
| f6.f1.f1 | varint | 1 | 未定 |
| f6.f1.f2 | msg | — | 未定 |
| f6.f1.f2.f1 | varint | 32797865395 | 未定 |
| f6.f1.f2.f2 | string | '元素战争：起源II' | 未定 |
| f6.f1.f2.f3 | msg | — | 未定 |
| f6.f1.f2.f3.f1 | string | 'c80d2252146f819a8d608c231495617c' | 未定 |
| f6.f1.f2.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540308' | 未定 |
| f6.f1.f3 | msg | — | 未定 |
| f6.f1.f3.f1 | varint | 3 | 未定 |
| f6.f1.f4 | varint | 1785070396 | 未定 |
| f6.f2 | msg | — | 未定 |
| f6.f2.f1 | varint | 1 | 未定 |
| f6.f2.f2 | msg | — | 未定 |
| f6.f2.f2.f1 | varint | 24204893600 | 未定 |
| f6.f2.f2.f2 | string | '枪神对决' | 未定 |
| f6.f2.f2.f3 | msg | — | 未定 |
| f6.f2.f2.f3.f1 | string | 'cb0d5826a7e85090e5b973141a559218' | 未定 |
| f6.f2.f2.f3.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' | 未定 |
| f6.f2.f3 | msg | — | 未定 |
| f6.f2.f3.f1 | varint | 389 | 未定 |
| f6.f2.f3.f2 | varint | 2 | 未定 |
| f6.f2.f4 | varint | 1784465606 | 未定 |
| f6.f2.f5 | msg | — | 未定 |
| f6.f2.f5.f1 | varint | 2 | 未定 |
| f6.f2.f5.f2 | varint | 3 | 未定 |
| f6.f2.f5.f3 | varint | 98 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/collection/user_latest_play_trend_info）</summary>

```
f1 = 18446744073708551183
f2 = '登录失效，请重新打开页面'
f3 = 'RequestLevelLibraryPage/1790603052153_2'
f5 = 'UGC_ERROR_UGC_TOKEN_INVALID'
```

</details>

**产品含义**：未定（待人工批注）

## levels/friend_rate

**请求**（9 次，req≤26B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | varint | 24356922817…28651890113 | 未定 |
| f2 | string | 'zh-cn' | 未定 |
| f4 | string | '24356922817' ｜ '28651890113' ｜ '28498621183' | 未定 |

**响应**（resp≤58B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | '24356922817' ｜ '28651890113' ｜ '28498621183' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×3） | — | 未定 |
| f4.f1.f1 | msg | — | 未定 |
| f4.f1.f1.f1 | varint | 187271049…282381192 | 未定 |
| f4.f1.f2 | varint | 1 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/friend_rate）</summary>

```
f2 = 'success'
f3 = '24356922817'
f4 = <msg 11B>
  f1 = <msg 9B>
    f1 = <msg 5B>
      f1 = 266832553
    f2 = 1
```

</details>

**产品含义**：未定（待人工批注）

## level_rec/lib_level_list

**请求**（10 次，req≤77B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f2 | string | 'c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460' | 未定 |
| f3 | varint | 4 | 未定 |
| f4 | string | '5001' | 未定 |
| f6 | varint | 5001 | 未定 |
| f7 | varint | 1 | 未定 |
| f9 | varint | 1 | 未定 |

**响应**（resp≤19B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | msg | — | 未定 |
| f3.f2 | varint | 1 | 未定 |
| f4 | string | '5001' | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/level_rec/lib_level_list）</summary>

```
f2 = 'success'
f3 = <msg 2B>
  f2 = 1
f4 = '5001'
```

</details>

**产品含义**：未定（待人工批注）

## level_rec/mget_annual26_heat

**请求**（5 次，req≤7B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 5B ffe599956a | 未定 |

**响应**（resp≤19B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | varint | 28498621183 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/level_rec/mget_annual26_heat）</summary>

```
f2 = 'success'
f4 = <msg 8B>
  f1 = <msg 6B>
    f1 = 28498621183
```

</details>

**产品含义**：未定（待人工批注）

## levels/publish_trend/unread_count

**请求**（3 次，req≤0B）
（空请求体 0B）

**响应**（resp≤11B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | string | '' | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/publish_trend/unread_count）</summary>

```
f2 = 'success'
f4 = ''
```

</details>

**产品含义**：未定（待人工批注）

## levels/achievement/level_achievement_unlock_info

**请求**（2 次，req≤33B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | varint | 24356922817…28498621183 | 未定 |
| f2 | string | 'zh-cn' | 未定 |
| f4 | string | 'Settle_28498621183' ｜ 'Settle_24356922817' | 未定 |

**响应**（resp≤86B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'Settle_28498621183' ｜ 'Settle_24356922817' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×8） | — | 未定 |
| f4.f1.f2 | varint | 1…8 | 未定 |
| f4.f1.f3 | varint | 55…3690 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/achievement/level_achievement_unlock_info）</summary>

```
f2 = 'success'
f3 = 'Settle_28498621183'
f4 = <msg 55B>
  f1 = <msg 5B>（数组 ×8）
    f2 = 1
    f3 = 994
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 5B>（数组 ×8）
  f1 = <msg 4B>（数组 ×8）
```

</details>

**产品含义**：未定（待人工批注）

## levels/collection/tiny_info

**请求**（4 次，req≤30B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | string | 'zh-cn' | 未定 |
| f3 | string | 'Init/1790602045635_0' ｜ 'Init/1790603727106_43' ｜ 'Init/1790603731683_44'… | 未定 |

**响应**（resp≤347B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'Init/1790602045635_0' ｜ 'Init/1790603727106_43' ｜ 'Init/1790603731683_44'… | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg（×20） | — | 未定 |
| f4.f1.f1 | varint | 7257388309…114389957869 | 未定 |
| f4.f1.f2 | varint | 1770737985…1790447406 | 未定 |
| f4.f2 | varint | 1 | 未定 |
| f4.f3 | msg | — | 未定 |
| f4.f3.f1 | varint | 24356922817 | 未定 |
| f4.f3.f2 | string | '琵琶曲' | 未定 |
| f4.f3.f3 | varint | 2 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/collection/tiny_info）</summary>

```
f2 = 'success'
f3 = 'Init/1790602045635_0'
f4 = <msg 312B>
  f1 = <msg 12B>（数组 ×20）
    f1 = 28571202345
    f2 = 1782985244
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f1 = <msg 13B>（数组 ×20）
  f1 = <msg 12B>（数组 ×20）
  f2 = 1
  f3 = <msg 19B>
    f1 = 24356922817
    f2 = '琵琶曲'
    f3 = 2
```

</details>

**产品含义**：未定（待人工批注）

## levels/event_schedule_name

**请求**（4 次，req≤14B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 2B e907 | 未定 |
| f3 | string | '2' | 未定 |
| f4 | string | 'zh-cn' | 未定 |

**响应**（resp≤53B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | '2' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | varint | 1001 | 未定 |
| f4.f1.f2 | string | '千星之约·奇域创作大赛' | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/levels/event_schedule_name）</summary>

```
f2 = 'success'
f3 = '2'
f4 = <msg 39B>
  f1 = <msg 37B>
    f1 = 1001
    f2 = '千星之约·奇域创作大赛'
```

</details>

**产品含义**：未定（待人工批注）

## static/levels/res

**请求**（11 次，req≤0B）
（空请求体 0B）

**响应**（resp≤420B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f3 | string | 'levelPlatinumAchievementImage24356922817' ｜ 'dlcImage28498621183' ｜ 'levelPlatinumAchie… | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | string | '1d57f039f7fcaefe278b46871c645eb9' ｜ '4b9ef83065980195b6f6f61721f63bb8' ｜ '060b81d8cf564… | 未定 |
| f4.f1.f2 | string | 'https://fastcdn.mihoyo.com/static-resource-v2/2025/09/11/bd1' ｜ 'https://fastcdn.mihoyo… | 未定 |
| f4.f5 | msg | — | 未定 |
| f4.f5.f1 | varint | 1 | 未定 |
| f4.f5.f2 | msg | — | 未定 |
| f4.f5.f2.f1 | string | '49acd4cc63ab53db97f4867f265d46d4' | 未定 |
| f4.f5.f2.f2 | string | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540307' | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/static/levels/res?raw_body=CMHLpN5aEgdjbl9nZjAxGAMiKGxldmVsUGxhd）</summary>

```
f2 = 'success'
f3 = 'levelPlatinumAchievementImage24356922817'
f4 = <msg 150B>
  f1 = <msg 147B>
    f1 = '1d57f039f7fcaefe278b46871c645eb9'
    f2 = 'https://fastcdn.mihoyo.com/static-resource-v2/2025/09/11/bd1eefee3fbb725cc516e401cf5022e8_'
```

</details>

**产品含义**：未定（待人工批注）

## levels/info/resource

**请求**（1 次，req≤0B）
（空请求体 0B）

**响应**（resp≤1032B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| data.dlc_resource.audit_data | null | None | 未定 |
| data.dlc_resource.draft_data | null | None | 未定 |
| data.dlc_resource.has_red_point | bool | False | 未定 |
| data.dlc_resource.resource_id | string | '0' | 未定 |
| data.loading_resource.audit_data | null | None | 未定 |
| data.loading_resource.draft_data.resource_draft_id | string | '577720' | 未定 |
| data.loading_resource.has_red_point | bool | False | 未定 |
| data.loading_resource.resource_id | string | '49839' | 未定 |
| data.loading_resource.resource_url[] | array<string> | 'https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/540309' | 未定 |
| data.pay_dlc_resource.audit_data | null | None | 未定 |
| data.pay_dlc_resource.draft_data | null | None | 未定 |
| data.pay_dlc_resource.has_red_point | bool | False | 未定 |
| data.pay_dlc_resource.resource_id | string | '0' | 未定 |
| data.reward_resource.audit_data | null | None | 未定 |
| data.reward_resource.draft_data.imgs[].has_from_client | bool | False | 未定 |
| data.reward_resource.draft_data.imgs[].resource_url | string | '' | 未定 |
| data.reward_resource.draft_data.resource_draft_id | string | '577721' | 未定 |
| data.reward_resource.has_red_point | bool | False | 未定 |
| data.reward_resource.resource_id | string | '0' | 未定 |
| data.reward_resource.resource_url[] | array<string> | 'https://fastcdn.mihoyo.com/static-resource-v2/2025/09/11/bd1' | 未定 |
| data.task_dlc_resource.audit_data | null | None | 未定 |
| data.task_dlc_resource.draft_data | null | None | 未定 |
| data.task_dlc_resource.has_red_point | bool | False | 未定 |
| data.task_dlc_resource.resource_id | string | '0' | 未定 |
| message | string | 'OK' | 未定 |
| retcode | int | 0 | 未定 |

**content-encoding**：br(已解码)（脚本已按解码后字节解析）

<details><summary>样本[0] 响应 JSON（content-encoding: br(已解码) 已解码后解析）</summary>

```json
{"retcode": 0, "message": "OK", "data": {"loading_resource": {"resource_id": "49839", "resource_url": ["https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/54030950538082/20260926/170baaaa-fe37-4458-bebb-e8dcc52323e2.jpg?auth_key=1788616678-558cc6548bb8e1f3-0-712ca0f0ce7d0b3cf1fe877ed137e2ce"], "audit_data": null, "draft_data": {"resource_draft_id": "577720", "imgs": []}, "has_red_point": false}, "reward_resource": {"resource_id": "0", "resource_url": ["https://fastcdn.mihoyo.com/static-resource-v2/2025/09/11/bd1eefee3fbb725cc516e401cf5022e8_75075571141625513.png"], "audit_data": null, "draft_data": {"resource_draft_id": "577721", "imgs": [{"resource_url": "", "has_from_client": false}]}, "has_red_point": false}, "dlc_resource": {"resource_id": "0", "dlc_resource": [], "audit_data": null, "draft_data": null, "has_red_point": false}, "pay_dlc_resource": {"resource_id": "0", "dlc_resource": [], "audit_data": null, "draft_data": null, "has_red_point": false}, "task_dlc_resource": {"resource_id": "0", "dlc_resource": [], "audit_data": null, "draft_data": null, "has_red_point": false}}}
```

</details>

**产品含义**：未定（待人工批注）

## users/subscribe_level/batch

**请求**（16 次，req≤6B）
| 字段 | 类型 | 实测值 | 语义 |
| --- | --- | --- | --- |
| f1 | bytes | 4B c6d4f47c ｜ 84efe933 | 未定 |

**响应**（resp≤20B）
| 字段路径 | 类型 | 实测样例 | 语义 |
| --- | --- | --- | --- |
| f2 | string | 'success' | 未定 |
| f4 | msg | — | 未定 |
| f4.f1 | msg | — | 未定 |
| f4.f1.f1 | varint | 108689284…261958214 | 未定 |
| f4.f1.f2 | varint | 2 | 未定 |

<details><summary>样本[0] 响应字段树（/ugc_gateway/v1/users/subscribe_level/batch）</summary>

```
f2 = 'success'
f4 = <msg 7B>
  f1 = <msg 5B>
    f1 = 261958214
```

</details>

**产品含义**：未定（待人工批注）

## creator/home_info（个人主页 · 复打实验）

**抓包样本**：请求 12B（`f1=108689284`, `f2='zh-cn'`），响应 188B，其中 **`f5=82587`**
（`p6_unpack.json.creator_capture.resp_hex` 末尾 `289b8505` 解码 = 82587，**主代理已独立复算**）。

**复打实验**（8 次调用 / 6 个 uid，凭据链 `stoken → genAuthKey → ugc_token` 实测 rc=0）：

| uid | 昵称 | 抓包 f5 | 复打 f5（两次） | 头像类型 f1 | f6 | 响应 B |
| ---: | --- | ---: | --- | ---: | ---: | ---: |
| 108689284 | 饭团Fine | **82587** | 74569 / 74569 | 900003 | 1 | 188 |
| 261958214 | Oscuro | — | 163 / 163 | 900002 | 1 | 183 |
| 277195128 | 桜さくら猫 | — | None | 900002 | 1 | 188 |
| 212311986 | 照 | — | None | 900002 | 1 | 175 |
| 261614718 | 雷德.米勒 | — | None | 900002 | 1 | 203 |
| 100385061 | 谕 | — | None（响应仅 27B） | 900002 | None | 27 |

**结构**（主代理独立复算，与 `creator_capture` 逐字段一致）：
```
请求: f1=<创作者uid varint>  f2='zh-cn'
响应: f2='success'
      f4: f1=uid  f3=昵称
          f4 = 头像块 { f1=头像类型(900002/900003), f4='<hash>_i_25',
                       f5='<hash>_i_25_thn', f6=1 }
          f5 = 动态数值（optional）
```

**`f5` 语义结论（主代理复算补充）**：

| 判据 | 结论 |
|---|---|
| optional 性 | ✅ **是** —— 6 个 uid 中仅 2 个有值 |
| 短期稳定性 | ✅ 同 uid 两次复打同值 |
| 动态性 | ✅ **是动态值** —— 同一 uid（108689284）抓包 `82587` → 复打 `74569`，**下降 8018** |
| 语义 | ⚠️ **仍未定论**（推测"创作者热度/人气值"，因累计型计数不应下降） |

🔴 **要定论还需**：① 同一 uid 跨天采样看趋势；② 对照游戏内「创作者主页」UI 显示的数字。
   本次**不做臆测**，如实标记未定。

**产品含义**：可查**任意创作者**的主页摘要（uid + 昵称 + 头像 + 一个动态数值）；
   `f5` 为 optional，消费端必须容忍缺失。

