package ai.anvil.room.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import ai.anvil.room.engine.members
import ai.anvil.room.model.Room

@Composable
fun RoomsScreen(vm: AppViewModel, onOpenRoom: (String) -> Unit) {
    var editing by remember { mutableStateOf<Room?>(null) }
    val rooms = vm.state.rooms

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MacWindowBar(
                title = "Rooms",
                subtitle = if (rooms.isEmpty()) "none yet" else "${rooms.size}",
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editing = vm.newRoom() },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
            ) { Text("+") }
        },
    ) { padding ->
        if (rooms.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    title = "No rooms yet",
                    body = if (vm.state.bots.isEmpty()) {
                        "Make a bot first, then create a room and put it in."
                    } else {
                        "Tap + to create a room and choose which bots sit in it."
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                items(rooms, key = { it.id }) { room ->
                    val members = vm.state.members(room)
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenRoom(room.id) },
                    ) {
                        Column(Modifier.padding(13.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = room.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${room.messages.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                members.forEach { BotAvatar(it.name, it.color, 20) }
                                if (members.isEmpty()) {
                                    Text(
                                        text = "empty room",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        RoomEditor(vm, current, onDismiss = { editing = null })
    }
}

@Composable
private fun RoomEditor(vm: AppViewModel, initial: Room, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var selected by remember { mutableStateOf(initial.memberIds.toSet()) }
    val bots = vm.state.bots

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        title = { Text("Room", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(13.dp))

                if (bots.isEmpty()) {
                    Text(
                        text = "No bots yet. Create one on the Bots tab first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Members", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "All",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { selected = bots.map { it.id }.toSet() }
                                .padding(4.dp),
                        )
                        Text(
                            text = "None",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { selected = emptySet() }
                                .padding(4.dp),
                        )
                    }
                    Column(
                        Modifier.heightIn(max = 230.dp).verticalScroll(rememberScrollState())
                    ) {
                        bots.forEach { bot ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable {
                                        selected = if (bot.id in selected) {
                                            selected - bot.id
                                        } else {
                                            selected + bot.id
                                        }
                                    }
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = bot.id in selected,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) {
                                            selected + bot.id
                                        } else {
                                            selected - bot.id
                                        }
                                    },
                                )
                                Spacer(Modifier.width(6.dp))
                                BotAvatar(bot.name, bot.color, 22)
                                Spacer(Modifier.width(8.dp))
                                Text(bot.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.upsertRoom(
                    initial.copy(
                        name = name.ifBlank { "Room" },
                        memberIds = selected.toList(),
                    )
                )
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    vm.deleteRoom(initial.id)
                    onDismiss()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
