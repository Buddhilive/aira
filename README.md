<p align="center">
  <img src="assets/icons/128x128@2x.png" alt="AIRA Logo" width="128" />
</p>

# AIRA (Artificial Intelligence Research Agent)

AIRA is a modern, open-source AI-powered research engine specifically designed for **Medical Research**. It leverages specialized medical LLMs and high-performance vector databases to provide secure, private, and evidence-based assistance to healthcare professionals and researchers.

## The Story of AIRA

AIRA stands for Artificial Intelligence Research Agent. It is a smart tool built to help doctors find the best medical information quickly.

But the name has a much deeper meaning. It is pronounced exactly like "Ira," which is the name of my mother. I added the letter "A" at the start to create a professional name while keeping the sound of her name at its heart.

I built this project to honor my mom. By naming it AIRA, I want to make sure her name is remembered.

## 🚀 Key Features

- **Evidence-Based Chat:** Conversational interface powered by **MedGemma**, featuring real-time RAG (Retrieval-Augmented Generation) against a PubMed-derived knowledge base.
- **Asymmetric Medical RAG:** Optimized retrieval using `Qwen3-Embedding-Medical-0.6B`, utilizing instruction-based query embedding for superior clinical relevance.
- **Advanced AI UI:** Built with `ai-elements`, providing sophisticated components for **Reasoning** (Chain-of-Thought), **Sources** (Citations), and **Speech Input**.
- **Evidence Management:** Direct control over the medical knowledge base. Upload, import, and manage specialized ChromaDB archives (`.tar.gz`) directly from the dashboard.
- **Offline Pipeline:** Includes a complete data pipeline (Jupyter/Python) to fetch, process, and embed PubMed abstracts for specialized research fields.
- **Real-time Monitoring:** SSE-based (Server-Sent Events) progress tracking for large-scale database imports and AI generations.

## 🛠️ Tech Stack

- **Language:** [Kotlin](https://kotlinlang.org/) `2.4.20` (Kotlin Multiplatform)
- **UI Framework:** [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/) `1.13.0` with Material 3
- **Concurrency:** `kotlinx-coroutines-swing` `1.10.2`
- **Build System:** [Gradle](https://gradle.org/) `8.14.9` (with Gradle Wrapper & Version Catalog)
- **Target Platforms:** Desktop — Windows, Linux, macOS (`jvm("desktop")`) with shared code in `commonMain`

## 📂 Project Structure

```text
aira/
├── assets/
│   └── icons/                  # App logos & platform packaging icons (.ico, .icns, .png)
├── composeApp/
│   ├── build.gradle.kts        # KMP target, dependencies & native desktop packaging
│   └── src/
│       ├── commonMain/
│       │   ├── composeResources/
│       │   │   └── drawable/   # Runtime logo & window icon resources
│       │   └── kotlin/com/buddhilive/aira/
│       │       ├── App.kt      # Shared Material 3 starter UI
│       │       ├── Platform.kt # expect fun getPlatform()
│       │       └── ui/theme/
│       │           └── Theme.kt # Light & Dark Material 3 color schemes
│       ├── desktopMain/kotlin/com/buddhilive/aira/
│       │   ├── main.kt         # Desktop window entry point
│       │   └── Platform.jvm.kt # actual fun getPlatform() for JVM desktop
│       └── commonTest/kotlin/com/buddhilive/aira/
│           └── AppTest.kt      # Shared unit tests
├── gradle/
│   ├── libs.versions.toml      # Centralized dependency & plugin versions
│   └── wrapper/                # Gradle Wrapper configuration & JAR
├── build.gradle.kts            # Root Gradle plugins
├── settings.gradle.kts         # Project & module configuration
├── gradle.properties           # Gradle & Kotlin build properties
├── gradlew                     # Gradle Wrapper (macOS/Linux)
└── gradlew.bat                 # Gradle Wrapper (Windows)
```

## 🏁 Getting Started

### Prerequisites

- **JDK 17 or later** (required for Compose Desktop and `jpackage` native packaging)
- **Git**

*(No global Gradle or Kotlin installation is required — the included Gradle Wrapper downloads them automatically.)*

#### Optional Tools
- **IntelliJ IDEA** or **Android Studio** (for Compose previews, debugging, and Hot Reload)
- **JDK 21** (recommended newer LTS runtime)
- **WiX Toolset v3.11+** (Windows only, needed for building `.msi`/`.exe` installers if not auto-downloaded)

### Installation

```bash
git clone https://github.com/your-repo/aira.git
cd aira
```

### Running the Application

**Windows (PowerShell / CMD):**
```powershell
.\gradlew.bat :composeApp:run
```

**macOS / Linux:**
```bash
./gradlew :composeApp:run
```

### Testing & Building

```powershell
# Run shared unit tests on desktop JVM
.\gradlew.bat :composeApp:desktopTest

# Compile, test, and build the project
.\gradlew.bat :composeApp:build
```

*(Replace `.\gradlew.bat` with `./gradlew` on macOS/Linux.)*

## 📦 Packaging Native Distributions

Native desktop installers must be built on their target operating system:

```powershell
# Standalone runnable app directory (no WiX required on Windows)
.\gradlew.bat :composeApp:createDistributable

# Platform-specific installers
.\gradlew.bat :composeApp:packageMsi   # Windows
./gradlew :composeApp:packageDmg       # macOS
./gradlew :composeApp:packageDeb       # Linux
```

---

Built for the next generation of medical research. Open Source and Privacy-First.

