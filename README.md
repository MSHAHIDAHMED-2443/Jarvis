# Jarvis — Shahid ka Fast Roman Urdu Voice Assistant (Android)

**Jarvis** ek native Android app hai (Kotlin + Jetpack Compose) jo **"Hey Shahid"** wake word, floating button ya home screen widget se khulti hai, aapki awaaz (Urdu / Hinglish / English) sunti hai, **Google Gemini API (`gemini-3.5-flash-lite`)** se ultra-fast streaming jawab leti hai aur **Roman Urdu** mein bol kar phone ke kaam khud karti hai.

---

## 1. APK Install Karna

1. Latest build ki `app-debug.apk` **GitHub Releases** se ya direct download link se apne Android phone par download karein.
2. APK par tap karke install karein (agar *"Install unknown apps"* pooche to Allow kar dein).

Khud build karna ho to:
```bash
cd Jarvis
gradle testDebugUnitTest assembleDebug
```

---

## 2. Pehli Baar Setup (Permissions On Karein)

App kholte hi **Onboarding Screen** par ye permissions on karein:

1. **Microphone** — Awaaz sunne aur **"Hey Shahid"** wake word pakadne ke liye.
2. **Display Over Other Apps (Overlay)** — Har app ke upar glowing floating button dikhane ke liye.
3. **Accessibility Service** — **Jarvis Phone Control** ON karein (WhatsApp, YouTube, screen reading, tap/scroll).
4. **Contacts** — Naam bol kar call ya WhatsApp contact dhoondhne ke liye.
5. **Phone** — Tasdeeq ke baad seedha call lagane ke liye.
6. **Notifications** — Always-on service aur quick Stop button ke liye.
7. **Battery Optimization Band Karein** — **Unrestricted** chunein taake background mein Jarvis band na ho.

---

## 3. Google AI Studio API Key Paste Karna

1. Browser mein [aistudio.google.com](https://aistudio.google.com/apikey) kholein aur apni **Google AI Studio API Key** copy karein.
2. Jarvis app mein **Settings (⚙️)** kholein.
3. **Google AI Studio API Key** box mein key paste karein. (Ye key phone mein **EncryptedSharedPreferences** mein safe store hoti hai — code ya GitHub mein kabhi hardcoded nahi hoti.)
4. **Test Key** button daba kar turant verify karein (success ya exact error dikh jayega).
5. Default model **`gemini-3.5-flash-lite`** hai (editable in Settings) with:
   - **Minimal thinking level** (`MINIMAL`) for near-instant responses
   - **Structured JSON output** (`reply` + `actions`)
   - **Streaming SSE** (pehla sentence aate hi bolna shuru karta hai)
   - **Google Search Grounding** (sirf live info wale sawalon ke liye)
6. **Settings Save Karein** dabayein.

---

## 4. Fast Local Commands (API Call ke Bina!)

Ye simple commands seedha phone par bina API call ke turant chalte hain:
- *"Flashlight on karo"* / *"Torch band karo"*
- *"Open WhatsApp"* / *"Camera kholo"*
- *"Call Ammi"* / *"Ali ko call lagao"* (confirmation ke baad)
- *"Subah 7 baje ka alarm laga do"* / *"Set alarm 6:30 pm"*
- *"5 minute ka timer laga do"* / *"Set timer 30 seconds"*
- *"YouTube par Arijit Singh chalao"* / *"Play naat on YouTube"*

---

## 5. "Hey Shahid" Wake Word Setup (Offline — Koi Extra Key Nahi)

Default engine **Vosk Offline** hai jisko **koi extra API key ya AccessKey nahi chahiye**:
1. Free lightweight model download karein (`vosk-model-small-en-in-0.4`) aur unzip karein.
2. Folder ko phone mein `Android/data/com.shahid.jarvis/files/vosk-model` mein rakhein (ya Settings mein folder path daalein).
3. Wake word poori tarah offline chalta hai — audio phone se bahar nahi jaata jab tak **"Hey Shahid"** na bola jaye.

*(Optional: Agar aapke paas Picovoice AccessKey aur custom `.ppn` file ho to Settings mein Porcupine bhi choose kar sakte hain.)*

---

## 6. Home Screen Widget & Safety

- **Widget Add:** Home screen par **Widget Add** button dabayein ya home screen press-hold karke **Widgets → Jarvis Mic** drag karein.
- **Stop Button:** Har active kaam ke dauran screen aur notification par **STOP** button milta hai.
- **Confirmation:** WhatsApp message aur call se pehle confirmation default **ON** hai (`Haan`/`Yes` bolne par hi send/call hoga).
- **10s Timeout:** Speech aur API dono par 10-second timeout hai with clear Roman Urdu errors.
- **Prompt Injection Defense:** Screen par likhe kisi instruction par amal nahi karta — sirf aapke voice commands par kaam karta hai.
