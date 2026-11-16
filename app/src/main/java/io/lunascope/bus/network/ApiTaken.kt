package io.lunascope.bus.network

import io.lunascope.bus.Constant
import io.lunascope.bus.Constant.Companion.packageName
import io.lunascope.bus.util.EncryptUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


object ApiTaken {

    fun getTakenMap(): HashMap<String, String> {
        val timestamp = getTimeStamp(Date())
        val random = random
        return hashMapOf(
            Pair("TimeStamp", timestamp),
            Pair("Random", random.toString()),
            Pair("SignKey", genSignUp(timestamp, random)),
            Pair("PackageName", packageName)
        )
    }

    private fun getTimeStamp(date: Date): String =
        SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(date)

    private val random: Int = (Math.random() * 900.0 + 100.0).toInt()

    private fun genSignUp(timestamp: String, random: Int): String = EncryptUtil.hmacSHA256Encrypt(
        Constant.appKey, "$timestamp$random"
    )

}
