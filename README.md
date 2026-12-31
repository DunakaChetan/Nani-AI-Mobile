# Nani AI Mobile (120Hz Native Kotlin + Jetpack Compose)

Standalone Android edition of Nani AI — requires zero Windows PC runtime.

## Features Ported
- **Brain:** Colab Ollama (`OLLAMA_URL` + `MODEL_NAME`) + all **11 Cloud AI providers** with drag-and-drop **Fallback Chain**, circular `429` cooldown failover, View/Copy keys, and Test Key.
- **Voice & OCR:** Colab `STT_URL`, `TTS_URL`, and `OCR_URL` (`voice.naniai.me`) + built-in Android TTS fallback, 120Hz amplitude-reactive Voice Orb, and dual-color live word captions.
- **Local Phone Storage:** Native SQLite (`nani_ai.db` in WAL mode) for chats, memories, schedules, local file uploads (`files/uploads/`), and encrypted API keys.
- **Android Automation:** Dynamic installed-app launcher, `NaniAccessibilityService` (`see_screen`, tap, type, scroll, YouTube Skip Ad, back/home), floating `STOP` overlay pill, alarms/timers, flashlight, battery stats, Tavily web search, weather, and math.

## Build APK Free via GitHub Actions (Public Repo + Secrets)
1. Create a new **public** GitHub repository (e.g. `Nani-AI-Mobile`).
2. In GitHub **Settings -> Secrets and variables -> Actions -> New repository secret**, add your `.env` values:
   - `OLLAMA_URL`, `MODEL_NAME`, `STT_URL`, `TTS_URL`, `OCR_URL`, `TAVILY_API_KEY`
   - Optional pre-seeded Cloud keys: `GEMINI_API_KEY`, `GROQ_API_KEY`, `NVIDIA_API_KEY`, etc.
3. Push `mobile/` to that new repository:
   ```cmd
   cd mobile
   git remote add origin https://github.com/<YOUR_USER>/Nani-AI-Mobile.git
   git push -u origin main
   ```
4. Open the **Actions** tab on GitHub -> download **`Nani-AI-APK`** (`Nani-AI.apk`) and install it on your phone.
5. On your phone, open **Settings -> Nani AI Phone Control (Accessibility)** and enable it so Nani can read screens, tap buttons, scroll, and auto-skip ads.
