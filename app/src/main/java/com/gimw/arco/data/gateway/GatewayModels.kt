package com.gimw.arco.data.gateway

/** 每次返回都携带的窗口提示文案。 */
const val SERVER_WINDOW_NOTE = "服务端可见窗口约 30 天（实测推断，非官方承诺）；本地只追加保存，服务端窗口外记录不视为已删除"

/** levels/collection/tiny_info 的收藏条目。 */
data class FavoriteEntry(
    val levelId: Long,             // f1
    val collectedAtUnixSec: Long?, // f2
)

/** levels/collection/list 的收藏条目。 */
data class CollectedLevel(
    val levelId: Long,
    val name: String?,              // LevelInfo.f2
    val coverUrl: String?,          // LevelInfo.f3.f2
    val collectedAtUnixSec: Long?,  // 外层 f8
)

/** levels/play_time 单关累计。 */
data class PlayTimeEntry(
    val levelId: Long,
    val name: String?,              // f2
    val coverUrl: String?,          // f3.f2
    val lastPlayAtUnixSec: Long?,   // f4（缺失=从未玩）
    val totalPlaySeconds: Long?,    // f5（全历史累计秒）
    val fetchedAtMs: Long,
)

/** game_records 条目内单个作者自定义 kv（f3 容器内的一项）。 */
data class RawKvEntry(
    val key: String?,   // 条目 f1
    val value: String?, // 条目 f2
)

/** levels/game_records 一局。 */
data class GameRecord(
    val playAtUnixSec: Long?,   // 条目 f1：结算 unix 秒
    val resultRaw: Int?,        // 条目 f2：1胜/2负/3未完成/缺省=完成（缺省→null）
    val kv: List<RawKvEntry>,   // 条目 f3 重复
    /** 每个 f3 条目的完整字段 JSON（含 f3="3" 与任何未知字段）；永不丢字段。 */
    val rawKvJson: String,
)

data class GameRecordPage(
    val levelId: String,
    val page: Int,
    val records: List<GameRecord>,
    val hasMore: Boolean?,   // 字段号未实测：恒 null，禁止写死 false
    val note: String?,
)

/** E6 creator/home_info。 */
data class CreatorHomeInfo(
    val gameUid: Long?,          // 顶层 f1 回显（如有）
    val nickname: String?,       // f4.f3
    val avatarType: Int?,        // f4.f4.f1：900001/900002/900003
    val avatarFullKey: String?,  // f4.f4.f4
    val avatarThumbKey: String?, // f4.f4.f5
)
