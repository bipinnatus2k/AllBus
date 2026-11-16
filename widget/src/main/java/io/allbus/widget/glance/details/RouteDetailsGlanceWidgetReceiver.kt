package io.allbus.widget.glance.details

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

//import android.content.BroadcastReceiver;
internal class RouteDetailsGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RouteDetailsGlanceWidget()
}