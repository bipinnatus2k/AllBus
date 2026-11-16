package io.allbus.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.compose.rememberNavController
import io.allbus.ui.navigation.AnimatedAppNavGraph
import io.allbus.ui.theme.AllBusAndroidTheme

@Composable
fun MainApp(finishActivity: () -> Unit) {
    AllBusAndroidTheme {
//        val tabs = remember { Tabs.entries.toTypedArray() }
        val navController = rememberNavController()


        AnimatedAppNavGraph(
            finishActivity = finishActivity,
            navController = navController,
//                modifier = Modifier.padding(paddingValues = innerPaddingModifier)
        )


    }

}

@Preview
@Composable
fun TestHome() {
    MainApp { }
}



