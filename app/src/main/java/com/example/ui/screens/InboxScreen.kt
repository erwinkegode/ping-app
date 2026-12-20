package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChatPreviewItem
import com.example.data.TimeFormatter
import com.example.data.UiState
import com.example.data.UserPrivate
import com.example.ui.components.AvatarWithStatus
import com.example.ui.components.EmptyActionState
import com.example.ui.components.PingLogoBadge
import com.example.ui.components.TypingDotsIndicator
import com.example.ui.components.UnreadBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    currentUser: UserPrivate,
    inboxState: UiState<List<ChatPreviewItem>>,
    onOpenChat: (chatId: String, peerUid: String) -> Unit,
    onNewChatClick: () -> Unit,
    onProfileClick: () -> Unit
) {
    var filterQuery by remember { mutableStateOf("") }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewChatClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                icon = { Icon(Icons.Rounded.AddComment, contentDescription = null) },
                text = { Text("New chat", style = MaterialTheme.typography.labelLarge) },
                modifier = Modifier.testTag("new_chat_fab")
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PingLogoBadge()
                        Column {
                            Text(
                                text = "Ping",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "@${currentUser.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onProfileClick,
                        modifier = Modifier.testTag("profile_avatar_button")
                    ) {
                        AvatarWithStatus(
                            name = currentUser.displayName,
                            seed = currentUser.username,
                            isOnline = currentUser.showOnlineStatus,
                            showStatusDot = true,
                            size = 38.dp
                        )
                    }
                }

                // Inline filter for active conversations
                val hasConversations = (inboxState as? UiState.Success)?.data?.isNotEmpty() == true
                AnimatedVisibility(visible = hasConversations) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        placeholder = { Text("Filter conversations…") },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (filterQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { filterQuery = "" },
                                    modifier = Modifier.testTag("clear_filter_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear filter",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 12.dp)
                            .testTag("inbox_filter_input")
                    )
                }

                // Conversation body
                when (inboxState) {
                    is UiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    is UiState.Error -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyActionState(
                                title = "Couldn't load chats",
                                subtitle = inboxState.message
                            )
                        }
                    }

                    is UiState.Success -> {
                        val normalized = filterQuery.trim().lowercase()
                        val filtered = remember(inboxState.data, normalized) {
                            if (normalized.isEmpty()) inboxState.data
                            else inboxState.data.filter { item ->
                                val name = item.peerProfile?.displayName?.lowercase().orEmpty()
                                val handle = item.peerProfile?.username?.lowercase().orEmpty()
                                val preview = item.chat.lastMessage.lowercase()
                                name.contains(normalized) || handle.contains(normalized) || preview.contains(normalized)
                            }
                        }

                        if (inboxState.data.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                EmptyActionState(
                                    title = "No conversations yet",
                                    subtitle = "Search by @username or international phone number to send your first ping.",
                                    actionLabel = "Start a chat",
                                    onAction = onNewChatClick,
                                    actionTag = "empty_start_chat_button",
                                    illustration = {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.size(164.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.img_empty_inbox),
                                                contentDescription = "Empty inbox illustration",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(CircleShape)
                                            )
                                        }
                                    }
                                )
                            }
                        } else if (filtered.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                EmptyActionState(
                                    title = "No matching chats",
                                    subtitle = "Try another name or search for a new friend instead.",
                                    actionLabel = "Find someone new",
                                    onAction = onNewChatClick,
                                    actionTag = "filter_find_new_button"
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("inbox_list"),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filtered, key = { it.chat.id }) { item ->
                                    ConversationRow(
                                        item = item,
                                        currentUid = currentUser.userId,
                                        onClick = { onOpenChat(item.chat.id, item.peerUid) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    item: ChatPreviewItem,
    currentUid: String,
    onClick: () -> Unit
) {
    val displayName = item.peerProfile?.displayName?.takeIf { it.isNotBlank() } ?: "Ping User"
    val handle = item.peerProfile?.username?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: ""
    val isOnline = item.peerProfile?.visibleOnline ?: false
    val hasUnread = item.unreadCount > 0

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("chat_row_${item.chat.id}"),
        shape = RoundedCornerShape(18.dp),
        color = if (hasUnread) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (hasUnread) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarWithStatus(
                name = displayName,
                seed = item.peerUid,
                isOnline = isOnline,
                size = 50.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = TimeFormatter.formatInboxTime(item.chat.updatedAt),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (hasUnread) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (item.peerTyping) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "typing",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary
                            )
                            TypingDotsIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    } else {
                        val preview = when {
                            item.chat.lastMessage.isBlank() -> if (handle.isNotEmpty()) "$handle · Say hello!" else "Say hello!"
                            item.chat.lastSenderId == currentUid -> "You: ${item.chat.lastMessage}"
                            else -> item.chat.lastMessage
                        }
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal
                            ),
                            color = if (hasUnread) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (hasUnread) {
                        Spacer(modifier = Modifier.width(8.dp))
                        UnreadBadge(count = item.unreadCount)
                    }
                }
            }
        }
    }
}
