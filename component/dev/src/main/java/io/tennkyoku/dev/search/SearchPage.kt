package io.tennkyoku.dev.search
//
//import androidx.compose.foundation.layout.Column
//import androidx.compose.foundation.layout.fillMaxWidth
//import androidx.compose.foundation.layout.padding
//import androidx.compose.material.icons.Icons
//import androidx.compose.material.icons.filled.Search
//import androidx.compose.material3.ExperimentalMaterial3Api
//import androidx.compose.material3.Icon
//import androidx.compose.material3.OutlinedTextField
//import androidx.compose.material3.Scaffold
//import androidx.compose.runtime.Composable
//import androidx.compose.ui.Modifier
//import androidx.compose.ui.tooling.preview.Preview
//
//@OptIn(ExperimentalMaterial3Api::class)
//@Composable
//fun SearchPage(
//    modifier: Modifier = Modifier
//) {
//    Column(
//        modifier = modifier
//    ) {
//        SearchHistoryList()
//        OutlinedTextField(
//            value = "",
//            onValueChange = {},
//            modifier = Modifier.fillMaxWidth(),
//            leadingIcon = {
//                Icon(imageVector = Icons.Filled.Search, contentDescription = "Search")
//            }
//        )
//
//    }
//}
//
//
//
//@OptIn(ExperimentalMaterial3Api::class)
//@Preview
//@Composable
//fun Test(){
//    Scaffold {
//        SearchPage(
//            modifier = Modifier.padding(paddingValues = it)
//        )
//    }
//}