// keeps the app graph, where people moved its nodes and their saved templates, in the module prefs so profiles and backups carry them

package com.mochyy.mochymusic.modules.graph

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppGraphStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    // the same file the module switches live in, which backups and profiles already carry
    private val prefs = context.getSharedPreferences("source_modules", Context.MODE_PRIVATE)

    private val _graph = MutableStateFlow(readGraph())

    /** null until the first graph is built from the old settings */
    val graph: StateFlow<AppGraph?> = _graph.asStateFlow()

    private val _layout = MutableStateFlow(GraphLayout.decode(prefs.getString(LayoutKey, null)))
    val layout: StateFlow<GraphLayout> = _layout.asStateFlow()

    private val _templates = MutableStateFlow(readTemplates())

    /** the ones people saved; built-in templates are made fresh from what's installed */
    val templates: StateFlow<List<GraphTemplate>> = _templates.asStateFlow()

    private val history = ArrayDeque<AppGraph>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    fun needsFirstGraph(): Boolean = _graph.value == null

    /** the graph migration built, saved without an undo step */
    fun setFirst(graph: AppGraph) = synchronized(this) {
        if (_graph.value == null) save(GraphRules.sanitize(graph))
    }

    /** one change from the editor or a sheet; it becomes custom unless [keepTemplate] */
    fun edit(keepTemplate: Boolean = false, change: (AppGraph) -> AppGraph) = synchronized(this) {
        val current = _graph.value ?: return@synchronized
        val changed = GraphRules.sanitize(change(current))
        val next = if (keepTemplate) changed else changed.copy(template = GraphTemplates.CustomId)
        if (next == current) return@synchronized
        history.addLast(current)
        while (history.size > UndoSteps) history.removeFirst()
        _canUndo.value = true
        save(next)
    }

    fun undo() = synchronized(this) {
        val previous = history.removeLastOrNull() ?: return@synchronized
        _canUndo.value = history.isNotEmpty()
        save(previous)
    }

    /** puts a template's graph in place, keeping which modules each slot has already offered a place to */
    fun apply(template: GraphTemplate) = edit(keepTemplate = true) { current ->
        GraphRules.upgrade(template.graph).copy(template = template.id, seen = current.seen)
    }

    /** new modules join the slots they fit, quietly, with no undo step and no change to the template name */
    fun placeNew(installed: Map<Slot, Set<String>>) = synchronized(this) {
        val current = _graph.value ?: return@synchronized
        val next = GraphCompiler.placeNew(current, installed)
        if (next != current) save(next)
    }

    /** a removed module leaves every stack */
    fun forget(id: String) = synchronized(this) {
        val current = _graph.value ?: return@synchronized
        val next = GraphCompiler.forget(current, id)
        if (next != current) save(next)
    }

    fun moveNode(id: String, spot: Spot, wide: Boolean) {
        val next = _layout.value.with(wide, id, spot)
        _layout.value = next
        prefs.edit { putString(LayoutKey, next.encode()) }
    }

    /** every node back to where the editor would put it */
    fun resetLayout() {
        _layout.value = GraphLayout()
        prefs.edit { remove(LayoutKey) }
    }

    fun saveTemplate(name: String, orders: Map<Slot, List<String>>): GraphTemplate? {
        val graph = _graph.value ?: return null
        val id = "saved:${System.currentTimeMillis()}"
        val template = GraphTemplate(id = id, name = name.trim(), graph = graph.copy(template = id), orders = orders.mapKeys { it.key.wire })
        writeTemplates(_templates.value + template)
        // what's on screen now is that template, so the header says its name
        edit(keepTemplate = true) { it.copy(template = id) }
        return template
    }

    fun renameTemplate(id: String, name: String) =
        writeTemplates(_templates.value.map { if (it.id == id) it.copy(name = name.trim()) else it })

    fun deleteTemplate(id: String) = writeTemplates(_templates.value.filterNot { it.id == id })

    private fun save(graph: AppGraph) {
        _graph.value = graph
        prefs.edit { putString(GraphKey, graph.encode()) }
    }

    // a graph from an older mochy gets the slots added since, plugged in, and is saved that way at once
    private fun readGraph(): AppGraph? {
        val saved = AppGraph.decode(prefs.getString(GraphKey, null)) ?: return null
        val graph = GraphRules.sanitize(GraphRules.upgrade(saved))
        if (graph.version != saved.version) prefs.edit { putString(GraphKey, graph.encode()) }
        return graph
    }

    private fun readTemplates(): List<GraphTemplate> = runCatching {
        prefs.getString(TemplatesKey, null)?.let { GraphJson.decodeFromString(ListSerializer(GraphTemplate.serializer()), it) }
    }.getOrNull().orEmpty()

    private fun writeTemplates(list: List<GraphTemplate>) {
        _templates.value = list
        prefs.edit { putString(TemplatesKey, GraphJson.encodeToString(ListSerializer(GraphTemplate.serializer()), list)) }
    }

    private companion object {
        const val GraphKey = "app_graph"
        const val LayoutKey = "app_graph_layout"
        const val TemplatesKey = "app_graph_templates"
        const val UndoSteps = 20
    }
}
