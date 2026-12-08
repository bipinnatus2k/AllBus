package io.allbus.feature.routedetail

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * 结构化票价的展示投影(GTFS Fares v1/v2 → 文案)。
 * 纯函数部分可 JVM 直测;Compose 侧负责取资源字符串(中英双语)。
 */
internal object FarePresentation {

    /** 金额 + 币种,如 "2.00 CNY";金额/币种都缺 → null。 */
    fun amountLabel(amountText: String?, amount: Double?, currency: String?): String? {
        val text = amountText?.trim()?.takeIf { it.isNotEmpty() } ?: amount?.let(::formatAmount) ?: return null
        return if (currency.isNullOrBlank()) text else "$text ${currency.trim()}"
    }

    fun amountLabel(info: FareInfo): String? = amountLabel(info.amountText, info.amount, info.currency)

    fun formatAmount(value: Double): String =
        if (abs(value) < 0.000_001) {
            "0.00"
        } else {
            BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
        }

    fun riderCategoryText(category: String?): String? =
        category?.trim()?.takeIf { it.isNotEmpty() }

    fun mediaText(media: String?): String? =
        media?.trim()?.takeIf { it.isNotEmpty() }
}

/** 支付方式(UNKNOWN/null 不展示)。 */
@Composable
internal fun farePaymentValue(method: FarePaymentMethod?): String? = when (method) {
    FarePaymentMethod.ON_BOARD -> stringResource(R.string.route_fare_payment_on_board)
    FarePaymentMethod.BEFORE_BOARDING -> stringResource(R.string.route_fare_payment_before_boarding)
    FarePaymentMethod.UNKNOWN -> null
    null -> null
}

/** 换乘次数;null = 未声明,不展示。 */
@Composable
internal fun fareTransfersValue(transfers: Int?): String? = when {
    transfers == null -> null
    transfers == 0 -> stringResource(R.string.route_fare_transfers_zero)
    transfers == 1 -> stringResource(R.string.route_fare_transfers_one)
    else -> stringResource(R.string.route_fare_transfers_many, transfers)
}

@Composable
internal fun fareTransferWindowValue(minutes: Int?): String? =
    minutes?.takeIf { it > 0 }?.let { stringResource(R.string.route_fare_transfer_window_value, it) }

/** 信息条上的附加胶囊(支付/换乘/时限/票种/介质),只在有数据时出现。 */
@Composable
internal fun fareDetailChips(info: FareInfo): List<String> = buildList {
    farePaymentValue(info.paymentMethod)?.let(::add)
    fareTransfersValue(info.transfers)?.let(::add)
    fareTransferWindowValue(info.transferDurationMinutes)?.let(::add)
    FarePresentation.riderCategoryText(info.riderCategory)?.let {
        add(stringResource(R.string.route_fare_rider_category_chip, it))
    }
    FarePresentation.mediaText(info.media)?.let {
        add(stringResource(R.string.route_fare_media_chip, it))
    }
}

/** 信息条上的票价主文案:结构化优先;无结构化时保留旧 fare 字符串。 */
@Composable
internal fun fareHeadline(fare: String?, fareInfo: FareInfo?): String? {
    val structured = fareInfo?.let(FarePresentation::amountLabel)
    return when {
        structured != null -> stringResource(R.string.route_fare, structured)
        !fare.isNullOrBlank() -> stringResource(R.string.route_fare, fare)
        else -> null
    }
}
