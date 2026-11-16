package io.allbus.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import io.allbus.ui.screen.home.infospace.RainReminder


// 定义 TopBar 的 UI 组件
@Composable
fun ExpandableAppTopBar(
    modifier: Modifier = Modifier,
    expandedState: Boolean = false,
    titleContent: @Composable() (BoxScope.() -> Unit),
    expandedContent: @Composable() (BoxScope.() -> Unit),
) {
    var expanded by remember { mutableStateOf(expandedState) }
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
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
        ) {
            titleContent()
        }
        AnimatedVisibility(visible = !expanded) {
            Box(
                Modifier.fillMaxWidth()
            ) {
                RainReminder() //TODO 不要硬编码到工具类中
            }
        }
        AnimatedVisibility(visible = expanded) {
            Box(
                Modifier
                    .fillMaxWidth()
            ) {
                expandedContent()

            }
        }
        Icon(
            modifier = modifier
                .clickable {
                expanded = !expanded
            },
            imageVector = if (expanded) {
                Icons.Default.ArrowDropUp
            } else {
                Icons.Default.ArrowDropDown
            },
            contentDescription = null,
            tint = Color.LightGray
        )

    }
}
