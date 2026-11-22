package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import io.allbus.core.designsystem.theme.AllBusTheme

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

/** 首页折叠大标题栏(滚动收起由宿主 scrollBehavior 驱动,预览为展开态)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeTopCollapseBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            HomeTopCollapseBar()
        }
    }
}
