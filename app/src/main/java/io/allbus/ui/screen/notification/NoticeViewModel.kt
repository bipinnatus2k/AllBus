package io.allbus.ui.screen.notification

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn

class NoticeViewModel : ViewModel() {

    val notices = Pager(PagingConfig(pageSize = 20)) {
        NoticePagingSource()
    }.flow.cachedIn(viewModelScope)

}