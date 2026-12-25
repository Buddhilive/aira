<p align="center">
  <img src="assets/icons/128x128@2x.png" alt="AIRA Logo" width="128" />
</p>

# AIRA (Artificial Intelligence Research Agent)

AIRA is a modern, open-source, privacy-first **desktop AI research assistant** built for **Medical Research**. It runs **MedGemma 2** locally on your machine using **Google LiteRT-LM**, with optional live **PubMed** literature grounding and multimodal image/audio support.

## The Story of AIRA

AIRA stands for Artificial Intelligence Research Agent. It is a smart tool built to help doctors find the best medical information quickly.

But the name has a much deeper meaning. It is pronounced exactly like "Ira," which is the name of my mother. I added the letter "A" at the start to create a professional name while keeping the sound of her name at its heart.

I built this project to honor my mom. By naming it AIRA, I want to make sure her name is remembered.

<p align="center">
  <img src="assets/screenshot.png" alt="AIRA Desktop Application Screenshot" width="900" />
</p>

## 🚀 Key Features

- **On-Device MedGemma 2 Inference:** Runs `litert-community/medgemma-2-e4b-it-litert-lm` (~4.7 GB) locally via **Google LiteRT-LM** (`litertlm-jvm`) for private, offline-capable medical research assistance.
- **Multimodal Attachments:** Attach medical images (`png`, `jpg`, `jpeg`, `webp`; up to 4 per message, 20 MB each) and short audio clips (`wav`, `mp3`; up to 1 per message, 30 s / 25 MB) directly in the chat composer.
- **Thinking & Reasoning Mode:** Toggle chain-of-thought reasoning per turn with collapsible thought traces, streaming output, stop, and regenerate controls.
- **Live PubMed Grounding:** Per-conversation **PubMed** toggle queries **NCBI E-utilities** (`esearch.fcgi` / `efetch.fcgi`), fetches up to 5 relevant abstracts, and grounds responses with inline citations. Supports an optional NCBI API key (10 req/s vs 3 req/s).
- **Context Window & Auto-Compaction:** Live token usage ring in the composer, selectable context limits (`4K`, `8K`, `16K`, `32K`), manual **Compact now**, and automatic rolling summarization at 75% capacity.
- **Hugging Face Model Manager:** Built-in token verification, resumable downloads (`.part` files) with speed/ETA tracking, local model verification, and one-click removal.
- **Hardware Feasibility Analyzer:** Detects OS, CPU architecture, RAM, GPU/VRAM, Apple Silicon unified memory, and Windows DXC (`dxcompiler.dll`) availability to recommend safe backends (`Auto`, `GPU`, `CPU`) and context lengths, plus an optional MTP speculative decoding toggle.
- **Local SQLite Persistence:** Stores conversations, messages, attachments, PubMed grounding, compaction state, and settings in `~/.aira/aira.db` (WAL mode with foreign keys and legacy `state.json` migration).
- **Rich Markdown & Material 3 UI:** Renders headings, tables, fenced code blocks, blockquotes, and lists with Light, Dark, and System themes and a collapsible conversation sidebar (create, rename, delete).

## 🛠️ Tech Stack

- **Language:** [Kotlin](https://kotlinlang.org/) `2.4.20` (Kotlin Multiplatform)
- **UI Framework:** [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/) `1.13.0` with Material 3 & `material-icons-extended` `1.7.3`
- **Local LLM Engine:** [Google LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) (`com.google.ai.edge.litertlm:litertlm-jvm` `0.21.0`)
- **Database:** [SQLite JDBC](https://github.com/xerial/sqlite-jdbc) `3.55.0.0` (`org.xerial:sqlite-jdbc`)
- **Concurrency & Serialization:** `kotlinx-coroutines-swing` `1.10.2`, `kotlinx-serialization-json` `1.8.1`
- **Build System & Runtime:** [Gradle](https://gradle.org/) `8.14.9` (Gradle Wrapper & Version Catalog), **JDK 25** toolchain
- **Target Platforms:** Desktop — Windows, macOS, Linux (`jvm("desktop")`) with shared code in `commonMain`

## 📂 Project Structure

```text
aira/
├── assets/
│   ├── icons/                              # App logos & platform packaging icons (.ico, .icns, .png)
│   └── screenshot.png                      # README application screenshot
├── composeApp/
│   ├── build.gradle.kts                    # KMP target, JDK 25 toolchain, dependencies & packaging
│   └── src/
│       ├── commonMain/
│       │   ├── composeResources/drawable/  # Runtime logo & window icon resources
│       │   └── kotlin/com/buddhilive/aira/
│       │       ├── App.kt                  # Root Material 3 app layout & dialogs
│       │       ├── Platform.kt             # Platform expect declarations
│       │       ├── data/
│       │       │   ├── AiraStore.kt        # Persistence abstraction
│       │       │   └── MockResponses.kt    # New-chat prompt suggestions & mock data
│       │       ├── model/
│       │       │   ├── ChatModels.kt       # Core data models & constants
│       │       │   ├── ContextEstimator.kt # Token estimation & compaction chunking
│       │       │   ├── DownloadFormatting.kt
│       │       │   └── SystemFeasibility.kt # Hardware tier & context clamping rules
│       │       ├── state/
│       │       │   └── ChatStateHolder.kt  # Centralized app & inference state
│       │       └── ui/
│       │           ├── components/
│       │           │   ├── AttachmentThumbnail.kt
│       │           │   ├── ChatArea.kt     # Top bar, messages & empty-state suggestions
│       │           │   ├── ChatComposer.kt # Input, attachments, Thinking/PubMed & context ring
│       │           │   ├── MarkdownRenderer.kt
│       │           │   ├── MessageItems.kt
│       │           │   ├── SettingsDialog.kt
│       │           │   └── Sidebar.kt
│       │           └── theme/Theme.kt      # Light & Dark Material 3 color schemes
│       ├── desktopMain/kotlin/com/buddhilive/aira/
│       │   ├── main.kt                     # Desktop window entry point
│       │   ├── Platform.jvm.kt             # JVM platform info
│       │   ├── LitertLmEngine.jvm.kt       # LiteRT-LM engine, streaming, compaction & PubMed query gen
│       │   ├── ModelDownloader.jvm.kt      # Hugging Face token check & resumable downloader
│       │   ├── SystemInfoAnalyzer.jvm.kt   # OS / RAM / GPU / DXC hardware probe
│       │   ├── data/AiraDatabase.kt        # SQLite WAL database
│       │   ├── inference/ToolRegistry.kt   # Extension point for future LiteRT-LM tools
│       │   ├── pubmed/PubMedClient.jvm.kt  # NCBI E-utilities client & XML parser
│       │   └── ui/components/AttachmentThumbnail.jvm.kt
│       └── commonTest/kotlin/com/buddhilive/aira/
│           └── AppTest.kt                  # Shared unit tests
├── gradle/
│   ├── libs.versions.toml                  # Centralized dependency & plugin versions
│   └── wrapper/                            # Gradle Wrapper configuration & JAR
├── build.gradle.kts                        # Root Gradle plugins
├── settings.gradle.kts                     # Project & module configuration
├── gradle.properties                       # Gradle & Kotlin build properties
├── gradlew / gradlew.bat                   # Gradle Wrapper scripts
├── LICENSE                                 # MIT License (BuddhiAI)
└── README.md
```

## 🏁 Getting Started

### Prerequisites

- **JDK 25** (configured via `jvmToolchain(25)` in `composeApp/build.gradle.kts`)
- **Git**
- *(Optional)* **Hugging Face account & access token** with access granted to [`litert-community/medgemma-2-e4b-it-litert-lm`](https://huggingface.co/litert-community/medgemma-2-e4b-it-litert-lm)
- *(Optional)* **NCBI API key** ([account settings](https://account.ncbi.nlm.nih.gov/settings/)) to raise PubMed limits from 3 to 10 requests/sec
- *(Optional, Windows GPU)* **Windows SDK DXC libraries** (`dxcompiler.dll` / `dxil.dll`) for WebGPU acceleration — automatically searched in Windows Kits, `PATH`, `DXC_DIR`, or `-Daira.dxc.dir=<path>`

*(No global Gradle or Kotlin installation is required — the Gradle Wrapper downloads them automatically.)*

### Installation

```bash
git clone https://github.com/Buddhilive/aira.git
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

On first launch, open **Settings** to configure your Hugging Face token and download the local MedGemma 2 model.

### Testing & Building

```powershell
# Run shared unit tests on desktop JVM
.\gradlew.bat :composeApp:desktopTest

# Compile, test, and build the project
.\gradlew.bat :composeApp:build
```

*(Replace `.\gradlew.bat` with `./gradlew` on macOS/Linux.)*

## 🧑‍💻 Developer Notes

- **Native Access Flag:** `:composeApp:run` and packaged distributions pass `--enable-native-access=ALL-UNNAMED` for LiteRT-LM native libraries.
- **Local Data Paths:**
  - Database: `~/.aira/aira.db`
  - LiteRT-LM cache: `~/.aira/litert-cache/`
  - Downloaded models: `~/.litert-lm/models/medgemma-2-e4b-it.litertlm/`
- **Adding LiteRT-LM Tools:** Implement `ToolSet` / `OpenApiTool` and register it via `ToolRegistry.register(...)` in [`ToolRegistry.kt`](composeApp/src/desktopMain/kotlin/com/buddhilive/aira/inference/ToolRegistry.kt).

## 📦 Packaging Native Distributions

Native desktop installers must be built on their target operating system:

```powershell
# Standalone runnable app directory (no WiX required on Windows)
.\gradlew.bat :composeApp:createDistributable

# Platform-specific installers
.\gradlew.bat :composeApp:packageMsi   # Windows (requires WiX Toolset v3.11+)
./gradlew :composeApp:packageDmg       # macOS
./gradlew :composeApp:packageDeb       # Linux
```

## 📄 License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.

---

Built for the next generation of medical research. Open Source and Privacy-First.
