package nl.confluo.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nl.confluo.app.LocalAi
import nl.confluo.app.LocalModel
import nl.confluo.app.ModelState
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.design.SwitchRow

@Composable
fun LocalAiSection(ctx: Ctx) = Section("Op je telefoon (gratis, privé)") {
    val ai = remember { LocalAi(ctx.activity) }
    var states by remember { mutableStateOf(emptyMap<String, ModelState>()) }
    var wifiOnly by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            states = withContext(Dispatchers.IO) { LocalAi.models.associate { it.id to ai.state(it) } }
            delay(1000)
        }
    }
    fun use(model: LocalModel) = ctx.prefs.update { it.copy(aiEnabled = true, localModel = model.id) }

    Text(
        "Kies zelf hoe groot. Groter geeft betere antwoorden, maar is trager en vraagt meer opslag en geheugen. " +
            "Na het downloaden werkt het zonder internet en verlaat je tekst je telefoon niet. Kleine modellen maken vaker fouten.",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
    )
    if (!ai.supported) {
        Text("Deze telefoon heeft geen 64-bits processor; lokale AI werkt hier niet.", modifier = Modifier.padding(16.dp))
        return@Section
    }
    SwitchRow("Alleen downloaden via wifi", wifiOnly) { wifiOnly = it }
    LocalAi.models.forEach { model ->
        val state = states[model.id]
        val active = ctx.settings.localModel == model.id
        val size = "%.1f GB".format(model.bytes / 1e9)
        SettingRow(
            (if (active) "✓ " else "") + model.label,
            "$size · ${model.note}" + if (ai.ramGb < model.ramGb) " · Waarschijnlijk te zwaar voor deze telefoon" else "",
        )
        if (state is ModelState.Downloading) LinearProgressIndicator({ state.percent / 100f }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Row(Modifier.padding(horizontal = 8.dp)) {
            when (state) {
                ModelState.Missing -> TextButton(onClick = { ctx.run { ai.download(model, wifiOnly); use(model) } }) { Text("Downloaden") }
                is ModelState.Downloading -> TextButton(onClick = { ai.delete(model) }) { Text("Stoppen (${state.percent}%)") }
                ModelState.Ready, ModelState.Unchecked -> {
                    if (!active) TextButton(onClick = { use(model) }) { Text("Gebruiken") }
                    TextButton(onClick = {
                        ai.delete(model)
                        if (active) ctx.prefs.update { it.copy(localModel = "") }
                    }) { Text("Verwijderen") }
                }
                null -> Unit
            }
        }
    }
}
