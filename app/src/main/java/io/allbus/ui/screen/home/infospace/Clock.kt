package io.allbus.ui.screen.home.infospace

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun Clock() {
    val currentTime by rememberUpdatedState(System.currentTimeMillis())
    val formattedTime = remember(currentTime) {
        mutableStateOf(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(currentTime))
    }

    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        val job = coroutineScope.launch {
            while (isActive) {
                delay(1000)
                formattedTime.value = SimpleDateFormat(
                    "HH:mm:ss",
                    Locale.getDefault()
                ).format(System.currentTimeMillis())
            }
        }
        onDispose {
            job.cancel()
        }
    }

    Text(text = formattedTime.value, fontSize = 24.sp)
}
