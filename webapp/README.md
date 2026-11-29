# RoomLedger Web App (Shared API with Android)

This web app connects directly to the **exact same Firebase Authentication & Cloud Firestore database** as the RoomLedger Android app, so Android, iPhone, and desktop users stay synced in real time.

## Shared Backend Details
- **Firebase Project ID**: `gen-lang-client-0389003474`
- **Firestore Database ID**: `ai-studio-android-roomledg-208e9ad8-f784-4e25-a11b-514726d61cb9`
- **Authentication**: Google Sign-In, Email/Password (Homeowner), and Homeowner Code + Username (Roommates)

## 3-Step Deploy (Firebase Hosting, Vercel, or Netlify)
1. In the **Firebase Console** (`gen-lang-client-0389003474`), go to **Project Settings → Your apps → Add app → Web (`</>`)**.
2. Copy the generated `apiKey` and `appId` into `webapp/firebase-config.js` (keep `projectId`, `authDomain`, and `databaseId` as-is).
3. Deploy the `webapp/` folder to **Firebase Hosting** (`https://room-ledger-marfa.web.app/`).
   - Ensure `room-ledger-marfa.web.app` is listed under **Firebase Console → Authentication → Settings → Authorized domains** so Google and Email sign-in work seamlessly.
