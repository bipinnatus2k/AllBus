package io.allbus

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context

class AllBusApplication : Application() {

    companion object {

        @SuppressLint("StaticFieldLeak")
        lateinit var appContext: Context
    }

//    override fun attachBaseContext(base: Context?) {
//        super.attachBaseContext(base)
//        Reflection.unseal(base)
//    }
    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
//        ObjectBox.init(appContext)
    }

}