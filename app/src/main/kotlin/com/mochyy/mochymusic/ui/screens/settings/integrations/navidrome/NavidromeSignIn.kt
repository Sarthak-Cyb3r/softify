// navidrome's own sign in: your server's link, your name and password, sent straight to the module

package com.mochyy.mochymusic.ui.screens.settings.integrations.navidrome

import android.widget.Toast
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.AllowHttpKey
import com.mochyy.mochymusic.constants.AllowLocalNetworkKey
import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.ui.screens.settings.SecuritySettingsRoute
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCard
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCardTitle
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordColors
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordTextField
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.viewmodels.ModulesViewModel
import kotlinx.coroutines.launch

/** the server form a signed-out navidrome shows: link, name, password and which way to sign in */
@Composable
internal fun NavidromeSignInForm(
    navController: NavController,
    modulesViewModel: ModulesViewModel,
    onConnected: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = stringResource(R.string.integration_navidrome_name)
    val (allowHttp) = rememberPreference(AllowHttpKey, defaultValue = false)
    val (allowLocalNet) = rememberPreference(AllowLocalNetworkKey, defaultValue = false)
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var legacyAuth by rememberSaveable { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var connectError by remember { mutableStateOf<String?>(null) }

    val trimmedUrl = serverUrl.trim()
    val needsHttpHint = trimmedUrl.startsWith("http://", ignoreCase = true) && !allowHttp
    val looksLocal = trimmedUrl.contains("192.168.") || trimmedUrl.contains("10.") ||
        trimmedUrl.contains("100.") || trimmedUrl.contains(".local") || trimmedUrl.contains(".ts.net")
    val needsLocalHint = looksLocal && !allowLocalNet

    DiscordCard {
        DiscordCardTitle(stringResource(R.string.navidrome_connect_title))
        Spacer(Modifier.height(10.dp))
        DiscordTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it; connectError = null },
            hint = stringResource(R.string.navidrome_url_hint),
        )
        Spacer(Modifier.height(8.dp))
        DiscordTextField(
            value = username,
            onValueChange = { username = it; connectError = null },
            hint = stringResource(R.string.navidrome_username_hint),
        )
        Spacer(Modifier.height(8.dp))
        DiscordTextField(
            value = password,
            onValueChange = { password = it; connectError = null },
            hint = stringResource(R.string.navidrome_password_hint),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val tokenSelected = !legacyAuth
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (tokenSelected) Color.White else DiscordColors.Field)
                    .clickable { legacyAuth = false },
            ) {
                Text(
                    text = stringResource(R.string.navidrome_auth_token),
                    color = if (tokenSelected) Color.Black else DiscordColors.Secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (!tokenSelected) Color.White else DiscordColors.Field)
                    .clickable { legacyAuth = true },
            ) {
                Text(
                    text = stringResource(R.string.navidrome_auth_legacy),
                    color = if (!tokenSelected) Color.Black else DiscordColors.Secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (needsHttpHint || needsLocalHint) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x33FFB340))
                    .clickable { navController.navigate(SecuritySettingsRoute) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.navidrome_network_hint),
                    color = Color(0xFFFFD580),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }

        connectError?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = err,
                color = Color(0xFFFF6961),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }

        Spacer(Modifier.height(12.dp))
        val canSubmit = !connecting && serverUrl.isNotBlank() && username.isNotBlank() && password.isNotEmpty()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .background(if (canSubmit) Color.White else DiscordColors.Field)
                .clickable(enabled = canSubmit) {
                    connecting = true
                    connectError = null
                    scope.launch {
                        val result = modulesViewModel.connectNavidrome(
                            serverUrl = serverUrl.trim(),
                            username = username.trim(),
                            password = password,
                            legacyAuth = legacyAuth,
                        )
                        connecting = false
                        when (result) {
                            is AccountState.SignedIn -> {
                                password = ""
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.module_signed_in, name),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onConnected()
                            }
                            is AccountState.Expired -> connectError = result.reason
                            AccountState.SignedOut -> connectError = context.getString(R.string.navidrome_connect_failed)
                        }
                    }
                },
        ) {
            if (connecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.navidrome_connecting),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.navidrome_connect_button),
                    color = if (canSubmit) Color.Black else DiscordColors.Secondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
