package io.allbus.ui.screen.home.routetab

//import io.objectbox.Box
//import io.objectbox.kotlin.boxFor
//import io.lunascope.bus.repository.RecentBrowseItem
import androidx.lifecycle.ViewModel

class TabViewModel:ViewModel() {
//    private val _recentBrowseListBox: Box<RecentBrowseItem> = store.boxFor()

//    @OptIn(ExperimentalCoroutinesApi::class)
//    fun getRecentBrowseListFlow():Flow<List<RecentBrowseItem>>  =  callbackFlow{
//        val subscription = _recentBrowseListBox.query().build().subscribe()
//            .observer { data ->
//                trySend(data.map { it.copy() }).isSuccess
//            }
//        awaitClose { subscription.cancel() }
//    }

//    fun getRecentBrowseList():List<RecentBrowseItem>{
//        return _recentBrowseListBox.all
//    }



//
//    fun putRecentBrowseList(routeId:Int, routeName:String, itemType:String , location: String? = null){
//        val history = RecentBrowseItem(id = 0, itemName = routeName, itemId = routeId, itemType = itemType, itemLocation = location)
//        _recentBrowseListBox.put(history)
//    }



}
