// the pieces of a service's manage page: the hero card, the pack-missing card, the small pills, the link paste card and the tabs

package com.mochyy.mochymusic.ui.screens.settings.integrations

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCard
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCardTitle
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordColors
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordTextField
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.viewmodels.IntegrationTab
import com.mochyy.mochymusic.viewmodels.ServiceIntegrationUiState

@Composable
internal fun PackMissingHeroCard(
    title: String,
    highlights: String,
    @DrawableRes brandIcon: Int,
    brandTint: Color,
    onOpenModules: () -> Unit,
) {
    DiscordCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Image(
                painter = painterResource(brandIcon),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(brandTint),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.svc_pack_missing_title, title),
                    color = DiscordColors.Primary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.svc_pack_missing_body, title),
                    color = DiscordColors.Secondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (highlights.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = highlights,
                color = DiscordColors.Primary.copy(alpha = 0.85f),
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable(onClick = onOpenModules),
        ) {
            Text(
                text = stringResource(R.string.svc_pack_install_button),
                color = Color.Black,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServiceAccountHeroCard(
    title: String,
    @DrawableRes brandIcon: Int,
    brandTint: Color,
    state: ServiceIntegrationUiState,
    onCopyProfileLink: (String) -> Unit,
    onOpenModuleSettings: () -> Unit,
) {
    val acct = state.accountState
    val profile = state.profile
    val signedIn = acct is AccountState.SignedIn
    val expired = acct as? AccountState.Expired
    val lastSyncedRel = remember(state.syncStatus.lastSyncedAtSec) {
        state.syncStatus.lastSyncedAtSec.takeIf { it > 0L }?.let { sec ->
            DateUtils.getRelativeTimeSpanString(
                sec * 1000L,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE,
            ).toString()
        }
    }

    DiscordCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (!profile?.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = profile?.avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(DiscordColors.Field),
                )
            } else {
                Image(
                    painter = painterResource(brandIcon),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(brandTint),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = when {
                        signedIn -> profile?.displayName?.takeIf { it.isNotBlank() } ?: title
                        expired != null -> expired.reason
                        else -> stringResource(R.string.svc_integration_not_connected)
                    },
                    color = DiscordColors.Primary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    signedIn -> listOfNotNull(
                        profile?.handle?.takeIf { it.isNotBlank() && it != profile.displayName },
                        profile?.region?.takeIf { it.isNotBlank() },
                        lastSyncedRel?.let { stringResource(R.string.yt_integration_synced_ago, it) },
                    ).joinToString(" · ").ifBlank { acct.label }
                    expired != null -> stringResource(R.string.svc_integration_sign_in, title)
                    else -> title
                }
                Text(
                    text = sub,
                    color = DiscordColors.Secondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            profile?.profileUrl?.takeIf { signedIn }?.let { profileUrl ->
                IconButton(onClick = { onCopyProfileLink(profileUrl) }) {
                    Icon(
                        painter = painterResource(R.drawable.link),
                        contentDescription = stringResource(R.string.svc_integration_copy_link),
                        tint = DiscordColors.Secondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BadgeChip(
                text = when {
                    signedIn -> stringResource(R.string.integration_connected)
                    expired != null -> expired.reason
                    else -> stringResource(R.string.svc_integration_not_connected)
                },
                dotColor = when {
                    signedIn -> ConnectedGreen
                    expired != null -> WarningAmber
                    else -> Color.White.copy(alpha = 0.3f)
                },
            )
            profile?.planLabel?.takeIf { signedIn }?.let { plan ->
                BadgeChip(text = plan, dotColor = null)
            }
            if (signedIn && state.syncStatus.archivedHistoryCount > 0) {
                BadgeChip(
                    text = stringResource(R.string.svc_integration_archived_count, state.syncStatus.archivedHistoryCount),
                    dotColor = null,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(DiscordColors.FieldSelected)
                    .clickable(onClick = onOpenModuleSettings)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.svc_integration_module_settings),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
internal fun BadgeChip(text: String, dotColor: Color?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(DiscordColors.Field)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = DiscordColors.Primary.copy(alpha = 0.85f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun CompactPillAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    textColor: Color = Color.White,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(DiscordColors.Card)
            .clickable(enabled = !loading, onClick = onClick)
            .padding(horizontal = 10.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
        } else {
            Text(
                text = text,
                color = textColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ServiceLinkPasteCard(
    serviceName: String,
    value: String,
    resolving: Boolean,
    error: String?,
    onValueChange: (String) -> Unit,
    onImport: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    DiscordCard {
        DiscordCardTitle(stringResource(R.string.svc_integration_paste_link_title))
        Spacer(Modifier.height(10.dp))
        DiscordTextField(
            value = value,
            onValueChange = onValueChange,
            hint = stringResource(R.string.svc_integration_paste_link_hint, serviceName),
        )
        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                color = DangerRed,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(DiscordColors.Field)
                    .clickable(enabled = !resolving) {
                        clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let(onValueChange)
                    },
            ) {
                Text(
                    text = stringResource(R.string.svc_integration_paste_button),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            val canImport = value.isNotBlank() && !resolving
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(if (canImport) Color.White else DiscordColors.FieldSelected)
                    .clickable(enabled = canImport, onClick = onImport),
            ) {
                if (resolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.svc_integration_import_button),
                        color = if (canImport) Color.Black else DiscordColors.Secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ServiceSegmentedTabs(
    selected: IntegrationTab,
    onSelect: (IntegrationTab) -> Unit,
    tabs: List<IntegrationTab>,
) {
    val labels = mapOf(
        IntegrationTab.Playlists to stringResource(R.string.svc_integration_tab_playlists),
        IntegrationTab.Albums to stringResource(R.string.svc_integration_tab_albums),
        IntegrationTab.History to stringResource(R.string.svc_integration_tab_all_history),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(CircleShape)
            .background(DiscordColors.Field)
            .padding(4.dp),
    ) {
        tabs.forEach { tab ->
            val label = labels.getValue(tab)
            val active = tab == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (active) DiscordColors.FieldSelected else Color.Transparent)
                    .clickable { onSelect(tab) },
            ) {
                Text(
                    text = label,
                    color = if (active) DiscordColors.Primary else DiscordColors.Secondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
