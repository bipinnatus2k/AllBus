package io.allbus.feature.home

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

/** 首页自带大标题折叠栏:随内容滚动收起,替代宿主 ContextualTopAppBar(Home 屏隐藏顶栏)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTopCollapseBar(
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    LargeTopAppBar(
        modifier = modifier,
        title = {
            Text(text = stringResource(R.string.home_title))
        },
        scrollBehavior = scrollBehavior,
    )
}
