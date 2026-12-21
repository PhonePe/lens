package com.phonepe.appandroid.lens.feature.statewatcher.service

import androidx.compose.runtime.State
import com.phonepe.appandroid.lens.feature.statewatcher.model.StateTreeResponse
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * State change history (StateFlow / LiveData / Compose State inside ViewModels)
 * and JSON snapshot export.
 */
internal class StateHistory(private val tracker: ComponentTracker) {

    private companion object {
        const val MAX_ENTRIES = 200
    }

    data class StateChange(
        val timestamp: Long,
        val viewModelName: String,
        val fieldName: String,
        val fieldType: String,
        val oldValue: String,
        val newValue: String
    ) {
        fun toResponse() = StateChangeResponse(
            timestamp, SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timestamp)),
            viewModelName, fieldName, fieldType, oldValue, newValue
        )
    }

    @Serializable
    data class StateChangeResponse(
        val timestamp: Long, val time: String, val viewModel: String, val field: String,
        val type: String, val oldValue: String, val newValue: String
    )

    @Serializable
    data class StateExport(
        val exportedAt: Long, val exportedAtFormatted: String, val state: StateTreeResponse,
        val recentStateChanges: List<StateChangeResponse>
    )

    private val history = ConcurrentLinkedQueue<StateChange>()
    private val lastValues = ConcurrentHashMap<String, String>()

    /** Compares reactive values in every tracked ViewModel with the previous poll. */
    fun poll() {
        for ((token, viewModel) in tracker.getAllViewModelInstances()) {
            val vmName = viewModel.javaClass.simpleName
            ObjectInspector.userClassChain(viewModel.javaClass)
                .flatMap { it.declaredFields.toList() }
                .filter { !Modifier.isStatic(it.modifiers) }
                .forEach { field ->
                    runCatching {
                        field.isAccessible = true
                        val holder = field.get(viewModel) ?: return@runCatching
                        val kind = when {
                            holder is StateFlow<*> -> "StateFlow"
                            holder is State<*> -> "State"
                            ObjectInspector.isLiveData(holder) -> "LiveData"
                            else -> return@runCatching
                        }
                        val value = ObjectInspector.unwrapReactive(holder)?.toString() ?: "null"
                        val name = field.name.removeSuffix("\$delegate")
                        val key = "$token.${field.name}"
                        trackValue(key, vmName, name, kind, value)
                    }
                }
        }
    }

    internal fun trackValue(key: String, viewModel: String, field: String, type: String, value: String) {
        val previous = lastValues.put(key, value)
        if (previous != null && previous != value) record(viewModel, field, type, previous, value)
    }

    private fun record(vm: String, field: String, type: String, old: String, new: String) {
        history.add(StateChange(System.currentTimeMillis(), vm, field, type, old, new))
        while (history.size > MAX_ENTRIES) history.poll()
    }

    fun recent(limit: Int = 50): List<StateChange> {
        require(limit in 1..MAX_ENTRIES) { "limit must be between 1 and $MAX_ENTRIES" }
        return history.toList().takeLast(limit).reversed()
    }

    fun size(): Int = history.size

    fun clear() {
        history.clear()
        lastValues.clear()
    }

    fun exportSnapshot() = StateExport(
        System.currentTimeMillis(),
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
        tracker.buildTree().toResponse(size()),
        recent(50).map(StateChange::toResponse)
    )
}
