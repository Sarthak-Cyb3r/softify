// one slot in a sheet: plugged in or not, its stack to drag and pause, what could join it, and a sort by what actually works

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.ui.component.AppSwitch
import com.mochyy.mochymusic.ui.component.PopupSheetState
import com.mochyy.mochymusic.ui.component.SheetLabel
import com.mochyy.mochymusic.ui.component.SheetOptionRow
import com.mochyy.mochymusic.ui.component.sheetHandleRoom
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.screens.audiolab.LabSegmented
import com.mochyy.mochymusic.ui.screens.audiolab.LabTextAction
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.utils.stableSystemBars
import com.mochyy.mochymusic.viewmodels.AppManagerViewModel

/** [onOpenModule] opens a row's module page; [onOpenGraph] is null when the sheet was opened from the graph itself */
fun PopupSheetState.showSlotSheet(
    slot: Slot,
    viewModel: AppManagerViewModel,
    onOpenModule: (String) -> Unit,
    onOpenGraph: (() -> Unit)? = null,
) {
    show { SlotSheetContent(slot, viewModel, onOpenModule, onOpenGraph) }
}

@Composable
private fun SlotSheetContent(
    slot: Slot,
    viewModel: AppManagerViewModel,
    onOpenModule: (String) -> Unit,
    onOpenGraph: (() -> Unit)?,
) {
    val slots by viewModel.slots.collectAsState()
    val view = slots[slot]
    val navBottom = WindowInsets.stableSystemBars.asPaddingValues().calculateBottomPadding()
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = sheetHandleRoom(), bottom = 16.dp + navBottom),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
            Column(Modifier.weight(1f)) {
                SheetLabel(stringResource(slot.title))
                Text(stringResource(slot.hint), fontFamily = InterFontFamily, fontSize = 12.sp, lineHeight = 16.sp, color = LabColors.Secondary)
            }
            // plugged in is the wire from the packs, the same switch as cutting it on the canvas
            AppSwitch(checked = view?.live == true, onCheckedChange = { viewModel.setPlugged(slot, it) }, modifier = Modifier.padding(start = 12.dp))
        }
        if (view == null || slot.switchOnly) return@Column
        if (slot == Slot.Lyrics) {
            LabSegmented(
                options = listOf(stringResource(R.string.slot_lyrics_best), stringResource(R.string.slot_lyrics_order)),
                selectedIndex = if (view.orderDecides) 1 else 0,
                onSelect = { viewModel.setLyricsOrderDecides(it == 1) },
                height = 40.dp,
                bordered = false,
            )
        }
        if (view.rows.isEmpty()) {
            Text(
                stringResource(R.string.slot_empty),
                fontFamily = InterFontFamily, fontSize = 13.sp, color = LabColors.Secondary,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        } else {
            StackList(
                rows = view.rows,
                ordered = slot.ordered,
                onReorder = { viewModel.reorder(slot, it) },
                onPause = if (slot == Slot.Accounts) null else { row, paused -> viewModel.setPaused(slot, row.id, paused) },
                onTap = { row -> row.moduleId?.let(onOpenModule) },
                onRemove = if (slot.ownedByGraph) { row -> viewModel.remove(slot, row.id) } else null,
            )
        }
        if (view.addable.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.slot_add),
                fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White,
                modifier = Modifier.padding(start = 4.dp),
            )
            view.addable.forEach { row ->
                SheetOptionRow(
                    title = row.name,
                    onClick = { viewModel.add(slot, row.id) },
                    leading = { StackIconView(row.icon, row.name, 32) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (slot.ordered && view.rows.size > 1) {
                LabTextAction(stringResource(R.string.slot_sort_by_what_works)) { viewModel.smartSort(slot) }
            }
            if (onOpenGraph != null) {
                LabTextAction(stringResource(R.string.slot_open_graph), R.drawable.navigate_next) { onOpenGraph() }
            }
        }
    }
}

@get:StringRes
val Slot.title: Int
    get() = when (this) {
        Slot.Search -> R.string.slot_search
        Slot.Home -> R.string.slot_home
        Slot.Queue -> R.string.slot_queue
        Slot.Stream -> R.string.slot_stream
        Slot.Download -> R.string.slot_download
        Slot.Lyrics -> R.string.slot_lyrics
        Slot.Info -> R.string.slot_info
        Slot.Covers -> R.string.slot_covers
        Slot.Canvas -> R.string.slot_canvas
        Slot.Accounts -> R.string.slot_accounts
        Slot.Sync -> R.string.slot_sync
        Slot.Import -> R.string.slot_import
        Slot.Share -> R.string.slot_share
        Slot.Looks -> R.string.slot_looks
        Slot.Fx -> R.string.slot_fx
        Slot.Picks -> R.string.slot_picks
        Slot.Artist -> R.string.slot_artist
        Slot.ArtistPhoto -> R.string.slot_artist_photo
        Slot.ArtistBanner -> R.string.slot_artist_banner
        Slot.ArtistMotion -> R.string.slot_artist_motion
        Slot.ArtistBadge -> R.string.slot_artist_badge
        Slot.ArtistBio -> R.string.slot_artist_bio
        Slot.AlbumInfo -> R.string.slot_album_info
    }

@get:StringRes
val Slot.hint: Int
    get() = when (this) {
        Slot.Search -> R.string.slot_search_hint
        Slot.Home -> R.string.slot_home_hint
        Slot.Queue -> R.string.slot_queue_hint
        Slot.Stream -> R.string.slot_stream_hint
        Slot.Download -> R.string.slot_download_hint
        Slot.Lyrics -> R.string.slot_lyrics_hint
        Slot.Info -> R.string.slot_info_hint
        Slot.Covers -> R.string.slot_covers_hint
        Slot.Canvas -> R.string.slot_canvas_hint
        Slot.Accounts -> R.string.slot_accounts_hint
        Slot.Sync -> R.string.slot_sync_hint
        Slot.Import -> R.string.slot_import_hint
        Slot.Share -> R.string.slot_share_hint
        Slot.Looks -> R.string.slot_looks_hint
        Slot.Fx -> R.string.slot_fx_hint
        Slot.Picks -> R.string.slot_picks_hint
        Slot.Artist -> R.string.slot_artist_hint
        Slot.ArtistPhoto -> R.string.slot_artist_photo_hint
        Slot.ArtistBanner -> R.string.slot_artist_banner_hint
        Slot.ArtistMotion -> R.string.slot_artist_motion_hint
        Slot.ArtistBadge -> R.string.slot_artist_badge_hint
        Slot.ArtistBio -> R.string.slot_artist_bio_hint
        Slot.AlbumInfo -> R.string.slot_album_info_hint
    }
