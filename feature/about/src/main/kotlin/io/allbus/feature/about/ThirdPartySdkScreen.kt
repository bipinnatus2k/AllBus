package io.allbus.feature.about

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.mikepenz.aboutlibraries.util.withContext
import io.allbus.core.designsystem.theme.AllBusTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 开源库清单行(预览/真屏共用,不直接持 aboutlibraries 实体)。 */
private data class AboutLibraryItem(
    val key: String,
    val name: String,
    val version: String?,
    val license: String?,
)

private fun Library.toItem(): AboutLibraryItem = AboutLibraryItem(
    key = uniqueId,
    name = name,
    version = artifactVersion,
    license = licenses.firstOrNull()?.name,
)

/**
 * 第三方SDK列表目录页:承载 aboutlibraries 生成的 res/raw/aboutlibraries.json 清单
 * (由 :app 的 exportLibraryDefinitions 经 Variant API 接入)。
 */
@Composable
fun ThirdPartySdkScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val context = LocalContext.current
    val libraries by produceState<List<Library>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Libs.Builder().withContext(context).build().libraries }.getOrDefault(emptyList())
        }
    }
    ThirdPartySdkContent(
        libraries = libraries.map(Library::toItem),
        modifier = modifier,
        onNavigateUp = onNavigateUp,
    )
}

/** 第三方SDK列表内容(真屏与预览共用)。 */
@Composable
private fun ThirdPartySdkContent(
    libraries: List<AboutLibraryItem>,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val licenseFooter = stringResource(R.string.about_license)
    MochiLazyCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.about_third_party_sdk),
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
    ) {
        mochiListSection(
            key = "libraries",
            footer = licenseFooter,
        ) {
            rows(
                libraries,
                key = { it.key },
                contentType = { "library" },
            ) { library ->
                MochiListRow(
                    title = library.name,
                    value = library.version,
                    subtitle = library.license,
                    modifier = Modifier.testTag("about/library"),
                )
            }
        }
    }
}

// region Preview

/** 第三方SDK列表目录(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThirdPartySdkPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            ThirdPartySdkContent(
                libraries = listOf(
                    AboutLibraryItem("mochi", "Mochi Compose", "0.3.0", "Apache-2.0"),
                    AboutLibraryItem("coil", "Coil Compose", "2.7.0", "Apache-2.0"),
                ),
            )
        }
    }
}

// endregion
