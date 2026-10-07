# T2b 探针

状态：done

完成时间：2026-10-07

## 改动文件（7 个，共 3167 行）

| 文件 | 行数 | 改动点 |
|---|---|---|
| AuthHttp.kt | 410 | 包名 + USER_AGENT GIMW→Arco |
| AuthModels.kt | 283 | 仅包名 |
| DeviceIdProvider.kt | 76 | 包名 + PREFS_NAME gimw→arco |
| DsSigner.kt | 74 | 仅包名 |
| CredentialStore.kt | 443 | 包名 + KEY_ALIAS_PREFIX gimw→arco + PREFS_NAME gimw→arco |
| QrLoginSession.kt | 496 | 包名 + QR_LOG_TAG GimwQr→ArcoQr |
| AuthManager.kt | 1385 | 包名 + TAG GimwAuth→ArcoAuth |

## 提交记录

- 413a8d4 M1: T2b 移植 auth 包前 4 文件
- dcc7f54 M1: T2b 移植 CredentialStore + QrLoginSession
- fe57238 M1: T2b 移植 AuthManager

## 自检结果

① 7 文件齐备，package 均为 com.gimw.arco.data.auth ✅
② grep -ri "gimw" 排除 package 行后 0 命中 ✅
③ 令牌链 URL 逐项核对：getLTokenBySToken ✅ getUserGameRolesByCookie?game_biz=hk4e_cn ✅ genAuthKey(auth_appid=ugc_login) ✅ ugc_login/v1/client/ugc_token ✅
④ CredentialStore：AES/GCM/NoPadding ✅ accountKeyFor ✅ active_account ✅ 多账号 savedAccountKeys ✅
⑤ QrLoginSession 四态：Succeeded ✅ Failed ✅ Expired ✅ Cancelled ✅

## 官服确认

- DEFAULT_REGION = cn_gf01 ✅
- GAME_BIZ = hk4e_cn ✅
- APP_ID = bll8iq97cem8 ✅
- 无渠道服/B服分支需删除（代码中渠道服仅作为角色发现的可能结果被保留，无独立分支逻辑）

## 编译风险

无已知外部依赖问题。所有 import 均为 Kotlin 标准库 / kotlinx / okhttp / Android SDK，与 Arco 工程既有依赖一致。
