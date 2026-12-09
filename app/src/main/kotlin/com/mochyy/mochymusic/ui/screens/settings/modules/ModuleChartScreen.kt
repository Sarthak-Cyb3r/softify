// one of the store's charts on a page of its own: top picks, popular by how many added it, and the mods' must have, hi-res and minigames

package com.mochyy.mochymusic.ui.screens.settings.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.browser.FeedModule
import com.mochyy.mochymusic.modules.browser.FeedResult
import com.mochyy.mochymusic.modules.browser.StoreChart
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.utils.stableStatusBars
import com.mochyy.mochymusic.viewmodels.ModuleBrowserViewModel
import com.mochyy.mochymusic.viewmodels.ModulesViewModel

const val ModuleChartRoutePattern = "module_store_chart/{chart}"

fun moduleChartRoute(chart: StoreChart) = "module_store_chart/${chart.wire}"

private val ChartMaxWidth = 1100.dp

@Composable
fun ModuleChartScreen(
    navController: NavController,
    chart: StoreChart,
    viewModel: ModuleBrowserViewModel,
    modules: ModulesViewModel = hiltViewModel(),
) {
    val page by viewModel.page.collectAsState()
    val fetching by viewModel.fetching.collectAsState()
    val entries by modules.entries.collectAsState()
    val added = remember(entries) { addedModules(entries) }
    val act = rememberStoreAdd(viewModel, modules, navController)
    val open = remember(navController) { { module: FeedModule -> navController.navigate(moduleStoreRoute(module.id)) } }
    val store = page as? FeedResult.Modules
    val list = remember(store, chart) { store?.chartList(chart).orEmpty() }
    val statusTop = WindowInsets.stableStatusBars.asPaddingValues().calculateTopPadding()
    val pageWidth = min(LocalConfiguration.current.screenWidthDp.dp, ChartMaxWidth)
    // popular reads as a ranked list, the rest as the store's own grid
    val columns = when {
        chart == StoreChart.Popular -> 1
        pageWidth >= 900.dp -> 3
        pageWidth >= 600.dp -> 2
        else -> 1
    }
    val rows = remember(list, columns) { list.withIndex().chunked(columns) }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = ChartMaxWidth),
            contentPadding = PaddingValues(top = statusTop + 12.dp, bottom = 140.dp),
        ) {
            item(key = "head", contentType = "head") {
                ChartHeader(chart, list.size, onBack = { navController.navigateUp() })
            }
            if (store != null && list.isEmpty()) {
                item(key = "empty", contentType = "note") {
                    BrowserNote(null, stringResource(R.string.module_chart_empty), Modifier.padding(horizontal = StorePadding))
                }
            }
            items(rows, key = { "row-${it.first().value.id}" }, contentType = { if (columns == 1) "ranked" else "row" }) { row ->
                Row(
                    Modifier.padding(horizontal = StorePadding, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.forEach { (index, module) ->
                        if (chart == StoreChart.Popular) RankNumber(index + 1)
                        BrowserModuleCard(module, actionFor(module, added), fetching == module.id, open, act, Modifier.weight(1f))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** the modules a chart holds, in its own order, from the list the store already has */
internal fun FeedResult.Modules.chartList(chart: StoreChart): List<FeedModule> = when (chart) {
    StoreChart.TopPicks -> this.chart
    StoreChart.Popular -> popular
    else -> collections[chart].orEmpty()
}

@Composable
private fun ChartHeader(chart: StoreChart, count: Int, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = StorePadding).padding(bottom = 18.dp)) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF1F1F23)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.arrow_back_ios), stringResource(R.string.back_content_desc), tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(chart.tint))
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(chart.label),
                color = Color.White, fontFamily = InterFontFamily, fontWeight = FontWeight.Black, fontSize = 38.sp, lineHeight = 40.sp, letterSpacing = (-1).sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(chart.blurb),
            color = BrowserSoft, fontFamily = InterFontFamily, fontSize = 14.sp, lineHeight = 19.sp,
        )
        if (count > 0) {
            Text(
                androidx.compose.ui.res.pluralStringResource(R.plurals.module_manager_count, count, count),
                color = Color.White.copy(alpha = 0.4f), fontFamily = InterFontFamily, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

// the place on popular, big like a chart's, the top three lit and the rest stepping back
@Composable
private fun RankNumber(place: Int, width: Dp = 38.dp) {
    Text(
        place.toString(),
        color = when (place) {
            1 -> Color(0xFFF2D14B)
            2 -> Color(0xFFE3E3E8)
            3 -> Color(0xFFE6A26B)
            else -> Color.White.copy(alpha = 0.35f)
        },
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Black,
        fontSize = if (place <= 3) 30.sp else 24.sp,
        letterSpacing = (-1).sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(width),
    )
}

/** each chart's name on its tile and its page */
internal val StoreChart.label: Int
    get() = when (this) {
        StoreChart.TopPicks -> R.string.module_store_best
        StoreChart.Popular -> R.string.module_store_popular
        StoreChart.MustHave -> R.string.module_store_must_have
        StoreChart.HiRes -> R.string.module_store_hi_res
        StoreChart.Minigames -> R.string.module_store_minigame
    }

/** the line under a chart's name saying where its list comes from */
private val StoreChart.blurb: Int
    get() = when (this) {
        StoreChart.TopPicks -> R.string.module_chart_top_picks_blurb
        StoreChart.Popular -> R.string.module_chart_popular_blurb
        StoreChart.MustHave -> R.string.module_chart_must_have_blurb
        StoreChart.HiRes -> R.string.module_chart_hi_res_blurb
        StoreChart.Minigames -> R.string.module_chart_minigames_blurb
    }

/** the colour a chart wears on its tile and its page */
internal val StoreChart.tint: Color
    get() = when (this) {
        StoreChart.TopPicks -> Color(0xFFFFFFFF)
        StoreChart.Popular -> Color(0xFFFF8AD8)
        StoreChart.MustHave -> Color(0xFF69F0AE)
        StoreChart.HiRes -> Color(0xFF7CB8FF)
        StoreChart.Minigames -> Color(0xFFF2D14B)
    }
