package io.allbus

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.allbus.officalapi.ktor.api.ApiService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("io.allbus", appContext.packageName)
    }

    @Test
    fun getAllRouteBusData() {
        runBlocking {
//            val routeList = BusNetwork.fetchAllRouteData().RouteList
//            Log.d("Test", routeList.toString())
//            println(routeList)
        }

    }

    @Test
    fun getNewsInfo() {
        runBlocking {
           val api = ApiService.instance.getNewInfo(0)
            api.fold(
                onSuccess = {
                    println(it.toString())
                },
                onFailure = {
                    println(it.stackTrace)
                }
            )

        }
    }


}