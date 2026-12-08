package com.sbf.lightspeed.search

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.DeckDialog
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/** Custom engine editor with the Smart URL Paste Helper (a pasted search for "test" becomes `{q}`). */
@Composable
fun SearchCustomEngineDialog(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    var name by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val aliasClean = alias.trim().lowercase()
    val valid = name.isNotBlank() && aliasClean.length in 2..3 &&
        url.contains(SearchEngine.QUERY_TOKEN) && url.startsWith("http", ignoreCase = true)

    DeckDialog(
        onDismissRequest = onDismiss,
        title = { Text(lsString(R.string.search_custom_title), color = lsColors.textPrimary) },
        confirmButton = {
            DeckButton(isActive = true, isEnabled = valid, onClick = {
                val id = "custom_" + System.currentTimeMillis()
                SearchEngineCatalog.saveCustomEngine(
                    context, SearchEngine(id, name.trim(), listOf(aliasClean), url.trim(), SearchEngineCatalog.CATEGORY_CUSTOM, true)
                )
                onSaved()
            }) { Text(lsString(R.string.search_save)) }
        },
        dismissButton = { DeckButton(onClick = onDismiss) { Text(lsString(R.string.search_cancel)) } }
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CustomField(name, { name = it }, lsString(R.string.search_custom_name), singleLine = true)
            CustomField(alias, { alias = it.take(3) }, lsString(R.string.search_custom_alias), singleLine = true)
            CustomField(
                value = url,
                onValueChange = { v ->
                    val pasted = !v.contains(SearchEngine.QUERY_TOKEN) && v.length - url.length > 8
                    url = (if (pasted) SearchEngineCatalog.smartTemplate(v) else null) ?: v
                },
                hint = lsString(R.string.search_custom_url),
                singleLine = false
            )
            Text(lsString(R.string.search_custom_paste_help), fontSize = 12.sp, color = lsColors.textSecondary)
            DeckButton(onClick = {
                val converted = SearchEngineCatalog.smartTemplate(url)
                if (converted != null) {
                    url = converted
                    Toast.makeText(context, lsString(R.string.search_custom_paste_ok), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, lsString(R.string.search_custom_paste_fail), Toast.LENGTH_SHORT).show()
                }
            }) { Text(lsString(R.string.search_custom_paste_button)) }
        }
    }
}

@Composable
private fun CustomField(value: String, onValueChange: (String) -> Unit, hint: String, singleLine: Boolean) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.8.dp, lsColors.borderSubtle, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        if (value.isEmpty()) {
            Text(hint, color = lsColors.textSecondary, fontSize = 14.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = lsColors.textPrimary, fontSize = 14.sp),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
