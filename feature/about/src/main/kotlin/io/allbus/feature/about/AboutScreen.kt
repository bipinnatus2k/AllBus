package io.allbus.feature.about

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.allbus.core.component.util.PackageUtils
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/** 关于页菜单动作(参数集中在一个小类里,避免内容函数签名膨胀)。 */
private class AboutActions(
    val onNavigateUp: () -> Unit = {},
    val onOpenPrivacyPolicy: () -> Unit = {},
    val onOpenUserAgreement: () -> Unit = {},
    val onOpenThirdPartySharing: () -> Unit = {},
    val onOpenCollectedPersonalInfo: () -> Unit = {},
    val onOpenThirdPartySdk: () -> Unit = {},
)

/**
 * 关于屏(v3 设计稿「关于」):
 * hero(蓝色公交图标 / 城市公交 / 版本 / 副标语) + 菜单卡(当前版本、功能介绍、隐私政策、用户协议、
 * 第三方共享信息清单、已收集个人信息清单、第三方SDK列表目录、联系我们) + 底部脚注。
 * 版本号取自 [PackageUtils];SDK/开源库清单落在 [ThirdPartySdkScreen]。
 */
@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onNavigateToPrivacyPolicy: () -> Unit = {},
    onNavigateToUserAgreement: () -> Unit = {},
    onNavigateToThirdPartySharing: () -> Unit = {},
    onNavigateToCollectedPersonalInfo: () -> Unit = {},
    onNavigateToThirdPartySdk: () -> Unit = {},
) {
    val context = LocalContext.current
    val versionName = remember(context) { PackageUtils.getVersionName(context).orEmpty() }
    val versionCode = remember(context) { PackageUtils.getLongVersionCode(context) }
    AboutContent(
        versionName = versionName,
        versionCode = versionCode,
        modifier = modifier,
        actions = AboutActions(
            onNavigateUp = onNavigateUp,
            onOpenPrivacyPolicy = onNavigateToPrivacyPolicy,
            onOpenUserAgreement = onNavigateToUserAgreement,
            onOpenThirdPartySharing = onNavigateToThirdPartySharing,
            onOpenCollectedPersonalInfo = onNavigateToCollectedPersonalInfo,
            onOpenThirdPartySdk = onNavigateToThirdPartySdk,
        ),
    )
}

/** 关于页无状态内容(真屏与整屏预览共用)。 */
@Composable
private fun AboutContent(
    versionName: String,
    versionCode: Long,
    modifier: Modifier = Modifier,
    actions: AboutActions = AboutActions(),
) {
    val context = LocalContext.current
    val contactEmail = stringResource(R.string.about_contact_email)
    var showFeatureIntro by rememberSaveable { mutableStateOf(false) }

    MochiLazyCompactTitleScaffold(
        modifier = modifier,
        title = stringResource(R.string.about_title),
        navigationIcon = { MochiBackButton(onClick = actions.onNavigateUp) },
        contentSpacing = 20.dp,
    ) {
        item(key = "hero") {
            AboutHero(versionName = versionName)
        }
        mochiListSection(key = "about-menu") {
            row(key = "version") {
                MochiListRow(
                    title = stringResource(R.string.about_current_version),
                    value = stringResource(R.string.about_version_value, versionName, versionCode),
                    modifier = Modifier.testTag("about/version"),
                )
            }
            row(key = "feature-intro") {
                AboutMenuRow(
                    title = stringResource(R.string.about_feature_intro),
                    testTag = "about/feature-intro",
                    onClick = { showFeatureIntro = true },
                )
            }
            row(key = "privacy") {
                AboutMenuRow(
                    title = stringResource(R.string.about_privacy_policy),
                    testTag = "about/privacy",
                    onClick = actions.onOpenPrivacyPolicy,
                )
            }
            row(key = "agreement") {
                AboutMenuRow(
                    title = stringResource(R.string.about_user_agreement),
                    testTag = "about/agreement",
                    onClick = actions.onOpenUserAgreement,
                )
            }
            row(key = "sharing") {
                AboutMenuRow(
                    title = stringResource(R.string.about_third_party_sharing),
                    testTag = "about/third-party-sharing",
                    onClick = actions.onOpenThirdPartySharing,
                )
            }
            row(key = "personal") {
                AboutMenuRow(
                    title = stringResource(R.string.about_collected_personal_info),
                    testTag = "about/collected-personal-info",
                    onClick = actions.onOpenCollectedPersonalInfo,
                )
            }
            row(key = "sdk") {
                AboutMenuRow(
                    title = stringResource(R.string.about_third_party_sdk),
                    testTag = "about/third-party-sdk",
                    onClick = actions.onOpenThirdPartySdk,
                )
            }
            row(key = "contact") {
                MochiListRow(
                    title = stringResource(R.string.about_contact_us),
                    value = contactEmail,
                    onClick = { openEmail(context, contactEmail) },
                    modifier = Modifier.testTag("about/contact"),
                )
            }
        }
        item(key = "footer") {
            Text(
                text = stringResource(R.string.about_footer),
                style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
            )
        }
    }

    if (showFeatureIntro) {
        FeatureIntroSheet(onDismiss = { showFeatureIntro = false })
    }
}

@Composable
private fun AboutHero(versionName: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AboutHeroIcon()
        Text(
            text = stringResource(R.string.about_app),
            style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = stringResource(R.string.about_version_short, versionName),
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = stringResource(R.string.about_tagline),
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 设计稿 hero 图标:蓝底圆角方块 + 白色「公交」字;静态预览与真屏一致。 */
@Composable
private fun AboutHeroIcon() {
    val shape = remember { MochiRoundedRectangle(18.dp) }
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(shape)
            .background(Color(0xFF0A84FF)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.about_icon_label),
            style = MochiTheme.textStyles.titleMedium.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = Color.White,
        )
    }
}

@Composable
private fun AboutMenuRow(
    title: String,
    testTag: String,
    onClick: () -> Unit,
) {
    MochiListRow(
        title = title,
        onClick = onClick,
        chevron = true,
        modifier = Modifier.testTag(testTag),
    )
}

@Composable
private fun FeatureIntroSheet(onDismiss: () -> Unit) {
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetContent {
            Text(
                text = stringResource(R.string.about_feature_intro),
                style = MochiTheme.textStyles.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Text(
                text = stringResource(R.string.about_feature_intro_body),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun openEmail(context: Context, email: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")))
    }
}

// region Preview

/** 关于整屏:hero + 菜单卡 + 底部脚注(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AboutScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            AboutContent(
                versionName = "2.0.0",
                versionCode = 12L,
            )
        }
    }
}

// endregion
