package io.allbus.widget.glance.details


import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.lazy.GridCells
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.LazyVerticalGrid
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.wrapContentSize
import androidx.glance.text.Text

class RouteDetailsGlanceWidget : GlanceAppWidget() {


    /**
     * Override this function to provide the Glance Composable.
     *
     * This is a good place to load any data needed to render the Composable. Use
     * [provideContent] to provide the Composable once the data is ready.
     *
     * @sample androidx.glance.appwidget.samples.provideGlanceSample
     */
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        super.update(context, id)
        provideContent {
            TestTableContainer(glanceModifier = GlanceModifier.fillMaxSize())
        }
    }
}

//class ActionCallbacks: ActionCallback {
//    override suspend fun onRun(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
//        // 执行需要的操作
//
//    }
//}

@Composable
fun TestTableContainer(
    glanceModifier: GlanceModifier,

){
    val testArray = arrayListOf(
        arrayListOf("测试","测试数据测试数","测试","测试","测试数据",),
        arrayListOf("测试测试数据测试数据","测试数","测试数据测试数据测","测试数据","测试",),
        arrayListOf("测试测试数据","测试","测试数据","测试数据","测试",),
        arrayListOf("测试","测试数据","测据","测试","测试数据",)
    ).flatten()
    LazyVerticalGrid(
        gridCells = GridCells.Fixed(4),
//        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(testArray) { i: Int, s: String ->
            Text(
                modifier = GlanceModifier
                    .wrapContentSize()
                    .background(Color.DarkGray)
                ,
                text = "$s-$i")
        }
    }
}

@Composable
fun RowScope.TableCell(
    text: String,
    weight: Float
) {
    Text(
        text = text,
        GlanceModifier
//            .border(1.dp, Color.Black)
//            .weight(weight)
            .padding(8.dp)
    )
}


@Composable
fun TableScreen() {
    // Just a fake data... a Pair of Int and String
    val tableData = (1..100).mapIndexed { index, item ->
        index to "Item $index"
    }
    // Each cell of a column must have the same weight.
    val column1Weight = .3f // 30%
    val column2Weight = .7f // 70%
    // The LazyColumn will be our table. Notice the use of the weights below
    LazyColumn(GlanceModifier.fillMaxSize().padding(16.dp)) {
        // Here is the header
        item {
            Row(GlanceModifier.background(Color.Gray)) {
                TableCell(text = "Column 1", weight = column1Weight)
                TableCell(text = "Column 2", weight = column2Weight)
            }
        }
        // Here are all the lines of your table.
        items(tableData) {
            val (id, text) = it
            Row(GlanceModifier.fillMaxWidth()) {
                TableCell(text = id.toString(), weight = column1Weight)
                TableCell(text = text, weight = column2Weight)
            }
        }
    }
}

