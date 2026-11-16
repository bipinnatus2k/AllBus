package io.allbus.core.model

import java.time.Instant

data class Notice(
    val id: String,
    val title: String,
    val body: String,
    val publishedAt: Instant? = null,
    val pinned: Boolean = false,
)

/** 分页结果;nextCursor 为 null 表示末页。 */
data class Page<T>(
    val items: List<T>,
    val nextCursor: Int? = null,
)
