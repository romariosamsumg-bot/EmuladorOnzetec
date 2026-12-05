package com.retroplay.feature.store

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.feature.library.Chip

@Composable
fun MetadataFilters(state: StoreUi.List, vm: StoreViewModel) {
    var field by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Chip(state.developer ?: "Desenvolvedora", "developer", active = state.developer != null) { field = "developer" }
        Chip(state.genre ?: "Estilo de jogo", "genre", active = state.genre != null) { field = "genre" }
    }
    if (field == null) return
    val dev = field == "developer"
    fun choose(value: String?) {
        if (dev) vm.setDeveloper(value) else vm.setGenre(value)
        field = null
    }
    Dialog(onDismissRequest = { field = null }) {
        Column(Modifier.width(400.dp).background(MaterialTheme.colorScheme.surface).padding(24.dp)) {
            Text(if (dev) "Desenvolvedora" else "Estilo de jogo")
            LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Chip("Todas as opções", "clear") { choose(null) } }
                items(if (dev) state.developers else state.genres, key = { it }) { value ->
                    Chip(value, "filter_$value", active = value == if (dev) state.developer else state.genre) { choose(value) }
                }
            }
        }
    }
}
