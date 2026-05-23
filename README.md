# Don't Spam Me Au 🚫📞

A premium, modern Android Call Screening and Spam Protection application built specifically for blocking and managing spam calls in Australia.

This application integrates directly with Android's native `CallScreeningService` API to intercept, analyze, and reject spam calls in real-time using local blocklists and online directories, all wrapped in a gorgeous glassmorphic Dark/AMOLED user interface.

---

## ✨ Features

- **🛡️ Active Call Screening**: Integrates with Android's system call screening manager to evaluate caller information before your phone rings.
- **📁 Multi-Source Spam Querying**: Real-time checking across popular Australian directory listings:
  - **Reverse Australia**: A community-driven database for Australian telemarketers, robo-callers, and spam campaigns.
  - **UnknownPhone**: Live lookup directory for reported numbers.
  - **Veriphone API Integration**: Fetches detailed carrier information, line types (mobile, fixed-line, VOIP), and validation status.
- **⚙️ Granular Blocker Rules**:
  - **Custom Blacklist & Whitelist**: Block or allow numbers with wildcard pattern matching (e.g., `028888*` to block an entire exchange range).
  - **Contacts Bypass**: Never block anyone saved in your device contacts list.
  - **Block Hidden / Private Numbers**: Automatically reject withheld callers.
  - **Block International Numbers**: Screen out all non-Australian (+61) calls.
- **💬 Compact Caller ID Popup**: A floating widescreen overlay warning cards showing phone number, carrier, spam score, and block reason when a suspected spam call is ringing. Drag the overlay vertically to set your preferred screen position.
- **🔔 Silent Mode / Silent Rejection**: Customize spam handling behavior:
  - *Block & Reject*: Hangs up on the spammer immediately and logs it. Shows a system notification.
  - *Mute Ringer*: Silences the ringer but shows the floating Caller ID warning.
  - *Ring & Warn*: Rings normally but overlays the Caller ID warning.
- **🎨 Premium Dark & AMOLED Theme**: Fully custom theme with glassmorphic visuals, AMOLED pure black option, and optional Material You dynamic colors.
- **🌐 Localization**: Full dynamic localization for **English** and **Traditional Chinese (繁體中文)**.

---

## 🛠️ Architecture & Tech Stack

- **Framework**: Modern Android development with **Jetpack Compose**.
- **State Management**: Kotlin **Coroutines & Flow** for reactive data handling and repository-viewmodel sync.
- **Database**: **Room DB** for persistent call logs, local rules (blacklist/whitelist), and background-synced spam cache.
- **Worker**: **WorkManager** to handle background syncing of active spam directories efficiently.
- **Navigation**: **androidx.navigation3** for tab-based application routing.
- **Networking**: **OkHttp** and **Jsoup** for robust web parsing and API lookup queries.

### Project Structure

```
DontSpamMe/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/io/github/ezn24/dontspammeau/
│   │   │   │   ├── MainActivity.kt           # Main Compose entrypoint and permissions check
│   │   │   │   ├── Navigation.kt             # Navigation Setup
│   │   │   │   ├── data/                     # Room Entities, DAOs, & CallRepository
│   │   │   │   ├── network/                  # Scraping & API integration (SpamScraper)
│   │   │   │   ├── service/                  # CallScreeningServiceImpl & SpamOverlayService
│   │   │   │   ├── sync/                     # WorkManager background sync workers
│   │   │   │   ├── theme/                    # Color, Type, and Theme definitions
│   │   │   │   └── ui/                       # UI components (MainViewModel, Screen definitions)
│   │   │   └── res/                          # Vector drawables, launcher icons, layout resources
│   │   └── test/                             # Unit tests
```

---

## 🚀 Getting Started

### Prerequisites

- Android SDK 24 (Android 7.0 Nougat) or higher.
- Android Studio Koala / Ladybug or newer.
- JDK 17.

### Building and Installation

1. Clone the repository:
   ```bash
   git clone https://github.com/yourusername/dontspamme.git
   cd dontspamme
   ```
2. Build the project using Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
3. Install the APK on your device:
   ```bash
   ./gradlew installDebug
   ```

### Activating Call Screening

To allow the app to intercept and reject calls:
1. Open the app and grant required permissions (Contacts, Call Logs, Phone State, and Notifications).
2. Tap the **Set as Default** button on the main Dashboard card.
3. Select **Don't Spam Me Au** as your default Call Screening app in the Android system dialog.
4. For Caller ID Overlay warnings, enable **Draw over other apps** (Overlay) permission in the Settings tab.

---

## 📄 License

This project is licensed under the Apache License 2.0. See the LICENSE file for details.
