package ai.anvil.room.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ai.anvil.room.model.Bot

@Composable
fun BotsScreen(vm: AppViewModel) {
    var editing by remember { mutableStateOf<Bot?>(null) }
    val bots = vm.state.bots

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MacWindowBar(
                title = "Bots",
                subtitle = if (bots.isEmpty()) "none yet" else "${bots.size}",
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editing = vm.newBot() },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
            ) { Text("+") }
        },
    ) { padding ->
        if (bots.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    title = "No bots yet",
                    body = "Tap + to make one. Give it a name, a colour and a personality, " +
                        "and it will argue its corner in any room you put it in.",
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                items(bots, key = { it.id }) { bot ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable { editing = bot },
                    ) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.Top) {
                            BotAvatar(bot.name, bot.color, 34)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(bot.name, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = bot.personality.take(150)
                                        .ifBlank { "No personality yet — tap to write one." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (bot.model.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = bot.model,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val current = editing
    if (current != null) {
        BotEditor(vm, current, onDismiss = { editing = null })
    }
}

@Composable
private fun BotEditor(vm: AppViewModel, initial: Bot, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var personality by remember { mutableStateOf(initial.personality) }
    var color by remember { mutableStateOf(initial.color) }
    var model by remember { mutableStateOf(initial.model) }
    var temperature by remember { mutableStateOf(initial.temperature) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Bot", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BotAvatar(name.ifBlank { "?" }, color, 38)
                    Spacer(Modifier.width(11.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(13.dp))
                Text("Colour", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotPalette.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .background(parseHex(hex), CircleShape)
                                .border(
                                    width = if (hex == color) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape,
                                )
                                .clickable { color = hex }
                        )
                    }
                }

                Spacer(Modifier.height(13.dp))
                OutlinedTextField(
                    value = personality,
                    onValueChange = { personality = it },
                    label = { Text("Personality") },
                    minLines = 4,
                    maxLines = 9,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text("Who they are, how they argue, what they care about")
                    },
                )

                Spacer(Modifier.height(11.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model override") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("blank = app default") },
                )

                Spacer(Modifier.height(11.dp))
                Text(
                    text = "Temperature ${"%.1f".format(temperature)}",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = temperature,
                    onValueChange = { temperature = it },
                    valueRange = 0f..2f,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.upsertBot(
                    initial.copy(
                        name = name.ifBlank { "Bot" },
                        personality = personality,
                        color = color,
                        model = model.trim(),
                        temperature = temperature,
                    )
                )
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    vm.deleteBot(initial.id)
                    onDismiss()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
