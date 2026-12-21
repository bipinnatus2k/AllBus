package io.allbus.feature.about

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.mikepenz.aboutlibraries.util.withContext
import io.allbus.core.component.image.AppIcon
import io.allbus.core.component.text.CopiableText
import io.allbus.core.component.util.PackageUtils
import io.allbus.core.designsystem.theme.AllBusTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 关于页开源库清单行(预览/真屏共用,不直接持 aboutlibraries 实体)。 */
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
 * 关于屏:静态说明 + 开源库清单(aboutlibraries 生成的 res/raw/aboutlibraries.json,
 * 由 :app 的 exportLibraryDefinitions 经 Variant API 接入)。
 * 液态玻璃迁移(§四 #20,轻改):库清单分组进 mochiListSection(卡片容器随主题/根级
 * backdrop 玻璃化,顶栏由 AppScaffold 内部玻璃化),版本行 CopiableText 与库展示逻辑不动。
 */
@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val context = LocalContext.current
    // PackageManager 是 binder 调用,组合期只取一次。
    val versionText = remember(context) {
        "Version ${PackageUtils.getVersionName(context)}(${PackageUtils.getLongVersionCode(context)})"
    }
    val libraries by produceState<List<Library>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { Libs.Builder().withContext(context).build().libraries }.getOrDefault(emptyList())
        }
    }
    AboutContent(
        versionText = versionText,
        libraries = libraries.map(Library::toItem),
        iconPackageName = context.applicationContext.packageName,
        modifier = modifier,
        onNavigateUp = onNavigateUp,
    )
}

/** 关于页无状态内容(真屏与整屏预览共用)。 */
@Composable
private fun AboutContent(
    versionText: String,
    libraries: List<AboutLibraryItem>,
    iconPackageName: String,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    // mochiListSection 非组合上下文,header/footer 字符串先在外面解析
    val openSourceTitle = stringResource(R.string.about_open_source)
    val licenseFooter = stringResource(R.string.about_license)
    MochiLazyCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.about_title),
        navigationIcon = {
            MochiBackButton(onClick = onNavigateUp)
        },
    ) {
        item(key = "hero") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon(
                    modifier = Modifier.size(136.dp),
                    packageName = iconPackageName,
                    contentDescription = stringResource(R.string.about_app),
                )
                Text(
                    stringResource(R.string.about_app),
                    style = MochiTheme.textStyles.largeTitle,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    stringResource(R.string.about_description),
                    style = MochiTheme.textStyles.bodyLarge,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
                CopiableText(
                    text = versionText,
                    style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        // 库清单一张分组卡:header = 开源库标题,footer = 许可证脚注(§四 #20)
        mochiListSection(
            key = "libraries",
            header = openSourceTitle,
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

/** 关于整屏:应用图标/名称/版本 + 开源库清单(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AboutScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AboutContent(
                versionText = "Version 2.0.0(12)",
                libraries = listOf(
                    AboutLibraryItem("mochi", "Mochi Compose", "0.3.0", "Apache-2.0"),
                    AboutLibraryItem("coil", "Coil Compose", "2.7.0", "Apache-2.0"),
                ),
                iconPackageName = "io.allbus",
            )
        }
    }
}

// endregion
