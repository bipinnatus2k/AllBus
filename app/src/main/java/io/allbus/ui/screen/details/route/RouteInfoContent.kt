package io.allbus.ui.screen.details.route

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowRightAlt
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.constraintlayout.compose.ConstraintLayout

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RouteInfoContent(
    modifier: Modifier = Modifier,
    startStation: String,
    lastStation: String,
    startTime: String,
    endingTime: String,
    routePrice: String,
    length:String? = null,
    interval:String? = null,
    onSwitchClick: () -> Unit
) {
    ConstraintLayout(
        modifier = modifier.fillMaxWidth()
    ) {
        // Create references for the composable to constrain
        val (startStationText, directArrowIcon, lastStationText, switchButton, routeInfoText) = createRefs()

//        val horizontalChain = createHorizontalChain(startStationText,directArrowIcon,lastStationText,chainStyle =  ChainStyle.Packed)

        Text(
            modifier = Modifier
                .basicMarquee()

                .constrainAs(startStationText) {
                    top.linkTo(parent.top, margin = 16.dp)
                    start.linkTo(parent.start, margin = 16.dp)
                    centerVerticallyTo(switchButton)
//                bottom.linkTo(routeInfoText.top)
                },
            text = startStation,
            overflow = TextOverflow.Clip,
            maxLines = 1
            )
        Icon(
            modifier = Modifier.constrainAs(directArrowIcon) {
                top.linkTo(parent.top, margin = 16.dp)
                start.linkTo(startStationText.end)
                centerVerticallyTo(switchButton)
//                bottom.linkTo(routeInfoText.top)
            },
            imageVector = Icons.Filled.ArrowRightAlt,
            contentDescription = null
        )
        Text(
            modifier = Modifier
                .basicMarquee()
                .constrainAs(lastStationText) {
                top.linkTo(parent.top, margin = 16.dp)
                start.linkTo(directArrowIcon.end)
                centerVerticallyTo(switchButton)
//                bottom.linkTo(routeInfoText.top)
            },
            text = lastStation,
            overflow = TextOverflow.Clip,
            maxLines = 1
        )
        OutlinedButton(
            modifier = Modifier.constrainAs(switchButton) {
                top.linkTo(parent.top, margin = 16.dp)
                bottom.linkTo(routeInfoText.top)
//                start.linkTo(lastStationText.absoluteRight)
                end.linkTo(parent.end, margin = 16.dp)
            },
            onClick = onSwitchClick
        ) {
            Icon(imageVector = Icons.Filled.SwapHoriz, contentDescription = null)
            Text(text = "Switch")
        }
        Text(
            modifier = Modifier.constrainAs(routeInfoText) {
                top.linkTo(startStationText.bottom, margin = 16.dp)
                bottom.linkTo(parent.bottom, margin = 16.dp)
                start.linkTo(parent.start, margin = 16.dp)
            },
            text = "首$startTime " +
                    "末$endingTime" +
                    "|$routePrice" +
                    length.orEmpty()
            ,
        )

    }

}

@Preview
@Composable
fun RouteInfoContentPreview() {
    MaterialTheme {
        Box {
            RouteInfoContent(
                startStation = "start",
                lastStation = "end",
                startTime = "",
                endingTime = "",
                routePrice = "1元"
            ) {

            }
        }

    }
}

