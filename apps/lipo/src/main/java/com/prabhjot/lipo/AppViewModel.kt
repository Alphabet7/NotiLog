package com.prabhjot.lipo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface AddState {
    data object Closed : AddState
    data class Open(val text: String = "", val message: String? = null, val busy: Boolean = false) : AddState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Db.get(app)
    private val _packs = MutableStateFlow<List<Pack>?>(null)
    val packs: StateFlow<List<Pack>?> = _packs
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _add = MutableStateFlow<AddState>(AddState.Closed)
    val add: StateFlow<AddState> = _add
    private var demo = false

    fun demo() {
        demo = true
        viewModelScope.launch { withContext(Dispatchers.IO) { Demo.seed(getApplication()) }; reload() }
    }

    private suspend fun reload() { _packs.value = withContext(Dispatchers.IO) { db.packs() } }

    /** On every open: show what's stored at once, then check the store if it's been a while. */
    fun onOpen() = viewModelScope.launch {
        reload()
        val stale = System.currentTimeMillis() - 30 * 60_000
        if (!demo && _packs.value.orEmpty().any { (it.checkedAt ?: 0) < stale }) refresh()
    }

    fun refresh() {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try { Checker.checkAll(getApplication()) } finally { reload(); _busy.value = false }
        }
    }

    fun setTarget(id: Long, cents: Int?) = viewModelScope.launch { withContext(Dispatchers.IO) { db.setTarget(id, cents) }; reload() }
    fun remove(id: Long) = viewModelScope.launch { withContext(Dispatchers.IO) { db.remove(id) }; reload() }

    fun openAdd(text: String = "") { _add.value = AddState.Open(text) }
    fun closeAdd() { _add.value = AddState.Closed }
    fun editAdd(text: String) { _add.value = AddState.Open(text) }

    /** Adds every CNHL link in [text]. */
    fun submitAdd(text: String) {
        val links = findLinks(text)
        if (links.isEmpty()) {
            _add.value = AddState.Open(text, "That isn't a battery link from chinahobbyline.com.")
            return
        }
        _add.value = AddState.Open(text, busy = true)
        viewModelScope.launch {
            val problems = withContext(Dispatchers.IO) {
                links.mapNotNull { link ->
                    try {
                        val p = CnhlStore.product(link.handle)
                        val v = CnhlStore.pick(p, link.variantId)
                        when {
                            v == null -> "CNHL has nothing for sale on that page."
                            !db.add(link.handle, v, p) -> "You're already watching ${packName(p.title, v.title).main}."
                            else -> null
                        }
                    } catch (e: IOException) {
                        e.message?.takeIf { it.startsWith("CNHL") }?.plus(".") ?: "Couldn't reach CNHL's store. Check your connection and try again."
                    }
                }
            }
            reload()
            if (_add.value !is AddState.Closed) {
                _add.value = if (problems.isEmpty()) AddState.Closed else AddState.Open(text, problems.distinct().joinToString("\n"))
            }
            if (problems.size < links.size) refresh()
        }
    }
}
