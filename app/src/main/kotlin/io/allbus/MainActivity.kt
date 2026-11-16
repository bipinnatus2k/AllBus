package io.allbus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.navigation.AllBusNavHost

/** 新架构组合根(docs/architecture.md §2)。旧 io.allbus.ui.MainActivity 于 P9 删除。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AllBusTheme {
                AllBusNavHost()
            }
        }
    }
}
