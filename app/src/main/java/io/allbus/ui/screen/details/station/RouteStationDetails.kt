package io.allbus.ui.screen.details.station//package io.allbus.ui.screen.details.station
//
//import androidx.compose.foundation.layout.Box
//import androidx.compose.foundation.rememberScrollState
//import androidx.compose.foundation.verticalScroll
//import androidx.compose.runtime.Composable
//import androidx.compose.ui.Modifier
//import com.yeocak.timelineview.TimelineView
//import io.allbus.logic.model.StationNode
//import io.allbus.ui.screen.details.route.StationNodeDraw
//
//@Composable
//fun RouteStationDetails(
//    stationNodeList: List<StationNode>
//) {
//    for (i in stationNodeList) {
//        val nodetype: TimelineView.NodeType = when (i) {
//            stationNodeList.first() -> {
//                TimelineView.NodeType.FIRST
//            }
//
//            stationNodeList.last() -> {
//                TimelineView.NodeType.LAST
//            }
//
//            else -> {
//                TimelineView.NodeType.MIDDLE
//            }
//        }
//
//        Box(
//            modifier = Modifier.verticalScroll(rememberScrollState())
//        ) {
//            StationNodeDraw(
//                nodeName = nodetype.toString(),
//                nodeType = nodetype,
//                hasBus = false
//            )
//        }
//
//    }
//
//}