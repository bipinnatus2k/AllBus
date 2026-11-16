package io.allbus

import android.app.Application
import io.allbus.di.appModule
import io.allbus.di.featureModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class AllBusApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@AllBusApplication)
            modules(appModule, featureModules)
        }
    }
}
