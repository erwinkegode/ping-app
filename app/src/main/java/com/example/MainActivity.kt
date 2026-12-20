package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ChatRepository
import com.example.data.ProfileGateState
import com.example.data.UserRepository
import com.example.data.performSignOut
import com.example.ui.components.EmptyActionState
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CompleteProfileScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.NewChatScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.PingTheme
import com.example.viewmodel.ChatViewModel
import com.example.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

sealed interface AppDestination {
    data object Inbox : AppDestination
    data object NewChat : AppDestination
    data object Profile : AppDestination
    data class Chat(val chatId: String, val peerUid: String) : AppDestination
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            PingTheme {
                PingAppRoot()
            }
        }
    }
}

@Composable
private fun PingAppRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val uid = currentUser?.uid
    if (uid.isNullOrBlank()) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        key(uid) {
            AuthenticatedPingShell(currentUid = uid)
        }
    }
}

@Composable
private fun AuthenticatedPingShell(currentUid: String) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val db = remember(appContext) {
        FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    }
    val userRepository = remember(db) { UserRepository(db) }
    val chatRepository = remember(db) { ChatRepository(db) }
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val mainViewModel: MainViewModel = viewModel(
        key = currentUid,
        factory = viewModelFactory {
            initializer {
                MainViewModel(
                    currentUid = currentUid,
                    userRepository = userRepository,
                    chatRepository = chatRepository
                )
            }
        }
    )

    // Lifecycle-based online presence sync
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, currentUid) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mainViewModel.updateOnlinePresence(true)
                Lifecycle.Event.ON_STOP -> mainViewModel.updateOnlinePresence(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val profileGate by mainViewModel.profileGateState.collectAsStateWithLifecycle()
    val inboxState by mainViewModel.inboxState.collectAsStateWithLifecycle()
    val searchState by mainViewModel.searchState.collectAsStateWithLifecycle()
    val usernameAvailable by mainViewModel.usernameAvailability.collectAsStateWithLifecycle()
    val isSavingProfile by mainViewModel.isSavingProfile.collectAsStateWithLifecycle()
    val profileError by mainViewModel.profileError.collectAsStateWithLifecycle()
    val isOpeningChat by mainViewModel.isOpeningChat.collectAsStateWithLifecycle()

    var destination by remember(currentUid) { mutableStateOf<AppDestination>(AppDestination.Inbox) }

    val handleSignOut: () -> Unit = {
        performSignOut(
            credentialManager = credentialManager,
            scope = scope,
            beforeSignOut = { mainViewModel.clearPresenceBeforeSignOut() }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { _ ->
        when (val gate = profileGate) {
            is ProfileGateState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is ProfileGateState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyActionState(
                        title = "Connection issue",
                        subtitle = gate.message,
                        actionLabel = "Sign out",
                        onAction = handleSignOut,
                        actionTag = "gate_error_sign_out_button"
                    )
                }
            }

            is ProfileGateState.NeedsOnboarding -> {
                CompleteProfileScreen(
                    defaultDisplayName = mainViewModel.defaultDisplayName,
                    email = mainViewModel.currentEmail,
                    usernameAvailable = usernameAvailable,
                    isSaving = isSavingProfile,
                    errorMessage = profileError,
                    onUsernameChanged = { mainViewModel.checkUsernameDebounced(it) },
                    onSave = { name, handle, phone, showOnline ->
                        mainViewModel.saveProfile(
                            displayName = name,
                            username = handle,
                            phoneNumber = phone,
                            showOnlineStatus = showOnline,
                            existingUser = null,
                            onSaved = {
                                destination = AppDestination.Inbox
                                mainViewModel.updateOnlinePresence(true)
                            }
                        )
                    },
                    onSignOut = handleSignOut
                )
            }

            is ProfileGateState.Ready -> {
                val activeUser = gate.user
                when (val dest = destination) {
                    is AppDestination.Inbox -> {
                        InboxScreen(
                            currentUser = activeUser,
                            inboxState = inboxState,
                            onOpenChat = { chatId, peerUid ->
                                destination = AppDestination.Chat(chatId, peerUid)
                            },
                            onNewChatClick = {
                                mainViewModel.resetSearch()
                                destination = AppDestination.NewChat
                            },
                            onProfileClick = {
                                mainViewModel.clearProfileError()
                                destination = AppDestination.Profile
                            }
                        )
                    }

                    is AppDestination.NewChat -> {
                        NewChatScreen(
                            searchState = searchState,
                            isOpeningChat = isOpeningChat,
                            onSearch = { mainViewModel.searchUsers(it) },
                            onClear = { mainViewModel.resetSearch() },
                            onStartChat = { peer ->
                                mainViewModel.openOrCreateChat(
                                    peerProfile = peer,
                                    onReady = { chatId, peerUid ->
                                        mainViewModel.resetSearch()
                                        destination = AppDestination.Chat(chatId, peerUid)
                                    },
                                    onError = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            },
                            onBack = { destination = AppDestination.Inbox }
                        )
                    }

                    is AppDestination.Profile -> {
                        ProfileScreen(
                            user = activeUser,
                            usernameAvailable = usernameAvailable,
                            isSaving = isSavingProfile,
                            errorMessage = profileError,
                            onUsernameChanged = { mainViewModel.checkUsernameDebounced(it) },
                            onSave = { name, handle, phone, showOnline ->
                                mainViewModel.saveProfile(
                                    displayName = name,
                                    username = handle,
                                    phoneNumber = phone,
                                    showOnlineStatus = showOnline,
                                    existingUser = activeUser,
                                    onSaved = {
                                        scope.launch { snackbarHostState.showSnackbar("Profile saved") }
                                        destination = AppDestination.Inbox
                                    }
                                )
                            },
                            onSignOut = handleSignOut,
                            onBack = {
                                mainViewModel.clearProfileError()
                                destination = AppDestination.Inbox
                            }
                        )
                    }

                    is AppDestination.Chat -> {
                        val chatKey = "${currentUid}_${dest.chatId}"
                        val chatViewModel: ChatViewModel = viewModel(
                            key = chatKey,
                            factory = viewModelFactory {
                                initializer {
                                    ChatViewModel(
                                        currentUid = currentUid,
                                        chatId = dest.chatId,
                                        peerUid = dest.peerUid,
                                        chatRepository = chatRepository,
                                        userRepository = userRepository
                                    )
                                }
                            }
                        )
                        val room by chatViewModel.chatRoom.collectAsStateWithLifecycle()
                        val peer by chatViewModel.peerProfile.collectAsStateWithLifecycle()
                        val typing by chatViewModel.peerIsTyping.collectAsStateWithLifecycle()
                        val messages by chatViewModel.messagesState.collectAsStateWithLifecycle()
                        val draft by chatViewModel.draftText.collectAsStateWithLifecycle()
                        val sending by chatViewModel.isSending.collectAsStateWithLifecycle()
                        val chatError by chatViewModel.errorMessage.collectAsStateWithLifecycle()

                        ChatScreen(
                            currentUid = currentUid,
                            peerUid = dest.peerUid,
                            chatRoom = room,
                            peerProfile = peer,
                            peerIsTyping = typing,
                            messagesState = messages,
                            draftText = draft,
                            isSending = sending,
                            errorMessage = chatError,
                            onDraftChanged = { chatViewModel.onDraftChanged(it) },
                            onSend = { chatViewModel.sendMessage() },
                            onDeleteMessage = { chatViewModel.deleteMessage(it) },
                            onDismissError = { chatViewModel.clearError() },
                            onBack = { destination = AppDestination.Inbox }
                        )
                    }
                }
            }
        }
    }
}
