//package io.tennkyoku.dev.gpt
//
//import android.util.Log
//import androidx.activity.compose.BackHandler
//import androidx.compose.animation.AnimatedVisibility
//import androidx.compose.animation.core.tween
//import androidx.compose.animation.fadeIn
//import androidx.compose.animation.fadeOut
//import androidx.compose.animation.slideInVertically
//import androidx.compose.animation.slideOutVertically
//import androidx.compose.foundation.layout.Box
//import androidx.compose.foundation.layout.fillMaxSize
//import androidx.compose.material.icons.Icons
//import androidx.compose.material.icons.filled.Search
//import androidx.compose.material3.ExtendedFloatingActionButton
//import androidx.compose.material3.Icon
//import androidx.compose.material3.Text
//import androidx.compose.runtime.Composable
//import androidx.compose.runtime.getValue
//import androidx.compose.runtime.mutableStateOf
//import androidx.compose.runtime.remember
//import androidx.compose.runtime.setValue
//import androidx.compose.ui.Alignment
//import androidx.compose.ui.Modifier
//import androidx.navigation.NavController
//
//@Composable
//fun ExpandableIconButtonWithAnimation(
//    navController: NavController
//) {
//    var isExpanded by remember { mutableStateOf(false) }
//
//    Box(
//        modifier = Modifier.fillMaxSize(),
//        contentAlignment = Alignment.Center
//    ) {
//
//        // 显示展开的页面，并添加动画效果
//        AnimatedVisibility(
//            visible = isExpanded,
//            enter = slideInVertically(
//                initialOffsetY = { it },
//                animationSpec = tween(500)
//            ) + fadeIn(animationSpec = tween(500)),
//            exit = slideOutVertically(
//                targetOffsetY = { it },
//                animationSpec = tween(500)
//            ) + fadeOut(animationSpec = tween(500)),
//            modifier = Modifier.fillMaxSize(),
//        ) {
//            ExpandedPage(
//                navController = navController,
//                onClick = { isExpanded = false },
//                isExpanded = isExpanded
//            )
//
//
//        }
//
//
//
//
//    }
//
//    if (!isExpanded) {
//        // 显示 IconButton
//        ExtendedFloatingActionButton(
//            text = { Text(text = "搜索") },
//            icon = { Icon(Icons.Default.Search, contentDescription = "Expand") },
//            onClick = { isExpanded = !isExpanded },
//
//        )
//
//    }
//
//
//    BackHandler(enabled = isExpanded) {
//        Log.d("sheetStateback", "sheetState=$isExpanded")
//        isExpanded = false
//
//    }
//}
