package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatPreviewItem
import com.example.data.ChatRepository
import com.example.data.ChatRoom
import com.example.data.PingRules
import com.example.data.ProfileGateState
import com.example.data.PublicProfile
import com.example.data.SearchResultState
import com.example.data.UiState
import com.example.data.UserPrivate
import com.example.data.UserRepository
import com.example.data.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    val currentUid: String,
    private val userRepository: UserRepository,
    private val chatRepository: ChatRepository
) : ViewModel() {

    val defaultDisplayName: String = userRepository.currentDisplayNameFallback()
    val currentEmail: String = userRepository.currentEmail()

    val profileGateState: StateFlow<ProfileGateState> = userRepository.observeOwnUser(currentUid)
        .map<UserPrivate?, ProfileGateState> { user ->
            if (user == null) ProfileGateState.NeedsOnboarding
            else ProfileGateState.Ready(user)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(ProfileGateState.Error(friendlyFirestoreMessage(firestoreError ?: error, "Unable to load your profile.")))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ProfileGateState.Loading
        )

    private val _peerProfiles = MutableStateFlow<Map<String, PublicProfile>>(emptyMap())
    private val observedPeerUids = mutableSetOf<String>()
    private val peerJobs = mutableMapOf<String, Job>()

    private val _clockTick = MutableStateFlow(System.currentTimeMillis())

    private val rawChatsState: StateFlow<UiState<List<ChatRoom>>> = chatRepository.observeChats(currentUid)
        .map<List<ChatRoom>, UiState<List<ChatRoom>>> { chats ->
            chats.forEach { chat ->
                val peer = chat.peerUid(currentUid)
                if (peer.isNotBlank()) ensureObservingPeer(peer)
            }
            UiState.Success(chats)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error, "Unable to load conversations.")))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading
        )

    val inboxState: StateFlow<UiState<List<ChatPreviewItem>>> = combine(
        rawChatsState,
        _peerProfiles,
        _clockTick
    ) { chatsState, profiles, now ->
        when (chatsState) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> chatsState
            is UiState.Success -> {
                val items = chatsState.data.map { chat ->
                    val peer = chat.peerUid(currentUid)
                    ChatPreviewItem(
                        chat = chat,
                        peerUid = peer,
                        peerProfile = profiles[peer],
                        unreadCount = chat.unreadFor(currentUid),
                        peerTyping = chat.isPeerTyping(peer, now)
                    )
                }
                UiState.Success(items)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = UiState.Loading
    )

    private val _searchState = MutableStateFlow<SearchResultState>(SearchResultState.Idle)
    val searchState: StateFlow<SearchResultState> = _searchState.asStateFlow()

    private val _usernameAvailability = MutableStateFlow<Boolean?>(null)
    val usernameAvailability: StateFlow<Boolean?> = _usernameAvailability.asStateFlow()
    private var usernameCheckJob: Job? = null

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _profileError = MutableStateFlow<String?>(null)
    val profileError: StateFlow<String?> = _profileError.asStateFlow()

    private val _isOpeningChat = MutableStateFlow(false)
    val isOpeningChat: StateFlow<Boolean> = _isOpeningChat.asStateFlow()

    init {
        // Periodic tick so typing indicators expire smoothly after ~6 seconds
        viewModelScope.launch {
            while (true) {
                delay(2_500L)
                _clockTick.value = System.currentTimeMillis()
            }
        }
    }

    private fun ensureObservingPeer(peerUid: String) {
        if (!observedPeerUids.add(peerUid)) return
        peerJobs[peerUid] = viewModelScope.launch {
            userRepository.observePublicProfile(peerUid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                }
                .collect { profile ->
                    if (profile != null) {
                        _peerProfiles.value = _peerProfiles.value + (peerUid to profile)
                    }
                }
        }
    }

    fun checkUsernameDebounced(rawInput: String) {
        usernameCheckJob?.cancel()
        val normalized = PingRules.normalizeUsername(rawInput)
        if (!PingRules.isValidUsername(normalized)) {
            _usernameAvailability.value = null
            return
        }
        usernameCheckJob = viewModelScope.launch {
            delay(350L)
            val result = userRepository.isUsernameAvailable(normalized, currentUid)
            result.onSuccess { available ->
                _usernameAvailability.value = available
            }
        }
    }

    fun clearProfileError() {
        _profileError.value = null
    }

    fun saveProfile(
        displayName: String,
        username: String,
        phoneNumber: String,
        showOnlineStatus: Boolean,
        existingUser: UserPrivate?,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            _profileError.value = null
            val result = userRepository.saveOrUpdateProfile(
                displayName = displayName,
                rawUsername = username,
                rawPhone = phoneNumber,
                showOnlineStatus = showOnlineStatus,
                existingUser = existingUser
            )
            _isSavingProfile.value = false
            result
                .onSuccess { onSaved() }
                .onFailure { err ->
                    _profileError.value = friendlyFirestoreMessage(err, "Could not save profile.")
                }
        }
    }

    fun searchUsers(query: String) {
        viewModelScope.launch {
            if (query.trim().isEmpty()) {
                _searchState.value = SearchResultState.Idle
                return@launch
            }
            _searchState.value = SearchResultState.Searching
            val result = userRepository.findUserByQuery(query)
            result
                .onSuccess { profile ->
                    _searchState.value = if (profile == null) {
                        SearchResultState.NotFound
                    } else {
                        SearchResultState.Found(profile = profile, isSelf = profile.userId == currentUid)
                    }
                }
                .onFailure { err ->
                    _searchState.value = SearchResultState.Error(
                        friendlyFirestoreMessage(err, "Search failed. Please try again.")
                    )
                }
        }
    }

    fun resetSearch() {
        _searchState.value = SearchResultState.Idle
    }

    fun openOrCreateChat(
        peerProfile: PublicProfile,
        onReady: (chatId: String, peerUid: String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _isOpeningChat.value = true
            ensureObservingPeer(peerProfile.userId)
            _peerProfiles.value = _peerProfiles.value + (peerProfile.userId to peerProfile)
            val result = chatRepository.openOrCreateChat(peerProfile.userId)
            _isOpeningChat.value = false
            result
                .onSuccess { chatId -> onReady(chatId, peerProfile.userId) }
                .onFailure { err ->
                    onError(friendlyFirestoreMessage(err, "Could not open conversation."))
                }
        }
    }

    fun updateOnlinePresence(isOnline: Boolean) {
        val currentUser = (profileGateState.value as? ProfileGateState.Ready)?.user
        val effectiveOnline = isOnline && (currentUser?.showOnlineStatus ?: true)
        viewModelScope.launch {
            userRepository.updatePresence(currentUid, effectiveOnline)
        }
    }

    suspend fun clearPresenceBeforeSignOut() {
        userRepository.updatePresence(currentUid, false)
    }

    override fun onCleared() {
        peerJobs.values.forEach { it.cancel() }
        super.onCleared()
    }
}
