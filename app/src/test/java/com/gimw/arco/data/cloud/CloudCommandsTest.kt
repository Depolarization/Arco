package com.gimw.arco.data.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** §三 CloudCommands：命令外壳形状 + int64 的 EJSON 编码 + 读侧容错。纯函数，零网络。 */
class CloudCommandsTest {

    private val filter = buildJsonObject { put("cloudUid", "u1"); put("gameUid", "261958214") }

    @Test
    fun find_shape() {
        val cmd = CloudCommands.find(
            collection = "arco_matches",
            filter = filter,
            sort = buildJsonObject { put("playAt", CloudCommands.SORT_ASC) },
            limit = 100,
            offset = 200,
        )
        assertEquals("arco_matches", cmd["find"]?.jsonPrimitive?.content)
        assertEquals("261958214", (cmd["filter"] as JsonObject)["gameUid"]?.jsonPrimitive?.content)
        assertEquals("1", (cmd["sort"] as JsonObject)["playAt"]?.jsonPrimitive?.content)
        assertEquals("100", cmd["limit"]?.jsonPrimitive?.content)
        assertEquals("200", cmd["offset"]?.jsonPrimitive?.content)
    }

    @Test
    fun find_omitsAbsentOptionalFields() {
        val cmd = CloudCommands.find("arco_seasons", filter)
        assertEquals(setOf("find", "filter"), cmd.keys)
    }

    @Test
    fun insert_shape() {
        val docs = listOf(buildJsonObject { put("a", 1) }, buildJsonObject { put("b", "x") })
        val cmd = CloudCommands.insert("arco_level_stats", docs)
        assertEquals("arco_level_stats", cmd["insert"]?.jsonPrimitive?.content)
        assertEquals(2, (cmd["documents"] as JsonArray).size)
        assertEquals("x", cmd["documents"]!!.jsonArray[1].jsonObject["b"]?.jsonPrimitive?.content)
    }

    @Test
    fun upsert_wrapsSetAndFlagsUpsert() {
        val cmd = CloudCommands.upsert(
            "arco_matches",
            filter,
            update = buildJsonObject { put("kill", 5) },
        )
        assertEquals("arco_matches", cmd["update"]?.jsonPrimitive?.content)
        val entry = cmd["updates"]!!.jsonArray[0].jsonObject
        assertEquals("261958214", entry["q"]!!.jsonObject["gameUid"]?.jsonPrimitive?.content)
        assertEquals("5", entry["u"]!!.jsonObject["\$set"]!!.jsonObject["kill"]?.jsonPrimitive?.content)
        assertEquals("true", entry["upsert"]?.jsonPrimitive?.content)
    }

    @Test
    fun upsert_replace_doesNotWrapSet() {
        val cmd = CloudCommands.upsert(
            "arco_matches", filter,
            update = buildJsonObject { put("kill", 5) },
            replace = true,
        )
        val entry = cmd["updates"]!!.jsonArray[0].jsonObject
        assertNull(entry["u"]!!.jsonObject["\$set"])
        assertEquals("5", entry["u"]!!.jsonObject["kill"]?.jsonPrimitive?.content)
    }

    @Test
    fun body_wrapsCommandsArray() {
        val body = CloudCommands.body(listOf(CloudCommands.find("arco_matches", filter)))
        assertEquals(1, body["commands"]!!.jsonArray.size)
    }

    @Test
    fun longField_isEjson_andReadLongRoundTripsBothForms() {
        val doc = with(CloudCommands) { buildJsonObject { longField("playAt", 1_730_000_123L) } }
        assertEquals("1730000123", (doc["playAt"] as JsonObject)["\$numberLong"]?.jsonPrimitive?.content)
        assertEquals(1_730_000_123L, CloudCommands.readLong(doc["playAt"]))

        // 读侧容错：普通数字、数字字符串都能解回同一个 long
        val plain = Json.parseToJsonElement("""{"playAt":1730000123}""") as JsonObject
        assertEquals(1_730_000_123L, CloudCommands.readLong(plain["playAt"]))
        val quoted = Json.parseToJsonElement("""{"playAt":"1730000123"}""") as JsonObject
        assertEquals(1_730_000_123L, CloudCommands.readLong(quoted["playAt"]))
    }

    @Test
    fun readLong_readString_nullIsUnknown_notGuessed() {
        assertNull(CloudCommands.readLong(null))
        val doc = Json.parseToJsonElement("""{"a":null,"b":"abc","c":{"d":1}}""") as JsonObject
        assertNull(CloudCommands.readLong(doc["a"]))
        assertNull(CloudCommands.readLong(doc["b"]))     // 认不出数字 ⇒ null，不猜
        assertNull(CloudCommands.readString(doc["c"]))   // 对象不是标量
        assertEquals("abc", CloudCommands.readString(doc["b"]))
        assertNull(CloudCommands.readString(doc["a"]))
        assertEquals(5, CloudCommands.readInt(Json.parseToJsonElement(""""5"""")))
    }
}
