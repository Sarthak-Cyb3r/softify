// settings → module manager: the store, a tile per kind of module, the app's nodes, and a way to add more

package com.mochyy.mochymusic.ui.screens.settings.modules

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.ModuleCategories
import com.mochyy.mochymusic.modules.ModuleCategory
import com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState
import com.mochyy.mochymusic.ui.component.hubCard
import com.mochyy.mochymusic.ui.component.rememberResourcePainter
import com.mochyy.mochymusic.ui.screens.settings.appmanager.appManagerRoute
import com.mochyy.mochymusic.ui.screens.settings.devspace.openDevUrl
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.ui.utils.stableStatusBars
import com.mochyy.mochymusic.ui.utils.stableSystemBars
import com.mochyy.mochymusic.viewmodels.ModulesViewModel

const val ModulesRoute = "modules"
const val ModuleRoutePattern = "module/{id}"
fun moduleRoute(id: String) = "module/${android.net.Uri.encode(id)}"

/** how to make a module, the guide on mochy's wiki */
const val ModuleDocsUrl = "https://realidkroo.github.io/Mochy-Music/wiki/#modules-types"

private val HubTileColor = Color(0xFF1A1A1D)

/** the shelves the hub shows, in the mockup's order */
private val HubShelves = listOf(
    ModuleCategory.Looks, ModuleCategory.Sources, ModuleCategory.Packs,
    ModuleCategory.Integrations, ModuleCategory.AudioFx, ModuleCategory.Minigames,
)

@Composable
fun ModulesScreen(navController: NavController, viewModel: ModulesViewModel = hiltViewModel()) {
    val entries by viewModel.entries.collectAsState()
    val packs by viewModel.installedPacks.collectAsState()
    val overlay = LocalZoomOutOverlayState.current
    val context = LocalContext.current
    // lyrics, song info and tools have no tile of their own yet, so they count with sources
    val counts = remember(entries, packs) {
        val byCategory = entries.groupingBy { ModuleCategories.of(it).onHub() }.eachCount()
        byCategory + (ModuleCategory.Packs to packs.size)
    }
    val top = WindowInsets.stableStatusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.stableSystemBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val columns = when {
            maxWidth >= 900.dp -> 4
            maxWidth >= 600.dp -> 3
            else -> 2
        }
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 1000.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = top + 12.dp, bottom = bottom + 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HubBack { navController.navigateUp() }
            Text(
                stringResource(R.string.module_manager_title),
                fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 46.sp,
                letterSpacing = (-0.03).em, color = Color.White,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
            )
            WideHubCard(
                title = stringResource(R.string.settings_module_store),
                leading = {
                    Image(
                        rememberResourcePainter(R.drawable.mochy_box), null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(66.dp),
                    )
                },
                onClick = { navController.navigate(ModuleBrowserRoute) },
            )
            HubShelves.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { category ->
                        ShelfTile(
                            category = category,
                            count = counts[category] ?: 0,
                            onClick = { navController.navigate(moduleCategoryRoute(category)) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            WideHubCard(
                title = stringResource(R.string.app_nodes),
                leading = { Icon(painterResource(R.drawable.network_node), null, tint = Color.White, modifier = Modifier.size(34.dp)) },
                onClick = { navController.navigate(appManagerRoute()) },
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF232327))
                        .clickable { overlay.showFindModulesSheet(viewModel) { id -> navController.navigate(moduleRoute(id)) } }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("+", fontFamily = InterFontFamily, fontSize = 16.sp, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.module_manager_add), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color.White)
                }
            }
            Text(
                stringResource(R.string.module_manager_make_one),
                fontFamily = InterFontFamily, fontSize = 12.sp, color = Color(0xFF8A8A8E),
                modifier = Modifier.align(Alignment.CenterHorizontally).clip(CircleShape).clickable { context.openDevUrl(ModuleDocsUrl) }.padding(10.dp),
            )
        }
    }
}

@Composable
private fun HubBack(onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF1F1F23)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.arrow_back_ios), stringResource(R.string.back_content_desc), tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun WideHubCard(title: String, leading: @Composable () -> Unit, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .hubCard(interaction, 24.dp, onClick, color = HubTileColor)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(66.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(16.dp))
        Text(title, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 23.sp, letterSpacing = (-0.02).em, color = Color.White)
    }
}

@Composable
private fun ShelfTile(category: ModuleCategory, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 78.dp)
            .hubCard(interaction, 22.dp, onClick, color = HubTileColor)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(category.icon(), null, tint = category.tint, modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(stringResource(category.label), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 18.sp, color = Color.White, maxLines = 2)
            Text(pluralStringResource(R.plurals.module_manager_count, count, count), fontFamily = InterFontFamily, fontSize = 11.sp, color = Color(0xFF8A8A8E))
        }
    }
}

@Composable
private fun ModuleCategory.icon(): Painter = when (this) {
    ModuleCategory.Looks -> painterResource(R.drawable.sparks)
    ModuleCategory.Sources -> rememberVectorPainter(Icons.Rounded.Power)
    ModuleCategory.Packs -> rememberVectorPainter(Icons.Rounded.Inventory2)
    ModuleCategory.Integrations -> painterResource(R.drawable.sync)
    ModuleCategory.AudioFx -> painterResource(R.drawable.graphic_eq)
    ModuleCategory.Minigames -> rememberVectorPainter(Icons.Rounded.SportsEsports)
    else -> painterResource(R.drawable.puzzle)
}

// the looks tile wears the mockup's yellow squiggle, the rest stay white
private val ModuleCategory.tint: Color
    get() = if (this == ModuleCategory.Looks) Color(0xFFF2D14B) else Color.White
