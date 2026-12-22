package io.allbus.feature.about

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private class AboutDocumentSection(
    val titleRes: Int,
    val bodyRes: Int,
)

private class AboutDocument(
    val titleRes: Int,
    val updatedRes: Int?,
    val introRes: Int,
    val sections: List<AboutDocumentSection>,
)

private val PrivacyDocument = AboutDocument(
    titleRes = R.string.about_privacy_policy,
    updatedRes = R.string.about_updated,
    introRes = R.string.about_privacy_intro,
    sections = listOf(
        AboutDocumentSection(R.string.about_privacy_1_title, R.string.about_privacy_1_body),
        AboutDocumentSection(R.string.about_privacy_2_title, R.string.about_privacy_2_body),
        AboutDocumentSection(R.string.about_privacy_3_title, R.string.about_privacy_3_body),
        AboutDocumentSection(R.string.about_privacy_4_title, R.string.about_privacy_4_body),
        AboutDocumentSection(R.string.about_privacy_5_title, R.string.about_privacy_5_body),
        AboutDocumentSection(R.string.about_privacy_6_title, R.string.about_privacy_6_body),
    ),
)

private val AgreementDocument = AboutDocument(
    titleRes = R.string.about_user_agreement,
    updatedRes = R.string.about_updated,
    introRes = R.string.about_agreement_intro,
    sections = listOf(
        AboutDocumentSection(R.string.about_agreement_1_title, R.string.about_agreement_1_body),
        AboutDocumentSection(R.string.about_agreement_2_title, R.string.about_agreement_2_body),
        AboutDocumentSection(R.string.about_agreement_3_title, R.string.about_agreement_3_body),
        AboutDocumentSection(R.string.about_agreement_4_title, R.string.about_agreement_4_body),
        AboutDocumentSection(R.string.about_agreement_5_title, R.string.about_agreement_5_body),
        AboutDocumentSection(R.string.about_agreement_6_title, R.string.about_agreement_6_body),
    ),
)

private val SharingDocument = AboutDocument(
    titleRes = R.string.about_third_party_sharing,
    updatedRes = null,
    introRes = R.string.about_sharing_intro,
    sections = listOf(
        AboutDocumentSection(R.string.about_sharing_1_title, R.string.about_sharing_1_body),
        AboutDocumentSection(R.string.about_sharing_2_title, R.string.about_sharing_2_body),
    ),
)

private val CollectedPersonalInfoDocument = AboutDocument(
    titleRes = R.string.about_collected_personal_info,
    updatedRes = null,
    introRes = R.string.about_collected_intro,
    sections = listOf(
        AboutDocumentSection(R.string.about_collected_1_title, R.string.about_collected_1_body),
        AboutDocumentSection(R.string.about_collected_2_title, R.string.about_collected_2_body),
        AboutDocumentSection(R.string.about_collected_3_title, R.string.about_collected_3_body),
        AboutDocumentSection(R.string.about_collected_4_title, R.string.about_collected_4_body),
        AboutDocumentSection(R.string.about_collected_5_title, R.string.about_collected_5_body),
    ),
)

/** 隐私政策页(166:1128):顶栏返回 + 标题、标题卡 + 正文卡。 */
@Composable
fun PrivacyPolicyScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    AboutDocumentScreen(document = PrivacyDocument, modifier = modifier, onNavigateUp = onNavigateUp)
}

/** 用户协议页(166:1199):顶栏返回 + 标题、标题卡 + 正文卡。 */
@Composable
fun UserAgreementScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    AboutDocumentScreen(document = AgreementDocument, modifier = modifier, onNavigateUp = onNavigateUp)
}

/** 第三方共享信息清单(如实内容:当前版本无第三方共享信息)。 */
@Composable
fun ThirdPartySharingScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    AboutDocumentScreen(document = SharingDocument, modifier = modifier, onNavigateUp = onNavigateUp)
}

/** 已收集个人信息清单(如实内容:定位/搜索与浏览/提醒配置/设置/权限)。 */
@Composable
fun CollectedPersonalInfoScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    AboutDocumentScreen(document = CollectedPersonalInfoDocument, modifier = modifier, onNavigateUp = onNavigateUp)
}

@Composable
private fun AboutDocumentScreen(
    document: AboutDocument,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    MochiCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(document.titleRes),
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
        contentSpacing = 12.dp,
    ) {
        AboutDocumentCard {
            Text(
                text = stringResource(document.titleRes),
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            document.updatedRes?.let { updatedRes ->
                Text(
                    text = stringResource(updatedRes),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(
                text = stringResource(document.introRes),
                style = MochiTheme.textStyles.subhead,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        AboutDocumentCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                document.sections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(section.titleRes),
                            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(section.bodyRes),
                            style = MochiTheme.textStyles.bodyMedium,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutDocumentCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = remember { MochiRoundedRectangle(20.dp) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .padding(16.dp),
        content = content,
    )
}

// region Preview

/** 隐私政策(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PrivacyPolicyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            PrivacyPolicyScreen()
        }
    }
}

/** 用户协议(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UserAgreementPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            UserAgreementScreen()
        }
    }
}

/** 第三方共享信息清单(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThirdPartySharingPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            ThirdPartySharingScreen()
        }
    }
}

/** 已收集个人信息清单(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CollectedPersonalInfoPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            CollectedPersonalInfoScreen()
        }
    }
}

// endregion
