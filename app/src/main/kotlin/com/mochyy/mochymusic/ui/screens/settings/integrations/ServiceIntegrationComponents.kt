// the manage page every integration module opens on, from the app graph, its module page or music accounts

package com.mochyy.mochymusic.ui.screens.settings.integrations

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.ui.component.DefaultDialog
import com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState
import com.mochyy.mochymusic.ui.component.SubSettingsScaffold
import com.mochyy.mochymusic.ui.screens.settings.importsync.PendingImportHost
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCard
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordColors
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordSectionTitle
import com.mochyy.mochymusic.ui.screens.settings.modules.ModulesRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.moduleRoute
import com.mochyy.mochymusic.ui.screens.settings.modules.showModuleSignInSheet
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.viewmodels.ImportSyncViewModel
import com.mochyy.mochymusic.viewmodels.IntegrationTab
import com.mochyy.mochymusic.viewmodels.ModulesViewModel
import com.mochyy.mochymusic.viewmodels.ServiceIntegrationUiState
import com.mochyy.mochymusic.viewmodels.ServiceIntegrationViewModel

internal val ConnectedGreen = Color(0xFF34C759)
internal val WarningAmber = Color(0xFFFFB340)
internal val DangerRed = Color(0xFFFF453A)

/** a service's manage page: its account, sync unless it only imports, the link paste card and its library; every integration module shares it */
@Composable
internal fun ServiceIntegrationPage(
    serviceId: String,
    title: String,
    subtitle: String,
    @DrawableRes brandIcon: Int,
    brandTint: Color,
    navController: NavController,
    packHighlights: String = "",
    showLinkPaste: Boolean = true,
    /** false for a service that only imports: no sync button and no history tab */
    syncs: Boolean = true,
    backLabel: String? = null,
    customSignInContent: (@Composable (onConnected: () -> Unit) -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
    viewModel: ServiceIntegrationViewModel = hiltViewModel(),
    modulesViewModel: ModulesViewModel = hiltViewModel(),
    importViewModel: ImportSyncViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val overlay = LocalZoomOutOverlayState.current
    val playerConnection = LocalPlayerConnection.current
    val state by viewModel.state.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }

    LaunchedEffect(serviceId) {
        viewModel.bind(serviceId)
    }

    fun startSignIn() {
        val mod = viewModel.module(serviceId) ?: return
        overlay.showModuleSignInSheet(mod, modulesViewModel) { result ->
            val msg = when (result) {
                is AccountState.SignedIn -> context.getString(R.string.module_signed_in, title)
                is AccountState.Expired -> context.getString(R.string.module_sign_in_refused, title, result.reason)
                AccountState.SignedOut -> context.getString(R.string.module_sign_in_refused, title, "")
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.onSignedInComplete()
        }
    }

    val isSignedIn = state.installed && state.accountState is AccountState.SignedIn

    SubSettingsScaffold(
        title = title,
        backLabel = backLabel,
        onBack = { navController.navigateUp() },
    ) {
        IntegrationPageSubtitle(subtitle)

        if (!state.installed) {
            PackMissingHeroCard(
                title = title,
                highlights = packHighlights,
                brandIcon = brandIcon,
                brandTint = brandTint,
                onOpenModules = { navController.navigate(ModulesRoute) },
            )
        } else {
            // Account hero card
            ServiceAccountHeroCard(
                title = title,
                brandIcon = brandIcon,
                brandTint = brandTint,
                state = state,
                onCopyProfileLink = { url -> viewModel.copyLink(url, title) },
                onOpenModuleSettings = { navController.navigate(moduleRoute(serviceId)) },
            )

            Spacer(Modifier.height(12.dp))

            // Primary sign-in or Sync + Refresh/Verify/Sign-out bar
            if (!isSignedIn) {
                if (customSignInContent != null) {
                    customSignInContent { viewModel.onSignedInComplete() }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = ::startSignIn),
                    ) {
                        Text(
                            text = stringResource(R.string.svc_integration_sign_in, title),
                            color = Color.Black,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else if (syncs) {
                val syncing = state.syncStatus.running
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(if (syncing) DiscordColors.FieldSelected else Color.White)
                        .clickable(enabled = !syncing, onClick = viewModel::syncNow),
                ) {
                    if (syncing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = state.syncStatus.label.ifBlank { stringResource(R.string.svc_integration_sync_now) },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.sync),
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.svc_integration_sync_now),
                                color = Color.Black,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                state.syncStatus.message?.takeIf { it.isNotBlank() }?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = msg,
                        color = DiscordColors.Secondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CompactPillAction(
                        text = stringResource(R.string.svc_integration_refresh),
                        loading = state.loadingTab,
                        onClick = viewModel::refreshActiveTab,
                        modifier = Modifier.weight(1f),
                    )
                    CompactPillAction(
                        text = stringResource(R.string.svc_integration_verify),
                        loading = state.verifying,
                        onClick = viewModel::verifyAccount,
                        modifier = Modifier.weight(1f),
                    )
                    CompactPillAction(
                        text = stringResource(R.string.svc_integration_sign_out),
                        textColor = DangerRed,
                        onClick = { confirmSignOut = true },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (extraContent != null) {
                Spacer(Modifier.height(10.dp))
                extraContent()
            }
        }

        // Quick link paste & import card (works even when signed out or pack not installed!)
        if (showLinkPaste) {
            Spacer(Modifier.height(14.dp))
            ServiceLinkPasteCard(
                serviceName = title,
                value = state.linkInput,
                resolving = state.linkResolving,
                error = state.linkError,
                onValueChange = viewModel::updateLinkInput,
                onImport = {
                    viewModel.resolveLinkInput { parsed, sourceLabel ->
                        importViewModel.offer(parsed, sourceLabel)
                    }
                },
            )
        }

        // Signed-in library explorer (Playlists / Albums / All-Time History)
        if (isSignedIn) {
            DiscordSectionTitle(title)
            ServiceSegmentedTabs(
                selected = state.selectedTab,
                onSelect = viewModel::selectTab,
                tabs = if (syncs) IntegrationTab.entries else listOf(IntegrationTab.Playlists, IntegrationTab.Albums),
            )
            Spacer(Modifier.height(12.dp))

            when {
                state.loadingTab && !hasContentForTab(state) -> {
                    DiscordCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.svc_integration_loading, title),
                                color = DiscordColors.Secondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                state.tabError != null -> {
                    DiscordCard {
                        Text(
                            text = state.tabError.orEmpty(),
                            color = DiscordColors.Secondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        CompactPillAction(
                            text = stringResource(R.string.svc_integration_refresh),
                            onClick = viewModel::refreshActiveTab,
                        )
                    }
                }

                else -> {
                    when (state.selectedTab) {
                        IntegrationTab.Playlists -> PlaylistsSection(
                            playlists = state.playlists,
                            preparingImport = state.preparingImport,
                            onOpen = viewModel::openPlaylist,
                            onCopyLink = { url, name -> viewModel.copyLink(url, name) },
                            onImport = { playlist ->
                                viewModel.importPlaylist(playlist) { parsed, label ->
                                    importViewModel.offer(parsed, label)
                                }
                            },
                        )

                        IntegrationTab.Albums -> AlbumsSection(
                            albums = state.albums,
                            preparingImport = state.preparingImport,
                            onOpen = viewModel::openAlbum,
                            onCopyLink = { url, name -> viewModel.copyLink(url, name) },
                            onImport = { album ->
                                viewModel.importAlbum(album) { parsed, label ->
                                    importViewModel.offer(parsed, label)
                                }
                            },
                        )

                        IntegrationTab.History -> AllTimeHistorySection(
                            archived = state.archivedHistory,
                            syncing = state.syncStatus.running,
                            supportsRadio = state.supportsRadio,
                            busyTrackKey = state.busyTrackKey,
                            trackBusyKey = viewModel::trackBusyKey,
                            onSyncHistory = viewModel::syncHistoryNow,
                            onPlayTrack = { track -> viewModel.playTrack(track, playerConnection) },
                            onSmartRadio = { track -> viewModel.startSmartRadio(track, playerConnection) },
                            onCopyLink = { url, name -> viewModel.copyLink(url, name) },
                            onImportAll = {
                                viewModel.importHistoryAsPlaylist { parsed, label ->
                                    importViewModel.offer(parsed, label)
                                }
                            },
                        )
                    }
                }
            }
        } else if (state.installed) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.svc_integration_signed_out_hint),
                color = DiscordColors.Secondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
            )
        }

        Spacer(Modifier.height(140.dp))
    }

    state.preview?.let { preview ->
        CollectionPreviewDialog(
            preview = preview,
            preparingImport = state.preparingImport,
            onDismiss = viewModel::closePreview,
            onPlayTrack = { track -> viewModel.playTrack(track, playerConnection) },
            onCopyLink = { url, name -> viewModel.copyLink(url, name) },
            onImportCollection = {
                preview.playlist?.let { pl ->
                    viewModel.closePreview()
                    viewModel.importPlaylist(pl, preview.tracks) { parsed, label ->
                        importViewModel.offer(parsed, label)
                    }
                }
                preview.album?.let { alb ->
                    viewModel.closePreview()
                    viewModel.importAlbum(alb, preview.tracks) { parsed, label ->
                        importViewModel.offer(parsed, label)
                    }
                }
            },
        )
    }

    if (confirmSignOut) {
        DefaultDialog(
            onDismiss = { confirmSignOut = false },
            horizontalAlignment = Alignment.Start,
            title = { Text(stringResource(R.string.svc_integration_sign_out_title, title)) },
            buttons = {
                TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.yt_sync_cancel)) }
                TextButton(onClick = {
                    confirmSignOut = false
                    viewModel.signOut()
                }) { Text(stringResource(R.string.svc_integration_sign_out)) }
            },
        ) {
            Text(
                text = stringResource(R.string.svc_integration_sign_out_body, title),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }

    PendingImportHost(viewModel = importViewModel, navController = navController)
}

private fun hasContentForTab(state: ServiceIntegrationUiState): Boolean = when (state.selectedTab) {
    IntegrationTab.Playlists -> state.playlists.isNotEmpty()
    IntegrationTab.Albums -> state.albums.isNotEmpty()
    IntegrationTab.History -> state.archivedHistory.isNotEmpty() || state.history.isNotEmpty()
}
