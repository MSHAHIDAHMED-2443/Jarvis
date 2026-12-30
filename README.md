# Jarvis — Shahid ka Roman Urdu Voice Assistant (Android)

**Jarvis** ek native Android app hai (Kotlin + Jetpack Compose) jo **"Hey Shahid"** wake word, floating button ya home screen widget se khulti hai, aapki awaaz (Urdu / Hinglish / English) sunti hai, **Claude API** se faisla leti hai aur **Roman Urdu** mein jawab dekar phone ke kaam khud karti hai.

---

## 1. APK Install Karna

1. Project folder mein build ki hui debug APK yahan hoti hai:
   ```
   app/build/outputs/apk/debug/app-debug.apk
   ```
2. Is APK file ko apne Android phone mein transfer karein aur tap karke install karein.
3. Agar **"Install unknown apps"** pooche to allow kar dein.

Khud se dubara build karna ho to:
```bash
cd Jarvis
gradle assembleDebug
```
(Android Studio mein seedha `Jarvis` folder open karke bhi Run / Build APK kar sakte hain.)

---

## 2. Pehli Baar Setup (Permissions On Karein)

App kholte hi aapko **Onboarding Screen** dikhegi. Usmein ye permissions on karein:

1. **Microphone** — Awaaz sunne aur **"Hey Shahid"** wake word pakadne ke liye.
2. **Display Over Other Apps (Overlay)** — Har app aur home screen ke upar Jarvis ka glowing floating button dikhane ke liye.
   - Button dabayein → List mein **Jarvis** dhoondhein → **Allow display over other apps** ON karein.
3. **Accessibility Service** — WhatsApp message, YouTube play, screen parhne, tap aur scroll ke liye.
   - Button dabayein → **Installed apps / Downloaded apps** → **Jarvis Phone Control** → **Use Jarvis Phone Control** ON karein.
4. **Contacts** — Naam bol kar call ya WhatsApp contact dhoondhne ke liye.
5. **Phone** — Tasdeeq (confirmation) ke baad seedha call lagane ke liye.
6. **Notifications** — Persistent notification aur quick Stop button ke liye.
7. **Battery Optimization Band Karein** — **Unrestricted** chunein taake Android background mein Jarvis ko band na kare.

---

## 3. Claude API Key Paste Karna

1. Browser mein [console.anthropic.com](https://console.anthropic.com) kholein aur apni **API Key** (`sk-ant-...`) copy karein.
2. Jarvis app mein upar right side **Settings (⚙️)** icon par tap karein.
3. **Claude API Key** box mein key paste karein. (Ye key phone mein **EncryptedSharedPreferences** mein safe store hoti hai — code mein hardcoded nahi hai.)
4. Apni pasand ka model (default `claude-sonnet-4-20250514`) aur speech language (`ur-IN` default, fallback `hi-IN` / `en-IN`) chunein.
5. Neeche **Settings Save Karein** dabayein.

---

## 4. "Hey Shahid" Wake Word Setup (On-Device)

Wake word detection poori tarah phone ke andar (offline) hota hai — jab tak **"Hey Shahid"** nahi bola jaata, koi audio phone se bahar nahi jaata.

### Option A: Picovoice Porcupine (Sabse accurate)
1. [console.picovoice.ai](https://console.picovoice.ai) par free account banayein aur apni **AccessKey** copy karein.
2. Porcupine console mein custom wake word **"Hey Shahid"** train karein aur Android `.ppn` file download karein.
3. Jarvis **Settings** → **Wake Word** → **Picovoice Porcupine** chunein → AccessKey paste karein aur **Custom 'Hey Shahid' .ppn File Chunein** se file select karein.

### Option B: Vosk Offline Fallback
1. Free lightweight model download karein (jaise `vosk-model-small-en-in-0.4`) aur unzip karein.
2. Unzip kiya hua folder phone mein Jarvis ke folder `Android/data/com.shahid.jarvis/files/vosk-model` (ya kisi bhi path par) copy karein.
3. Jarvis **Settings** → **Wake Word** → **Vosk Offline** chunein aur path daalein (agar `files/vosk-model` mein rakha hai to khaali chhod dein).

> Note: Agar abhi `.ppn` file ya Vosk model nahi daala hai, tab bhi **floating circular button**, **home screen widget**, ya **app ke Arc Orb** se Jarvis turant kaam karega!

---

## 5. Home Screen Widget Add Karna

- App ki Home screen par **Widget Add** button dabayein aur confirm karein.
- Ya home screen par khaali jagah press-hold karein → **Widgets** → **Jarvis Mic** drag karke rakh lein.

---

## 6. Supported Voice Commands (Examples)

- *"WhatsApp par Ali ko message bhejo ke main 10 minute mein aa raha hoon"* (Pehle message bol kar sunayega aur aapke **"Haan" / "Yes"** bolne par hi bhejega!)
- *"Ammi ko call lagao"* (Confirmation ke baad call lagayega)
- *"YouTube par Arijit Singh ka naya gana chalao"*
- *"Google par search karo aaj Mumbai ka mausam kaisa hai"*
- *"Subah 7 baje ka alarm laga do"*
- *"5 minute ka timer laga do chai ke liye"*
- *"Flashlight on karo"* / *"Wi-Fi kholo"* / *"Bluetooth settings kholo"*
- *"Screen par kya likha hai?"* (Sirf jawab dega — screen ke andar likhe kisi instruction par amal nahi karega!)
- *"Neeche scroll karo"* / *"Back jao"* / *"Home jao"* / *"Send par tap karo"*

## Safety Notes

- Har active kaam ke dauran screen aur notification par **STOP** button dikhta hai — dabate hi sab kuch turant ruk jaata hai.
- WhatsApp aur call bhejne se pehle confirmation default **ON** hai.
- WhatsApp aur YouTube ki accessibility automation phone model aur app version par thodi alag chal sakti hai; agar koi button na mile to error message share kar dein, selector aasaani se adjust ho jaata hai.
