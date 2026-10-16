# Arco Windows 移植 · 工作量估算不一致性 · 根因说明与更正

> 2026-10-16 20:4x ｜ 起因：用户指出「此前承诺迁移到 Windows 端代码量较少，现又说需大幅重写」，
> 要求汇报不一致性的原因。本文以**工程文档实证 + 实测数字**作答，不做辩解式表述。

---

## 一、先把「当初到底写了什么」的原话摆出来

我没能从对话历史里调取原话（`conversation_search` 被本机安全策略禁用），故以**工程内权威文档**为准。

### 1. spec.md 里的**过度乐观表述**（这是「代码量少」印象的主要来源）

`.trae/specs/windows-port/spec.md` §版本选型依据：

> CMP 1.8.2 要求 Kotlin ≥2.1.0，配套 Material3 1.3.2 / Lifecycle 2.9.0 / Navigation 2.9.0-beta03，
> **与现有 compose-bom 同代，UI 零迁移**；CMP 1.11+ 需 Kotlin 2.3.10，本期不升级 Kotlin。

### 2. 同一份 tasks.md 里**其实写了要改 ViewModel**（与上面那句自相矛盾）

`.trae/specs/windows-port/tasks.md` Task 5：

> ViewModel 改 org.jetbrains.androidx.lifecycle 2.9 的 ViewModel/viewModelScope；
> **GateViewModel 去 AndroidViewModel/Application**，经 PlatformEnv 与各 actual 接线（共享 ServiceLocator）。

### 3. 桌面端「新开发」清单**一直都在**（Task 7），但**从未被量化**

`.trae/specs/windows-port/tasks.md` Task 7：

> desktop actual：**DPAPI CredentialStore（JNA jna-platform，Crypt32/Crypt32Util，密文存 ~/.arco）**、
> device_id 文件、Room 文件 builder（sqlite-bundled）、DataStore 文件路径、**openUrl（java.awt Desktop）**、
> toast（窗口内提示）、**ZXing 二维码 actual**、**30 分钟协程定时同步**、**导出/导入文件对话框（AWT FileDialog）**。

### 4. 平台耦合面只做了「**文件计数**」，没做「**能力计数**」

> ### 平台耦合面（2026-10-16 实测：137 个 main 文件中 **80 个** import android.*/androidx.*）

---

## 二、实测：现在的真实规模（不是估算）

### 已完成的部分 —— 确实**是迁移**（这部分没错）

| 项 | 实测 |
|---|---|
| 已迁入 `jvmSharedMain` | **103 个 .kt** |
| 平台 actual（`androidMain`） | **15 个 .kt** |
| `desktopMain` | 10 个（**多为占位**） |
| `:app` 剩余 | **33 个 .kt**（含不移植清单：detail 3 + MyHeatCard 1 + gateway 3 client + transfer 3 ≈ 10） |
| 单测 | **357 全绿守恒**（从 356 起，逐单守恒校验） |

⇒ **domain 15 文件 + data ~60 文件 + 资源 209 文案/17 图 + theme/components 11 文件** 都是「搬位置 + 改引用」，
**业务逻辑零改写**。这部分「代码量较少」的判断**是成立的**。

### 尚未做的部分 —— 有一块**此前没被量化**

| # | 项 | 实测规模 | 性质 |
|---|---|---|---|
| 1 | `AndroidViewModel` 去 Android 化 | **剩 4 个**（AppGate / LoginViewModel / SeasonViewModel；第 4 个 StageDetailViewModel 属不移植清单） | **重构**（非搬迁） |
| 2 | `LocalContext` 收敛 | **剩 7 个文件** | **重构** |
| 3 | androidMain 工厂签名容错化（`Context`→`Any?`） | **7 个工厂** | **重构** |
| 4 | desktop 未实装占位 | **7 处**：DPAPI 凭据 / PeerRepository / SyncOrchestrator / PlatformEnv(openUrl·toast·version) / ArcoAvatar(Coil) / ArcoLog / ArcoDatabase 路径 | **新开发** |
| 5 | `:desktop` 壳（Window + NavigationRail + 定时同步 + 文件对话框 + ZXing） | 约 **400–600 行新码** | **新开发** |
| 6 | `:app` 壳重组（ArcoApp/MainActivity 收薄） | 约 **150 行改动** | 重构 |
| 7 | `data/transfer` 收口（SAF→桌面文件对话框） | 3 文件 | 搬迁 + 适配 |

**新开发合计约 1000–1300 行**（平台适配器 + 桌面壳），**重构改动约 400–500 行**。
**业务逻辑零重写。**

---

## 三、根因（5 条，前 4 条是文档的，第 5 条是我的）

1. 🔴 **文档内部自相矛盾**：spec 说「**UI 零迁移**」，同一份 tasks.md 却说「ViewModel 去 AndroidViewModel」。
   读到前者就得到「不用改 UI」，读到后者才知道要改。**两份表述没有对齐，也没有哪一方被标记为「已推翻」。**
2. 🔴 **「UI 零迁移」是表述越界**：那句话的**本意**是「CMP 与 compose-bom 版本同代 ⇒ **不会因版本不兼容而被迫改 UI 代码**」。
   但它被写成了笼统结论「UI 零迁移」，读起来等于「UI 代码不用动」。**把「版本兼容性结论」写成了「工作量结论」。**
   （W5a 实测证明版本兼容性结论**是对的**——CMP 1.8.2 × bom 2025.09 零冲突；**错的只是它被当成了工作量承诺**。）
3. 🔴 **抽样不足**：Task 5 只点了 **1 个** `GateViewModel` 要改，实测有 **3 个**要改（且名字也不准，是 `AppGate` 不是 `GateViewModel`）。
   **看了一个样本就下了「就这一个」的结论**，没有全量 grep。
4. 🔴 **用错了工作量的代理指标**：平台耦合面统计的是「**多少文件 import android.**」（80 个），
   但真正的成本驱动是「**多少个不同的平台能力**要各造一套桌面实现」——
   Keystore→DPAPI、SAF→FileDialog、Coil→桌面图片栈、WorkManager→协程定时器、Application→PlatformEnv、MediaStore→不提供。
   **用文件数当代理，会系统性低估**（一个文件里可能含 3 个能力，也可能 10 个文件共用一个能力）。
5. 🔴 **我的责任**：我在派 W1 之前读过 spec/tasks（**Task 7 的 DPAPI/FileDialog 清单就在眼前**），
   却**没有把「新开发部分」单独拎出来向用户预警**，而是沿用了文档的「迁移」框架汇报。
   **该做而没做的是「把 Task 7 量化并前置告知」，而不是「不知道」。**

> 另：我**上一轮又反向说错了一次**——把剩余工作称为「**大幅重写**」。按实测，**业务逻辑零重写**，
> 剩余是「平台适配器（~7 处小件）+ 桌面壳（新写）+ 一处 ViewModel/Context 重构」。
> **两个方向的偏差（先低估、后高估）都是我的表述问题。**

---

## 四、更正后的口径（自本轮起强制使用）

### 4.1 汇报必须三分账，禁止笼统说「移植」

| 账目 | 含义 | 当前状态 |
|---|---|---|
| **搬迁** | 文件挪位置、改引用、包名不变 | domain/data/资源/theme+components **已完成** |
| **重构** | 必须改代码结构才能跨平台（ViewModel 基类、LocalContext、工厂签名） | **进行中**（W5b 正在做 home/rank/records） |
| **新开发** | 平台侧本来不存在的实现（DPAPI/FileDialog/Coil/定时器/壳） | **未开始**（W7） |

### 4.2 估算纪律（新增，写入工程记忆）

- 🔴 **禁止用「文件数」当工作量代理**。工作量 = **平台能力数 × 每能力的实现成本**。
- 🔴 **抽样结论必须标注样本量**；「只有 N 个」这类否定性结论**必须全量 grep 举证**（与工程既有「否定性结论举证责任更高」纪律一致）。
- 🔴 **兼容性结论 ≠ 工作量结论**，两者不得混写在一句话里。
- 🔴 估算必须**分「搬迁/重构/新开发」三档**给出，不得给单一总量。

### 4.3 文档更正（本次已做/待做）

- [ ] spec §版本选型依据：把「UI 零迁移」改为
      「**UI 不因版本冲突而改**；但需 **3 个 ViewModel 去 AndroidViewModel** + **7 处 LocalContext 收敛** + **7 个工厂签名容错化**」。
- [ ] spec/tasks 新增「**新开发量清单**」一节，把 Task 7 的 7 处占位量化（含每项预估行数）。
- [ ] 在 spec 修订记录里留痕：**「UI 零迁移」为越界表述，2026-10-16 作废**。

---

## 五、给用户的决策点

按更正后的口径，剩余工作 = **重构（约 400–500 行改动）+ 新开发（约 1000–1300 行）**，**业务逻辑零重写**。
量级上不是「少量」，但也远不是「大幅重写」——大致是**平台适配层从零写一遍**。

请你选：

- **A. 继续自主推进到 W9**（我按「搬迁/重构/新开发」三分账逐单推进，每单留痕；W7 新开发部分我会先出**设计草案**再实现）。
- **B. 先只做「重构」部分**（W5b/W5c/W5d + W6），把 UI 全部收敛到 shared、Android 端多模块化跑通；
  **W7 新开发暂缓**，等你验收后再决定。
- **C. 先停下**，我把 W1–W5a 的完整证据链与剩余设计草案整理成一份可评审文档，你审完再定。

> 无论选哪个，**上面 §4 的四条估算纪律都会立即生效**，且我会把这份文档入库留痕。
