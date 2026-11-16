//package io.tennkyoku.dev.gpt
//
//import androidx.compose.foundation.layout.Box
//import androidx.compose.foundation.layout.fillMaxSize
//import androidx.compose.foundation.layout.padding
//import androidx.compose.foundation.layout.size
//import androidx.compose.material3.Icon
//import androidx.compose.material3.IconButton
//import androidx.compose.material.icons.Icons
//import androidx.compose.material.icons.filled.Search
//import androidx.compose.runtime.Composable
//import androidx.compose.runtime.getValue
//import androidx.compose.runtime.mutableStateOf
//import androidx.compose.runtime.remember
//import androidx.compose.runtime.setValue
//import androidx.compose.ui.Alignment
//import androidx.compose.ui.Modifier
//import androidx.compose.ui.unit.dp
//import androidx.navigation.NavController
//
//@Composable
//fun ExpandableIconButton(
//    navController: NavController
//) {
//    var isExpanded by remember { mutableStateOf(false) }
//
//    Box(
//        modifier = Modifier.fillMaxSize(),
//        contentAlignment = Alignment.Center
//    ) {
//        if (isExpanded) {
//            // 显示展开的页面
//            ExpandedPage(
//                navController = navController,
//                onClick = { isExpanded = false },
//                isExpanded = false
//            )
//        } else {
//            // 显示 IconButton
//            IconButton(
//                onClick = { isExpanded = true },
//                modifier = Modifier
//                    .padding(16.dp)
//                    .size(48.dp)
//            ) {
//                Icon(Icons.Default.Search, contentDescription = "Expand")
//            }
//        }
//    }
//}
