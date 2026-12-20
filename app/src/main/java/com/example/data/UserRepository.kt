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

class UserRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun currentEmail(): String = auth.currentUser?.email.orEmpty()

    fun currentDisplayNameFallback(): String =
        auth.currentUser?.displayName?.trim()?.take(40).orEmpty()

    fun observeOwnUser(uid: String): Flow<UserPrivate?> = flow {
        require(uid.isNotBlank()) { "UID must not be blank" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserPrivate::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    fun observePublicProfile(uid: String): Flow<PublicProfile?> = flow {
        if (uid.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "publicProfiles/$uid"
        emitAll(
            db.collection("publicProfiles").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(PublicProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getPublicProfile(uid: String): Result<PublicProfile?> {
        val path = "publicProfiles/$uid"
        return try {
            requireUserId()
            val snap = db.collection("publicProfiles").document(uid).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(PublicProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun isUsernameAvailable(rawHandle: String, currentUid: String): Result<Boolean> {
        val handle = PingRules.normalizeUsername(rawHandle)
        if (!PingRules.isValidUsername(handle)) {
            return Result.success(false)
        }
        val path = "usernames/$handle"
        return try {
            requireUserId()
            val snap = db.collection("usernames").document(handle).get().await()
            val owner = snap.getString("userId")
            Result.success(!snap.exists() || owner == currentUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun findUserByQuery(rawQuery: String): Result<PublicProfile?> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return Result.success(null)
        return try {
            requireUserId()
            val targetUid = if (PingRules.looksLikePhone(trimmed)) {
                val normalizedPhone = PingRules.normalizeInternationalPhone(trimmed)
                if (!PingRules.isValidPhoneNumber(normalizedPhone)) {
                    return Result.success(null)
                }
                val phoneKey = PingRules.phoneToLookupKey(normalizedPhone)
                val snap = db.collection("phoneLookups").document(phoneKey).get().await()
                if (!snap.exists()) null else snap.getString("userId")
            } else {
                val handle = PingRules.normalizeUsername(trimmed)
                if (!PingRules.isValidUsername(handle)) {
                    return Result.success(null)
                }
                val snap = db.collection("usernames").document(handle).get().await()
                if (!snap.exists()) null else snap.getString("userId")
            }
            if (targetUid.isNullOrBlank()) {
                Result.success(null)
            } else {
                getPublicProfile(targetUid)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "lookup:$trimmed")
            Result.failure(e)
        }
    }

    suspend fun saveOrUpdateProfile(
        displayName: String,
        rawUsername: String,
        rawPhone: String,
        showOnlineStatus: Boolean,
        existingUser: UserPrivate?
    ): Result<UserPrivate> {
        val cleanName = displayName.trim()
        val handle = PingRules.normalizeUsername(rawUsername)
        val normalizedPhone = PingRules.normalizeInternationalPhone(rawPhone)

        if (cleanName.isEmpty() || cleanName.length > 40) {
            return Result.failure(IllegalArgumentException("Display name must be between 1 and 40 characters."))
        }
        if (!PingRules.isValidUsername(handle)) {
            return Result.failure(IllegalArgumentException("Username must be 3-24 characters using lowercase letters, numbers, or underscores."))
        }
        if (normalizedPhone.isNotEmpty() && !PingRules.isValidPhoneNumber(normalizedPhone)) {
            return Result.failure(IllegalArgumentException("Enter a valid international phone number (e.g. +254712345678)."))
        }

        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val email = existingUser?.email?.takeIf { it.isNotBlank() } ?: currentEmail()
        val userPath = "users/$uid"

        return try {
            db.runTransaction { tx ->
                val userRef = db.collection("users").document(uid)
                val publicRef = db.collection("publicProfiles").document(uid)
                val newUsernameRef = db.collection("usernames").document(handle)
                val oldHandle = existingUser?.username?.takeIf { it.isNotBlank() }
                val newPhoneKey = normalizedPhone.takeIf { it.isNotEmpty() }?.let { PingRules.phoneToLookupKey(it) }
                val oldPhoneKey = existingUser?.phoneNumber?.takeIf { it.isNotBlank() }?.let { PingRules.phoneToLookupKey(it) }

                // All reads must happen before writes in Firestore transactions
                val newUsernameSnap = if (handle != oldHandle) tx.get(newUsernameRef) else null
                if (newUsernameSnap != null && newUsernameSnap.exists() && newUsernameSnap.getString("userId") != uid) {
                    throw IllegalStateException("That username is already taken.")
                }

                val newPhoneRef = newPhoneKey?.let { db.collection("phoneLookups").document(it) }
                val newPhoneSnap = if (newPhoneRef != null && newPhoneKey != oldPhoneKey) tx.get(newPhoneRef) else null
                if (newPhoneSnap != null && newPhoneSnap.exists() && newPhoneSnap.getString("userId") != uid) {
                    throw IllegalStateException("That phone number is already linked to another account.")
                }

                // Release old username/phone claims if changed
                if (oldHandle != null && oldHandle != handle) {
                    tx.delete(db.collection("usernames").document(oldHandle))
                }
                if (oldPhoneKey != null && oldPhoneKey != newPhoneKey) {
                    tx.delete(db.collection("phoneLookups").document(oldPhoneKey))
                }

                // Claim new username/phone lookup records
                if (handle != oldHandle) {
                    tx.set(
                        newUsernameRef,
                        mapOf(
                            "userId" to uid,
                            "username" to handle,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                if (newPhoneRef != null && newPhoneKey != oldPhoneKey) {
                    tx.set(
                        newPhoneRef,
                        mapOf(
                            "userId" to uid,
                            "phoneKey" to newPhoneKey,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                // Write private user record
                if (existingUser == null) {
                    val createPayload = mutableMapOf<String, Any?>(
                        "userId" to uid,
                        "username" to handle,
                        "displayName" to cleanName,
                        "email" to email,
                        "showOnlineStatus" to showOnlineStatus,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (normalizedPhone.isNotEmpty()) {
                        createPayload["phoneNumber"] = normalizedPhone
                    }
                    tx.set(userRef, createPayload.filterValues { it != null })

                    tx.set(
                        publicRef,
                        mapOf(
                            "userId" to uid,
                            "username" to handle,
                            "displayName" to cleanName,
                            "online" to showOnlineStatus,
                            "showOnlineStatus" to showOnlineStatus,
                            "lastSeenAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val updatePayload = mutableMapOf<String, Any>(
                        "username" to handle,
                        "displayName" to cleanName,
                        "showOnlineStatus" to showOnlineStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (normalizedPhone.isNotEmpty()) {
                        updatePayload["phoneNumber"] = normalizedPhone
                    } else if (!existingUser.phoneNumber.isNullOrBlank()) {
                        updatePayload["phoneNumber"] = FieldValue.delete()
                    }
                    tx.update(userRef, updatePayload)

                    tx.update(
                        publicRef,
                        mapOf(
                            "username" to handle,
                            "displayName" to cleanName,
                            "showOnlineStatus" to showOnlineStatus,
                            "online" to showOnlineStatus,
                            "lastSeenAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()

            Result.success(
                UserPrivate(
                    userId = uid,
                    username = handle,
                    displayName = cleanName,
                    email = email,
                    phoneNumber = normalizedPhone.ifEmpty { null },
                    showOnlineStatus = showOnlineStatus,
                    createdAt = existingUser?.createdAt,
                    updatedAt = existingUser?.updatedAt
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    suspend fun updatePresence(uid: String, isOnline: Boolean): Result<Unit> {
        if (uid.isBlank() || auth.currentUser?.uid != uid) return Result.success(Unit)
        val path = "publicProfiles/$uid"
        return try {
            db.collection("publicProfiles").document(uid)
                .update(
                    mapOf(
                        "online" to isOnline,
                        "lastSeenAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Silently ignore if publicProfile does not exist yet during onboarding
            val code = generateSequence(e as Throwable) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()?.code
            if (code != FirebaseFirestoreException.Code.NOT_FOUND) {
                handleFirestoreError(e, OperationType.UPDATE, path)
            }
            Result.failure(e)
        }
    }
}
