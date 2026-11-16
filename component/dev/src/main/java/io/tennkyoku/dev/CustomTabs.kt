package io.tennkyoku.dev

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.tennkyoku.compose.material.MaterialTheme

@Composable
fun CustomTabs(
    modifier: Modifier = Modifier,
    tabs: List<String>,
    animationDelay: Int = 300,
    paddingBetweenTextAndIndicatorDp: Int = 12,
    selectedTabColor: Color = Color.White,
    unselectedTabColor: Color = Color.Gray,
    indicatorColor: Color = Color.Red,
    indicatorHeightDp: Int = 4,
    indicatorCornerRadiusDp: Int = 10,
    tabTextStyle: TextStyle = MaterialTheme.typography.body1
) {
    var selectedTabPage by remember { mutableStateOf(0) }

    val tabTextWidths = remember {
        val tabWidthStateList = mutableStateListOf<Dp>()
        repeat(tabs.size) {
            tabWidthStateList.add(0.dp)
        }
        tabWidthStateList
    }
    val density = LocalDensity.current

    TabRow(
        modifier = modifier,
        selectedTabIndex = selectedTabPage,
        containerColor = Color.Transparent,
//        backgroundColor = Color.Transparent,
        divider = {},
        indicator = { tabPositions ->
            Box(
                modifier = Modifier
                    .tabIndicatorOffset(
                        tabPositions[selectedTabPage]
                    )
//                    .customTabIndicatorOffset(
//                        selectedTabPage,
//                        tabPositions,
//                        tabTextWidths[selectedTabPage],
//                        animationDelay
//                    )
                    .height(indicatorHeightDp.dp)
                    .background(
                        color = indicatorColor,
                        shape = RoundedCornerShape(indicatorCornerRadiusDp.dp)
                    )
            )
        }
    ) {
        tabs.forEachIndexed { index, tabItem ->

            val isSelected = selectedTabPage == index

            val textColor by animateColorAsState(
                targetValue = if (isSelected) {
                    selectedTabColor
                } else {
                    unselectedTabColor
                },
                tween(delayMillis = animationDelay), label = ""
            )
            Tab(
                selected = isSelected,
                onClick = { selectedTabPage = index }
            ) {
                Column(
                    Modifier
                        .padding(bottom = paddingBetweenTextAndIndicatorDp.dp)
                        .fillMaxWidth()
                ) {
                    Text(
                        text = tabItem,
                        style = tabTextStyle,
                        color = textColor,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally),
                        onTextLayout = { textLayoutResult ->
                            tabTextWidths[index] =
                                with(density) { textLayoutResult.size.width.toDp() }

                        }
                    )
                }
            }
        }
    }
}

@Preview
@Composable
fun TabsPreview() {
    val tabs = listOf("Sale", "Rent")
    MaterialTheme() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(color = MaterialTheme.colors.background)
        ) {
            CustomTabs(
                tabs = tabs, modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 60.dp)
            )
        }
    }
}