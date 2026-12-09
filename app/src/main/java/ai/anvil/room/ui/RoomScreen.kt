package ai.anvil.room.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.anvil.room.engine.members

@Composable
fun RoomScreen(vm: AppViewModel, roomId: String, onBack: () -> Unit) {
    val room = vm.state.rooms.firstOrNull { it.id == roomId }
    if (room == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val members = vm.state.members(room)
    val chosen = vm.selectedFor(room)
    val willSpeak = members.filter { it.id in chosen }

    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }

    LaunchedEffect(room.messages.size, room.messages.lastOrNull()?.text?.length) {
        if (room.messages.isNotEmpty()) {
            listState.scrollToItem(room.messages.size - 1)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MacWindowBar(
                title = room.name,
                subtitle = if (members.isEmpty()) {
                    "no bots in this room"
                } else {
                    "${willSpeak.size} of ${members.size} replying"
                },
                onBack = onBack,
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.weight(1f),
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            placeholder = {
                                Text(
                                    text = if (members.isEmpty()) {
                                        "Add bots to this room first"
                                    } else {
                                        "Message the room"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val text = input
                                input = ""
                                vm.send(roomId, text)
                            },
                            enabled = !vm.busy && input.isNotBlank() && willSpeak.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(if (vm.busy) "…" else "Send")
                        }
                    }

                    if (members.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item {
                                Text(
                                    text = "All",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { vm.setAllSelected(room, true) }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                )
                            }
                            item {
                                Text(
                                    text = "None",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clickable { vm.setAllSelected(room, false) }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                )
                            }
                            items(members, key = { it.id }) { bot ->
                                BotChip(
                                    bot = bot,
                                    selected = bot.id in chosen,
                                    speaking = bot.id in vm.speakingIds,
                                    onClick = { vm.toggleBot(room, bot.id) },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (room.messages.isEmpty()) {
                EmptyState(
                    title = if (members.isEmpty()) "This room is empty" else "Say something",
                    body = if (members.isEmpty()) {
                        "Create a bot, then add it to this room."
                    } else {
                        "Everyone you have switched on will answer at the same time."
                    },
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(room.messages, key = { it.id }) { message ->
                        ChatBubble(message)
                    }
                }
            }
        }
    }
}
