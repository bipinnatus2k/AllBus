package io.allbus.ui.screen.search

//import io.objectbox.Box
//import io.objectbox.kotlin.toFlow
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.allbus.officalapi.ktor.api.client
import io.lunascope.bus.network.bean.RouteList
//import io.lunascope.bus.repository.SearchedHistory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SearchViewModel : ViewModel() {

    //为了保证不能在UI中修改状态，我们应该定义一个可变的StateFlow与一个不可变的StateFlow
    private val _searchUiState: MutableStateFlow<SearchUiState> = MutableStateFlow(SearchUiState())
    val searchUiState: StateFlow<SearchUiState> = _searchUiState.asStateFlow()

    val isSearchOpen = mutableStateOf(false)

//    private val _searchHistoryBox: Box<SearchedHistory> = ObjectBox.store.boxFor(SearchedHistory::class.java)

//    @OptIn(ExperimentalCoroutinesApi::class)
//    val flow = _searchHistoryBox.query().build().subscribe().toFlow()




    init {
        _searchUiState.update {
            it.copy(isLoading = true)
        }
        fetchAllRouteData()
    }

    fun searchRoutes(query: String){
        viewModelScope.launch {
            if (query.isNotEmpty() or query.isNotBlank()){
                _searchUiState.update {
                    it.copy(
                        queryString = query,
                        result = it.allRouteData.filter { route ->
                            route.RouteName.contains(query)
                        }
                    )
                }
            }

        }

    }

//    private var fetchJob: Job? = null

    private fun fetchAllRouteData() {
//        fetchJob?.cancel()
//        fetchJob =
        viewModelScope.launch {
//            try {
                    client.getAllRouteData().fold(
                    onSuccess = { routes ->
                        _searchUiState.update {
                            it.copy(
                                isLoading = false,
                                isError = false,
                                allRouteData = routes.RouteList
                            )
                        }
                    },
                    onFailure = {
                        _searchUiState.update { state ->
                            val messages = it.localizedMessage
                            state.copy(
                                isLoading = false,
                                isError = true,
                                errorMessage = messages
                            )
                        }

                    }
                )
//            } catch (ioe: IOException) {
//                // Handle the error and notify the notify the UI when appropriate.
//                _searchUiState.update {
//                    val messages = getMessagesFromThrowable(ioe)
//                    it.copy(userMessages = messages)
//                }
//            }
        }
    }

    fun putSearchHistory(routeId:Int, routeName:String, location: String? = null){
//        val history = SearchedHistory(id = 0, routeId = routeId, name = routeName,location = location)
//        _searchHistoryBox.put(history)
    }

    fun delSearchHistory(id:Long){
//        _searchHistoryBox.remove(id)
    }

//    fun getSearchHistory(): List<SearchedHistory> {
//        return _searchHistoryBox.all
//    }



}


data class SearchUiState (
    val isLoading: Boolean = false, //页面loading
    val isError: Boolean = false, //页面错误
    val errorMessage: String? = null,
    val allRouteData: List<RouteList> = listOf(),
    val queryString:String = "",
    val result:List<RouteList> = emptyList(),
)




