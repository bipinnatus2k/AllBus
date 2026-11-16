package io.tennkyoku.common

sealed class Direction {
    object Vertical : Direction()
    object Horizontal : Direction()
}