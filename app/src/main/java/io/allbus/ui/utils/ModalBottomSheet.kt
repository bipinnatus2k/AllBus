package io.allbus.ui.utils

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.unit.Dp

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("UnusedReceiverParameter")
fun BoxScope.expandedShape(size: Dp) =
    RoundedCornerShape(topStart = size, topEnd = size)