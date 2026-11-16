package io.tennkyoku.dev
//
//import androidx.compose.foundation.ExperimentalFoundationApi
//import androidx.compose.foundation.layout.Column
//import androidx.compose.foundation.layout.IntrinsicSize
//import androidx.compose.foundation.layout.Row
//import androidx.compose.foundation.layout.Spacer
//import androidx.compose.foundation.layout.height
//import androidx.compose.foundation.layout.padding
//import androidx.compose.foundation.lazy.LazyColumn
//import androidx.compose.material3.Text
//import androidx.compose.runtime.Composable
//import androidx.compose.ui.Modifier
//import androidx.compose.ui.tooling.preview.Preview
//import androidx.compose.ui.unit.dp
////import com.yeocak.timelineview.TimelineView
//import kiwi.orbit.compose.ui.OrbitTheme
//import kiwi.orbit.compose.ui.controls.Scaffold
//
//@Composable
//fun StationNode(
//    nodeName: String,
//    nodeType: TimelineView.NodeType,
//    hasBus: Boolean,
//) {
//    Row(
//        modifier = Modifier.height(IntrinsicSize.Min)
//
//    ) {
//
//        Column() {
//            Spacer(modifier = Modifier.height(30.dp))
//            Text(text = nodeName)
//            Spacer(modifier = Modifier.height(30.dp))
//        }
//
//    }
//
//}
//
//@OptIn(ExperimentalFoundationApi::class)
//@Preview
//@Composable
//fun StationNodePreview(){
//    Scaffold() {
//        LazyColumn(
//            modifier = Modifier.padding(paddingValues = it)
//        ){
//            item(){
//                StationNode(
//                    nodeName = "12",
//                    nodeType = TimelineView.NodeType.FIRST,
//                    hasBus = true
//                )
//                StationNode(
//                    nodeName = "22",
//                    nodeType = TimelineView.NodeType.MIDDLE,
//                    hasBus = false
//                )
//                StationNode(
//                    nodeName = "1331",
//                    nodeType = TimelineView.NodeType.MIDDLE,
//                    hasBus = false
//                )
//                StationNode(
//                    nodeName = "122331",
//                    nodeType = TimelineView.NodeType.MIDDLE,
//                    hasBus = false
//                )
//                StationNode(
//                    nodeName = "1223321",
//                    nodeType = TimelineView.NodeType.SPACER,
//                    hasBus = false
//                )
//                StationNode(
//                    nodeName = "1331",
//                    nodeType = TimelineView.NodeType.MIDDLE,
//                    hasBus = false
//                )
//                StationNode(
//                        nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//                )
//                StationNode(
//                nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//            )
//                StationNode(
//                    nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//                )
//                StationNode(
//                nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//            )
//                StationNode(
//                    nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//                )
//                StationNode(
//                nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//            )
//                StationNode(
//                    nodeName = "1331",
//                nodeType = TimelineView.NodeType.MIDDLE,
//                hasBus = false
//                )
//                StationNode(
//                    nodeName = "1222233331",
//                    nodeType = TimelineView.NodeType.LAST,
//                    hasBus = false
//                )
//            }
//        }
//    }
//
//
//
//
//}