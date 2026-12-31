package fr.matournee.alpha

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class PendingPoint(val token: Long, val candidate: Candidate, val loadingAddress: Boolean)
internal data class PlannerUi(
    val pending: PendingPoint? = null,
    val saving: Boolean = false,
    val selectedId: Long? = null,
    val notice: String? = null,
    val searching: Boolean = false,
    val results: List<Candidate> = emptyList(),
    val searchError: String? = null
)
internal class PlannerViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = HentDatabase.get(app).stops()
    val stops = dao.observe().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _ui = MutableStateFlow(PlannerUi())
    val ui = _ui.asStateFlow()
    private var pointToken = 0L
    private var reverseJob: Job? = null
    private var searchJob: Job? = null
    private var searchToken = 0L
    private val writes = Mutex()

    fun preview(point: GeoPoint) {
        if (!point.valid || _ui.value.saving) return
        val token = ++pointToken
        reverseJob?.cancel()
        _ui.update { it.copy(pending = PendingPoint(token, Candidate(point, point.label()), true), selectedId = null, notice = null) }
        reverseJob = viewModelScope.launch {
            val label = try { Geocoding.reverse(point) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            _ui.update {
                val p = it.pending
                if (p?.token == token && !it.saving) it.copy(pending = p.copy(candidate = p.candidate.copy(name = label ?: p.candidate.name), loadingAddress = false)) else it
            }
        }
    }
    fun preview(candidate: Candidate) {
        if (!candidate.point.valid || _ui.value.saving) return
        reverseJob?.cancel()
        _ui.update { it.copy(pending = PendingPoint(++pointToken, candidate, false), selectedId = null, notice = null) }
    }
    fun cancelPoint() {
        if (_ui.value.saving) return
        reverseJob?.cancel()
        _ui.update { it.copy(pending = null) }
    }
    fun confirmPoint() {
        val current = _ui.value
        val p = current.pending ?: return
        if (current.saving) return
        reverseJob?.cancel()
        _ui.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                writes.withLock { dao.add(p.candidate) }
                _ui.update { it.copy(pending = null, saving = false, notice = null) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _ui.update { it.copy(saving = false, notice = "Ajout impossible : vérifie la limite et le stockage.") } }
        }
    }
    fun select(id: Long?) { if (!_ui.value.saving) _ui.update { it.copy(selectedId = id) } }
    fun kind(id: Long, kind: String) { if (kind in setOf("delivery", "pickup")) write { dao.setKind(id, kind) } }
    fun color(id: Long, color: String) { if (color in STOP_COLORS) write { dao.setColor(id, color) } }
    fun priority(id: Long, priority: String) { if (priority in setOf("first", "auto", "last")) write { dao.setPriority(id, priority) } }
    fun delete(id: Long) { write { dao.delete(id); if (_ui.value.selectedId == id) select(null) } }
    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { writes.withLock { block() } } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _ui.update { it.copy(notice = "Modification non enregistrée.") } }
        }
    }
    fun clearNotice() { _ui.update { it.copy(notice = null) } }
    fun search(query: String, pro: Boolean, center: GeoPoint?) {
        val token = ++searchToken
        searchJob?.cancel()
        if (query.trim().length < 3) { _ui.update { it.copy(results = emptyList(), searching = false, searchError = null) }; return }
        _ui.update { it.copy(results = emptyList(), searching = true, searchError = null) }
        searchJob = viewModelScope.launch {
            delay(300)
            try {
                val found = Geocoding.search(query, if (pro) "poi" else "address", center)
                if (token == searchToken) _ui.update { it.copy(results = found, searching = false) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (token == searchToken) _ui.update { it.copy(searching = false, searchError = "Recherche indisponible. Réessaie.") } }
        }
    }
    fun closeSearch() {
        ++searchToken; searchJob?.cancel()
        _ui.update { it.copy(results = emptyList(), searching = false, searchError = null) }
    }
}
