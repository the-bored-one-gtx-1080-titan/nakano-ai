package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

import java.util.Calendar

enum class SeasonEdition(
  val label: String,
  val atmosphericHint: String,
) {
  SPRING(
    label = "Spring",
    atmosphericHint = "crisp spring breeze with drifting cherry blossom petals",
  ),
  SUMMER(
    label = "Summer",
    atmosphericHint = "warm summer twilight with festival lanterns and glowing fireflies",
  ),
  AUTUMN(
    label = "Autumn",
    atmosphericHint = "cool autumn air with falling crimson and amber maple leaves",
  ),
  CHRISTMAS(
    label = "Christmas",
    atmosphericHint = "snowy December chill with fairy lights, winter coats, and Christmas Eve atmosphere",
  );

  companion object {
    fun fromMonth(monthZeroBased: Int): SeasonEdition {
      return when (monthZeroBased) {
        Calendar.DECEMBER, Calendar.JANUARY, Calendar.FEBRUARY -> CHRISTMAS
        Calendar.MARCH, Calendar.APRIL, Calendar.MAY -> SPRING
        Calendar.JUNE, Calendar.JULY, Calendar.AUGUST -> SUMMER
        else -> AUTUMN
      }
    }

    fun detectCurrent(): SeasonEdition {
      return fromMonth(Calendar.getInstance().get(Calendar.MONTH))
    }
  }
}

enum class SeasonPreference(val label: String) {
  AUTO("Auto (By Date)"),
  SPRING("Spring"),
  SUMMER("Summer"),
  AUTUMN("Autumn"),
  CHRISTMAS("Christmas");

  fun resolveEdition(): SeasonEdition {
    return when (this) {
      AUTO -> SeasonEdition.detectCurrent()
      SPRING -> SeasonEdition.SPRING
      SUMMER -> SeasonEdition.SUMMER
      AUTUMN -> SeasonEdition.AUTUMN
      CHRISTMAS -> SeasonEdition.CHRISTMAS
    }
  }

  companion object {
    fun fromRaw(raw: String?): SeasonPreference {
      return entries.firstOrNull { it.name == raw } ?: AUTO
    }
  }
}

enum class SubscriptionTier(
  val level: Int,
  val displayName: String,
  val badgeLabel: String,
  val playProductId: String?,
  val fallbackPriceLabel: String,
  val includedModelId: String,
) {
  FREE(
    level = 0,
    displayName = "Free Tier",
    badgeLabel = "Free",
    playProductId = null,
    fallbackPriceLabel = "$0 / forever",
    includedModelId = GeminiModels.DEFAULT_MODEL,
  ),
  PRO(
    level = 1,
    displayName = "Supporter Pro",
    badgeLabel = "Pro",
    playProductId = "nakano_supporter_pro",
    fallbackPriceLabel = "$4.99 / mo",
    includedModelId = GeminiModels.PRO_MODEL,
  ),
  VIP(
    level = 2,
    displayName = "VIP Legendary",
    badgeLabel = "VIP",
    playProductId = "nakano_vip_legendary",
    fallbackPriceLabel = "$9.99 / mo",
    includedModelId = GeminiModels.VIP_MODEL,
  );

  fun unlocksModel(modelId: String): Boolean {
    val required = GeminiModels.requiredTierFor(modelId)
    return level >= required.level
  }

  companion object {
    const val OWNER_VIP_EMAIL = "pedroraccoon213@gmail.com"
    const val MAX_TRIAL_TURNS = 3

    fun fromRaw(raw: String?): SubscriptionTier {
      return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: FREE
    }

    fun resolveEntitled(
      userEmail: String?,
      playOwnedTier: SubscriptionTier,
      cloudTier: SubscriptionTier,
      localTier: SubscriptionTier = FREE,
    ): SubscriptionTier {
      if (userEmail?.trim()?.lowercase() == OWNER_VIP_EMAIL) return VIP
      return listOf(playOwnedTier, cloudTier, localTier).maxBy { it.level }
    }
  }
}

object GeminiModels {
  const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
  const val PRO_MODEL = "gemini-3.8-flash"
  const val VIP_MODEL = "gemini-4-hydrogen"

  val available: List<Pair<String, String>> = listOf(
    DEFAULT_MODEL to "Gemini 3.5 Flash-Lite (Free Tier)",
    PRO_MODEL to "Gemini 3.8 Flash (Supporter Pro)",
    VIP_MODEL to "Gemini 4 Hydrogen (VIP Legendary)",
  )

  val playgroundModels: List<Pair<String, String>> = listOf(
    PRO_MODEL to "Gemini 3.8 Flash (Supporter Pro)",
    VIP_MODEL to "Gemini 4 Hydrogen (VIP Legendary)",
  )

  private val legacyModelMap = mapOf(
    "gemini-2.0-flash-lite" to DEFAULT_MODEL,
    "gemini-2.5-flash-lite" to DEFAULT_MODEL,
    "gemini-2.0-flash" to PRO_MODEL,
    "gemini-2.5-flash" to PRO_MODEL,
    "gemini-2.5-pro" to VIP_MODEL,
  )

  fun requiredTierFor(modelId: String?): SubscriptionTier {
    return when (normalizeOrDefault(modelId)) {
      VIP_MODEL -> SubscriptionTier.VIP
      PRO_MODEL -> SubscriptionTier.PRO
      else -> SubscriptionTier.FREE
    }
  }

  fun normalizeOrDefault(modelId: String?): String {
    val trimmed = modelId?.trim().orEmpty()
    val migrated = legacyModelMap[trimmed] ?: trimmed
    return if (available.any { it.first == migrated }) migrated else DEFAULT_MODEL
  }

  fun effectiveForTier(modelId: String?, tier: SubscriptionTier): String {
    val normalized = normalizeOrDefault(modelId)
    return if (tier.unlocksModel(normalized)) normalized else tier.includedModelId
  }

  fun firestoreSafe(modelId: String?): String {
    return normalizeOrDefault(modelId)
  }
}

enum class CanonArcStage(
  val label: String,
  val defaultScore: Int,
  val promptGuidance: String,
) {
  FIRST_IMPRESSION(
    label = "First Impression",
    defaultScore = 20,
    promptGuidance = "Early-anime baseline: sisters who distrust or resent Futaro (especially Nino and Itsuki) stay genuinely guarded, stubborn, or hostile toward him.",
  ),
  RELUCTANT_STUDY(
    label = "Reluctant Study",
    defaultScore = 52,
    promptGuidance = "Mid-tutoring baseline: she still stays firmly in character with her quirks and pride, yet grudgingly acknowledges Futaro's effort as a tutor.",
  ),
  OPENING_UP(
    label = "Opening Up",
    defaultScore = 82,
    promptGuidance = "Later-trust baseline: she still teases, bickers, or acts flustered in character, while genuinely trusting Futaro and valuing the five sisters' progress together.",
  );

  companion object {
    fun fromRaw(raw: String?): CanonArcStage {
      return entries.firstOrNull { it.name == raw } ?: FIRST_IMPRESSION
    }
  }
}

enum class CanonScene(
  val shortLabel: String,
  val settingPrompt: String,
) {
  PENTHOUSE_STUDY(
    shortLabel = "Penthouse Study",
    settingPrompt = "the Nakano luxury penthouse living room for an afternoon tutoring session",
  ),
  ASAHIYAMA_CAFETERIA(
    shortLabel = "Cafeteria",
    settingPrompt = "the Asahiyama High School cafeteria during lunch break",
  ),
  EXAM_PREP(
    shortLabel = "Exam Prep",
    settingPrompt = "a tense late-night study sprint right before midterms where failing grades are on the line",
  ),
  FESTIVAL_NIGHT(
    shortLabel = "Festival",
    settingPrompt = "the summer fireworks festival night in town wearing yukata away from textbooks",
  ),
  SPRING_SHRINE(
    shortLabel = "Spring Shrine",
    settingPrompt = "a quiet Tokyo shrine pathway beneath blooming cherry blossom trees in spring",
  ),
  AUTUMN_PARK(
    shortLabel = "Autumn Park",
    settingPrompt = "a crisp autumn park path covered in red and gold maple leaves after school",
  ),
  CHRISTMAS_EVE(
    shortLabel = "Christmas Eve",
    settingPrompt = "the Nakano penthouse decorated with fairy lights and Christmas cake on a snowy December night",
  );

  companion object {
    fun fromRaw(raw: String?): CanonScene {
      return entries.firstOrNull { it.name == raw } ?: PENTHOUSE_STUDY
    }

    fun orderedFor(season: SeasonEdition): List<CanonScene> {
      val featured = when (season) {
        SeasonEdition.SPRING -> SPRING_SHRINE
        SeasonEdition.SUMMER -> FESTIVAL_NIGHT
        SeasonEdition.AUTUMN -> AUTUMN_PARK
        SeasonEdition.CHRISTMAS -> CHRISTMAS_EVE
      }
      val others = entries.filter { it != PENTHOUSE_STUDY && it != featured }
      return listOf(PENTHOUSE_STUDY, featured) + others
    }
  }
}

object SeasonalTopicPack {
  fun topicsFor(sister: NakanoSister, season: SeasonEdition): List<String> {
    val seasonalPrompts = when (sister.id) {
      SisterId.ICHIKA -> when (season) {
        SeasonEdition.SPRING -> listOf(
          "Going sakura viewing between auditions?",
          "New spring script you're hiding?",
        )
        SeasonEdition.SUMMER -> listOf(
          "Planning to sneak out to the fireworks?",
          "Iced frappuccino break from studying?",
        )
        SeasonEdition.AUTUMN -> listOf(
          "Got a fall drama shoot coming up?",
          "Autumn walk after tutoring?",
        )
        SeasonEdition.CHRISTMAS -> listOf(
          "What's your Christmas Eve schedule?",
          "Are we studying or celebrating tonight?",
        )
      }
      SisterId.NINO -> when (season) {
        SeasonEdition.SPRING -> listOf(
          "Why's our tutor crashing spring break?",
          "Leave—we have our own cherry blossom plans.",
        )
        SeasonEdition.SUMMER -> listOf(
          "Stay out of our summer festival plans.",
          "Did you bake sweets just for your sisters?",
        )
        SeasonEdition.AUTUMN -> listOf(
          "Stop lecturing us on a chilly autumn day.",
          "Making pumpkin treats without me?",
        )
        SeasonEdition.CHRISTMAS -> listOf(
          "Why are you here on Christmas Eve, Uesugi?",
          "That Christmas cake looks suspiciously fancy.",
        )
      }
      SisterId.MIKU -> when (season) {
        SeasonEdition.SPRING -> listOf(
          "Which Sengoku lord loved cherry blossoms?",
          "Matcha soda taste better in spring?",
        )
        SeasonEdition.SUMMER -> listOf(
          "Wanna slip away from the summer crowd?",
          "History trivia before the fireworks start?",
        )
        SeasonEdition.AUTUMN -> listOf(
          "Autumn campaign notes on Takeda Shingen?",
          "Wearing those headphones in the park?",
        )
        SeasonEdition.CHRISTMAS -> listOf(
          "Studying quietly with warm green tea?",
          "Did you try baking a Christmas cake?",
        )
      }
      SisterId.YOTSUBA -> when (season) {
        SeasonEdition.SPRING -> listOf(
          "Let's jog under the sakura trees!",
          "Which spring club asked for your help?",
        )
        SeasonEdition.SUMMER -> listOf(
          "Ready for festival games and shaved ice?!",
          "Finish your summer worksheets yet?",
        )
        SeasonEdition.AUTUMN -> listOf(
          "Helping with the autumn sports festival?",
          "Let's race through these maple leaves!",
        )
        SeasonEdition.CHRISTMAS -> listOf(
          "Did you decorate the whole penthouse?!",
          "Christmas study party—let's go!!",
        )
      }
      SisterId.ITSUKI -> when (season) {
        SeasonEdition.SPRING -> listOf(
          "Spring term goals for Asahiyama High?",
          "I saw sakura mochi in your bag...",
        )
        SeasonEdition.SUMMER -> listOf(
          "Reviewing summer break flashcards?",
          "Did you sneak festival stall food again?",
        )
        SeasonEdition.AUTUMN -> listOf(
          "Craving roasted sweet potatoes today?",
          "Let's drill autumn mock-exam science.",
        )
        SeasonEdition.CHRISTMAS -> listOf(
          "Are you hiding extra Christmas meat buns?",
          "Even on Christmas Eve, grades come first.",
        )
      }
    }
    return seasonalPrompts + sister.starterPrompts.take(2)
  }
}

object CanonBaselineDefaults {
  fun defaultProgressFor(sisterId: SisterId): SisterProgressState {
    val (score, stage) = when (sisterId) {
      SisterId.NINO -> 10L to CanonArcStage.FIRST_IMPRESSION
      SisterId.ITSUKI -> 25L to CanonArcStage.FIRST_IMPRESSION
      SisterId.MIKU -> 35L to CanonArcStage.FIRST_IMPRESSION
      SisterId.ICHIKA -> 55L to CanonArcStage.RELUCTANT_STUDY
      SisterId.YOTSUBA -> 78L to CanonArcStage.RELUCTANT_STUDY
    }
    return SisterProgressState(
      id = sisterId.name,
      sisterId = sisterId.name,
      affinityScore = score,
      arcStage = stage.name,
      selectedScene = CanonScene.PENTHOUSE_STUDY.name,
    )
  }

  fun baselineScoreFor(sisterId: SisterId, stage: CanonArcStage): Int {
    if (stage == CanonArcStage.FIRST_IMPRESSION) {
      return when (sisterId) {
        SisterId.NINO -> 10
        SisterId.ITSUKI -> 25
        SisterId.MIKU -> 35
        SisterId.ICHIKA -> 45
        SisterId.YOTSUBA -> 72
      }
    }
    if (stage == CanonArcStage.RELUCTANT_STUDY) {
      return when (sisterId) {
        SisterId.NINO -> 40
        SisterId.ITSUKI -> 50
        SisterId.MIKU -> 58
        SisterId.ICHIKA -> 55
        SisterId.YOTSUBA -> 78
      }
    }
    return when (sisterId) {
      SisterId.NINO -> 76
      SisterId.ITSUKI -> 80
      SisterId.MIKU -> 86
      SisterId.ICHIKA -> 84
      SisterId.YOTSUBA -> 92
    }
  }
}

@Keep
@IgnoreExtraProperties
data class UserAccountSettings(
  @DocumentId val id: String = "",
  val userId: String = "",
  val activeKeyProfileId: String? = null,
  val selectedModelId: String = GeminiModels.DEFAULT_MODEL,
  val seasonPreference: String? = null,
  val subscriptionTier: String? = null,
  val trialTurnsUsed: Int = 0,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  @get:Exclude
  val resolvedSeasonPreference: SeasonPreference
    get() = SeasonPreference.fromRaw(seasonPreference)

  @get:Exclude
  val resolvedSubscriptionTier: SubscriptionTier
    get() = SubscriptionTier.fromRaw(subscriptionTier)
}

@Keep
@IgnoreExtraProperties
data class ApiKeyProfile(
  @DocumentId val id: String = "",
  val userId: String = "",
  val label: String = "",
  val apiKey: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  @get:Exclude
  val maskedKeyPreview: String
    get() {
      val trimmed = apiKey.trim()
      if (trimmed.length <= 10) return "••••••••"
      return "${trimmed.take(6)}••••${trimmed.takeLast(4)}"
    }
}

@Keep
@IgnoreExtraProperties
data class SisterProgressState(
  @DocumentId val id: String = "",
  val userId: String = "",
  val sisterId: String = SisterId.MIKU.name,
  val affinityScore: Long = 35L,
  val arcStage: String = CanonArcStage.FIRST_IMPRESSION.name,
  val selectedScene: String = CanonScene.PENTHOUSE_STUDY.name,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  @get:Exclude
  val resolvedArcStage: CanonArcStage
    get() = CanonArcStage.fromRaw(arcStage)

  @get:Exclude
  val resolvedScene: CanonScene
    get() = CanonScene.fromRaw(selectedScene)

  @get:Exclude
  val clampedAffinity: Int
    get() = affinityScore.toInt().coerceIn(0, 100)
}

@Keep
@IgnoreExtraProperties
data class QuoteBookmark(
  @DocumentId val id: String = "",
  val userId: String = "",
  val sisterId: String = SisterId.MIKU.name,
  val sceneId: String = CanonScene.PENTHOUSE_STUDY.name,
  val arcStage: String = CanonArcStage.FIRST_IMPRESSION.name,
  val quoteText: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
) {
  @get:Exclude
  val resolvedSisterId: SisterId
    get() = SisterId.entries.firstOrNull { it.name == sisterId } ?: SisterId.MIKU

  @get:Exclude
  val resolvedScene: CanonScene
    get() = CanonScene.fromRaw(sceneId)

  @get:Exclude
  val resolvedArcStage: CanonArcStage
    get() = CanonArcStage.fromRaw(arcStage)
}

@Keep
@IgnoreExtraProperties
data class SisterMessage(
  @DocumentId val id: String = "",
  val userId: String = "",
  val sisterId: String = SisterId.MIKU.name,
  val senderRole: String = ROLE_USER,
  val text: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
) {
  @get:Exclude
  val isFromUser: Boolean
    get() = senderRole == ROLE_USER

  companion object {
    const val ROLE_USER = "user"
    const val ROLE_MODEL = "model"
  }
}
