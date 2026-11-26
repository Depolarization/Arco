package com.gimw.arco.probe

/**
 * 本文件是登录SDK线协议的**独立复刻**（中枢侧权威规格 = `com.gimw.arco.sdk.BrokerContract`，
 * 本模块刻意不依赖 :shared）。与契约的任何漂移会在联调时以「unknown method / 未知键」形态
 * 暴露——这是有意的：probe 就是那个「不用同一份代码也能接进来」的独立符合性验证者。
 */
object Protocol {
    const val PROTOCOL_VERSION = "1"

    // authority 是正式包的字面量（com.gimw.arco.broker）；probe 只对接正式包中枢。
    const val AUTHORITY = "content://com.gimw.arco.broker"

    const val PERMISSION = "com.gimw.arco.permission.BROKER_ACCESS"
    const val BROKER_PACKAGE = "com.gimw.arco"
    const val CONSENT_ACTIVITY = "com.gimw.arco.ui.broker.BrokerConsentActivity"

    const val METHOD_PING = "ping"
    const val METHOD_LIST_ACCOUNTS = "listAccounts"
    const val METHOD_AUTHORIZE = "authorize"
    const val METHOD_EXCHANGE = "exchange"
    const val METHOD_ACQUIRE = "acquire"
    const val METHOD_REVOKE = "revoke"

    const val KEY_VERSION = "v"
    const val KEY_NONCE = "nonce"
    const val KEY_SCOPES = "scopes"
    const val KEY_UID = "uid"
    const val KEY_CODE = "code"
    const val KEY_OK = "ok"
    const val KEY_ERR = "err"
    const val KEY_MSG = "msg"
    const val KEY_REQUEST_ID = "request_id"
    const val KEY_NEEDS_CONSENT = "needs_consent"
    const val KEY_ACCOUNTS = "accounts"
    const val KEY_ACCOUNTS_COMPLETE = "accounts_complete"
    const val KEY_SCOPE = "scope"
    const val KEY_TOKEN_KIND = "token_kind"
    const val KEY_TOKEN = "token"
    const val KEY_REGION = "region"
    const val KEY_DEVICE_ID = "device_id"
    const val KEY_ACCOUNT_ID = "account_id"
    const val KEY_EXPIRES_AT_MS = "expires_at_ms"
    const val KEY_ISSUED_AT_MS = "issued_at_ms"
    const val KEY_GRANT_ID = "grant_id"
}

