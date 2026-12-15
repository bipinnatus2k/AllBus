package io.allbus

import android.app.Application
import io.allbus.core.alerting.AlertScheduleCoordinator
import io.allbus.core.alerting.TripScheduleCoordinator
import io.allbus.di.appModule
import io.allbus.di.featureModules
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class AllBusApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@AllBusApplication)
            modules(appModule, featureModules)
        }
        // 提醒调度对账从进程启动即生效(工单 12):Koin single 惰性,不解析就不 start
        get<AlertScheduleCoordinator>()
        // 下车提醒/通勤任务调度对账(工单 02):启动时对账一次,之后规则变化再对账
        get<TripScheduleCoordinator>()
    }
}
