package io.lunascope.bus.util

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object EncryptUtil {
    fun hmacSHA256Encrypt(key: String?, str2: String): String {
        if (key == null || "" == key) {
            return ""
        }
        val bytes = key.toByteArray()
        val bytes2 = str2.toByteArray()
        return try {
            val instance = Mac.getInstance("HmacSHA256")
            instance.init(SecretKeySpec(bytes, "HmacSHA256"))
            val doFinal = instance.doFinal(bytes2)
            val sb = StringBuilder()
            for (b in doFinal) {
                var hexString = Integer.toHexString(b.toInt() and 255)
                if (hexString.length == 1) {
                    hexString = "0$hexString"
                }
                sb.append(hexString)
            }
            sb.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            //            return null;
            ""
        }
    }
}