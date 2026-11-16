package io.allbus.ui.screen.notification

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.mikepenz.aboutlibraries.ui.compose.HtmlText
import io.allbus.ui.component.EmptyContainer
import io.lunascope.bus.network.bean.NewInfo
import io.starsc0pe.common.ui.component.AppScaffold
import io.tennkyoku.compoment.expandable.ExpandableCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticePage(
    modifier: Modifier = Modifier,
    viewModel: NoticeViewModel = viewModel(),
    navController: NavHostController,
    onBack: () -> Unit
) {
    val notice = viewModel.notices.collectAsLazyPagingItems()
    AppScaffold(
        modifier = modifier,
        title = "通知公告",
        onBack = onBack
    ) { paddingValues ->

        if (notice.itemCount != 0) {
            NotificationList(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                notice
            )
        } else {
            EmptyContainer(
                modifier = Modifier
                    .padding(paddingValues = paddingValues)
                    .fillMaxSize(),
                tipText = "没有通知"
            )
        }


    }

}


@Composable
private fun NotificationList(
    modifier: Modifier,
    notice: LazyPagingItems<NewInfo>
) {
    LazyColumn(
        modifier = modifier
    ) {
        items(
            count = notice.itemCount,
            key = notice.itemKey(),
            contentType = notice.itemContentType(
            )
        ) { index ->
            notice[index]?.let { NoticeItem(it) }
        }
    }
}

@Composable
fun NoticeItem(newInfo: NewInfo) {
    ExpandableCard(
        title = newInfo.Title,
        content = {
            Column {
                Text(text = newInfo.RealeaseTime)
                HtmlText(html = newInfo.Content)
            }
            
        }
    )
}


@Preview
@Composable
fun Test() {
    val navController = rememberNavController()
    Scaffold {
        NoticePage(
            modifier = Modifier.padding(paddingValues = it),
            navController = navController
        ) {

        }
    }

}