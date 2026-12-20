package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatMessage
import com.example.data.ChatRepository
import com.example.data.ChatRoom
import com.example.data.PublicProfile
import com.example.data.UiState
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

class ChatViewModel(
    val currentUid: String,
    val chatId: String,
    val peerUid: String,
    private val chatRepository: ChatRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    private val _clockTick = MutableStateFlow(System.currentTimeMillis())

    val chatRoom: StateFlow<ChatRoom?> = chatRepository.observeChatRoom(chatId, currentUid)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    val peerProfile: StateFlow<PublicProfile?> = userRepository.observePublicProfile(peerUid)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    val peerIsTyping: StateFlow<Boolean> = combine(chatRoom, _clockTick) { room, now ->
        room?.isPeerTyping(peerUid, now) ?: false
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = false
    )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = chatRepository.observeMessages(chatId, currentUid)
        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error, "Unable to load messages.")))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading
        )

    private val _draftText = MutableStateFlow("")
    val draftText: StateFlow<String> = _draftText.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private var lastTypingSentAt = 0L
    private var typingClearJob: Job? = null

    init {
        viewModelScope.launch {
            while (true) {
                delay(2_000L)
                _clockTick.value = System.currentTimeMillis()
            }
        }
        // Reset own unread count whenever entering or receiving messages in this chat
        viewModelScope.launch {
            chatRoom.collect { room ->
                if (room != null && room.unreadFor(currentUid) > 0) {
                    chatRepository.markChatRead(chatId)
                }
            }
        }
    }

    fun onDraftChanged(newText: String) {
        if (newText.length > 2000) return
        _draftText.value = newText

        if (newText.isBlank()) {
            typingClearJob?.cancel()
            lastTypingSentAt = 0L
            viewModelScope.launch { chatRepository.setTyping(chatId, false) }
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastTypingSentAt > 2_500L) {
            lastTypingSentAt = now
            viewModelScope.launch { chatRepository.setTyping(chatId, true) }
        }
        typingClearJob?.cancel()
        typingClearJob = viewModelScope.launch {
            delay(4_500L)
            lastTypingSentAt = 0L
            chatRepository.setTyping(chatId, false)
        }
    }

    fun sendMessage() {
        val text = _draftText.value.trim()
        if (text.isEmpty() || _isSending.value) return
        viewModelScope.launch {
            _isSending.value = true
            _errorMessage.value = null
            typingClearJob?.cancel()
            lastTypingSentAt = 0L
            val result = chatRepository.sendMessage(chatId, peerUid, text)
            _isSending.value = false
            result
                .onSuccess {
                    _draftText.value = ""
                }
                .onFailure { err ->
                    _errorMessage.value = friendlyFirestoreMessage(err, "Failed to send message.")
                }
        }
    }

    fun deleteMessage(message: ChatMessage) {
        val currentMessages = (messagesState.value as? UiState.Success)?.data ?: emptyList()
        viewModelScope.launch {
            _errorMessage.value = null
            val result = chatRepository.deleteMessage(chatId, message, currentMessages)
            result.onFailure { err ->
                _errorMessage.value = friendlyFirestoreMessage(err, "Failed to delete message.")
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    override fun onCleared() {
        typingClearJob?.cancel()
        super.onCleared()
    }
}
