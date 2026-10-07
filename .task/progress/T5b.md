# T5b 探针 · CloudBase 云封装（代码层，运行验证 blocked）

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T5b.txt`
- 独占：app/build.gradle.kts(buildConfigField)、data/cloud/**(新)、test(cloud)
- 🔴 云现场 4 验证 blocked：缺 SALT + signup 不可静默注册

## 步骤
- [x] Step1 build.gradle BuildConfig SALT + CloudCredentials(派生/Base32/SaltProvider)
- [ ] Step2 CloudWhiteList + CloudCommands 纯函数
- [ ] Step3 CloudBaseHttp（signin/database，可fake）
- [ ] Step4 CloudBaseGateway（uploadNew/downloadCloudData/disabled）
- [ ] Step5 纯函数单测全绿（37既有不回归）
- [ ] done

## 收工摘要
（待填）
