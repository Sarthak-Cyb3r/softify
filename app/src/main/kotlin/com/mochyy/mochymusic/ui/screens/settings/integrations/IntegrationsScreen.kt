// mochy → settings → integrations: the services mochy itself talks to; music accounts from modules live in the app graph now

package com.mochyy.mochymusic.ui.screens.settings.integrations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.AccountNameKey
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SlotCandidates
import com.mochyy.mochymusic.scrobble.ScrobbleSite
import com.mochyy.mochymusic.ui.screens.settings.appmanager.appManagerRoute
import com.mochyy.mochymusic.ui.component.SubSettingsScaffold
import com.mochyy.mochymusic.ui.screens.settings.importsync.YouTubeSyncRoute
import com.mochyy.mochymusic.ui.screens.settings.importsync.rememberYouTubeSignedIn
import com.mochyy.mochymusic.ui.screens.settings.integrations.backup.BackupRoute
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordRoute
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.viewmodels.ModulesViewModel

const val IntegrationsRoute = "integrations_settings"

// brand tile colours so round logos read as crisp tiles
private val YouTubeMusicRed = Color(0xFFFF0000)
// the music accounts row has no one brand, so its node mark sits on the graph's account red
private val MusicAccountsTile = Color(0xFFB5523B)
// backup has no brand of its own, so its white cloud sits on a plain blue tile
private val BackupBlue = Color(0xFF2F7CF6)

@Composable
fun IntegrationsScreen(navController: NavController, modules: ModulesViewModel = hiltViewModel()) {
    val entries by modules.entries.collectAsState()
    // a row only shows once something installed can back it: the catalog for youtube music, an account module for the rest
    val hasCatalog = remember(entries) { entries.any { SlotCandidates.isCatalog(it.module) } }
    val accounts = remember(entries) { entries.filter { SlotCandidates.integration(it.module) != null }.map { it.module.info.name } }
    val ytSignedIn = rememberYouTubeSignedIn()
    val ytName by rememberPreference(AccountNameKey, "")
    val ytDesc = if (ytSignedIn) {
        ytName.takeIf { it.isNotBlank() }?.let { stringResource(R.string.integration_connected_as, it) }
            ?: stringResource(R.string.integration_connected)
    } else {
        stringResource(R.string.module_youtube_desc)
    }

    SubSettingsScaffold(
        title = stringResource(R.string.integrations),
        onBack = { navController.navigateUp() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasCatalog) {
                IntegrationRow(
                    name = stringResource(R.string.module_youtube_name),
                    description = ytDesc,
                    icon = R.drawable.provider_youtube_music,
                    iconBackground = YouTubeMusicRed,
                    onClick = { navController.navigate(YouTubeSyncRoute) },
                )
            }
            // the accounts your modules bring, named; their slots and manage pages are in app manager
            if (accounts.isNotEmpty()) {
                IntegrationRow(
                    name = stringResource(R.string.integration_music_accounts),
                    description = accountsLine(accounts),
                    icon = R.drawable.network_node,
                    iconBackground = MusicAccountsTile,
                    iconPadding = 7.dp,
                    onClick = { navController.navigate(appManagerRoute(Slot.Accounts)) },
                )
            }
            IntegrationRow(
                name = "Discord",
                description = stringResource(R.string.integration_discord_desc),
                icon = R.drawable.integration_discord,
                onClick = { navController.navigate(DiscordRoute) },
            )
            IntegrationRow(
                name = ScrobbleSite.LASTFM.label,
                description = stringResource(R.string.integration_scrobbling_desc, ScrobbleSite.LASTFM.label),
                icon = R.drawable.integration_lastfm,
                onClick = { navController.navigate(scrobbleServiceRoute(ScrobbleSite.LASTFM)) },
            )
            IntegrationRow(
                name = ScrobbleSite.LIBREFM.label,
                description = stringResource(R.string.integration_scrobbling_desc, ScrobbleSite.LIBREFM.label),
                icon = R.drawable.integration_librefm,
                onClick = { navController.navigate(scrobbleServiceRoute(ScrobbleSite.LIBREFM)) },
            )
            IntegrationRow(
                name = ScrobbleSite.LISTENBRAINZ.label,
                description = stringResource(R.string.integration_scrobbling_desc, ScrobbleSite.LISTENBRAINZ.label),
                icon = R.drawable.integration_listenbrainz,
                onClick = { navController.navigate(scrobbleServiceRoute(ScrobbleSite.LISTENBRAINZ)) },
            )
            IntegrationRow(
                name = stringResource(R.string.integration_backup_name),
                description = stringResource(R.string.integration_backup_desc),
                icon = R.drawable.backup,
                iconBackground = BackupBlue,
                iconPadding = 7.dp,
                onClick = { navController.navigate(BackupRoute) },
            )
        }

        Spacer(Modifier.height(140.dp))
    }
}

// the installed accounts by name: one, two, or the first two and how many more
@Composable
private fun accountsLine(names: List<String>): String = when (names.size) {
    1 -> stringResource(R.string.integration_music_accounts_one, names[0])
    2 -> stringResource(R.string.integration_music_accounts_two, names[0], names[1])
    else -> pluralStringResource(R.plurals.integration_music_accounts_more, names.size - 2, names[0], names[1], names.size - 2)
}
