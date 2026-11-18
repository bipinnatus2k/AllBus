package io.allbus.core.component.util

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat

object PackageUtils {

    fun getLongVersionCode(context: Context): Long {
        return PackageInfoCompat.getLongVersionCode(
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_CONFIGURATIONS
            )
        )

    }

    fun getVersionName(context: Context): String? {
        val info = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_CONFIGURATIONS)
        return info.versionName
    }
}