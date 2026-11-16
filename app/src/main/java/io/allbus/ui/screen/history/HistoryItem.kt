package io.allbus.ui.screen.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

@Composable
fun HistoryItem(
    icon: ImageVector,
    name: String,
    location: String?,
    onClick: () -> Unit = {},
    showDeleteIcon:Boolean = false,
    onDelete: () -> Unit = {},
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
            Icon(imageVector = icon, contentDescription = name)
            Text(
                text = buildAnnotatedString {
                    append(name)
                    if (location != null) {
                        append("\n")
                        withStyle(
                            style = SpanStyle(fontWeight = FontWeight.Light)
                        ) {
                            append(location)
                        }
                    }
                }
            )
        }

        Row {

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "delete",
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }

        }

    }
}
