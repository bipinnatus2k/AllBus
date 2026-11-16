package io.allbus.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun SplitLayoutScaffold(
    modifier: Modifier = Modifier,
    topContent: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
//            .background(92.n1 withNight 0.n1)
            .statusBarsPadding()
    ) {
        Box(
            modifier = modifier
        ) {
            topContent()
        }
        Box(
            modifier = modifier
                .fillMaxSize()
//                .shadow(
//                    elevation = 24.dp,
//                    shape = SmoothRoundedCornerShape(32.dp, 32.dp, 0.dp, 0.dp),
//                    ambientColor = 70.n1 withNight 30.n1,
//                    spotColor = 80.n1 withNight 20.n1
//                )
//                .background(95.n2 withNight 10.n1)
        ) {
            content()
        }
    }
}
