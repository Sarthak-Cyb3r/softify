// the templates behind the app manager's title: mochy's own setups, one per installed pack, and the ones you saved, plus saving the graph as it is now

package com.mochyy.mochymusic.ui.screens.settings.appmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.graph.GraphCompiler
import com.mochyy.mochymusic.modules.graph.GraphTemplate
import com.mochyy.mochymusic.modules.graph.GraphTemplates
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.component.PopupSheetState
import com.mochyy.mochymusic.ui.component.SheetLabel
import com.mochyy.mochymusic.ui.component.SheetOptionRow
import com.mochyy.mochymusic.ui.component.SheetPillButton
import com.mochyy.mochymusic.ui.component.SheetTextField
import com.mochyy.mochymusic.ui.component.sheetHandleRoom
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.utils.stableSystemBars
import com.mochyy.mochymusic.viewmodels.AppManagerViewModel

internal fun PopupSheetState.showTemplateSheet(viewModel: AppManagerViewModel, onApplied: () -> Unit) {
    var sheet: PopupSheetHandle? = null
    sheet = showWithHandle {
        TemplateContent(viewModel) { template ->
            viewModel.applyTemplate(template)
            onApplied()
            sheet?.dismiss()
        }
    }
}

/** a template's name as people see it: mochy's own come from the strings, a pack's says whose setup it is */
@Composable
internal fun templateName(id: String, savedName: String? = null): String = when (id) {
    GraphTemplates.DefaultId -> stringResource(R.string.template_default)
    GraphTemplates.LocalOnlyId -> stringResource(R.string.template_local_only)
    GraphTemplates.LosslessId -> stringResource(R.string.template_lossless)
    GraphTemplates.LightId -> stringResource(R.string.template_light)
    GraphTemplates.CustomId -> stringResource(R.string.template_custom)
    else -> when {
        GraphTemplates.packIdOf(id) != null -> stringResource(R.string.template_pack, savedName.orEmpty())
        else -> savedName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.template_custom)
    }
}

@Composable
private fun TemplateContent(viewModel: AppManagerViewModel, onApply: (GraphTemplate) -> Unit) {
    val graph by viewModel.graph.collectAsState()
    val saved by viewModel.savedTemplates.collectAsState()
    val templates = remember(graph, saved) { viewModel.templates() }
    var naming by remember { mutableStateOf("") }
    val navBottom = WindowInsets.stableSystemBars.asPaddingValues().calculateBottomPadding()
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = sheetHandleRoom(), bottom = 12.dp + navBottom),
    ) {
        SheetLabel(stringResource(R.string.graph_templates), Modifier.padding(start = 4.dp, bottom = 4.dp))
        templates.forEach { template ->
            val current = graph?.template == template.id
            val plugged = GraphCompiler.live(template.graph).size
            SheetOptionRow(
                title = templateName(template.id, template.name),
                subtitle = androidx.compose.ui.res.pluralStringResource(R.plurals.template_plugged, plugged, plugged),
                onClick = { onApply(template) },
                leading = {
                    Box(
                        Modifier.size(14.dp).clip(CircleShape).background(if (current) Color(0xFF7ADFA0) else GraphColors.Row),
                    )
                },
                trailing = if (template.builtIn) null else {
                    {
                        Text(
                            stringResource(R.string.template_delete),
                            fontFamily = InterFontFamily, fontSize = 12.sp, color = Color(0xFFFF6B60),
                            modifier = Modifier.clip(CircleShape).clickable { viewModel.deleteTemplate(template.id) }.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                },
            )
        }
        Text(
            stringResource(R.string.template_save_title),
            fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = LabColors.Secondary,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        SheetTextField(
            value = naming,
            onValueChange = { naming = it.take(40) },
            placeholder = stringResource(R.string.template_name_hint),
        )
        SheetPillButton(
            text = stringResource(R.string.template_save),
            enabled = naming.isNotBlank(),
            onClick = {
                viewModel.saveTemplate(naming)
                naming = ""
            },
        )
    }
}
