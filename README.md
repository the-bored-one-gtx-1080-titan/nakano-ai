# Nakano Chat

**Nakano Chat** is a canon-faithful AI studio for *The Quintessential Quintuplets* (*Go-Toubun no Hanayome*), available both as an **Android Jetpack Compose app** and a **Desktop Web Studio** hosted via **GitHub Pages**.

## Features

- **All Five Nakano Sisters**: Talk with **Ichika (`01`)**, **Nino (`02`)**, **Miku (`03`)**, **Yotsuba (`04`)**, and **Itsuki (`05`)** with deep canon databook profiles, rotating micro-lore notifications, and dynamic voice/arc progression.
- **Cross-Device Sync**: Sign in with Google to sync conversations, saved Google AI Studio API key profiles, Gemini model tiers (`3.5 Flash-Lite`, `3.8 Flash`, `4 Hydrogen`), quote bookmarks, and trust/arc states via Cloud Firestore—or use Browser Local mode directly on desktop.
- **Individual Chat History**: Browse and inspect each sister's separate message thread, resume any conversation, or clear individual chats independently.
- **All-Seasons Editions**: Automatic or manual switching between **Spring**, **Summer**, **Autumn**, and **Christmas** ambient backdrops, canon scenes, and starter topics.
- **Direct Android APK Downloads**: Built-in GitHub Releases integration in the Desktop Web Studio surfaces the latest `nakano-chat-android.apk` build automatically.

## Enabling GitHub Pages (Desktop Web Studio)

1. Push this repository to GitHub on `main` or `master` (and click **Sync fork → Update branch** if deploying via a `nakanoai/nakanoai.github.io` fork).
2. Open your repository **Settings → Pages** and choose either **Source: GitHub Actions** *(recommended)* or **Deploy from a branch (`main` / `/(root)`)**.
3. The site serves directly from the repository root (`index.html`, `styles.css`, `js/`, `assets/`) at `https://nakanoai.github.io/` (or your repository Pages URL).
4. *(Optional for Google Sign-In on desktop)* Add your `https://nakanoai.github.io` domain to **Firebase Console → Authentication → Settings → Authorized domains** for project `gen-lang-client-0190873115`.
