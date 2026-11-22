package io.allbus.feature.notices

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.model.TransitError

/** 公告屏:Paging3 + ExpandableCard 简化为 Card 列表;统一顶栏(Scaffold 移入屏内)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticesScreen(
    viewModel: NoticesViewModel,
    modifier: Modifier = Modifier,
) {
    val items = viewModel.notices.collectAsLazyPagingItems()
    AppScaffold(modifier = modifier, title = stringResource(R.string.notices_title)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val error = items.loadState.refresh) {
                is androidx.paging.LoadState.Error -> Text(
                    errorText((error.error as? TransitError) ?: TransitError.Network()),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
                androidx.paging.LoadState.Loading -> Text(
                    stringResource(R.string.notices_loading),
                    modifier = Modifier.padding(16.dp),
                )
                else -> Unit
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    count = items.itemCount,
                    key = items.itemKey { it.id },
                    contentType = items.itemContentType { "notice" },
                ) { index ->
                    val notice = items[index] ?: return@items
                    Card(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("notice/${notice.id}"),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                (if (notice.pinned) "📌 " else "") + notice.title,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                notice.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
