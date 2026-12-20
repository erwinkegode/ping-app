package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Keep
@IgnoreExtraProperties
data class UserPrivate(
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String = "",
    val phoneNumber: String? = null,
    val showOnlineStatus: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val online: Boolean = false,
    val showOnlineStatus: Boolean = true,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val visibleOnline: Boolean
        get() = showOnlineStatus && online
}

@Keep
@IgnoreExtraProperties
data class ChatRoom(
    @DocumentId val id: String = "",
    val participants: List<String> = emptyList(),
    val lastMessage: String = "",
    val lastSenderId: String = "",
    val lastMessageId: String = "",
    val unreadCounts: Map<String, Long> = emptyMap(),
    val typingBy: Map<String, Timestamp> = emptyMap(),
    val lastReadBy: Map<String, Timestamp> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun peerUid(currentUid: String): String =
        participants.firstOrNull { it != currentUid } ?: ""

    fun unreadFor(uid: String): Int =
        (unreadCounts[uid] as? Number)?.toInt() ?: 0

    fun isPeerTyping(peerUid: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val ts = typingBy[peerUid] ?: return false
        val diff = nowMillis - ts.toDate().time
        return diff in -5_000L..6_000L
    }

    fun peerLastReadAt(peerUid: String): Timestamp? = lastReadBy[peerUid]
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val participants: List<String> = emptyList(),
    val text: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class ChatPreviewItem(
    val chat: ChatRoom,
    val peerUid: String,
    val peerProfile: PublicProfile?,
    val unreadCount: Int,
    val peerTyping: Boolean
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface ProfileGateState {
    data object Loading : ProfileGateState
    data object NeedsOnboarding : ProfileGateState
    data class Ready(val user: UserPrivate) : ProfileGateState
    data class Error(val message: String) : ProfileGateState
}

sealed interface SearchResultState {
    data object Idle : SearchResultState
    data object Searching : SearchResultState
    data class Found(val profile: PublicProfile, val isSelf: Boolean) : SearchResultState
    data object NotFound : SearchResultState
    data class Error(val message: String) : SearchResultState
}

// Pure validation & formatting helpers matching firestore.rules 1:1
object PingRules {
    private val usernameRegex = Regex("^[a-z0-9_]{3,24}$")
    private val phoneRegex = Regex("^\\+[1-9][0-9]{6,14}$")

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase(Locale.US)

    fun isValidUsername(handle: String): Boolean =
        usernameRegex.matches(handle)

    fun normalizeInternationalPhone(raw: String): String {
        val stripped = raw.trim().replace(Regex("[\\s\\-().]"), "")
        return if (stripped.isEmpty()) "" else if (stripped.startsWith("+")) stripped else "+$stripped"
    }

    fun isValidPhoneNumber(normalized: String): Boolean =
        phoneRegex.matches(normalized)

    fun phoneToLookupKey(normalizedPhone: String): String =
        "p_" + normalizedPhone.removePrefix("+")

    fun sortedParticipants(uidA: String, uidB: String): List<String> =
        if (uidA <= uidB) listOf(uidA, uidB) else listOf(uidB, uidA)

    fun deterministicChatId(uidA: String, uidB: String): String {
        val sorted = sortedParticipants(uidA, uidB)
        return "${sorted[0]}_${sorted[1]}"
    }

    fun looksLikePhone(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.startsWith("+") || trimmed.all { it.isDigit() || it == ' ' || it == '-' || it == '(' || it == ')' } && trimmed.count { it.isDigit() } >= 7
    }
}

object TimeFormatter {
    fun formatClock(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return ""
        return SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
    }

    fun formatInboxTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return ""
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return when {
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) ->
                SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR) == 1 ->
                "Yesterday"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
                SimpleDateFormat("MMM d", Locale.getDefault()).format(date)
            else ->
                SimpleDateFormat("MM/dd/yy", Locale.getDefault()).format(date)
        }
    }

    fun formatDateDivider(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: return "Today"
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return when {
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Today"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR) == 1 -> "Yesterday"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
                SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(date)
            else ->
                SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(date)
        }
    }

    fun sameCalendarDay(a: Timestamp?, b: Timestamp?): Boolean {
        if (a == null || b == null) return false
        val calA = Calendar.getInstance().apply { time = a.toDate() }
        val calB = Calendar.getInstance().apply { time = b.toDate() }
        return calA.get(Calendar.YEAR) == calB.get(Calendar.YEAR) &&
            calA.get(Calendar.DAY_OF_YEAR) == calB.get(Calendar.DAY_OF_YEAR)
    }

    fun formatLastSeen(profile: PublicProfile?): String {
        if (profile == null) return "Offline"
        if (!profile.showOnlineStatus) return "@${profile.username}"
        if (profile.online) return "Online"
        val date: Date = profile.lastSeenAt?.toDate() ?: return "Offline"
        val diffMin = ((System.currentTimeMillis() - date.time) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMin < 1L -> "Last seen just now"
            diffMin < 60L -> "Last seen ${diffMin}m ago"
            else -> "Last seen ${formatInboxTime(profile.lastSeenAt)}"
        }
    }
}
