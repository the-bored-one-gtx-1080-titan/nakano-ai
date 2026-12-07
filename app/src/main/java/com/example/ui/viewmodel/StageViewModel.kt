package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.NakanoAiRepository
import com.example.billing.EntitlementPreferences
import com.example.data.cloud.NakanoCloudRepository
import com.example.model.ApiKeyProfile
import com.example.model.CanonArcStage
import com.example.model.CanonBaselineDefaults
import com.example.model.CanonScene
import com.example.model.GeminiModels
import com.example.model.NakanoRoster
import com.example.model.NakanoSister
import com.example.model.QuoteBookmark
import com.example.model.SeasonEdition
import com.example.model.SeasonPreference
import com.example.model.SisterId
import com.example.model.SisterMessage
import com.example.model.SisterProgressState
import com.example.model.SubscriptionTier
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val TAG = "StageViewModel"
private const val AI_TIMEOUT_MS = 60_000L

sealed interface WelcomeStreamState {
  data object LoadingConfig : WelcomeStreamState
  data object NeedsApiKey : WelcomeStreamState
  data object Loading : WelcomeStreamState
  data class Streaming(val partialText: String) : WelcomeStreamState
  data class Ready(val text: String) : WelcomeStreamState
  data class Error(val message: String) : WelcomeStreamState
}

sealed interface ResponseStreamState {
  data object Idle : ResponseStreamState
  data object WaitingFirstToken : ResponseStreamState
  data class Streaming(val userPrompt: String, val partialReply: String) : ResponseStreamState
  data class Error(val userPrompt: String, val message: String) : ResponseStreamState
}

data class TryModelPlaygroundState(
  val selectedSisterId: SisterId = SisterId.MIKU,
  val targetModelId: String = GeminiModels.PRO_MODEL,
  val promptInput: String = "",
  val activePrompt: String = "",
  val responseText: String = "",
  val isStreaming: Boolean = false,
  val errorMessage: String? = null,
)

data class AccountCloudState(
  val isLoading: Boolean = true,
  val isDemoMode: Boolean = false,
  val profiles: List<ApiKeyProfile> = emptyList(),
  val activeProfile: ApiKeyProfile? = null,
  val selectedModelId: String = GeminiModels.DEFAULT_MODEL,
  val entitledTier: SubscriptionTier = SubscriptionTier.FREE,
  val trialTurnsUsed: Int = 0,
  val seasonPreference: SeasonPreference = SeasonPreference.AUTO,
  val resolvedSeason: SeasonEdition = SeasonEdition.detectCurrent(),
  val syncError: String? = null,
) {
  val hasActiveKey: Boolean
    get() = activeProfile?.apiKey?.isNotBlank() == true

  val canUseAi: Boolean
    get() = isDemoMode || hasActiveKey

  val trialTurnsRemaining: Int
    get() = (SubscriptionTier.MAX_TRIAL_TURNS - trialTurnsUsed).coerceIn(0, SubscriptionTier.MAX_TRIAL_TURNS)
}

@OptIn(ExperimentalCoroutinesApi::class)
class StageViewModel(
  private val cloudRepository: NakanoCloudRepository?,
  private val aiRepository: NakanoAiRepository,
  private val currentUserId: String?,
  private val currentUserEmail: String? = null,
  private val entitlementPrefs: EntitlementPreferences? = null,
  playOwnedTierFlow: StateFlow<SubscriptionTier> = MutableStateFlow(SubscriptionTier.FREE),
) : ViewModel() {

  val isDemoMode: Boolean = cloudRepository == null || currentUserId.isNullOrBlank()

  private val _selectedSisterId = MutableStateFlow(SisterId.MIKU)
  val selectedSisterId: StateFlow<SisterId> = _selectedSisterId.asStateFlow()

  private val _mutationBusy = MutableStateFlow(false)
  val mutationBusy: StateFlow<Boolean> = _mutationBusy.asStateFlow()

  private val _mutationError = MutableStateFlow<String?>(null)
  val mutationError: StateFlow<String?> = _mutationError.asStateFlow()

  private val _localTrialTurnsUsed = MutableStateFlow(
    entitlementPrefs?.getTrialTurnsUsed(currentUserId) ?: 0
  )
  private val _localCachedTier = MutableStateFlow(
    entitlementPrefs?.getCachedPlayTier(currentUserId) ?: SubscriptionTier.FREE
  )
  private val _playOwnedTier = playOwnedTierFlow

  private val _tryModelState = MutableStateFlow(TryModelPlaygroundState())
  val tryModelState: StateFlow<TryModelPlaygroundState> = _tryModelState.asStateFlow()

  // Temporary in-memory session stores for Live Demo mode (zero Firestore writes)
  private val _demoSeasonPreference = MutableStateFlow(SeasonPreference.AUTO)
  private val _demoSisterStates = MutableStateFlow(
    SisterId.entries.associateWith { CanonBaselineDefaults.defaultProgressFor(it) }
  )
  private val _demoBookmarks = MutableStateFlow<List<QuoteBookmark>>(emptyList())
  private val _demoMessages = MutableStateFlow<Map<SisterId, List<SisterMessage>>>(emptyMap())

  val accountState: StateFlow<AccountCloudState> = if (isDemoMode) {
    combine(
      _demoSeasonPreference,
      _playOwnedTier,
      _localCachedTier,
      _localTrialTurnsUsed,
    ) { pref, playTier, cachedTier, usedTurns ->
      val tier = SubscriptionTier.resolveEntitled(
        userEmail = currentUserEmail,
        playOwnedTier = playTier,
        cloudTier = SubscriptionTier.FREE,
        localTier = cachedTier,
      )
      AccountCloudState(
        isLoading = false,
        isDemoMode = true,
        selectedModelId = tier.includedModelId,
        entitledTier = tier,
        trialTurnsUsed = usedTurns.coerceIn(0, SubscriptionTier.MAX_TRIAL_TURNS),
        seasonPreference = pref,
        resolvedSeason = pref.resolveEdition(),
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000L),
      initialValue = AccountCloudState(
        isLoading = false,
        isDemoMode = true,
        trialTurnsUsed = _localTrialTurnsUsed.value,
        seasonPreference = SeasonPreference.AUTO,
        resolvedSeason = SeasonEdition.detectCurrent(),
      ),
    )
  } else {
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)

    val settingsFlow = repo.observeUserSettings(uid)
      .map<_, Pair<com.example.model.UserAccountSettings?, String?>> { settings -> settings to null }
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing user settings", rootError)
        emit(null to (rootError.localizedMessage ?: "Failed to sync account preferences."))
      }

    val profilesFlow = repo.observeApiKeyProfiles(uid)
      .map<List<ApiKeyProfile>, Pair<List<ApiKeyProfile>, String?>> { list -> list to null }
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing API key profiles", rootError)
        emit(emptyList<ApiKeyProfile>() to (rootError.localizedMessage ?: "Failed to sync saved API keys."))
      }

    combine(
      settingsFlow,
      profilesFlow,
      _playOwnedTier,
      _localCachedTier,
      _localTrialTurnsUsed,
    ) {
        (settings, settingsError),
        (profiles, profilesError),
        playTier,
        cachedTier,
        localTrials,
      ->
      val activeProfile = profiles.firstOrNull { it.id == settings?.activeKeyProfileId }
        ?: profiles.firstOrNull()
      val entitledTier = SubscriptionTier.resolveEntitled(
        userEmail = currentUserEmail,
        playOwnedTier = playTier,
        cloudTier = settings?.resolvedSubscriptionTier ?: SubscriptionTier.FREE,
        localTier = cachedTier,
      )
      val rawModel = settings?.selectedModelId ?: GeminiModels.DEFAULT_MODEL
      val effectiveModel = GeminiModels.effectiveForTier(rawModel, entitledTier)
      val mergedTrials = maxOf(
        localTrials,
        settings?.trialTurnsUsed ?: 0,
      ).coerceIn(0, SubscriptionTier.MAX_TRIAL_TURNS)
      val seasonPref = settings?.resolvedSeasonPreference ?: SeasonPreference.AUTO
      val resolvedSeason = seasonPref.resolveEdition()
      AccountCloudState(
        isLoading = false,
        isDemoMode = false,
        profiles = profiles,
        activeProfile = activeProfile,
        selectedModelId = effectiveModel,
        entitledTier = entitledTier,
        trialTurnsUsed = mergedTrials,
        seasonPreference = seasonPref,
        resolvedSeason = resolvedSeason,
        syncError = settingsError ?: profilesError,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000L),
      initialValue = AccountCloudState(isLoading = true, isDemoMode = false),
    )
  }

  private val sisterStatesMap: StateFlow<Map<SisterId, SisterProgressState>> = if (isDemoMode) {
    _demoSisterStates.asStateFlow()
  } else {
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    repo.observeSisterStates(uid)
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing sister states", rootError)
        emit(
          SisterId.entries.associateWith { CanonBaselineDefaults.defaultProgressFor(it) }
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SisterId.entries.associateWith { CanonBaselineDefaults.defaultProgressFor(it) },
      )
  }

  val activeSisterState: StateFlow<SisterProgressState> = combine(
    _selectedSisterId,
    sisterStatesMap,
  ) { sisterId, statesMap ->
    statesMap[sisterId] ?: CanonBaselineDefaults.defaultProgressFor(sisterId)
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000L),
    initialValue = CanonBaselineDefaults.defaultProgressFor(SisterId.MIKU),
  )

  val bookmarks: StateFlow<List<QuoteBookmark>> = if (isDemoMode) {
    _demoBookmarks.asStateFlow()
  } else {
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    repo.observeBookmarks(uid)
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing bookmarks", rootError)
        emit(emptyList())
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
      )
  }

  val allHistories: StateFlow<Map<SisterId, List<SisterMessage>>> = if (isDemoMode) {
    _demoMessages.asStateFlow()
  } else {
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    repo.observeAllMessages(uid)
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing individual sister conversations", rootError)
        _mutationError.value = rootError.localizedMessage ?: "Failed to sync conversation history."
        emit(emptyMap())
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyMap(),
      )
  }

  val historyForSelected: StateFlow<List<SisterMessage>> = combine(
    _selectedSisterId,
    allHistories,
  ) { sisterId, map ->
    map[sisterId].orEmpty()
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000L),
    initialValue = emptyList(),
  )

  private val _welcomeState = MutableStateFlow<WelcomeStreamState>(WelcomeStreamState.LoadingConfig)
  val welcomeState: StateFlow<WelcomeStreamState> = _welcomeState.asStateFlow()

  private val _streamState = MutableStateFlow<ResponseStreamState>(ResponseStreamState.Idle)
  val streamState: StateFlow<ResponseStreamState> = _streamState.asStateFlow()

  private val _pendingPrompt = MutableStateFlow<String?>(null)
  val pendingPrompt: StateFlow<String?> = _pendingPrompt.asStateFlow()

  private val _inputText = MutableStateFlow("")
  val inputText: StateFlow<String> = _inputText.asStateFlow()

  private val sessionWelcomeCache = ConcurrentHashMap<SisterId, String>()
  private var lastWelcomeCredentialSignature: String? = null

  private var welcomeJob: Job? = null
  private var replyJob: Job? = null
  private var tryModelJob: Job? = null

  init {
    viewModelScope.launch {
      accountState
        .distinctUntilChangedBy { state ->
          listOf(
            state.isLoading,
            state.isDemoMode,
            state.activeProfile?.id,
            state.activeProfile?.apiKey,
            state.selectedModelId,
            state.resolvedSeason,
          )
        }
        .collect { state ->
          if (state.isLoading) {
            _welcomeState.value = WelcomeStreamState.LoadingConfig
            return@collect
          }
          val activeKey = state.activeProfile?.apiKey.orEmpty()
          if (!state.isDemoMode && activeKey.isBlank()) {
            welcomeJob?.cancel()
            sessionWelcomeCache.clear()
            lastWelcomeCredentialSignature = null
            _welcomeState.value = WelcomeStreamState.NeedsApiKey
          } else {
            val signature = if (state.isDemoMode) {
              "DEMO|${state.resolvedSeason.name}"
            } else {
              "${state.activeProfile?.id}|${activeKey.hashCode()}|${state.selectedModelId}|${state.resolvedSeason.name}"
            }
            val configChanged = lastWelcomeCredentialSignature != null &&
              lastWelcomeCredentialSignature != signature
            if (configChanged) {
              sessionWelcomeCache.clear()
            }
            lastWelcomeCredentialSignature = signature
            val sisterId = _selectedSisterId.value
            val sisterState = sisterStatesMap.value[sisterId]
              ?: CanonBaselineDefaults.defaultProgressFor(sisterId)
            loadOrGenerateWelcome(
              sister = NakanoRoster.findById(sisterId),
              sisterState = sisterState,
              season = state.resolvedSeason,
              forceRefresh = configChanged,
              isDemoMode = state.isDemoMode,
              apiKey = activeKey,
              modelId = state.selectedModelId,
            )
          }
        }
    }
  }

  fun selectSister(sisterId: SisterId) {
    if (_selectedSisterId.value == sisterId) return
    replyJob?.cancel()
    _pendingPrompt.value = null
    _streamState.value = ResponseStreamState.Idle
    _selectedSisterId.value = sisterId

    val currentAccount = accountState.value
    if (currentAccount.isLoading) {
      _welcomeState.value = WelcomeStreamState.LoadingConfig
      return
    }
    val key = currentAccount.activeProfile?.apiKey.orEmpty()
    if (!currentAccount.canUseAi) {
      _welcomeState.value = WelcomeStreamState.NeedsApiKey
    } else {
      val sisterState = sisterStatesMap.value[sisterId]
        ?: CanonBaselineDefaults.defaultProgressFor(sisterId)
      loadOrGenerateWelcome(
        sister = NakanoRoster.findById(sisterId),
        sisterState = sisterState,
        season = currentAccount.resolvedSeason,
        forceRefresh = false,
        isDemoMode = currentAccount.isDemoMode,
        apiKey = key,
        modelId = currentAccount.selectedModelId,
      )
    }
  }

  fun refreshWelcome() {
    val currentAccount = accountState.value
    val key = currentAccount.activeProfile?.apiKey.orEmpty()
    if (!currentAccount.canUseAi) {
      _welcomeState.value = WelcomeStreamState.NeedsApiKey
      return
    }
    val sisterId = _selectedSisterId.value
    val sisterState = activeSisterState.value
    loadOrGenerateWelcome(
      sister = NakanoRoster.findById(sisterId),
      sisterState = sisterState,
      season = currentAccount.resolvedSeason,
      forceRefresh = true,
      isDemoMode = currentAccount.isDemoMode,
      apiKey = key,
      modelId = currentAccount.selectedModelId,
    )
  }

  fun selectSeasonPreference(preference: SeasonPreference) {
    val currentAccount = accountState.value
    if (currentAccount.seasonPreference == preference) return

    if (isDemoMode) {
      sessionWelcomeCache.clear()
      _demoSeasonPreference.value = preference
      return
    }

    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      _mutationError.value = null
      val result = repo.setSeasonPreference(
        userId = uid,
        seasonPreference = preference,
        currentModelId = currentAccount.selectedModelId,
      )
      result.fold(
        onSuccess = {
          sessionWelcomeCache.clear()
        },
        onFailure = { error ->
          _mutationError.value = error.localizedMessage ?: "Failed to update season preference."
        },
      )
    }
  }

  fun selectScene(scene: CanonScene) {
    val sisterId = _selectedSisterId.value
    val current = activeSisterState.value
    if (current.resolvedScene == scene) return

    viewModelScope.launch {
      val updatedState = current.copy(selectedScene = scene.name)
      if (isDemoMode) {
        _demoSisterStates.update { it + (sisterId to updatedState) }
      } else {
        requireNotNull(cloudRepository).saveSisterState(
          userId = requireNotNull(currentUserId),
          sisterId = sisterId,
          affinityScore = current.clampedAffinity,
          arcStage = current.resolvedArcStage,
          selectedScene = scene,
        )
      }
      sessionWelcomeCache.remove(sisterId)
      val currentAccount = accountState.value
      val key = currentAccount.activeProfile?.apiKey.orEmpty()
      if (currentAccount.canUseAi) {
        loadOrGenerateWelcome(
          sister = NakanoRoster.findById(sisterId),
          sisterState = updatedState,
          season = currentAccount.resolvedSeason,
          forceRefresh = true,
          isDemoMode = currentAccount.isDemoMode,
          apiKey = key,
          modelId = currentAccount.selectedModelId,
        )
      }
    }
  }

  fun selectArcStage(stage: CanonArcStage) {
    val sisterId = _selectedSisterId.value
    val current = activeSisterState.value
    val newAffinity = CanonBaselineDefaults.baselineScoreFor(sisterId, stage)

    viewModelScope.launch {
      val updatedState = current.copy(
        arcStage = stage.name,
        affinityScore = newAffinity.toLong(),
      )
      if (isDemoMode) {
        _demoSisterStates.update { it + (sisterId to updatedState) }
      } else {
        requireNotNull(cloudRepository).saveSisterState(
          userId = requireNotNull(currentUserId),
          sisterId = sisterId,
          affinityScore = newAffinity,
          arcStage = stage,
          selectedScene = current.resolvedScene,
        )
      }
      sessionWelcomeCache.remove(sisterId)
      val currentAccount = accountState.value
      val key = currentAccount.activeProfile?.apiKey.orEmpty()
      if (currentAccount.canUseAi) {
        loadOrGenerateWelcome(
          sister = NakanoRoster.findById(sisterId),
          sisterState = updatedState,
          season = currentAccount.resolvedSeason,
          forceRefresh = true,
          isDemoMode = currentAccount.isDemoMode,
          apiKey = key,
          modelId = currentAccount.selectedModelId,
        )
      }
    }
  }

  fun resetSelectedSisterToCanon() {
    val sisterId = _selectedSisterId.value
    val baseline = CanonBaselineDefaults.defaultProgressFor(sisterId)
    viewModelScope.launch {
      if (isDemoMode) {
        _demoSisterStates.update { it + (sisterId to baseline) }
      } else {
        requireNotNull(cloudRepository).saveSisterState(
          userId = requireNotNull(currentUserId),
          sisterId = sisterId,
          affinityScore = baseline.clampedAffinity,
          arcStage = baseline.resolvedArcStage,
          selectedScene = baseline.resolvedScene,
        )
      }
      sessionWelcomeCache.remove(sisterId)
      val currentAccount = accountState.value
      val key = currentAccount.activeProfile?.apiKey.orEmpty()
      if (currentAccount.canUseAi) {
        loadOrGenerateWelcome(
          sister = NakanoRoster.findById(sisterId),
          sisterState = baseline,
          season = currentAccount.resolvedSeason,
          forceRefresh = true,
          isDemoMode = currentAccount.isDemoMode,
          apiKey = key,
          modelId = currentAccount.selectedModelId,
        )
      }
    }
  }

  fun toggleBookmark(quoteText: String) {
    val clean = quoteText.trim()
    if (clean.isEmpty()) return
    val sisterId = _selectedSisterId.value
    val existing = bookmarks.value.firstOrNull {
      it.sisterId == sisterId.name && it.quoteText.trim() == clean
    }

    if (isDemoMode) {
      if (existing != null) {
        _demoBookmarks.update { list -> list.filterNot { it.id == existing.id } }
      } else {
        val state = activeSisterState.value
        val newItem = QuoteBookmark(
          id = UUID.randomUUID().toString(),
          userId = "demo",
          sisterId = sisterId.name,
          sceneId = state.resolvedScene.name,
          arcStage = state.resolvedArcStage.name,
          quoteText = clean.take(4000),
          createdAt = Timestamp.now(),
        )
        _demoBookmarks.update { list -> listOf(newItem) + list }
      }
      return
    }

    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      if (existing != null) {
        repo.deleteBookmark(uid, existing.id)
      } else {
        val state = activeSisterState.value
        repo.saveBookmark(
          userId = uid,
          sisterId = sisterId,
          scene = state.resolvedScene,
          arcStage = state.resolvedArcStage,
          quoteText = clean,
        )
      }
    }
  }

  fun deleteBookmark(bookmarkId: String) {
    if (isDemoMode) {
      _demoBookmarks.update { list -> list.filterNot { it.id == bookmarkId } }
      return
    }
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      repo.deleteBookmark(uid, bookmarkId)
    }
  }

  fun saveKeyProfile(
    existingProfileId: String?,
    label: String,
    apiKey: String,
    modelId: String,
    onSuccess: () -> Unit = {},
  ) {
    if (isDemoMode) return
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      _mutationBusy.value = true
      _mutationError.value = null
      val isEditingNonActive = existingProfileId != null &&
        accountState.value.activeProfile?.id != existingProfileId &&
        accountState.value.profiles.isNotEmpty()
      val result = repo.saveApiKeyProfile(
        userId = uid,
        existingProfileId = existingProfileId,
        label = label,
        apiKey = apiKey,
        modelId = modelId,
        makeActive = !isEditingNonActive,
      )
      _mutationBusy.value = false
      result.fold(
        onSuccess = {
          _streamState.value = ResponseStreamState.Idle
          onSuccess()
        },
        onFailure = { error ->
          _mutationError.value = error.localizedMessage ?: "Failed to save API key profile."
        },
      )
    }
  }

  fun switchActiveProfile(profileId: String) {
    if (isDemoMode) return
    val currentAccount = accountState.value
    if (currentAccount.activeProfile?.id == profileId) return
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      _mutationBusy.value = true
      _mutationError.value = null
      val result = repo.setActiveProfileAndModel(
        userId = uid,
        profileId = profileId,
        modelId = currentAccount.selectedModelId,
        updateActiveKey = true,
      )
      _mutationBusy.value = false
      result.onFailure { error ->
        _mutationError.value = error.localizedMessage ?: "Failed to switch API key profile."
      }
    }
  }

  fun selectModel(modelId: String): Boolean {
    val currentAccount = accountState.value
    val normalized = GeminiModels.normalizeOrDefault(modelId)
    if (!currentAccount.entitledTier.unlocksModel(normalized)) {
      return false
    }
    if (isDemoMode) return true
    if (currentAccount.selectedModelId == normalized) return true
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      _mutationBusy.value = true
      _mutationError.value = null
      val result = repo.setActiveProfileAndModel(
        userId = uid,
        profileId = currentAccount.activeProfile?.id,
        modelId = normalized,
        updateActiveKey = false,
      )
      _mutationBusy.value = false
      result.onFailure { error ->
        _mutationError.value = error.localizedMessage ?: "Failed to update Gemini model."
      }
    }
    return true
  }

  fun onPlayTierUnlocked(tier: SubscriptionTier) {
    if (tier == SubscriptionTier.FREE) return
    entitlementPrefs?.setCachedPlayTier(currentUserId, tier)
    _localCachedTier.update { existing -> if (tier.level > existing.level) tier else existing }
    val repo = cloudRepository ?: return
    val uid = currentUserId ?: return
    viewModelScope.launch {
      repo.updateEntitlementState(
        userId = uid,
        subscriptionTier = tier,
        selectedModelId = tier.includedModelId,
      )
    }
  }

  fun selectPlaygroundSister(sisterId: SisterId) {
    _tryModelState.update { it.copy(selectedSisterId = sisterId, errorMessage = null) }
  }

  fun selectPlaygroundModel(modelId: String) {
    val normalized = GeminiModels.normalizeOrDefault(modelId)
    val safeModel = if (normalized == GeminiModels.VIP_MODEL) GeminiModels.VIP_MODEL else GeminiModels.PRO_MODEL
    _tryModelState.update { it.copy(targetModelId = safeModel, errorMessage = null) }
  }

  fun onPlaygroundPromptChanged(text: String) {
    _tryModelState.update { it.copy(promptInput = text) }
  }

  fun clearTryModelError() {
    _tryModelState.update { it.copy(errorMessage = null) }
  }

  fun runTryModelPrompt(overridePrompt: String? = null) {
    val currentPlay = _tryModelState.value
    if (currentPlay.isStreaming) return
    val prompt = (overridePrompt ?: currentPlay.promptInput).trim()
    if (prompt.isEmpty()) return

    val currentAccount = accountState.value
    val targetModel = currentPlay.targetModelId
    val alreadyEntitled = currentAccount.entitledTier.unlocksModel(targetModel)
    if (!alreadyEntitled && currentAccount.trialTurnsRemaining <= 0) {
      _tryModelState.update {
        it.copy(
          errorMessage = "All 3 free trial turns have been used. Upgrade on the Pay page to continue.",
        )
      }
      return
    }

    val sister = NakanoRoster.findById(currentPlay.selectedSisterId)
    val sisterState = sisterStatesMap.value[sister.id]
      ?: CanonBaselineDefaults.defaultProgressFor(sister.id)
    val activeKey = currentAccount.activeProfile?.apiKey.orEmpty()
    val useDemoAi = currentAccount.isDemoMode || activeKey.isBlank()

    tryModelJob?.cancel()
    tryModelJob = viewModelScope.launch {
      _tryModelState.update {
        it.copy(
          promptInput = if (overridePrompt == null) "" else it.promptInput,
          activePrompt = prompt,
          responseText = "",
          isStreaming = true,
          errorMessage = null,
        )
      }

      val accumulated = StringBuilder()
      try {
        withTimeout(AI_TIMEOUT_MS) {
          aiRepository.streamSisterReply(
            isDemoMode = useDemoAi,
            apiKey = activeKey,
            modelId = targetModel,
            sister = sister,
            scene = sisterState.resolvedScene,
            arcStage = sisterState.resolvedArcStage,
            affinityScore = sisterState.clampedAffinity,
            season = currentAccount.resolvedSeason,
            priorMessages = emptyList(),
            userPrompt = prompt,
          ).collect { chunk ->
            if (chunk.isNotEmpty()) {
              accumulated.append(chunk)
              _tryModelState.update { st -> st.copy(responseText = accumulated.toString()) }
            }
          }
        }
        val finalReply = accumulated.toString().trim()
        if (finalReply.isEmpty()) {
          _tryModelState.update {
            it.copy(
              isStreaming = false,
              errorMessage = "${sister.firstName} didn't return a trial response. Try again.",
            )
          }
          return@launch
        }

        _tryModelState.update {
          it.copy(
            isStreaming = false,
            responseText = finalReply,
          )
        }

        if (!alreadyEntitled) {
          val nextUsed = (currentAccount.trialTurnsUsed + 1).coerceIn(0, SubscriptionTier.MAX_TRIAL_TURNS)
          entitlementPrefs?.setTrialTurnsUsed(currentUserId, nextUsed)
          _localTrialTurnsUsed.value = maxOf(_localTrialTurnsUsed.value, nextUsed)
          if (!isDemoMode && cloudRepository != null && currentUserId != null) {
            cloudRepository.updateEntitlementState(
              userId = currentUserId,
              trialTurnsUsed = nextUsed,
              selectedModelId = currentAccount.selectedModelId,
            )
          }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: TimeoutCancellationException) {
        _tryModelState.update {
          it.copy(
            isStreaming = false,
            errorMessage = "Model preview timed out after 60 seconds. Try again.",
          )
        }
      } catch (e: Exception) {
        _tryModelState.update {
          it.copy(
            isStreaming = false,
            errorMessage = e.localizedMessage ?: "Couldn't stream preview from $targetModel.",
          )
        }
      }
    }
  }

  fun deleteKeyProfile(profileId: String) {
    if (isDemoMode) return
    val currentAccount = accountState.value
    val wasActive = currentAccount.activeProfile?.id == profileId
    val fallback = currentAccount.profiles.firstOrNull { it.id != profileId }?.id
    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      _mutationBusy.value = true
      _mutationError.value = null
      val result = repo.deleteApiKeyProfile(
        userId = uid,
        profileId = profileId,
        wasActive = wasActive,
        fallbackProfileId = fallback,
        currentModelId = currentAccount.selectedModelId,
      )
      _mutationBusy.value = false
      result.onFailure { error ->
        _mutationError.value = error.localizedMessage ?: "Failed to delete API key profile."
      }
    }
  }

  fun dismissMutationError() {
    _mutationError.value = null
  }

  fun onInputChanged(value: String) {
    _inputText.value = value
  }

  fun sendPrompt(overrideText: String? = null) {
    val raw = overrideText ?: _inputText.value
    val prompt = raw.trim()
    if (prompt.isEmpty()) return

    val current = _streamState.value
    if (current is ResponseStreamState.WaitingFirstToken || current is ResponseStreamState.Streaming) {
      return
    }

    val currentAccount = accountState.value
    val activeKey = currentAccount.activeProfile?.apiKey.orEmpty()
    if (!currentAccount.canUseAi) {
      _welcomeState.value = WelcomeStreamState.NeedsApiKey
      return
    }

    val sister = NakanoRoster.findById(_selectedSisterId.value)
    val sisterState = activeSisterState.value
    replyJob?.cancel()
    replyJob = viewModelScope.launch {
      if (overrideText == null) {
        _inputText.value = ""
      }

      val priorHistory = if (isDemoMode) {
        _demoMessages.value[sister.id].orEmpty()
      } else {
        requireNotNull(cloudRepository)
          .getPriorMessages(requireNotNull(currentUserId), sister.id)
          .getOrElse { emptyList() }
      }

      if (isDemoMode) {
        appendDemoMessage(sister.id, isFromUser = true, text = prompt)
      } else {
        val saveUserResult = requireNotNull(cloudRepository).saveMessage(
          userId = requireNotNull(currentUserId),
          sisterId = sister.id,
          isFromUser = true,
          text = prompt,
        )
        if (saveUserResult.isFailure) {
          _streamState.value = ResponseStreamState.Error(
            userPrompt = prompt,
            message = saveUserResult.exceptionOrNull()?.localizedMessage
              ?: "Couldn't save message to your cloud account.",
          )
          return@launch
        }
      }

      _pendingPrompt.value = prompt
      streamAnswer(
        isDemoMode = currentAccount.isDemoMode,
        apiKey = activeKey,
        modelId = currentAccount.selectedModelId,
        sister = sister,
        sisterState = sisterState,
        season = currentAccount.resolvedSeason,
        priorHistory = priorHistory,
        prompt = prompt,
      )
    }
  }

  fun retryFailedPrompt() {
    val errorState = _streamState.value as? ResponseStreamState.Error ?: return
    val currentAccount = accountState.value
    val activeKey = currentAccount.activeProfile?.apiKey.orEmpty()
    if (!currentAccount.canUseAi) {
      _welcomeState.value = WelcomeStreamState.NeedsApiKey
      return
    }

    val sister = NakanoRoster.findById(_selectedSisterId.value)
    val sisterState = activeSisterState.value
    replyJob?.cancel()
    replyJob = viewModelScope.launch {
      val allSaved = if (isDemoMode) {
        _demoMessages.value[sister.id].orEmpty()
      } else {
        requireNotNull(cloudRepository)
          .getPriorMessages(requireNotNull(currentUserId), sister.id)
          .getOrElse { emptyList() }
      }
      val priorWithoutCurrent = if (allSaved.lastOrNull()?.isFromUser == true) {
        allSaved.dropLast(1)
      } else {
        allSaved
      }
      _pendingPrompt.value = errorState.userPrompt
      streamAnswer(
        isDemoMode = currentAccount.isDemoMode,
        apiKey = activeKey,
        modelId = currentAccount.selectedModelId,
        sister = sister,
        sisterState = sisterState,
        season = currentAccount.resolvedSeason,
        priorHistory = priorWithoutCurrent,
        prompt = errorState.userPrompt,
      )
    }
  }

  fun dismissReplyError() {
    if (_streamState.value is ResponseStreamState.Error) {
      _pendingPrompt.value = null
      _streamState.value = ResponseStreamState.Idle
    }
  }

  fun clearHistory(sisterId: SisterId = _selectedSisterId.value) {
    val isClearingActive = sisterId == _selectedSisterId.value
    if (isClearingActive) {
      replyJob?.cancel()
    }
    if (isDemoMode) {
      _demoMessages.update { it - sisterId }
      if (isClearingActive) {
        _pendingPrompt.value = null
        _streamState.value = ResponseStreamState.Idle
      }
      return
    }

    val repo = requireNotNull(cloudRepository)
    val uid = requireNotNull(currentUserId)
    viewModelScope.launch {
      val result = repo.clearConversation(uid, sisterId)
      result.fold(
        onSuccess = {
          if (isClearingActive) {
            _pendingPrompt.value = null
            _streamState.value = ResponseStreamState.Idle
          }
        },
        onFailure = { error ->
          _mutationError.value = error.localizedMessage ?: "Failed to clear synced conversation."
        },
      )
    }
  }

  private fun appendDemoMessage(sisterId: SisterId, isFromUser: Boolean, text: String) {
    val clean = text.trim().take(8000)
    if (clean.isEmpty()) return
    val msg = SisterMessage(
      id = UUID.randomUUID().toString(),
      userId = "demo",
      sisterId = sisterId.name,
      senderRole = if (isFromUser) SisterMessage.ROLE_USER else SisterMessage.ROLE_MODEL,
      text = clean,
      createdAt = Timestamp.now(),
    )
    _demoMessages.update { map ->
      val current = map[sisterId].orEmpty()
      map + (sisterId to (current + msg))
    }
  }

  private fun loadOrGenerateWelcome(
    sister: NakanoSister,
    sisterState: SisterProgressState,
    season: SeasonEdition,
    forceRefresh: Boolean,
    isDemoMode: Boolean,
    apiKey: String,
    modelId: String,
  ) {
    welcomeJob?.cancel()
    welcomeJob = viewModelScope.launch {
      if (!isDemoMode && apiKey.isBlank()) {
        _welcomeState.value = WelcomeStreamState.NeedsApiKey
        return@launch
      }

      if (!forceRefresh) {
        val cached = sessionWelcomeCache[sister.id]
        if (!cached.isNullOrBlank()) {
          _welcomeState.value = WelcomeStreamState.Ready(cached)
          return@launch
        }
      }

      _welcomeState.value = WelcomeStreamState.Loading
      val accumulated = StringBuilder()
      try {
        withTimeout(AI_TIMEOUT_MS) {
          aiRepository.streamWelcomeGreeting(
            isDemoMode = isDemoMode,
            apiKey = apiKey,
            modelId = modelId,
            sister = sister,
            scene = sisterState.resolvedScene,
            arcStage = sisterState.resolvedArcStage,
            affinityScore = sisterState.clampedAffinity,
            season = season,
            timeOfDayHint = currentTimeOfDayHint(),
          ).collect { chunkText ->
            if (chunkText.isNotEmpty()) {
              accumulated.append(chunkText)
              _welcomeState.value = WelcomeStreamState.Streaming(accumulated.toString())
            }
          }
        }
        val finalWelcome = accumulated.toString().trim()
        if (finalWelcome.isNotEmpty()) {
          sessionWelcomeCache[sister.id] = finalWelcome
          _welcomeState.value = WelcomeStreamState.Ready(finalWelcome)
        } else {
          _welcomeState.value = WelcomeStreamState.Error(
            "${sister.firstName} didn't say hello yet. Tap retry to greet her again."
          )
        }
      } catch (e: TimeoutCancellationException) {
        Log.e(TAG, "Welcome generation timed out for ${sister.firstName}", e)
        _welcomeState.value = WelcomeStreamState.Error(
          "Welcome message timed out after 60 seconds. Tap retry to try again."
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Welcome generation failed for ${sister.firstName}", e)
        _welcomeState.value = WelcomeStreamState.Error(
          e.localizedMessage ?: "Couldn't load ${sister.firstName}'s welcome message."
        )
      }
    }
  }

  private suspend fun streamAnswer(
    isDemoMode: Boolean,
    apiKey: String,
    modelId: String,
    sister: NakanoSister,
    sisterState: SisterProgressState,
    season: SeasonEdition,
    priorHistory: List<SisterMessage>,
    prompt: String,
  ) {
    _streamState.value = ResponseStreamState.WaitingFirstToken
    val accumulatedText = StringBuilder()
    try {
      withTimeout(AI_TIMEOUT_MS) {
        aiRepository.streamSisterReply(
          isDemoMode = isDemoMode,
          apiKey = apiKey,
          modelId = modelId,
          sister = sister,
          scene = sisterState.resolvedScene,
          arcStage = sisterState.resolvedArcStage,
          affinityScore = sisterState.clampedAffinity,
          season = season,
          priorMessages = priorHistory,
          userPrompt = prompt,
        ).collect { chunkText ->
          if (chunkText.isNotEmpty()) {
            accumulatedText.append(chunkText)
            _streamState.value = ResponseStreamState.Streaming(
              userPrompt = prompt,
              partialReply = accumulatedText.toString(),
            )
          }
        }
      }

      val finalReply = accumulatedText.toString().trim()
      if (finalReply.isNotEmpty()) {
        val nextAffinity = (sisterState.clampedAffinity + 3).coerceIn(0, 100)
        if (isDemoMode) {
          appendDemoMessage(sister.id, isFromUser = false, text = finalReply)
          val updatedState = sisterState.copy(affinityScore = nextAffinity.toLong())
          _demoSisterStates.update { it + (sister.id to updatedState) }
        } else {
          val repo = requireNotNull(cloudRepository)
          val uid = requireNotNull(currentUserId)
          val saveReplyResult = repo.saveMessage(
            userId = uid,
            sisterId = sister.id,
            isFromUser = false,
            text = finalReply,
          )
          if (saveReplyResult.isFailure) {
            _mutationError.value = saveReplyResult.exceptionOrNull()?.localizedMessage
              ?: "Reply received, but couldn't sync to cloud."
          } else {
            repo.saveSisterState(
              userId = uid,
              sisterId = sister.id,
              affinityScore = nextAffinity,
              arcStage = sisterState.resolvedArcStage,
              selectedScene = sisterState.resolvedScene,
            )
          }
        }
        _pendingPrompt.value = null
        _streamState.value = ResponseStreamState.Idle
      } else {
        _streamState.value = ResponseStreamState.Error(
          userPrompt = prompt,
          message = "${sister.firstName} didn't respond. Please try again.",
        )
      }
    } catch (e: TimeoutCancellationException) {
      Log.e(TAG, "Streaming timed out for ${sister.firstName}", e)
      _streamState.value = ResponseStreamState.Error(
        userPrompt = prompt,
        message = "Response timed out after 60 seconds. Check your connection and try again.",
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Gemini streaming failed for ${sister.firstName}", e)
      _streamState.value = ResponseStreamState.Error(
        userPrompt = prompt,
        message = e.localizedMessage ?: "Could not reach ${sister.firstName}.",
      )
    }
  }

  private fun currentTimeOfDayHint(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
      in 5..11 -> "morning"
      in 12..16 -> "afternoon"
      in 17..21 -> "evening"
      else -> "late night"
    }
  }
}
