# T1-keystore 探针 · release 签名（规格 §12.6）

- 状态：✅ done
- 生成时间：2026-10-07（本机时钟；在 assembleDebug 首次通过后立即生成）

## 证书信息
- keystore：arco_release.keystore（仓库根，已 gitignore，不入库）
- storetype：PKCS12；alias：arco_key（环境变量 ARCO_KEY_ALIAS 缺省值）
- keyalg：RSA 2048；validity：10000 天；dname：CN=Arco；签名算法：SHA384withRSA
- 口令：48 位十六进制强随机（CSPRNG 24 字节），store/key 同口令

## 指纹
- SHA-1：13:CD:B2:BA:00:5C:2B:D4:CA:8A:3D:06:95:14:4C:6D:7F:4F:D1:DF
- SHA-256：2A:7A:0B:6E:4F:59:B5:06:5D:8F:DC:4E:E3:91:E0:A1:7A:1B:26:F3:4D:01:A8:52:71:42:EF:AA:5E:0A:9D:80

## 环境变量（setx 用户级；只对新进程生效，构建终端须重启）
- ARCO_STORE_PASSWORD（48 hex）
- ARCO_KEY_PASSWORD（48 hex，同 store）
- ARCO_KEY_ALIAS = arco_key

## 备份（SHA-256 已逐枚比对一致）
- 仓库根：arco_release.keystore.bak-20261007（已 gitignore）
- 工程外：C:\Users\oscur\.arco-backup\arco_release.keystore.bak-20261007

## 备注
- 口令未写入任何入库文件，未打印进日志；后续 assembleRelease 在新终端中校验。
