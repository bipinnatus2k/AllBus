package io.tennkyoku.dev

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 定义 TopBar 的 UI 组件
@Composable
fun ExpandableAppBar() {
    var expanded by remember { mutableStateOf(false) }
    val appBarHeight = 56.dp

    Column(
        Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    if (dragAmount.y > 0 && !expanded) {
                        // 下滑展开
                        expanded = true
                    } else if (dragAmount.y < 0 && expanded) {
                        // 上滑缩回
                        expanded = false
                    }
                    change.consume()
                }
            }
    ) {
        Box(
            modifier = Modifier
                .height(appBarHeight)
                .fillMaxWidth()
        ) {
            Text(
                text = "App Bar",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(370.dp)

            ) {
                Text(
                    text = "Content",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
fun TestAppTopBar(){
    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize()
        ) {
            Scaffold(
                modifier = Modifier,
                topBar = {
                    ExpandableAppBar()
                }
            ) {
                Column(
                    modifier = Modifier
                        .padding(paddingValues = it)
                ) {
                    repeat(10) { index ->
                        Text(
                            text = "Item $index",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp, horizontal = 24.dp)
                        )
                    }
                }
            }
        }
    }


}