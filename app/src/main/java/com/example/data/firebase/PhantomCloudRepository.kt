package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.model.BrowserProfile
import com.example.data.model.ShareRole
import com.example.data.model.SharedProfileGrant
import com.example.data.model.VaultBackupRecord
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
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
import java.util.UUID

class PhantomCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun generateSafeDocId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    // --- ISOLATED PROFILES (/users/{uid}/profiles) ---

    fun observeProfiles(userId: String): Flow<List<BrowserProfile>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user profile stream." }
        val path = "users/$uid/profiles"
        emitAll(
            db.collection("users").document(uid).collection("profiles")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BrowserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProfile(profile: BrowserProfile): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles"
        return try {
            val uid = requireUserId()
            val docId = generateSafeDocId("prof")
            val docRef = db.collection("users").document(uid).collection("profiles").document(docId)
            docPath = docRef.path
            docRef.set(profile.toCreateMap(uid)).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun bulkCreateProfiles(profiles: List<BrowserProfile>): Result<Int> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles"
        return try {
            val uid = requireUserId()
            val capped = profiles.take(25)
            val batch = db.batch()
            val col = db.collection("users").document(uid).collection("profiles")
            capped.forEach { profile ->
                val ref = col.document(generateSafeDocId("prof"))
                docPath = ref.path
                batch.set(ref, profile.toCreateMap(uid))
            }
            batch.commit().await()
            Result.success(capped.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(profile: BrowserProfile): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/${profile.id}"
        return try {
            val uid = requireUserId()
            require(profile.id.isNotBlank()) { "Profile ID required for update" }
            val docRef = db.collection("users").document(uid).collection("profiles").document(profile.id)
            docPath = docRef.path
            docRef.update(profile.toUpdateMap()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProfile(profileId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            require(profileId.isNotBlank()) { "Profile ID required for deletion" }
            val docRef = db.collection("users").document(uid).collection("profiles").document(profileId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- ENCRYPTED CLOUD VAULT BACKUPS (/users/{uid}/vault_backups) ---

    fun observeVaultBackups(userId: String): Flow<List<VaultBackupRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user backup stream." }
        val path = "users/$uid/vault_backups"
        emitAll(
            db.collection("users").document(uid).collection("vault_backups")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VaultBackupRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveVaultBackup(
        label: String,
        profileCount: Int,
        encryptedBlob: String,
        checksumSha256: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/vault_backups"
        return try {
            val uid = requireUserId()
            val cleanLabel = label.trim().take(80).ifBlank { "Encrypted Snapshot" }
            require(encryptedBlob.isNotEmpty() && encryptedBlob.length <= 200_000) {
                "Encrypted backup blob exceeds size limit"
            }
            val docRef = db.collection("users").document(uid)
                .collection("vault_backups")
                .document(generateSafeDocId("bk"))
            docPath = docRef.path
            val payload = mapOf(
                "ownerId" to uid,
                "label" to cleanLabel,
                "profileCount" to profileCount.coerceIn(0, 500),
                "encryptedBlob" to encryptedBlob,
                "checksumSha256" to checksumSha256.take(128),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteVaultBackup(backupId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/vault_backups/$backupId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("vault_backups").document(backupId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- TEAM COLLABORATION & ROLE PERMISSIONS (/shared_profiles) ---

    fun observeOwnedShares(userId: String): Flow<List<SharedProfileGrant>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user share stream." }
        val path = "shared_profiles"
        emitAll(
            db.collection(path)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SharedProfileGrant::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeReceivedShares(userEmail: String): Flow<List<SharedProfileGrant>> = flow {
        val uid = requireUserId()
        val normalizedEmail = userEmail.trim().lowercase()
        if (normalizedEmail.length < 3 || auth.currentUser?.isEmailVerified != true) {
            emit(emptyList())
            return@flow
        }
        val path = "shared_profiles"
        emitAll(
            db.collection(path)
                .whereEqualTo("memberEmail", normalizedEmail)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SharedProfileGrant::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun shareProfileWithMember(
        profile: BrowserProfile,
        memberEmail: String,
        role: ShareRole,
        notes: String
    ): Result<Unit> {
        var docPath = "shared_profiles"
        return try {
            val uid = requireUserId()
            val ownerEmail = (auth.currentUser?.email ?: "owner@phantom.app").trim().lowercase()
            val cleanMember = memberEmail.trim().lowercase()
            require(cleanMember.length in 3..120 && cleanMember.contains("@")) {
                "Enter a valid teammate email address"
            }
            val docRef = db.collection("shared_profiles").document(generateSafeDocId("shr"))
            docPath = docRef.path
            val payload = mapOf(
                "ownerId" to uid,
                "ownerEmail" to ownerEmail.take(120),
                "profileId" to profile.id.ifBlank { "default" }.take(128),
                "profileName" to profile.name.take(80).ifBlank { "Stealth Profile" },
                "memberEmail" to cleanMember,
                "role" to role.name,
                "osTarget" to profile.osPresetEnum.name,
                "fingerprintSummary" to profile.fingerprintSummary().take(300),
                "proxyHostMasked" to profile.maskedProxySummary().take(120),
                "notes" to notes.trim().take(500),
                "credentialsRedacted" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateShareRole(shareId: String, newRole: ShareRole): Result<Unit> {
        var docPath = "shared_profiles/$shareId"
        return try {
            requireUserId()
            require(shareId.isNotBlank())
            val docRef = db.collection("shared_profiles").document(shareId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "role" to newRole.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun revokeShare(shareId: String): Result<Unit> {
        var docPath = "shared_profiles/$shareId"
        return try {
            requireUserId()
            require(shareId.isNotBlank())
            val docRef = db.collection("shared_profiles").document(shareId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
