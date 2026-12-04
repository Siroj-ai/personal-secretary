# Personal Secretary (Android)

A privacy-first native Android (Kotlin + Jetpack Compose + Material 3) executive secretary for flagship Android devices (OnePlus 13 / `arm64-v8a`).

## Features
- **Financial Health (`Day Book` Sync & Hygiene):** Syncs via Google Apps Script Web App (`?action=bootstrap` / `add_transaction`) or CSV/TSV/JSON import, with deterministic deduplication, abbreviation normalization, running-balance anomaly detection, local auto-categorization, Credit Card & SSF net-equity tracking.
- **Nepal Market Radar:** Screens public IPO/FPO listings and NEPSE secondary-market data for user review.
- **Schedule & Inbox:** Calendar events, task reminders, and locally captured email notification alerts.
- **Physical Health (Steps & Watch Vitals):** Reads **Android Health Connect** with a live hardware **`Sensor.TYPE_STEP_COUNTER`** fallback and ColorOS battery-optimization guidance.
- **Hybrid Executive Assistant (Tools + Actions):** Supports **Cloud Gemini API** (BYOK), **OpenAI-compatible providers** (OpenRouter, OpenAI, Groq, or local LAN Ollama), and **Offline LiteRT-LM** (`gemma-4-E4B-it.litertlm` or other `.litertlm` models) with a shared on-device tool layer: read-only SQLite analytics (`run_sql_query`, `query_ledger_totals`, `search_transactions`), real task reminder scheduling/completion, Day Book expense/income logging, live Google Sheets sync, step updates, and persistent executive memory (plus an instant Deterministic Consultant fallback).
- **Google Flow Secretary Presence:** Optional 4-slot realistic executive MP4 video loops (`At Desk`, `Reviewing Dossier`, `Delivering Briefing`, `Executive Alert`) played locally via Media3 ExoPlayer.
- **GitHub Releases OTA Self-Updater:** Built-in in-app update checker, SHA-256 checksum verification, private/public repo support, and `FileProvider` package installer handoff.

## Building Locally

The Sherpa-ONNX Android AAR is intentionally ignored by Git and is required for local builds. In PowerShell, download the pinned v2.0.3 artifact and verify its SHA-256 before building:

```powershell
New-Item -ItemType Directory -Force app/libs | Out-Null
Invoke-WebRequest -Uri "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar" -OutFile "app/libs/sherpa-onnx-2.0.3.aar"
$actual = (Get-FileHash "app/libs/sherpa-onnx-2.0.3.aar" -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actual -ne "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50") { throw "Sherpa-ONNX AAR checksum mismatch" }
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```

GitHub Actions caches or downloads this ignored AAR and verifies its digest on every CI run. For signed OTA-compatible releases, see [docs/GITHUB_OTA_SETUP.md](docs/GITHUB_OTA_SETUP.md). For Google Sheets setup, see [docs/APPS_SCRIPT_BRIDGE.md](docs/APPS_SCRIPT_BRIDGE.md).
