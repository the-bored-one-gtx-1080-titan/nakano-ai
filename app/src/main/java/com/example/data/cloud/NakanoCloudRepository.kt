package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.model.ApiKeyProfile
import com.example.model.CanonArcStage
import com.example.model.CanonBaselineDefaults
import com.example.model.CanonScene
import com.example.model.GeminiModels
import com.example.model.QuoteBookmark
import com.example.model.SeasonPreference
import com.example.model.SisterId
import com.example.model.SisterMessage
import com.example.model.SisterProgressState
import com.example.model.SubscriptionTier
import com.example.model.UserAccountSettings
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class NakanoCloudRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth,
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

  private fun userDocRef(userId: String) = db.collection("users").document(userId)

  private fun keyProfilesRef(userId: String) =
    userDocRef(userId).collection("apiKeyProfiles")

  private fun sisterStatesRef(userId: String) =
    userDocRef(userId).collection("sisterStates")

  private fun bookmarksRef(userId: String) =
    userDocRef(userId).collection("bookmarks")

  private fun sisterMessagesRef(userId: String, sisterId: SisterId) =
    userDocRef(userId)
      .collection("conversations")
      .document(sisterId.name)
      .collection("messages")

  fun observeUserSettings(userId: String): Flow<UserAccountSettings?> = flow {
    if (userId.isBlank()) {
      throw IllegalStateException("User must be signed in before observing settings.")
    }
    val docRef = userDocRef(userId)
    emitAll(
      docRef.snapshots()
        .map { snapshot ->
          if (!snapshot.exists()) {
            null
          } else {
            snapshot.toObject(
              UserAccountSettings::class.java,
              DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
          }
          throw error
        }
    )
  }

  fun observeApiKeyProfiles(userId: String): Flow<List<ApiKeyProfile>> = flow {
    if (userId.isBlank()) {
      throw IllegalStateException("User must be signed in before observing API key profiles.")
    }
    val collectionRef = keyProfilesRef(userId)
    emitAll(
      collectionRef
        .orderBy("createdAt", Query.Direction.ASCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            ApiKeyProfile::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collectionRef.path)
          }
          throw error
        }
    )
  }

  fun observeSisterStates(userId: String): Flow<Map<SisterId, SisterProgressState>> = flow {
    if (userId.isBlank()) {
      throw IllegalStateException("User must be signed in before observing sister states.")
    }
    val collectionRef = sisterStatesRef(userId)
    emitAll(
      collectionRef
        .snapshots()
        .map { snapshot ->
          val list = snapshot.toObjects(
            SisterProgressState::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
          buildMap {
            SisterId.entries.forEach { id ->
              put(id, CanonBaselineDefaults.defaultProgressFor(id))
            }
            list.forEach { state ->
              val id = SisterId.entries.firstOrNull { it.name == state.sisterId }
              if (id != null) {
                put(id, state)
              }
            }
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collectionRef.path)
          }
          throw error
        }
    )
  }

  fun observeBookmarks(userId: String): Flow<List<QuoteBookmark>> = flow {
    if (userId.isBlank()) {
      throw IllegalStateException("User must be signed in before observing bookmarks.")
    }
    val collectionRef = bookmarksRef(userId)
    emitAll(
      collectionRef
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            QuoteBookmark::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collectionRef.path)
          }
          throw error
        }
    )
  }

  fun observeMessages(userId: String, sisterId: SisterId): Flow<List<SisterMessage>> = flow {
    if (userId.isBlank()) {
      throw IllegalStateException("User must be signed in before observing conversations.")
    }
    val collectionRef = sisterMessagesRef(userId, sisterId)
    emitAll(
      collectionRef
        .orderBy("createdAt", Query.Direction.ASCENDING)
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            SisterMessage::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collectionRef.path)
          }
          throw error
        }
    )
  }

  fun observeAllMessages(userId: String): Flow<Map<SisterId, List<SisterMessage>>> {
    val perSisterFlows = SisterId.entries.map { sisterId ->
      observeMessages(userId, sisterId).map { sisterId to it }
    }
    return combine(perSisterFlows) { pairs ->
      pairs.toMap()
    }
  }

  suspend fun getPriorMessages(userId: String, sisterId: SisterId): Result<List<SisterMessage>> {
    val collectionRef = sisterMessagesRef(userId, sisterId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
      val snapshot = collectionRef
        .orderBy("createdAt", Query.Direction.ASCENDING)
        .get()
        .await()
      val items = snapshot.toObjects(
        SisterMessage::class.java,
        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
      )
      Result.success(items)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, collectionRef.path)
      Result.failure(e)
    }
  }

  suspend fun saveSisterState(
    userId: String,
    sisterId: SisterId,
    affinityScore: Int,
    arcStage: CanonArcStage,
    selectedScene: CanonScene,
  ): Result<Unit> {
    val docRef = sisterStatesRef(userId).document(sisterId.name)
    val boundedScore = affinityScore.coerceIn(0, 100)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      val snapshot = docRef.get().await()
      if (!snapshot.exists()) {
        docRef.set(
          mapOf(
            "userId" to uid,
            "sisterId" to sisterId.name,
            "affinityScore" to boundedScore,
            "arcStage" to arcStage.name,
            "selectedScene" to selectedScene.name,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      } else {
        docRef.update(
          mapOf(
            "affinityScore" to boundedScore,
            "arcStage" to arcStage.name,
            "selectedScene" to selectedScene.name,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun saveBookmark(
    userId: String,
    sisterId: SisterId,
    scene: CanonScene,
    arcStage: CanonArcStage,
    quoteText: String,
  ): Result<String> {
    val cleanQuote = quoteText.trim().take(4000)
    if (cleanQuote.isEmpty()) {
      return Result.failure(IllegalArgumentException("Cannot bookmark an empty quote."))
    }
    var docPath = "users/$userId/bookmarks"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      val docRef = bookmarksRef(uid).document()
      docPath = docRef.path
      docRef.set(
        mapOf(
          "userId" to uid,
          "sisterId" to sisterId.name,
          "sceneId" to scene.name,
          "arcStage" to arcStage.name,
          "quoteText" to cleanQuote,
          "createdAt" to FieldValue.serverTimestamp(),
        )
      ).await()
      Result.success(docRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteBookmark(userId: String, bookmarkId: String): Result<Unit> {
    val docRef = bookmarksRef(userId).document(bookmarkId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
      require(bookmarkId.isNotBlank()) { "Bookmark ID cannot be blank." }
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun saveApiKeyProfile(
    userId: String,
    existingProfileId: String?,
    label: String,
    apiKey: String,
    modelId: String,
    makeActive: Boolean = true,
  ): Result<String> {
    val cleanLabel = label.trim()
    val cleanKey = apiKey.trim()
    val safeModelId = GeminiModels.normalizeOrDefault(modelId)

    if (cleanLabel.length !in 1..60) {
      return Result.failure(IllegalArgumentException("Profile name must be 1 to 60 characters."))
    }
    if (cleanKey.length !in 10..256) {
      return Result.failure(
        IllegalArgumentException("API key looks too short or too long (10 to 256 characters expected).")
      )
    }

    var activePath = "users/$userId/apiKeyProfiles"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }

      val profileRef = if (!existingProfileId.isNullOrBlank()) {
        keyProfilesRef(uid).document(existingProfileId)
      } else {
        keyProfilesRef(uid).document()
      }
      activePath = profileRef.path

      if (!existingProfileId.isNullOrBlank()) {
        profileRef.update(
          mapOf(
            "label" to cleanLabel,
            "apiKey" to cleanKey,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      } else {
        profileRef.set(
          mapOf(
            "userId" to uid,
            "label" to cleanLabel,
            "apiKey" to cleanKey,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        ).await()
      }

      upsertUserSettingsInternal(
        uid = uid,
        activeKeyProfileId = if (makeActive) profileRef.id else null,
        updateActiveKey = makeActive,
        modelId = safeModelId,
      )

      Result.success(profileRef.id)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val op = if (existingProfileId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE
      handleFirestoreError(e, op, activePath)
      Result.failure(e)
    }
  }

  suspend fun setActiveProfileAndModel(
    userId: String,
    profileId: String?,
    modelId: String,
    updateActiveKey: Boolean = true,
  ): Result<Unit> {
    val settingsRef = userDocRef(userId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      upsertUserSettingsInternal(
        uid = uid,
        activeKeyProfileId = profileId,
        updateActiveKey = updateActiveKey,
        modelId = GeminiModels.normalizeOrDefault(modelId),
      )
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, settingsRef.path)
      Result.failure(e)
    }
  }

  suspend fun setSeasonPreference(
    userId: String,
    seasonPreference: SeasonPreference,
    currentModelId: String,
  ): Result<Unit> {
    val settingsRef = userDocRef(userId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      upsertUserSettingsInternal(
        uid = uid,
        activeKeyProfileId = null,
        updateActiveKey = false,
        modelId = GeminiModels.normalizeOrDefault(currentModelId),
        seasonPreference = seasonPreference.name,
        updateSeasonPreference = true,
      )
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, settingsRef.path)
      Result.failure(e)
    }
  }

  suspend fun deleteApiKeyProfile(
    userId: String,
    profileId: String,
    wasActive: Boolean,
    fallbackProfileId: String?,
    currentModelId: String,
  ): Result<Unit> {
    val docRef = keyProfilesRef(userId).document(profileId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
      require(profileId.isNotBlank()) { "Profile ID cannot be blank." }
      docRef.delete().await()

      if (wasActive) {
        upsertUserSettingsInternal(
          uid = uid,
          activeKeyProfileId = fallbackProfileId,
          updateActiveKey = true,
          modelId = GeminiModels.normalizeOrDefault(currentModelId),
        )
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docRef.path)
      Result.failure(e)
    }
  }

  suspend fun saveMessage(
    userId: String,
    sisterId: SisterId,
    isFromUser: Boolean,
    text: String,
  ): Result<Unit> {
    val cleanText = text.trim().take(8000)
    if (cleanText.isEmpty()) {
      return Result.failure(IllegalArgumentException("Message cannot be empty."))
    }
    var docPath = "users/$userId/conversations/${sisterId.name}/messages"
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      val docRef = sisterMessagesRef(uid, sisterId).document()
      docPath = docRef.path
      docRef.set(
        mapOf(
          "userId" to uid,
          "sisterId" to sisterId.name,
          "senderRole" to if (isFromUser) SisterMessage.ROLE_USER else SisterMessage.ROLE_MODEL,
          "text" to cleanText,
          "createdAt" to FieldValue.serverTimestamp(),
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun clearConversation(userId: String, sisterId: SisterId): Result<Unit> {
    val collectionRef = sisterMessagesRef(userId, sisterId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
      val snapshot = collectionRef.get().await()
      if (!snapshot.isEmpty) {
        snapshot.documents.chunked(450).forEach { chunk ->
          val batch = db.batch()
          chunk.forEach { doc -> batch.delete(doc.reference) }
          batch.commit().await()
        }
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, collectionRef.path)
      Result.failure(e)
    }
  }

  suspend fun updateEntitlementState(
    userId: String,
    subscriptionTier: SubscriptionTier? = null,
    trialTurnsUsed: Int? = null,
    selectedModelId: String? = null,
  ): Result<Unit> {
    val settingsRef = userDocRef(userId)
    return try {
      val uid = requireUserId()
      check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
      upsertUserSettingsInternal(
        uid = uid,
        activeKeyProfileId = null,
        updateActiveKey = false,
        modelId = GeminiModels.normalizeOrDefault(selectedModelId),
        subscriptionTier = subscriptionTier,
        trialTurnsUsed = trialTurnsUsed,
      )
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, settingsRef.path)
      Result.failure(e)
    }
  }

  private suspend fun upsertUserSettingsInternal(
    uid: String,
    activeKeyProfileId: String?,
    updateActiveKey: Boolean,
    modelId: String,
    seasonPreference: String? = null,
    updateSeasonPreference: Boolean = false,
    subscriptionTier: SubscriptionTier? = null,
    trialTurnsUsed: Int? = null,
  ) {
    val settingsRef = userDocRef(uid)
    val snapshot = settingsRef.get().await()
    val clampedTrial = trialTurnsUsed?.coerceIn(0, SubscriptionTier.MAX_TRIAL_TURNS)

    suspend fun writePayload(includeBillingFields: Boolean, safeModel: String) {
      if (!snapshot.exists()) {
        val payload = mutableMapOf<String, Any>(
          "userId" to uid,
          "selectedModelId" to safeModel,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (!activeKeyProfileId.isNullOrBlank()) {
          payload["activeKeyProfileId"] = activeKeyProfileId
        }
        if (!seasonPreference.isNullOrBlank()) {
          payload["seasonPreference"] = seasonPreference
        }
        if (includeBillingFields) {
          if (subscriptionTier != null) payload["subscriptionTier"] = subscriptionTier.name
          if (clampedTrial != null) payload["trialTurnsUsed"] = clampedTrial
        }
        settingsRef.set(payload).await()
      } else {
        val updates = mutableMapOf<String, Any>(
          "selectedModelId" to safeModel,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (updateActiveKey) {
          updates["activeKeyProfileId"] =
            activeKeyProfileId?.takeIf { it.isNotBlank() } ?: FieldValue.delete()
        }
        if (updateSeasonPreference && !seasonPreference.isNullOrBlank()) {
          updates["seasonPreference"] = seasonPreference
        }
        if (includeBillingFields) {
          if (subscriptionTier != null) updates["subscriptionTier"] = subscriptionTier.name
          if (clampedTrial != null) updates["trialTurnsUsed"] = clampedTrial
        }
        settingsRef.update(updates).await()
      }
    }

    try {
      writePayload(includeBillingFields = true, safeModel = modelId)
    } catch (e: FirebaseFirestoreException) {
      if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
        // Fallback if remote Firestore rules haven't been updated for Gemini 3.5/3.8/4 IDs yet.
        val legacySafeModel = when (modelId) {
          GeminiModels.DEFAULT_MODEL -> "gemini-2.0-flash-lite"
          else -> "gemini-2.5-flash"
        }
        writePayload(includeBillingFields = false, safeModel = legacySafeModel)
      } else {
        throw e
      }
    }
  }
}
