package io.allbus.ui.screen.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

data class ResultItemType(
    var icon: ImageVector
)

sealed class BusSearchResultItemType {
    companion object {
        val RouteResult: ResultItemType = ResultItemType(icon = Icons.Outlined.AltRoute)
    }
}

@Composable
fun SearchResultItem(
    type: ResultItemType,
    label: String,
    subLabel: String?,
    onClick: () -> Unit,
//    onDelete: Unit,

) {
    BaseResultItem(
        icon = type.icon,
        label = label,
        subLabel = subLabel,
        onClick = onClick
    )


}

@Composable
fun BaseResultItem(
    icon: ImageVector,
    label: String,
    subLabel: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                enabled = true,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = label)
            Text(
                text = buildAnnotatedString {
                    append(label)
                    append("\n")
                    if (subLabel != null) {
                        withStyle(
                            style = SpanStyle(fontWeight = FontWeight.Light)
                        ) {
                            append(subLabel)
                        }
                    }
                }
            )
        }

    }
}