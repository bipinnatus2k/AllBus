package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FareProduct
import io.allbus.core.model.FareQuote
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 票价详情区(发车时刻表弹层内):结构化摘要 + 起终点试算。
 * **只在有数据时渲染**;两者都 null → 整个 Composable 不产生任何节点(旧 feed 零变化)。
 */
@Composable
internal fun FareDetailSection(
    fareInfo: FareInfo?,
    quote: FareQuote?,
    modifier: Modifier = Modifier,
) {
    if (fareInfo == null && quote == null) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.route_fare_detail_title),
            style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        fareInfo?.let { FareSummaryRows(it) }
        quote?.let { FareQuoteRows(it) }
    }
}

@Composable
private fun FareSummaryRows(info: FareInfo) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FarePresentation.amountLabel(info)?.let {
            Text(
                text = it,
                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MochiTheme.colorScheme.onSurface,
            )
        }
        farePaymentValue(info.paymentMethod)?.let {
            FareDetailRow(stringResource(R.string.route_fare_payment), it)
        }
        fareTransfersValue(info.transfers)?.let {
            FareDetailRow(stringResource(R.string.route_fare_transfers), it)
        }
        fareTransferWindowValue(info.transferDurationMinutes)?.let {
            FareDetailRow(stringResource(R.string.route_fare_transfer_window), it)
        }
        FarePresentation.riderCategoryText(info.riderCategory)?.let {
            FareDetailRow(stringResource(R.string.route_fare_rider_category), it)
        }
        FarePresentation.mediaText(info.media)?.let {
            FareDetailRow(stringResource(R.string.route_fare_media), it)
        }
        info.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FareQuoteRows(quote: FareQuote) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FarePresentation.amountLabel(quote.amountText, quote.amount, quote.currency)?.let {
            FareDetailRow(stringResource(R.string.route_fare_quote), it)
        }
        if (quote.products.isNotEmpty()) {
            Text(
                text = stringResource(R.string.route_fare_products),
                style = MochiTheme.textStyles.labelMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            quote.products.forEach { product -> FareProductRow(product) }
        }
        quote.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FareProductRow(product: FareProduct) {
    val name = product.name?.takeIf { it.isNotBlank() } ?: product.id
    val amount = FarePresentation.amountLabel(product.amountText, product.amount, product.currency)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiTheme.shapes.small)
            .background(MochiTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = name,
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        if (amount != null) {
            Text(
                text = amount,
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun FareDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurface,
        )
    }
}

// region Preview

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FareDetailSectionPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background).padding(16.dp)) {
            FareDetailSection(
                fareInfo = FareInfo(
                    amount = 2.0,
                    amountText = "2.00",
                    currency = "CNY",
                    description = "可免费换乘 1 次 · 90 分钟内有效",
                    paymentMethod = FarePaymentMethod.ON_BOARD,
                    transfers = 1,
                    transferDurationMinutes = 90,
                    riderCategory = "成人",
                    media = "交通卡",
                ),
                quote = FareQuote(
                    amount = 2.0,
                    amountText = "2.00",
                    currency = "CNY",
                    products = listOf(
                        FareProduct(id = "adult-single", name = "成人单程票", amount = 2.0, amountText = "2.00", currency = "CNY"),
                    ),
                    transferCount = 1,
                    description = "换乘 1 次 · 免费",
                ),
            )
        }
    }
}

// endregion
