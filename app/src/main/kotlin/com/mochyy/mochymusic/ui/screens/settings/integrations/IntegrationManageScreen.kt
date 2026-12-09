// one service's manage page (apple music, spotify, navidrome or any integration module): its account and library, where the app graph uses it, and what syncs

package com.mochyy.mochymusic.ui.screens.settings.integrations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.AppleMusicSyncHistoryKey
import com.mochyy.mochymusic.constants.AppleMusicSyncLikesKey
import com.mochyy.mochymusic.constants.AppleMusicSyncPlaylistsKey
import com.mochyy.mochymusic.constants.NavidromeSyncHistoryKey
import com.mochyy.mochymusic.constants.NavidromeSyncLikesKey
import com.mochyy.mochymusic.constants.NavidromeSyncPlaylistsKey
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SlotRows
import com.mochyy.mochymusic.modules.graph.SlotView
import com.mochyy.mochymusic.ui.component.AppSwitch
import com.mochyy.mochymusic.ui.screens.settings.appmanager.GraphColors
import com.mochyy.mochymusic.ui.screens.settings.appmanager.appManagerRoute
import com.mochyy.mochymusic.ui.screens.settings.appmanager.title
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCard
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordColors
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordSectionTitle
import com.mochyy.mochymusic.ui.screens.settings.integrations.navidrome.NavidromeSignInForm
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.viewmodels.AppManagerViewModel
import com.mochyy.mochymusic.viewmodels.ModulesViewModel

const val IntegrationManageRoutePattern = "integration/{id}"

fun integrationManageRoute(id: String) = "integration/${android.net.Uri.encode(id)}"

@Composable
fun IntegrationManageScreen(
    navController: NavController,
    serviceId: String,
    modulesViewModel: ModulesViewModel = hiltViewModel(),
    appManager: AppManagerViewModel = hiltViewModel(),
) {
    val entries by modulesViewModel.entries.collectAsState()
    val slots by appManager.slots.collectAsState()
    val entry = entries.firstOrNull { it.id == serviceId }
    val name = entry?.module?.info?.name ?: serviceId
    // it can sync when the sync to slot would take it; spotify only imports now
    val syncs = slots[Slot.Sync]?.let { view -> (view.rows + view.addable).any { it.id == serviceId } } == true

    ServiceIntegrationPage(
        serviceId = serviceId,
        title = name,
        subtitle = stringResource(subtitleOf(serviceId)),
        brandIcon = SlotRows.builtInLogo(serviceId) ?: R.drawable.integration,
        brandTint = tintOf(serviceId),
        navController = navController,
        showLinkPaste = serviceId != ServiceIds.NAVIDROME,
        syncs = syncs,
        customSignInContent = if (serviceId == ServiceIds.NAVIDROME) {
            { onConnected -> NavidromeSignInForm(navController, modulesViewModel, onConnected) }
        } else null,
        extraContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UsedIn(serviceId, slots) { slot -> navController.navigate(appManagerRoute(slot)) }
                if (syncs) WhatSyncs(serviceId)
            }
        },
    )
}

// the slots this service sits in, as chips; a tap opens app manager on that node
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsedIn(serviceId: String, slots: Map<Slot, SlotView>, onOpen: (Slot) -> Unit) {
    val used = slots.values.filter { view -> view.rows.any { it.id == serviceId && !it.paused } }.map { it.slot }
    DiscordSectionTitle(stringResource(R.string.integration_used_in))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        used.forEach { slot ->
            Row(
                Modifier.clip(CircleShape).background(DiscordColors.Field).clickable { onOpen(slot) }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(GraphColors.of(slot)))
                Spacer(Modifier.width(7.dp))
                Text(stringResource(slot.title), color = DiscordColors.Primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        Row(
            Modifier.clip(CircleShape).background(DiscordColors.Field).clickable { onOpen(Slot.Accounts) }.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.slot_open_graph), color = DiscordColors.Secondary, fontSize = 13.sp)
        }
    }
}

// what keeps in step while the service is in sync to, one switch each
@Composable
private fun WhatSyncs(serviceId: String) {
    val keys = syncKeysOf(serviceId) ?: return
    DiscordSectionTitle(stringResource(R.string.integration_what_syncs))
    DiscordCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SyncSwitch(stringResource(R.string.svc_sync_likes_title), keys[0])
            SyncSwitch(stringResource(R.string.svc_sync_playlists_title), keys[1])
            SyncSwitch(stringResource(R.string.svc_sync_history_title), keys[2])
        }
    }
}

@Composable
private fun SyncSwitch(title: String, key: Preferences.Key<Boolean>) {
    val (on, setOn) = rememberPreference(key, defaultValue = true)
    Row(Modifier.fillMaxWidth().clickable { setOn(!on) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = DiscordColors.Primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        AppSwitch(checked = on, onCheckedChange = setOn)
    }
}

// likes, playlists, history
private fun syncKeysOf(serviceId: String): List<Preferences.Key<Boolean>>? = when (serviceId) {
    ServiceIds.APPLE_MUSIC -> listOf(AppleMusicSyncLikesKey, AppleMusicSyncPlaylistsKey, AppleMusicSyncHistoryKey)
    ServiceIds.NAVIDROME -> listOf(NavidromeSyncLikesKey, NavidromeSyncPlaylistsKey, NavidromeSyncHistoryKey)
    else -> null
}

private fun subtitleOf(serviceId: String): Int = when (serviceId) {
    ServiceIds.APPLE_MUSIC -> R.string.apple_integration_subtitle
    ServiceIds.SPOTIFY -> R.string.spotify_integration_subtitle
    ServiceIds.NAVIDROME -> R.string.navidrome_integration_subtitle
    else -> R.string.integration_module_subtitle
}

// brand tiles so round logos read as crisp tiles
private fun tintOf(serviceId: String): Color = when (serviceId) {
    ServiceIds.APPLE_MUSIC -> Color(0xFFFA233B)
    ServiceIds.SPOTIFY -> Color(0xFF1DB954)
    ServiceIds.NAVIDROME -> Color(0xFF0084FF)
    else -> Color(0xFF3A3A40)
}
