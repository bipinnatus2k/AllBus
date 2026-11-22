package io.allbus.feature.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.mikepenz.aboutlibraries.util.withContext
import io.allbus.core.component.image.AppIcon
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.component.text.CopiableText
import io.allbus.core.component.util.PackageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 关于屏:静态说明 + 开源库清单(aboutlibraries 生成的 res/raw/aboutlibraries.json,
 * 由 :app 的 exportLibraryDefinitions 经 Variant API 接入)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val context = LocalContext.current
    val title = stringResource(R.string.about_title)
    // PackageManager 是 binder 调用,组合期只取一次。
    val versionText = remember(context) {
        "Version ${PackageUtils.getVersionName(context)}(${PackageUtils.getLongVersionCode(context)})"
    }
    val libraries by produceState<List<Library>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Libs.Builder().withContext(context).build().libraries }.getOrDefault(emptyList())
        }
    }
    AppScaffold(
        modifier = modifier,
        title = title,
        navigationIcon = {
            IconButton(onClick = onNavigateUp) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                AppIcon(
                    packageName = context.applicationContext.packageName,
                    contentDescription = stringResource(R.string.about_app),
                )
                Text(
                    stringResource(R.string.about_app),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(top = 16.dp),
                )
                CopiableText(
                    text = versionText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            item {
                Text(
                    stringResource(R.string.about_description),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Text(
                    stringResource(R.string.about_license),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item {
                Text(
                    stringResource(R.string.about_open_source),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Left,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
            }
            items(libraries, key = { it.uniqueId }, contentType = { "library" }) { library ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .testTag("about/library"),
                ) {
                    Text(library.name, style = MaterialTheme.typography.bodyLarge)
                    val meta = listOfNotNull(
                        library.artifactVersion,
                        library.licenses.firstOrNull()?.name,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
