// settings → module manager → app nodes: the whole app as a node graph, you into the mode into your packs into every slot they fill

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.ProfilePicUriKey
import com.mochyy.mochymusic.constants.UsernameKey
import com.mochyy.mochymusic.modules.ModuleCategory
import com.mochyy.mochymusic.modules.ModuleOrigin
import com.mochyy.mochymusic.modules.graph.GraphRules
import com.mochyy.mochymusic.modules.graph.PackCoverage
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SlotCandidates
import com.mochyy.mochymusic.modules.graph.Spot
import com.mochyy.mochymusic.profiles.Profiles
import com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState
import com.mochyy.mochymusic.ui.screens.settings.integrations.integrationManageRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.ModuleBrowserRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.ModulesRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.moduleCategoryRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.moduleRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.showFindModulesSheet
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.utils.isWideLayout
import com.mochyy.mochymusic.ui.utils.stableStatusBars
import com.mochyy.mochymusic.ui.utils.stableSystemBars
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.viewmodels.AppManagerViewModel
import com.mochyy.mochymusic.viewmodels.ModulesViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun AppManagerScreen(
    navController: NavController,
    focus: Slot? = null,
    viewModel: AppManagerViewModel = hiltViewModel(),
    modulesViewModel: ModulesViewModel = hiltViewModel(),
) {
    val graph by viewModel.graph.collectAsState()
    val layout by viewModel.layout.collectAsState()
    val slots by viewModel.slots.collectAsState()
    val offline by viewModel.offline.collectAsState()
    val installedPacks by viewModel.packs.collectAsState()
    val entries by viewModel.entries.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val profiles by Profiles.profiles.collectAsState()
    val activeId by Profiles.activeId.collectAsState()
    val (username) = rememberPreference(UsernameKey, "")
    val (profilePic) = rememberPreference(ProfilePicUriKey, "")
    val wide = isWideLayout()
    val density = LocalDensity.current.density
    val state = remember { GraphEditorState(density) }
    val overlay = LocalZoomOutOverlayState.current
    val scope = rememberCoroutineScope()
    var undoShownAt by remember { mutableLongStateOf(0L) }
    val saved by viewModel.savedTemplates.collectAsState()
    val current = graph

    val statusTop = WindowInsets.stableStatusBars.asPaddingValues().calculateTopPadding()
    val deleteZoneBottomPx = with(LocalDensity.current) { (statusTop + 116.dp).toPx() }
    val showingDelete = state.deletableNode() != null

    BackHandler(enabled = state.selectedWire != null || state.wireDrag != null || state.heldNode != null) {
        state.selectedWire = null
        state.wireDrag = null
        state.heldNode = null
    }

    Box(Modifier.fillMaxSize().background(GraphColors.Canvas)) {
        if (current != null) {
            // the saved graph plus the source and quality nodes of a split stream or download
            val scene = remember(current, slots) { GraphScene.expand(current, slots) }
            val spots = remember(scene, layout, slots, wide) { GraphAutoLayout.spots(scene, slots, layout.of(wide), wide) }
            val packRows = packRows(installedPacks, entries)
            val loose = entries.count { it.origin !is ModuleOrigin.Pack }
            val profile = profiles.firstOrNull { it.id == activeId }
            val name = profile?.name?.takeIf { it.isNotBlank() } ?: username.ifBlank { stringResource(R.string.graph_you) }
            val avatar: Any? = profile?.avatarPath?.let(::File)?.takeIf { it.exists() } ?: profilePic.takeIf { it.isNotBlank() }
            val openModule = { id: String -> navController.navigate(moduleRoute(id)) }
            val openManage = { id: String ->
                val isIntegration = entries.firstOrNull { it.id == id }?.let { SlotCandidates.integration(it.module) != null } == true
                navController.navigate(if (isIntegration) integrationManageRoute(id) else moduleRoute(id))
            }
            val openSlot = { slot: Slot -> overlay.showSlotSheet(slot, viewModel, onOpenModule = openManage) }
            val noteUndo = { undoShownAt = System.currentTimeMillis() }
            val deleteSlot = { slot: Slot ->
                viewModel.removeNode(slot)
                state.heldNode = null
                state.selectedWire = null
                state.focusedSlot = null
                noteUndo()
            }

            GraphCanvas(
                state = state,
                graph = scene,
                spots = spots,
                slots = slots,
                offline = offline,
                packs = packRows,
                looseCount = loose,
                userName = name,
                userAvatar = avatar,
                deleteZoneBottomPx = deleteZoneBottomPx,
                actions = GraphActions(
                    moveNode = { id, spot -> viewModel.moveNode(id, spot, wide) },
                    removeNode = deleteSlot,
                    openProfile = { if (!navController.popBackStack("settings", inclusive = false)) navController.navigate("settings") },
                    setOffline = viewModel::setOffline,
                    addModules = { overlay.showFindModulesSheet(modulesViewModel) { id -> openModule(id) } },
                    openPack = { navController.navigate(moduleCategoryRoute(ModuleCategory.Packs)) },
                    openLoose = { navController.navigate(ModulesRoute) },
                    openSlot = openSlot,
                    reorder = viewModel::reorder,
                    manage = { row -> row.moduleId?.let(openManage) },
                    connect = viewModel::connect,
                    disconnect = { wire ->
                        viewModel.disconnect(wire)
                        noteUndo()
                    },
                    addAt = { spot, only ->
                        overlay.showAddNodeSheet(
                            viewModel, only,
                            onPick = { slot -> viewModel.addNode(slot, spot, wide) },
                            onGetModules = { navController.navigate(ModuleBrowserRoute) },
                        )
                    },
                    setSplit = viewModel::setSplit,
                    pickQuality = viewModel::pickQuality,
                ),
            )

            // the first frame: a node a setting sent us to, else everything on a tablet, else the column down the left on a phone
            LaunchedEffect(Unit) {
                snapshotFlow { state.viewport != IntSize.Zero && current.nodes.all { state.nodeSizes.containsKey(it.id) } }.first { it }
                when {
                    focus != null && current.has(focus) -> {
                        state.focusedSlot = focus
                        state.focus(focus.nodeId)
                    }
                    wide -> state.worldBounds()?.let { val (p, z) = state.framing(it); state.pan = p; state.zoom = z }
                    else -> leftColumn(state)?.let { val (p, z) = state.framing(it); state.pan = p; state.zoom = z }
                }
            }

            TopBar(
                template = templateName(current.template, saved.firstOrNull { it.id == current.template }?.name),
                dimmed = showingDelete,
                onBack = { navController.navigateUp() },
                onTemplates = { overlay.showTemplateSheet(viewModel) { noteUndo() } },
                onAdd = {
                    val center = state.screenToWorld(Offset(state.viewport.width / 2f, state.viewport.height / 2f))
                    overlay.showAddNodeSheet(
                        viewModel, null,
                        onPick = { slot -> viewModel.addNode(slot, Spot(center.x / density, center.y / density), wide) },
                        onGetModules = { navController.navigate(ModuleBrowserRoute) },
                    )
                },
            )
            TopDeleteBar(
                state = state,
                onDelete = deleteSlot,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = statusTop + 14.dp),
            )
        }

        val navBottom = WindowInsets.stableSystemBars.asPaddingValues().calculateBottomPadding()
        ViewToolButtons(
            state = state,
            onFrameAll = { scope.launch { state.frameAll() } },
            onTidy = {
                viewModel.resetLayout()
                state.heldNode = null
                state.selectedWire = null
                scope.launch {
                    delay(40)
                    if (wide) state.frameAll()
                    else leftColumn(state)?.let { val (p, z) = state.framing(it); state.animateTo(p, z) }
                }
            },
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 16.dp + navBottom),
        )
        GraphMinimap(state, wide, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp + navBottom))
        val showUndo = canUndo && undoShownAt > 0L
        LaunchedEffect(undoShownAt) {
            if (undoShownAt == 0L) return@LaunchedEffect
            delay(UndoShownMs)
            undoShownAt = 0L
        }
        UndoPill(
            visible = showUndo,
            onUndo = {
                viewModel.undo()
                undoShownAt = 0L
            },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp + navBottom),
        )
    }
}

private const val UndoShownMs = 4_000L

// you, the mode and the packs, the part a phone opens on
private fun leftColumn(state: GraphEditorState): Rect? {
    val ids = listOf(GraphRules.UserId, GraphRules.ModeId, GraphRules.PacksId)
    val rects = ids.mapNotNull { id ->
        val spot = state.nodeSpots[id] ?: return@mapNotNull null
        val size = state.nodeSizes[id] ?: return@mapNotNull null
        Rect(spot.x, spot.y, spot.x + size.width, spot.y + size.height)
    }
    if (rects.isEmpty()) return null
    return rects.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
}

@Composable
private fun packRows(packs: List<com.mochyy.mochymusic.modules.pack.InstalledPackInfo>, entries: List<com.mochyy.mochymusic.modules.ModuleEntry>): List<PackRowData> {
    val slotNames = Slot.entries.associateWith { stringResource(it.title) }
    return packs.map { pack ->
        val covers = PackCoverage.slotsOf(pack.capabilities).filter { it.parent == null }
        val names = covers.map { slotNames.getValue(it) }
        val summary = when {
            names.isEmpty() -> ""
            names.size <= 2 -> names.joinToString(", ")
            else -> pluralStringResource(R.plurals.graph_pack_summary, names.size - 2, names[0], names[1], names.size - 2)
        }
        PackRowData(
            id = pack.packId,
            name = pack.name,
            icon = pack.iconPath,
            summary = summary,
            complete = PackCoverage.isComplete(pack.capabilities),
            on = entries.any { it.id in pack.providerIds && it.enabled },
        )
    }
}

@Composable
private fun TopBar(template: String, dimmed: Boolean, onBack: () -> Unit, onTemplates: () -> Unit, onAdd: () -> Unit) {
    val top = WindowInsets.stableStatusBars.asPaddingValues().calculateTopPadding()
    val barAlpha by animateFloatAsState(if (dimmed) 0f else 1f, tween(150), label = "topBarAlpha")
    // a fade instead of a live blur, so panning under the bar never blurs the canvas again every frame
    Box(
        Modifier
            .fillMaxWidth()
            .height(top + 96.dp)
            .background(Brush.verticalGradient(0f to GraphColors.Canvas, 0.65f to GraphColors.Canvas.copy(alpha = 0.85f), 1f to Color.Transparent)),
    ) {
        RoundButton(R.drawable.arrow_back_ios, stringResource(R.string.back_content_desc), onBack, enabled = !dimmed, modifier = Modifier.align(Alignment.TopStart).padding(top = top + 14.dp, start = 18.dp).graphicsLayer { alpha = barAlpha })
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = top + 12.dp).graphicsLayer { alpha = barAlpha }.clip(CircleShape).clickable(enabled = !dimmed, onClick = onTemplates).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.app_manager), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, color = Color.White)
            Text(stringResource(R.string.graph_template_label, template), fontFamily = InterFontFamily, fontSize = 12.sp, color = GraphColors.Soft)
        }
        RoundButton(R.drawable.add, stringResource(R.string.graph_add_node), onAdd, enabled = !dimmed, modifier = Modifier.align(Alignment.TopEnd).padding(top = top + 14.dp, end = 18.dp).graphicsLayer { alpha = barAlpha })
    }
}

@Composable
private fun RoundButton(icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.size(40.dp).clip(CircleShape).background(Color(0xFF1F1F23)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}
