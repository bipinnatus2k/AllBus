package io.allbus.ui.screen.about

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.mikepenz.aboutlibraries.ui.compose.LibrariesContainer
import io.allbus.BuildConfig
import io.allbus.R
import io.allbus.ui.utils.rememberDrawablePainter
import io.starsc0pe.common.ui.component.AppScaffold

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OpensourcePage(
    modifier: Modifier = Modifier,
    navController: NavController,
    onBack: () -> Unit
) {
    var showAuthor by remember { mutableStateOf(true) }
    var showVersion by remember { mutableStateOf(true) }
    var showLicenseBadges by remember { mutableStateOf(true) }
//    var showHeader by remember { mutableStateOf(true) }

    AppScaffold(
        topBar = {
            // We use TopAppBar from accompanist-insets-ui which allows us to provide
            // content padding matching the system bars insets.
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Default.ArrowBack, contentDescription = "back")
                    }
                },
                title = { Text("About") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(WindowInsets.statusBars.asPaddingValues()),
                actions = {
                    IconButton(onClick = {
                        showAuthor = !showAuthor
                    }) { Icon(Icons.Default.Person, "Author") }
                    IconButton(onClick = {
                        showVersion = !showVersion
                    }) { Icon(Icons.Default.Build, "Version") }
                    IconButton(onClick = { showLicenseBadges = !showLicenseBadges }) {
                        Icon(
                            Icons.Default.List,
                            "Licenses"
                        )
                    }
//                    IconButton(onClick = {
//                        showHeader = !showHeader
//                    }) { Icon(Icons.Default.Info, "Header") }
                }
            )
        },
    ) { contentPadding ->
        LibrariesContainer(
            Modifier
                .fillMaxSize()
                .padding(top = contentPadding.calculateTopPadding()),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            showAuthor = showAuthor,
            showVersion = showVersion,
            showLicenseBadges = showLicenseBadges,
        )
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutPage(
    modifier: Modifier = Modifier,
    navController: NavController,
    onBack: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()


    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        title = "关于",
        onBack = onBack
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(20.dp))
            Image(
                painter = rememberDrawablePainter(id = R.mipmap.ic_launcher),
                contentDescription = null,
                modifier = Modifier.size(65.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(id = R.string.app_name),
                style = MaterialTheme.typography.titleLarge
            )
            Text("Author: Bohdan Kolvakh")
            Text(
                text = stringResource(id = R.string.about_app_version,
                    BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 5.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))
            val uriHandler = LocalUriHandler.current
            val licenseString = buildAnnotatedString {
                append("License: ")
                pushStringAnnotation(
                    tag = "GPLv3",
                    annotation = "https://www.gnu.org/licenses/gpl-3.0.en.html",
                )
                withStyle(style = SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                    append("GPLv3")
                }
                pop()
            }
            ClickableText(
                text = licenseString,
                onClick = {
                    val annotation = licenseString
                        .getStringAnnotations("GPLv3", it, it).first()
                    uriHandler.openUri(annotation.item)
                },
                style = TextStyle(fontSize = 22.sp)
            )

            val sourceCodeString = buildAnnotatedString {
                append("Source Code: ")
                pushStringAnnotation(
                    tag = "code",
                    annotation = stringResource(id = R.string.app_source_url),
                )
                withStyle(style = SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                    append("GitHub")
                }
                pop()
            }
            ClickableText(
                text = sourceCodeString,
                onClick = {
                    val annotation = sourceCodeString
                        .getStringAnnotations("code", it, it).first()
                    uriHandler.openUri(annotation.item)
                },
                style = TextStyle(fontSize = 22.sp)
            )

            val privacyPolicy = buildAnnotatedString {
                pushStringAnnotation(
                    tag = "privacy",
                    annotation = stringResource(id = R.string.app_privacy_url),
                )
                withStyle(style = SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                    append(stringResource(id = R.string.about_privacypolicy_title))
                }
                pop()
            }
            ClickableText(
                text = privacyPolicy,
                onClick = {
                    val annotation = privacyPolicy
                        .getStringAnnotations("privacy", it, it).first()
                    uriHandler.openUri(annotation.item)
                },
                style = TextStyle(fontSize = 22.sp)
            )


            OutlinedCard(
                modifier = Modifier.padding(vertical = 30.dp, horizontal = 20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(all = 15.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.about_desc1),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(15.dp))
                    val authorString = buildAnnotatedString {
                        append(stringResource(id = R.string.about_desc2))
                        append(stringResource(id = R.string.about_app_author))
                        pushStringAnnotation(
                            tag = "author",
                            annotation = stringResource(id = R.string.app_source_url),
                        )
                        pop()
                    }
                    ClickableText(
                        text = authorString,
                        style = MaterialTheme.typography.bodyMedium,
                        onClick = {
                            val annotation = licenseString
                                .getStringAnnotations("author", it, it).first()
                            uriHandler.openUri(annotation.item)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AppInfo(title: String, content: String, onclick: () -> Unit = {}) {

    Text(
        modifier = Modifier.clickable(
            enabled = true,
            onClick = onclick
        ),
        text = buildAnnotatedString {
            append(title)
            append("\n")
            withStyle(
                style = SpanStyle(fontWeight = FontWeight.W900)
            ) {
                append(content)
            }
        }
    )
}



@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
fun Test() {
    Scaffold(
        modifier = Modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text("主页")
                },
                navigationIcon = {
                    IconButton(
                        onClick = { }
                    ) {
                        Icon(Icons.Filled.ArrowBack, null)
                    }

                },
                actions = {
                    IconButton(onClick = { /*TODO*/ }) {
                        Icon(imageVector = Icons.Filled.Star, contentDescription = "add")
                    }
                    IconButton(onClick = { /*TODO*/ }) {
                        Icon(imageVector = Icons.Filled.Add, contentDescription = "add")
                    }
                },

                )
        },

        ) {
        AboutPage(
            modifier = Modifier.padding(paddingValues = it),
            navController = rememberNavController()
        ) { }
    }
}