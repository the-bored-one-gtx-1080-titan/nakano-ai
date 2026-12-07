export function buildDynamicSystemInstruction({ sister, scene, arcStage, affinityScore, season }) {
  return `${sister.systemInstruction}

Deep Character Reference:
- Quintuplet #${sister.orderNumber} (${sister.japaneseName}) • Birthday ${sister.birthday} • Height ${sister.heightCm} • ${sister.bloodType}
- Best Subject: ${sister.studySpecialty} | Weak Point: ${sister.weakSubject}
- Loves: ${sister.favoriteFood} & ${sister.favoriteDrink} | Dislikes: ${sister.dislikedFood}
- Hobbies & Dream: ${sister.hobbies} | Future Path: ${sister.futureCareer}

Current Canon Context:
- Setting: ${scene.settingPrompt}.
- Current Season: ${season.label} (${season.atmosphericHint}).
- Canon Arc Stage: ${arcStage.label} (Tutor Trust/Affinity: ${affinityScore}/100).
- Arc Guidance: ${arcStage.promptGuidance}`;
}

function getTimeOfDayHint() {
  const hour = new Date().getHours();
  if (hour >= 5 && hour <= 11) return "morning";
  if (hour >= 12 && hour <= 16) return "afternoon";
  if (hour >= 17 && hour <= 21) return "evening";
  return "late night";
}

async function streamSseGenerateContent({ apiKey, modelId, systemInstruction, turns, signal, onChunk }) {
  const cleanKey = (apiKey || "").trim();
  if (!cleanKey) {
    throw new Error("Add a Google AI Studio API key in Account & Keys to chat live.");
  }

  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(
    modelId.trim()
  )}:streamGenerateContent?alt=sse`;

  const thinkingLevel = modelId.trim() === "gemini-3.5-flash-lite" ? "minimal" : "low";
  const payload = {
    system_instruction: {
      parts: [{ text: systemInstruction }],
    },
    contents: turns.map((t) => ({
      role: t.role,
      parts: [{ text: t.text }],
    })),
    generationConfig: {
      temperature: 0.85,
      topP: 0.95,
      maxOutputTokens: 2048,
      thinkingConfig: { thinkingLevel },
    },
  };

  const response = await fetch(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": cleanKey,
    },
    body: JSON.stringify(payload),
    signal,
  });

  if (!response.ok) {
    const rawErr = await response.text().catch(() => "");
    let apiMsg = "";
    try {
      apiMsg = JSON.parse(rawErr)?.error?.message || "";
    } catch (_) {
      apiMsg = "";
    }
    if (response.status === 429) {
      throw new Error(
        "Rate limit reached for this Google AI Studio key (429). Wait a moment, switch to Flash-Lite, or use another key profile."
      );
    }
    if (response.status === 401 || response.status === 403) {
      throw new Error(apiMsg || `API key rejected (${response.status}). Check your Google AI Studio key.`);
    }
    throw new Error(apiMsg || `Gemini API error (${response.status}). Please try again.`);
  }

  const reader = response.body?.getReader();
  if (!reader) {
    throw new Error("Streaming response unavailable in this browser.");
  }

  const decoder = new TextDecoder("utf-8");
  let buffer = "";
  let fullText = "";

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    const lines = buffer.split(/\r?\n/);
    buffer = lines.pop() ?? "";

    for (const line of lines) {
      if (!line.startsWith("data:")) continue;
      const jsonStr = line.slice(5).trim();
      if (!jsonStr || jsonStr === "[DONE]") continue;
      try {
        const parsed = JSON.parse(jsonStr);
        const parts = parsed?.candidates?.[0]?.content?.parts || [];
        let piece = "";
        for (const p of parts) {
          if (p.text) piece += p.text;
        }
        if (piece) {
          fullText += piece;
          onChunk(fullText);
        }
      } catch (_) {
        // Ignore partial JSON frames
      }
    }
  }

  return fullText.trim();
}

export async function streamWelcomeGreeting({
  apiKey,
  modelId,
  sister,
  scene,
  arcStage,
  affinityScore,
  season,
  signal,
  onChunk,
}) {
  const systemInstruction = buildDynamicSystemInstruction({
    sister,
    scene,
    arcStage,
    affinityScore,
    season,
  });

  const prompt = `Futaro Uesugi just crossed paths with you at ${scene.settingPrompt} during a ${season.label.toLowerCase()} ${getTimeOfDayHint()} (${season.atmosphericHint}).
Deliver a short 1 to 2 sentence opening reaction in character as ${sister.fullName}, true to your exact canon anime attitude at the '${arcStage.label}' stage (trust ${affinityScore}%).
Do not force friendliness or warmth if your character dislikes or distrusts him at this stage (especially Nino at First Impression, even during festive seasons).
Do not use asterisk stage directions and do not mention AI.`;

  return streamSseGenerateContent({
    apiKey,
    modelId,
    systemInstruction,
    turns: [{ role: "user", text: prompt }],
    signal,
    onChunk,
  });
}

export async function streamSisterReply({
  apiKey,
  modelId,
  sister,
  scene,
  arcStage,
  affinityScore,
  season,
  priorMessages,
  userPrompt,
  signal,
  onChunk,
}) {
  const systemInstruction = buildDynamicSystemInstruction({
    sister,
    scene,
    arcStage,
    affinityScore,
    season,
  });

  const turns = [
    { role: "model", text: sister.greetingMessage },
    ...priorMessages.slice(-24).map((m) => ({
      role: m.isFromUser || m.senderRole === "user" ? "user" : "model",
      text: m.text,
    })),
    { role: "user", text: userPrompt },
  ];

  return streamSseGenerateContent({
    apiKey,
    modelId,
    systemInstruction,
    turns,
    signal,
    onChunk,
  });
}
