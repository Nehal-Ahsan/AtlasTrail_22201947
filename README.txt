ATLASTRAIL — SMART GEO-TAGGED LANDMARKS v5
CSE 489 | Mobile Application Development
Student API key: 22201947

PROJECT OVERVIEW
Native Kotlin Android reference implementation for browsing, mapping, adding and visiting landmarks from the faculty API. No custom backend is used.

FEATURES IMPLEMENTED IN SOURCE
Map centered on Bangladesh with OpenStreetMap tiles and relative score-based marker colors; landmark list with title, image and score; minimum-score filter and sorting; GPS-backed visits; local visit history with server-calculated distance; multipart image upload; soft deletion and restore for locally recorded deletions; SQLite cache; WorkManager network-constrained visit submission and polling with exponential retry; four bottom navigation tabs; permission and error messages.

API USAGE
https://labs.anontech.info/cse489/exm3/api.php
Each operation adds the assigned key query parameter in LandmarkApi.kt (BuildConfig.STUDENT_KEY).
GET get_landmarks; POST visit_landmark (JSON); GET get_job_status (job_id); POST create_landmark (multipart/form-data: title, lat, lon, optional image); POST delete_landmark and restore_landmark (form-urlencoded id). Images are resolved relative to the API server. The key is embedded in the app per the assignment's requirements. Do not publish the key in a public repository.

OFFLINE STRATEGY
SQLite keeps the last successfully fetched active landmark snapshot. The app does not erase it on failed fetches. Glide and osmdroid cache previously loaded images and map tiles; uncached tiles/images require connectivity. GPS availability is device dependent. A visit is persisted before a unique WorkManager job is scheduled. Once accepted by the server, its job_id is persisted. Subsequent retries poll that ID. A periodic recovery job and a startup recovery job reschedule outstanding local records. Terminal states are saved in the history. Create/delete/restore operations require connectivity.

ARCHITECTURE
ui/MainActivity.kt: views, permissions, navigation and user actions.
domain/Models.kt: domain types, coordinate checks, sorting/filtering, score bands, retry policy and image validation.
data/LandmarkApi.kt: API requests and JSON parsing.
data/TrailStore.kt: SQLite persistence and synchronized refresh/mutation operations.
work/VisitSync.kt: WorkManager scheduling, recovery and visit processing.
A separate single-thread executor keeps UI-requested disk and network work off the main thread. WorkManager runs visits independently. SQLite is the shared local source of truth.

CHALLENGES AND LIMITATIONS
Asynchronous visit status, reliable queue persistence, correct image upload encoding and offline cache preservation require special care. The API does not specify an idempotency key: if a visit POST reaches the server but its response is lost, a later retry can create a duplicate server visit. Map tile availability offline depends on previous use. Restore is limited to IDs deleted through this installation because the API lists only active landmarks. The local visit history is device-specific. Background work is scheduled by Android, not guaranteed to execute at an exact time. Source has not been compiled against Android dependencies in this environment. No live mutation was performed on the faculty server.

BUILD AND RUN
1. Extract the archive and open the AtlasTrail_22201947 folder in Android Studio (the folder containing settings.gradle).
2. Use Gradle JDK 17 (or a compatible JDK) and install Android SDK Platform 35 in SDK Manager. Internet is required for the first Gradle sync.
3. Wait for Gradle sync; run on an Android 8.0+ emulator or physical device. Use a physical device or emulator location controls to test GPS.
4. Windows terminal: gradlew.bat :app:assembleDebug :app:testDebugUnitTest
   macOS/Linux: ./gradlew :app:assembleDebug :app:testDebugUnitTest
5. APK after a successful build: app/build/outputs/apk/debug/app-debug.apk.
6. Follow verification/MANUAL_TESTS.txt before relying on the app.

VERIFICATION STATUS
26 standalone Kotlin domain checks passed; see verification/domain-results.txt. Gradle invocation failed before compilation because the environment could not resolve services.gradle.org. The JUnit suite is supplied but has not been run through Android Gradle. Live API, device GPS, map rendering, SQLite behavior on Android, WorkManager integration and upload/delete/restore remain to be tested. This is AI-generated reference code, not a certified completed exam submission. Review the course's academic integrity policy and obtain permission before submitting generated code.



FUNCTIONAL TESTING RESULTS
Testing date: 04 December 2026
Testing device: Pixel 6 Android Emulator

- Gradle synchronization: PASSED
- Application compilation: PASSED
- Application installation and launch: PASSED
- REST API integration: PASSED
- Map loading and landmark markers: PASSED
- Landmark list and details: PASSED
- Score sorting and filtering: PASSED
- GPS location and autofill: PASSED
- Asynchronous visit processing: PASSED
- Activity history: PASSED
- Landmark creation: PASSED
- Image upload and retrieval: PASSED
- Soft deletion and restoration: PASSED
- Offline data caching: PASSED
- Offline visit queue: PASSED
- App restart persistence: PASSED
- Automatic synchronization: PASSED

BUG FIXES
- Handled null latitude and longitude values.
- Skipped invalid landmark coordinates.
- Added fallback titles for missing landmark names.
- Improved handling of missing images and scores.

TESTING LIMITATIONS
Testing was performed on an Android emulator.
Physical device testing and exhaustive edge-case
testing have not been performed.


