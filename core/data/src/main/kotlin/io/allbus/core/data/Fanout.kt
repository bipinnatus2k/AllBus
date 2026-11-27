package io.allbus.core.data

import io.allbus.core.model.TransitError

/**
 * 多站点扇出的结果(docs/multi-backend.md §9.1)。
 *
 * 为什么不直接复用 `TransitOutcome<List<T>>`:扇出是「多路合并」,需要表达三件
 * [TransitOutcome] 说不清的事:
 * 1. **部分失败**——一路挂了不该让整屏变错误;
 * 2. **谁没参与**——未声明该能力的站点不是失败,UI 不该报错;
 * 3. **来源**——每条命中要知道来自哪个站点,才能跳对详情(由 `RouteHit`/`StopHit` 承载)。
 *
 * [failures] 非空即"部分失败":结果仍可用,UI 可选择性提示"部分数据源不可用"。
 * 只要**有任何一路成功**,整体就是成功的(哪怕其余全挂);全挂才是错误(见 [errorOrNull])。
 */
data class Fanout<T>(
    val items: List<T>,
    val failures: List<SiteFailure> = emptyList(),
    /** 未声明该能力而未参与扇出的站点(不是失败,不提示用户)。 */
    val skipped: List<SiteId> = emptyList(),
) {
    val isEmpty: Boolean get() = items.isEmpty()

    /** 部分失败:有结果但也有站点出错。 */
    val partiallyFailed: Boolean get() = failures.isNotEmpty()

    /** 整体失败 = 没有任何结果且至少有一次真实失败;全被跳过/无站点则不算失败。 */
    fun errorOrNull(): TransitError? =
        if (items.isEmpty() && failures.isNotEmpty()) failures.first().error else null
}

/** 某站点这一路失败的具体原因。 */
data class SiteFailure(val site: SiteId, val error: TransitError)
