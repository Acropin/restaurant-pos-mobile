package com.example.security

import org.json.JSONObject
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object PayLater {
    const val STEP = 10_000L

    private fun mac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    fun code(secret: String, restaurant: String, table: String, time: Long): String {
        require(secret.matches(Regex("[0-9a-f]{64}")) && restaurant.isNotBlank() && table.isNotBlank())
        val key = secret.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val scoped = mac(key, "pay-later-v1\u0000$restaurant\u0000$table".toByteArray())
        val hash = mac(scoped, ByteBuffer.allocate(8).putLong(time / STEP).array())
        val offset = hash.last().toInt() and 15
        val value = ByteBuffer.wrap(hash, offset, 4).int and Int.MAX_VALUE
        return (value % 100_000_000).toString().padStart(8, '0')
    }

    fun payload(secret: String, restaurant: String, table: String, time: Long): String =
        JSONObject().put("restaurant_id", restaurant).put("table_number", table)
            .put("code", code(secret, restaurant, table, time)).toString()
}
