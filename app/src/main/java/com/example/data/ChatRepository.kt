package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun observeChats(uid: String): Flow<List<ChatRoom>> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "chats"
        emitAll(
            db.collection(path)
                .whereArrayContains("participants", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeChatRoom(chatId: String, uid: String): Flow<ChatRoom?> = flow {
        require(chatId.isNotBlank() && uid.isNotBlank()) { "Chat ID and UID must not be blank" }
        val path = "chats/$chatId"
        emitAll(
            db.collection("chats").document(chatId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(chatId: String, uid: String): Flow<List<ChatMessage>> = flow {
        require(chatId.isNotBlank() && uid.isNotBlank()) { "Chat ID and UID must not be blank" }
        val path = "chats/$chatId/messages"
        emitAll(
            db.collection("chats").document(chatId).collection("messages")
                .whereArrayContains("participants", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun openOrCreateChat(peerUid: String): Result<String> {
        var chatPath = "chats"
        return try {
            val myUid = requireUserId()
            require(peerUid.isNotBlank() && peerUid != myUid) { "Cannot start a chat with yourself." }
            val participants = PingRules.sortedParticipants(myUid, peerUid)
            val chatId = "${participants[0]}_${participants[1]}"
            val chatRef = db.collection("chats").document(chatId)
            chatPath = chatRef.path

            val snap = chatRef.get().await()
            if (!snap.exists()) {
                val payload = mapOf(
                    "participants" to participants,
                    "lastMessage" to "",
                    "lastSenderId" to "",
                    "lastMessageId" to "",
                    "unreadCounts" to mapOf(
                        participants[0] to 0,
                        participants[1] to 0
                    ),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                chatRef.set(payload).await()
            }
            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, chatPath)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(chatId: String, peerUid: String, rawText: String): Result<Unit> {
        val text = rawText.trim()
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("Message cannot be empty."))
        if (text.length > 2000) return Result.failure(IllegalArgumentException("Message must be 2000 characters or fewer."))

        val path = "chats/$chatId/messages"
        return try {
            val myUid = requireUserId()
            val participants = PingRules.sortedParticipants(myUid, peerUid)
            val chatRef = db.collection("chats").document(chatId)
            val msgRef = chatRef.collection("messages").document()

            val batch = db.batch()
            batch.set(
                msgRef,
                mapOf(
                    "senderId" to myUid,
                    "participants" to participants,
                    "text" to text,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                chatRef,
                mapOf(
                    "lastMessage" to text,
                    "lastSenderId" to myUid,
                    "lastMessageId" to msgRef.id,
                    "unreadCounts.$myUid" to 0,
                    "unreadCounts.$peerUid" to FieldValue.increment(1),
                    "typingBy.$myUid" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markChatRead(chatId: String): Result<Unit> {
        val path = "chats/$chatId"
        return try {
            val myUid = requireUserId()
            db.collection("chats").document(chatId)
                .update(
                    mapOf(
                        "unreadCounts.$myUid" to 0,
                        "lastReadBy.$myUid" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setTyping(chatId: String, typing: Boolean): Result<Unit> {
        val path = "chats/$chatId"
        return try {
            val myUid = requireUserId()
            val value: Any = if (typing) FieldValue.serverTimestamp() else FieldValue.delete()
            db.collection("chats").document(chatId)
                .update(mapOf("typingBy.$myUid" to value))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Typing indicator failure is non-critical; log cleanly without disrupting UI
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(chatId: String, message: ChatMessage, remainingMessages: List<ChatMessage>): Result<Unit> {
        val path = "chats/$chatId/messages/${message.id}"
        return try {
            val myUid = requireUserId()
            require(message.senderId == myUid) { "You can only delete your own messages." }
            val chatRef = db.collection("chats").document(chatId)
            val msgRef = chatRef.collection("messages").document(message.id)

            // Check if this message was the latest preview on the chat room
            val chatSnap = chatRef.get().await()
            val isLatest = chatSnap.getString("lastMessageId") == message.id &&
                chatSnap.getString("lastSenderId") == myUid

            val batch = db.batch()
            batch.delete(msgRef)
            if (isLatest) {
                val nextLatest = remainingMessages
                    .filter { it.id != message.id }
                    .maxByOrNull { it.createdAt?.toDate()?.time ?: 0L }
                batch.update(
                    chatRef,
                    mapOf(
                        "lastMessage" to (nextLatest?.text ?: ""),
                        "lastSenderId" to (nextLatest?.senderId ?: ""),
                        "lastMessageId" to (nextLatest?.id ?: ""),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
