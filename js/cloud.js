import { initializeApp, getApps } from "https://www.gstatic.com/firebasejs/11.6.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signInWithRedirect,
  getRedirectResult,
  signOut,
  onAuthStateChanged,
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-auth.js";
import {
  initializeFirestore,
  getFirestore,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  addDoc,
  deleteDoc,
  onSnapshot,
  query,
  orderBy,
  writeBatch,
  serverTimestamp,
  deleteField,
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-firestore.js";
import {
  NAKANO_SISTERS,
  DEFAULT_GEMINI_MODEL,
  MAX_TRIAL_TURNS,
  defaultProgressFor,
  normalizeModelId,
  normalizeTierId,
} from "./canon.js";

export const FIREBASE_PROJECT_ID = "gen-lang-client-0190873115";
export const FIRESTORE_DATABASE_ID = "ai-studio-android-quintupl-1e2d1e39-9a51-4508-b501-a0122048cc5e";

const DEFAULT_FIREBASE_CONFIG = {
  apiKey: "AIzaSyD10NJavc4K-9MHN6NtMjdyObMZ2k_OY6U",
  authDomain: `${FIREBASE_PROJECT_ID}.firebaseapp.com`,
  projectId: FIREBASE_PROJECT_ID,
  storageBucket: `${FIREBASE_PROJECT_ID}.firebasestorage.app`,
  messagingSenderId: "44313357661",
  appId: "1:44313357661:web:nakanochatdesktop",
};

const WEB_CONFIG_OVERRIDE_KEY = "nakano_firebase_web_config_v1";

export function getFirebaseWebConfig() {
  try {
    const raw = localStorage.getItem(WEB_CONFIG_OVERRIDE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && parsed.apiKey && parsed.projectId) {
        return { ...DEFAULT_FIREBASE_CONFIG, ...parsed };
      }
    }
  } catch (_) {
    // ignore invalid local override
  }
  return { ...DEFAULT_FIREBASE_CONFIG };
}

export function saveFirebaseWebConfigOverride(partial) {
  const merged = { ...getFirebaseWebConfig(), ...partial };
  localStorage.setItem(WEB_CONFIG_OVERRIDE_KEY, JSON.stringify(merged));
}

export function clearFirebaseWebConfigOverride() {
  localStorage.removeItem(WEB_CONFIG_OVERRIDE_KEY);
}

let cachedApp = null;
let cachedAuth = null;
let cachedDb = null;

function ensureFirebase() {
  const config = getFirebaseWebConfig();
  if (!cachedApp) {
    cachedApp = getApps().length > 0 ? getApps()[0] : initializeApp(config);
    cachedAuth = getAuth(cachedApp);
    try {
      cachedDb = initializeFirestore(cachedApp, {}, FIRESTORE_DATABASE_ID);
    } catch (_) {
      cachedDb = getFirestore(cachedApp, FIRESTORE_DATABASE_ID);
    }
  }
  return { app: cachedApp, auth: cachedAuth, db: cachedDb };
}

export function initFirebaseAuthObserver(onUserChanged) {
  const { auth } = ensureFirebase();
  getRedirectResult(auth).catch(() => {});
  return onAuthStateChanged(auth, (user) => {
    onUserChanged(user || null);
  });
}

export async function signInWithGoogleBrowser() {
  const { auth } = ensureFirebase();
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  try {
    const result = await signInWithPopup(auth, provider);
    return result.user;
  } catch (err) {
    if (err?.code === "auth/popup-blocked") {
      await signInWithRedirect(auth, provider);
      return null;
    }
    if (err?.code === "auth/unauthorized-domain") {
      const host = window.location.hostname || "nakanoai.github.io";
      const custom = new Error(
        `Domain "${host}" is not authorized in Firebase Console → Authentication → Settings → Authorized domains.`
      );
      custom.code = "auth/unauthorized-domain";
      custom.domain = host;
      throw custom;
    }
    throw err;
  }
}

export async function signOutBrowser() {
  const { auth } = ensureFirebase();
  await signOut(auth);
}

function firestoreSafeModelId(modelId) {
  return normalizeModelId(modelId);
}

export function subscribeUserCloudData(uid, callbacks) {
  const { db } = ensureFirebase();
  const unsubs = [];
  const allHistories = {};
  NAKANO_SISTERS.forEach((s) => {
    allHistories[s.id] = [];
  });

  const userRef = doc(db, "users", uid);
  unsubs.push(
    onSnapshot(
      userRef,
      (snap) => {
        callbacks.onSettings(snap.exists() ? snap.data() : null);
      },
      (err) => callbacks.onError?.(err)
    )
  );

  const profilesRef = query(collection(db, "users", uid, "apiKeyProfiles"), orderBy("createdAt", "asc"));
  unsubs.push(
    onSnapshot(
      profilesRef,
      (snap) => {
        const list = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        callbacks.onProfiles(list);
      },
      (err) => callbacks.onError?.(err)
    )
  );

  const statesRef = collection(db, "users", uid, "sisterStates");
  unsubs.push(
    onSnapshot(
      statesRef,
      (snap) => {
        const map = {};
        NAKANO_SISTERS.forEach((s) => {
          map[s.id] = defaultProgressFor(s.id);
        });
        snap.docs.forEach((d) => {
          const data = d.data();
          if (data?.sisterId && map[data.sisterId]) {
            map[data.sisterId] = { id: d.id, ...data };
          }
        });
        callbacks.onSisterStates(map);
      },
      (err) => callbacks.onError?.(err)
    )
  );

  const bookmarksRef = query(collection(db, "users", uid, "bookmarks"), orderBy("createdAt", "desc"));
  unsubs.push(
    onSnapshot(
      bookmarksRef,
      (snap) => {
        const list = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
        callbacks.onBookmarks(list);
      },
      (err) => callbacks.onError?.(err)
    )
  );

  NAKANO_SISTERS.forEach((s) => {
    const msgRef = query(
      collection(db, "users", uid, "conversations", s.id, "messages"),
      orderBy("createdAt", "asc")
    );
    unsubs.push(
      onSnapshot(
        msgRef,
        (snap) => {
          allHistories[s.id] = snap.docs.map((d) => ({
            id: d.id,
            ...d.data(),
            isFromUser: d.data()?.senderRole === "user",
          }));
          callbacks.onAllHistories({ ...allHistories });
        },
        (err) => callbacks.onError?.(err)
      )
    );
  });

  return () => {
    unsubs.forEach((fn) => fn());
  };
}

async function upsertUserSettings(
  uid,
  {
    activeKeyProfileId,
    updateActiveKey = false,
    modelId,
    seasonPreference,
    updateSeasonPreference = false,
    subscriptionTier,
    trialTurnsUsed,
  }
) {
  const { db } = ensureFirebase();
  const settingsRef = doc(db, "users", uid);
  const snap = await getDoc(settingsRef);
  const safeModel = firestoreSafeModelId(modelId || DEFAULT_GEMINI_MODEL);
  const clampedTrial =
    typeof trialTurnsUsed === "number"
      ? Math.max(0, Math.min(MAX_TRIAL_TURNS, Math.round(trialTurnsUsed)))
      : null;
  const safeTier = subscriptionTier ? normalizeTierId(subscriptionTier) : null;

  async function writeDoc(includeBillingFields, targetModel) {
    if (!snap.exists()) {
      const payload = {
        userId: uid,
        selectedModelId: targetModel,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      if (activeKeyProfileId) payload.activeKeyProfileId = activeKeyProfileId;
      if (seasonPreference) payload.seasonPreference = seasonPreference;
      if (includeBillingFields) {
        if (safeTier) payload.subscriptionTier = safeTier;
        if (clampedTrial !== null) payload.trialTurnsUsed = clampedTrial;
      }
      await setDoc(settingsRef, payload);
    } else {
      const updates = {
        selectedModelId: targetModel,
        updatedAt: serverTimestamp(),
      };
      if (updateActiveKey) {
        updates.activeKeyProfileId = activeKeyProfileId ? activeKeyProfileId : deleteField();
      }
      if (updateSeasonPreference && seasonPreference) {
        updates.seasonPreference = seasonPreference;
      }
      if (includeBillingFields) {
        if (safeTier) updates.subscriptionTier = safeTier;
        if (clampedTrial !== null) updates.trialTurnsUsed = clampedTrial;
      }
      await updateDoc(settingsRef, updates);
    }
  }

  try {
    await writeDoc(true, safeModel);
  } catch (err) {
    if (err?.code === "permission-denied") {
      const legacyModel = safeModel === DEFAULT_GEMINI_MODEL ? "gemini-2.0-flash-lite" : "gemini-2.5-flash";
      await writeDoc(false, legacyModel);
    } else {
      throw err;
    }
  }
}

export async function refreshCloudSettings(uid) {
  const { db } = ensureFirebase();
  const snap = await getDoc(doc(db, "users", uid));
  return snap.exists() ? snap.data() : null;
}

export async function saveCloudEntitlement(uid, { subscriptionTier, trialTurnsUsed, modelId }) {
  await upsertUserSettings(uid, {
    activeKeyProfileId: null,
    updateActiveKey: false,
    modelId,
    subscriptionTier,
    trialTurnsUsed,
  });
}

export async function saveCloudKeyProfile(uid, { existingProfileId, label, apiKey, modelId, makeActive = true }) {
  const { db } = ensureFirebase();
  const cleanLabel = label.trim();
  const cleanKey = apiKey.trim();
  if (cleanLabel.length < 1 || cleanLabel.length > 60) {
    throw new Error("Profile name must be 1 to 60 characters.");
  }
  if (cleanKey.length < 10 || cleanKey.length > 256) {
    throw new Error("API key looks too short or too long (10 to 256 characters expected).");
  }

  let profileId = existingProfileId;
  if (profileId) {
    await updateDoc(doc(db, "users", uid, "apiKeyProfiles", profileId), {
      label: cleanLabel,
      apiKey: cleanKey,
      updatedAt: serverTimestamp(),
    });
  } else {
    const created = await addDoc(collection(db, "users", uid, "apiKeyProfiles"), {
      userId: uid,
      label: cleanLabel,
      apiKey: cleanKey,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    profileId = created.id;
  }

  await upsertUserSettings(uid, {
    activeKeyProfileId: makeActive ? profileId : null,
    updateActiveKey: makeActive,
    modelId,
  });
  return profileId;
}

export async function switchCloudKeyProfile(uid, profileId, modelId) {
  await upsertUserSettings(uid, {
    activeKeyProfileId: profileId,
    updateActiveKey: true,
    modelId,
  });
}

export async function selectCloudModel(uid, activeProfileId, modelId) {
  await upsertUserSettings(uid, {
    activeKeyProfileId: activeProfileId || null,
    updateActiveKey: false,
    modelId,
  });
}

export async function selectCloudSeason(uid, seasonPreference, currentModelId) {
  await upsertUserSettings(uid, {
    activeKeyProfileId: null,
    updateActiveKey: false,
    modelId: currentModelId,
    seasonPreference,
    updateSeasonPreference: true,
  });
}

export async function deleteCloudKeyProfile(uid, { profileId, wasActive, fallbackProfileId, currentModelId }) {
  const { db } = ensureFirebase();
  await deleteDoc(doc(db, "users", uid, "apiKeyProfiles", profileId));
  if (wasActive) {
    await upsertUserSettings(uid, {
      activeKeyProfileId: fallbackProfileId || null,
      updateActiveKey: true,
      modelId: currentModelId,
    });
  }
}

export async function saveCloudSisterState(uid, { sisterId, affinityScore, arcStage, selectedScene }) {
  const { db } = ensureFirebase();
  const stateRef = doc(db, "users", uid, "sisterStates", sisterId);
  const bounded = Math.max(0, Math.min(100, Math.round(affinityScore)));
  const snap = await getDoc(stateRef);
  if (!snap.exists()) {
    await setDoc(stateRef, {
      userId: uid,
      sisterId,
      affinityScore: bounded,
      arcStage,
      selectedScene,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  } else {
    await updateDoc(stateRef, {
      affinityScore: bounded,
      arcStage,
      selectedScene,
      updatedAt: serverTimestamp(),
    });
  }
}

export async function saveCloudMessage(uid, { sisterId, isFromUser, text }) {
  const { db } = ensureFirebase();
  const clean = text.trim().slice(0, 8000);
  if (!clean) return;
  await addDoc(collection(db, "users", uid, "conversations", sisterId, "messages"), {
    userId: uid,
    sisterId,
    senderRole: isFromUser ? "user" : "model",
    text: clean,
    createdAt: serverTimestamp(),
  });
}

export async function clearCloudConversation(uid, sisterId) {
  const { db } = ensureFirebase();
  const colRef = collection(db, "users", uid, "conversations", sisterId, "messages");
  const snap = await getDocs(colRef);
  if (snap.empty) return;
  const docs = snap.docs;
  for (let i = 0; i < docs.length; i += 450) {
    const batch = writeBatch(db);
    docs.slice(i, i + 450).forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
}

export async function saveCloudBookmark(uid, { sisterId, sceneId, arcStage, quoteText }) {
  const { db } = ensureFirebase();
  const clean = quoteText.trim().slice(0, 4000);
  if (!clean) return;
  await addDoc(collection(db, "users", uid, "bookmarks"), {
    userId: uid,
    sisterId,
    sceneId,
    arcStage,
    quoteText: clean,
    createdAt: serverTimestamp(),
  });
}

export async function deleteCloudBookmark(uid, bookmarkId) {
  const { db } = ensureFirebase();
  await deleteDoc(doc(db, "users", uid, "bookmarks", bookmarkId));
}
