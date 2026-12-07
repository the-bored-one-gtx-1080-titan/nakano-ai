package com.example.ai

import com.example.model.CanonArcStage
import com.example.model.CanonScene
import com.example.model.NakanoSister
import com.example.model.SeasonEdition
import com.example.model.SisterMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val DEMO_GEMINI_MODEL = "gemini-3.8-flash"

class NakanoAiRepository(
  private val studioClient: GeminiStudioClient = GeminiStudioClient(),
) {
  private val firebaseAi by lazy { Firebase.ai }

  private fun demoGenerationConfig() = generationConfig {
    thinkingConfig = thinkingConfig {
      thinkingLevel = ThinkingLevel.LOW
    }
  }

  fun streamWelcomeGreeting(
    isDemoMode: Boolean,
    apiKey: String,
    modelId: String,
    sister: NakanoSister,
    scene: CanonScene,
    arcStage: CanonArcStage,
    affinityScore: Int,
    season: SeasonEdition,
    timeOfDayHint: String,
  ): Flow<String> {
    val dynamicSystemInstruction = buildDynamicSystemInstruction(
      sister = sister,
      scene = scene,
      arcStage = arcStage,
      affinityScore = affinityScore,
      season = season,
    )

    val prompt = """
      Futaro Uesugi just crossed paths with you at ${scene.settingPrompt} during a ${season.label.lowercase()} $timeOfDayHint (${season.atmosphericHint}).
      Deliver a short 1 to 2 sentence opening reaction in character as ${sister.fullName}, true to your exact canon anime attitude at the '${arcStage.label}' stage (trust $affinityScore%).
      Do not force friendliness or warmth if your character dislikes or distrusts him at this stage (especially Nino at First Impression, even during festive seasons).
      Do not use asterisk stage directions and do not mention AI.
    """.trimIndent()

    return if (isDemoMode) {
      val demoModel = firebaseAi.generativeModel(
        modelName = DEMO_GEMINI_MODEL,
        generationConfig = demoGenerationConfig(),
        systemInstruction = content { text(dynamicSystemInstruction) },
      )
      demoModel.generateContentStream(content { text(prompt) })
        .map { chunk -> chunk.text.orEmpty() }
    } else {
      studioClient.streamGenerateContent(
        apiKey = apiKey,
        modelId = modelId,
        systemInstruction = dynamicSystemInstruction,
        turns = listOf(GeminiTurn(role = "user", text = prompt)),
      )
    }
  }

  fun streamSisterReply(
    isDemoMode: Boolean,
    apiKey: String,
    modelId: String,
    sister: NakanoSister,
    scene: CanonScene,
    arcStage: CanonArcStage,
    affinityScore: Int,
    season: SeasonEdition,
    priorMessages: List<SisterMessage>,
    userPrompt: String,
  ): Flow<String> {
    val dynamicSystemInstruction = buildDynamicSystemInstruction(
      sister = sister,
      scene = scene,
      arcStage = arcStage,
      affinityScore = affinityScore,
      season = season,
    )

    val turns = buildList {
      add(GeminiTurn(role = "model", text = sister.greetingMessage))
      priorMessages.takeLast(24).forEach { msg ->
        val role = if (msg.isFromUser) "user" else "model"
        add(GeminiTurn(role = role, text = msg.text))
      }
      add(GeminiTurn(role = "user", text = userPrompt))
    }

    return if (isDemoMode) {
      val demoModel = firebaseAi.generativeModel(
        modelName = DEMO_GEMINI_MODEL,
        generationConfig = demoGenerationConfig(),
        systemInstruction = content { text(dynamicSystemInstruction) },
      )
      val historyContents = turns.dropLast(1).map { turn ->
        content(turn.role) { text(turn.text) }
      }
      val chat = demoModel.startChat(history = historyContents)
      chat.sendMessageStream(content { text(userPrompt) })
        .map { chunk -> chunk.text.orEmpty() }
    } else {
      studioClient.streamGenerateContent(
        apiKey = apiKey,
        modelId = modelId,
        systemInstruction = dynamicSystemInstruction,
        turns = turns,
      )
    }
  }

  private fun buildDynamicSystemInstruction(
    sister: NakanoSister,
    scene: CanonScene,
    arcStage: CanonArcStage,
    affinityScore: Int,
    season: SeasonEdition,
  ): String {
    return """
      ${sister.systemInstruction}

      Deep Character Reference:
      - Quintuplet #${sister.orderNumber} (${sister.japaneseName}) • Birthday ${sister.birthday} • Height ${sister.heightCm} • ${sister.bloodType}
      - Best Subject: ${sister.studySpecialty} | Weak Point: ${sister.weakSubject}
      - Loves: ${sister.favoriteFood} & ${sister.favoriteDrink} | Dislikes: ${sister.dislikedFood}
      - Hobbies & Dream: ${sister.hobbies} | Future Path: ${sister.futureCareer}

      Current Canon Context:
      - Setting: ${scene.settingPrompt}.
      - Current Season: ${season.label} (${season.atmosphericHint}).
      - Canon Arc Stage: ${arcStage.label} (Tutor Trust/Affinity: $affinityScore/100).
      - Arc Guidance: ${arcStage.promptGuidance}
    """.trimIndent()
  }
}
