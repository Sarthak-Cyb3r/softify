// several links or files added at once: each one checked, the ones that can go in listed with their names, the ones that can't with why, and one tap adds them all

package com.mochyy.mochymusic.ui.screens.settings.modules

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.ModuleRegistry.LinkCheck
import com.mochyy.mochymusic.modules.pack.PreparedPack
import com.mochyy.mochymusic.ui.component.SheetPillButton
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.screens.search.SearchColors
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.viewmodels.ModulesViewModel

/** one link or file from a batch and what checking it found; [label] is what the person typed or picked, for the rows that failed */
internal data class BatchItem(val label: String, val result: LinkCheck)

/** whatever was pasted, split into links: one per line, or separated by spaces or commas, each kept once */
internal fun linksIn(text: String): List<String> =
    text.split(Regex("[\\s,]+")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** a picked file's own name, for its row when it turns out not to be a module */
internal fun fileLabel(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()

/** every link or file checked one after another, so a slow one never has the others racing it for the same cache */
internal suspend fun checkBatch(viewModel: ModulesViewModel, links: List<String>, files: List<Pair<Uri, String>>): List<BatchItem> =
    links.map { BatchItem(it, viewModel.check(it)) } + files.map { (uri, name) -> BatchItem(name, viewModel.checkZip(uri)) }

/** what a batch added, and the names of the ones that went wrong while adding */
internal data class BatchAdded(val ids: List<String>, val failed: List<String>)

// a pack in a batch goes in with what its maker picked, minus anything that can't be added, the same default the single pack sheet starts on
internal suspend fun installBatch(context: Context, viewModel: ModulesViewModel, items: List<BatchItem>): BatchAdded {
    val ids = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for (item in items) {
        when (val result = item.result) {
            is LinkCheck.Ready -> {
                val id = viewModel.install(result)
                if (id == null) failed += result.name else {
                    if (result.code != null) viewModel.acknowledgeScriptWarning(id)
                    ids += id
                }
            }
            is LinkCheck.ReadyPack -> {
                val prepared = result.prepared
                val chosen = prepared.bundled
                    .filter { it.entry.selectedByDefault && bundledProblem(context, it, viewModel.storeReady) { id -> viewModel.isTaken(prepared.index.packId, id) } == null }
                    .map { it.entry }
                val added = viewModel.installPack(prepared, chosen)
                val first = added?.providerIds?.firstOrNull()
                if (first == null) failed += prepared.index.name else ids += first
            }
            else -> Unit
        }
    }
    return BatchAdded(ids, failed)
}

/** the batch's staged packs, dropped when it's cancelled so they don't sit in the cache */
internal fun List<BatchItem>.dropStaged() = forEach { (it.result as? LinkCheck.ReadyPack)?.prepared?.stagedFile?.delete() }

private val BatchItem.addable: Boolean get() = result is LinkCheck.Ready || result is LinkCheck.ReadyPack

/** the list a batch shows before anything goes in: names that can be added, and plain reasons for the rest */
@Composable
internal fun ConfirmBatch(items: List<BatchItem>, adding: Boolean, onAdd: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val ready = items.count { it.addable }
    val hasCode = items.any { (it.result as? LinkCheck.Ready)?.code != null }
    val hasCommunityPack = items.any { (it.result as? LinkCheck.ReadyPack)?.prepared?.official == false }

    Text(
        if (ready == items.size) pluralStringResource(R.plurals.modules_batch_all_ready, ready, ready)
        else stringResource(R.string.modules_batch_some_ready, ready, items.size),
        color = SearchColors.Secondary, fontSize = 14.sp, lineHeight = 20.sp,
    )
    Spacer(Modifier.height(14.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LabColors.Card).padding(vertical = 6.dp),
    ) {
        items.forEach { item -> BatchRow(item, problem = linkProblem(context, item.result)) }
    }
    if (hasCode) {
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.modules_confirm_code_note), color = Color(0xFFFFB340), fontSize = 12.5.sp, lineHeight = 17.sp)
    }
    if (hasCommunityPack) {
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.modules_pack_trust_body), color = Color(0xFFFFB340), fontSize = 12.5.sp, lineHeight = 17.sp)
    }
    Spacer(Modifier.height(16.dp))
    SheetPillButton(
        text = if (adding) stringResource(R.string.modules_batch_adding) else pluralStringResource(R.plurals.modules_batch_add, ready, ready),
        onClick = onAdd,
        enabled = !adding && ready > 0,
    )
    Text(
        stringResource(R.string.modules_cancel),
        color = SearchColors.Secondary,
        fontSize = 14.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !adding, onClick = onCancel)
            .padding(vertical = 10.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun BatchRow(item: BatchItem, problem: String?) {
    val result = item.result
    val pack = (result as? LinkCheck.ReadyPack)?.prepared
    val ready = result as? LinkCheck.Ready
    val name = ready?.name ?: pack?.index?.name ?: item.label
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ModuleLogo(ready?.from ?: pack?.index?.packId ?: item.label, name, size = 38)
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                problem ?: when {
                    pack != null -> packLine(pack)
                    ready?.alreadyAdded == true -> stringResource(R.string.modules_batch_update)
                    else -> ready?.from.orEmpty()
                },
                color = if (problem != null) ProblemColor else SearchColors.Secondary,
                fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = if (problem != null) 4 else 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun packLine(pack: PreparedPack): String = stringResource(
    if (pack.official) R.string.modules_batch_pack_verified else R.string.modules_batch_pack_community,
    pack.index.providers.size,
)

/** a pack the checker turned down, said in words people can act on instead of the checker's own */
internal fun plainPackProblem(context: Context, reason: String): String {
    val text = reason.lowercase()
    val api = Regex("module api (\\d+), mochy expects api (\\d+)").find(text)
    val id = when {
        text.contains("couldn't be read") || text.contains("does not exist") -> R.string.modules_pack_unreadable
        text.contains("exceeds") -> R.string.modules_pack_too_big
        text.contains("unsupported pack format") -> R.string.modules_pack_too_new
        api != null -> if (api.groupValues[1].toInt() > api.groupValues[2].toInt()) R.string.modules_pack_too_new else R.string.modules_pack_too_old
        text.contains("truncated") || text.contains("checksum") || text.contains("mismatch") || text.contains("missing") ||
            text.contains("unindexed") || text.contains("corrupted") -> R.string.modules_pack_damaged
        text.contains("unsafe entry") || text.contains("too many entries") -> R.string.modules_pack_unsafe
        text.contains("no providers") || text.contains("no compiled code") || text.contains("no code") -> R.string.modules_pack_empty
        text.contains("native libraries") -> R.string.modules_pack_native
        text.contains("android 8.1") -> R.string.modules_pack_needs_81
        text.contains("android 8") -> R.string.modules_pack_needs_8
        text.contains("wants the id") -> return context.getString(
            R.string.modules_pack_id_taken,
            Regex("'([^']+)'").find(reason)?.groupValues?.get(1).orEmpty(),
        )
        else -> R.string.modules_pack_unknown_problem
    }
    return context.getString(id)
}
