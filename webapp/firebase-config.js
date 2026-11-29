// Shared Firebase configuration for the RoomLedger Web App.
// Uses the EXACT same Firebase project & Firestore database as the Android app.
//
// Setup (one-time):
// 1. Open Firebase Console -> Project "gen-lang-client-0389003474" -> Project Settings -> Your apps -> Add app (Web).
// 2. Paste your Web App's apiKey and appId below (keep projectId, authDomain, and databaseId unchanged).
export const DEFAULT_FIREBASE_CONFIG = {
  apiKey: "YOUR_FIREBASE_WEB_API_KEY",
  authDomain: "gen-lang-client-0389003474.firebaseapp.com",
  projectId: "gen-lang-client-0389003474",
  storageBucket: "gen-lang-client-0389003474.firebasestorage.app",
  messagingSenderId: "381554620767",
  appId: "YOUR_FIREBASE_WEB_APP_ID",
  databaseId: "ai-studio-android-roomledg-208e9ad8-f784-4e25-a11b-514726d61cb9"
};
