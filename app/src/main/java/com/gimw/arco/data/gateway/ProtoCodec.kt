package com.gimw.arco.data.gateway

import java.io.ByteArrayOutputStream

/**
 * 最小 protobuf wire 格式编解码（仅覆盖只读网关接口所需范围）。
 * 支持 wire type 0（varint）、1（fixed64）、2（长度分隔，含 packed varint）、5（fixed32）；
 * 不引入任何第三方 protobuf 运行时依赖。group（3/4）不支持，遇到即视为畸形消息。
 * 异常消息不含原始字节内容。
 */
object ProtoCodec {

    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH_DELIMITED = 2
    const val WIRE_FIXED32 = 5

    private val EMPTY_BYTES = ByteArray(0)

    /** 畸形/不支持的 protobuf 消息。消息一律脱敏，不含原始字节。 */
    class MalformedProtoException(message: String) : Exception(message)

    /** 一个已解析的顶层字段。 */
    class Field(
        val number: Int,
        val wireType: Int,
        val varintValue: Long,
        val fixedValue: Long,
        val bytesValue: ByteArray,
    ) {
        fun stringValue(): String = String(bytesValue, Charsets.UTF_8)

        /** 解出 packed varint（本字段为 wire type 2 且内容是 varint 串）。 */
        fun unpackVarints(): List<Long> = decodeVarints(bytesValue)
    }

    // ------------------------------------------------------------------ encode

    class Writer {
        private val out = ByteArrayOutputStream()

        /** wire type 0：标量 varint 字段。 */
        fun varint(field: Int, value: Long): Writer {
            checkField(field)
            writeRawVarint(tag(field, WIRE_VARINT))
            writeRawVarint(value)
            return this
        }

        /** wire type 2：packed varint 列表字段（多个值打包进一个长度分隔体）。 */
        fun packedVarints(field: Int, values: List<Long>): Writer {
            checkField(field)
            val buf = ByteArrayOutputStream()
            for (v in values) buf.writeRawVarintInto(v)
            writeLengthDelimited(field, buf.toByteArray())
            return this
        }

        /** wire type 2：UTF-8 字符串字段。 */
        fun string(field: Int, value: String): Writer =
            bytes(field, value.toByteArray(Charsets.UTF_8))

        /** wire type 2：字节/嵌套消息字段。 */
        fun bytes(field: Int, value: ByteArray): Writer {
            checkField(field)
            writeLengthDelimited(field, value)
            return this
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun writeLengthDelimited(field: Int, value: ByteArray) {
            writeRawVarint(tag(field, WIRE_LENGTH_DELIMITED))
            writeRawVarint(value.size.toLong())
            out.write(value)
        }

        private fun checkField(field: Int) {
            require(field in 1 until MAX_FIELD_NUMBER) { "非法字段号 $field" }
        }

        private fun writeRawVarint(value: Long) {
            var v = value
            while (true) {
                if (v and -0x80L == 0L) {
                    out.write(v.toInt())
                    return
                }
                out.write((v.toInt() and 0x7F) or 0x80)
                v = v ushr 7
            }
        }

        private fun ByteArrayOutputStream.writeRawVarintInto(value: Long) {
            var v = value
            while (true) {
                if (v and -0x80L == 0L) {
                    this.write(v.toInt())
                    return
                }
                this.write((v.toInt() and 0x7F) or 0x80)
                v = v ushr 7
            }
        }
    }

    // ------------------------------------------------------------------ decode

    /** 解析顶层字段序列；子消息需对 [Field.bytesValue] 再次调用本函数。 */
    fun parse(data: ByteArray): List<Field> {
        val fields = ArrayList<Field>()
        var pos = 0
        while (pos < data.size) {
            val tagResult = readVarint(data, pos)
            pos = tagResult.second
            val tag = tagResult.first
            val wire = (tag and 0x07).toInt()
            val rawNumber = tag ushr 3
            if (rawNumber < 1L || rawNumber >= MAX_FIELD_NUMBER.toLong()) {
                throw MalformedProtoException("非法字段号")
            }
            val number = rawNumber.toInt()
            if (number < 1 || number >= MAX_FIELD_NUMBER) {
                throw MalformedProtoException("非法字段号")
            }
            when (wire) {
                WIRE_VARINT -> {
                    val v = readVarint(data, pos)
                    pos = v.second
                    fields.add(Field(number, wire, v.first, 0L, EMPTY_BYTES))
                }
                WIRE_FIXED64 -> {
                    if (pos + 8 > data.size) throw MalformedProtoException("fixed64 截断")
                    var v = 0L
                    for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
                    pos += 8
                    fields.add(Field(number, wire, 0L, v, EMPTY_BYTES))
                }
                WIRE_LENGTH_DELIMITED -> {
                    val len = readVarint(data, pos)
                    pos = len.second
                    val n = len.first
                    if (n < 0 || pos + n > data.size) throw MalformedProtoException("长度分隔体截断")
                    val nInt = n.toInt()
                    fields.add(Field(number, wire, 0L, 0L, data.copyOfRange(pos, pos + nInt)))
                    pos += nInt
                }
                WIRE_FIXED32 -> {
                    if (pos + 4 > data.size) throw MalformedProtoException("fixed32 截断")
                    var v = 0L
                    for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
                    pos += 4
                    fields.add(Field(number, wire, 0L, v, EMPTY_BYTES))
                }
                else -> throw MalformedProtoException("不支持的 wire type $wire")
            }
        }
        return fields
    }

    /** 解出一个 packed varint 块中的全部值。 */
    fun decodeVarints(bytes: ByteArray): List<Long> {
        val values = ArrayList<Long>()
        var pos = 0
        while (pos < bytes.size) {
            val r = readVarint(bytes, pos)
            values.add(r.first)
            pos = r.second
        }
        return values
    }

    private const val MAX_FIELD_NUMBER = 0x20000000 // 2^29，protobuf 字段号上界（不含保留段细节）

    private fun tag(field: Int, wire: Int): Long = ((field.toLong() shl 3) or wire.toLong())

    private fun readVarint(data: ByteArray, from: Int): Pair<Long, Int> {
        if (from < 0 || from > data.size) throw MalformedProtoException("varint 起始越界")
        var pos = from
        var result = 0L
        var shift = 0
        while (pos < data.size) {
            val b = data[pos].toInt() and 0xFF
            pos++
            if (shift == 63 && (b and 0x7F).toLong() > 1L) {
                throw MalformedProtoException("varint 溢出")
            }
            result = result or ((b.toLong() and 0x7F) shl shift)
            if (b and 0x80 == 0) return Pair(result, pos)
            shift += 7
            if (shift >= 70) throw MalformedProtoException("varint 超长")
        }
        throw MalformedProtoException("varint 截断")
    }
}
