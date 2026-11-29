# RT PRO PANEL — Native Android (Java) प्रोजेक्ट

Android 15 / Realme RMX3771 के हिसाब से बना है। minSdk 26 (Android 8), targetSdk 35 (Android 15)।
कोई बाहरी library नहीं है। Java 7 जैसा syntax है (lambda नहीं), इसलिए Sketchware Pro में भी चलना चाहिए।

## फ़ाइलें

| फ़ाइल | काम |
|---|---|
| `app/src/main/java/com/rt/propanel/MainActivity.java` | VIP login, dashboard, permission, panel start/stop, logout |
| `app/src/main/java/com/rt/propanel/aipanel.java` | Foreground service: floating RT बटन, menu, crosshair, FOV circle, HUD |
| `app/src/main/java/com/rt/propanel/TrainingActivity.java` | Aim training (target, timer, accuracy, reaction time, best record) |
| `app/src/main/java/com/rt/propanel/Ui.java` | रंग, settings keys, buttons/switch/slider helpers |
| `app/src/main/AndroidManifest.xml` | Permissions, service, activities |
| `app/src/main/res/drawable/ic_rt_logo.xml` | App icon (vector) |
| `.github/workflows/build.yml` | GitHub पर APK बनाने के लिए |

सारा UI Java code में बना है, इसलिए अलग XML layout फ़ाइलों की ज़रूरत नहीं है।

## Demo activation keys (इन्हें बदल दें!)

```
RT-VIP-7K2M-Q9XA
RT-VIP-4HZD-81PW
RT-VIP-Z3NC-6TRE
```

Key फ़ोन पर ही (offline) जाँची जाती है। App में असली key नहीं रखी है, सिर्फ़ उसका SHA-256 hash रखा है।
नई key जोड़ने के लिए:
1. Key चुनें, जैसे `RT-VIP-ABCD-1234` (सारे अक्षर CAPITAL)।
2. किसी भी "SHA-256 online generator" पर उसका hash निकालें।
3. `MainActivity.java` में `VALID_KEY_HASHES` list में वह hash जोड़ दें।

`GET_KEY_URL` में अपना Telegram/website link डालें। खाली छोड़ेंगे तो GET KEY दबाने पर एक info box खुलेगा।

ध्यान दें: offline key सिर्फ़ एक सामान्य ताला है। जो इंसान APK खोलकर code बदल सकता है, वह इसे हटा भी सकता है। पक्की सुरक्षा के लिए असली server चाहिए।

## APK कैसे बनाएँ

### तरीका 1 — GitHub से (सिर्फ़ फ़ोन से भी हो जाता है)
1. github.com पर free account बनाएँ और एक नई repository बनाएँ।
2. ZIP के अंदर की सारी फ़ाइलें और folders (`.github` भी) repository में upload करें।
3. **Actions** tab → **Build APK** → **Run workflow** दबाएँ।
4. 3–6 मिनट बाद run खोलें → नीचे **Artifacts** में `RT-PRO-PANEL-debug` download करें → ZIP खोलें → APK install करें।

### तरीका 2 — Android Studio (कंप्यूटर पर)
File → Open → `RTProPanel` folder चुनें → Gradle sync होने दें → Build → Build APK(s)।

### तरीका 3 — Sketchware Pro
1. नया project बनाएँ, package name `com.rt.propanel` रखें (अलग रखें तो हर Java फ़ाइल की पहली `package` line बदलें)।
2. Java/Kotlin manager में `Ui.java`, `aipanel.java`, `TrainingActivity.java` जोड़ें।
3. MainActivity का code `MainActivity.java` से बदलें (Sketchware Pro में custom activity code की सुविधा से)।
4. AndroidManifest manager में ऊपर वाली permissions, `.aipanel` service (`foregroundServiceType="specialUse"` और `<property>` के साथ) और `.TrainingActivity` जोड़ें।
5. Project settings में target SDK 34 या 35 रखें, क्योंकि Android 14+ के लिए `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` चाहिए।

Sketchware Pro के menus के नाम version के साथ बदलते रहते हैं। अगर वहाँ दिक्कत आए तो तरीका 1 सबसे आसान है।

## पहली बार चलाने पर (Realme)
1. Key से login करें।
2. **GRANT OVERLAY PERMISSION** → "Allow display over other apps" ON करें।
3. Notification permission की अनुमति दें।
4. **APP SETTINGS → Battery → Allow background activity** चुनें, ताकि Realme panel बंद न करे।
5. **START PANEL** → floating RT बटन दिखेगा → game खोलें → RT दबाकर menu खोलें।

Panel को notification के **STOP PANEL** से, menu के **Close panel** से, या app से बंद कर सकते हैं।

## Features — क्या असली है
- **Crosshair:** screen के बीच में। 5 style, size, thickness, 6 रंग।
- **FOV circle:** radius, thickness, रंग।
- **Performance HUD:** display refresh rate, RAM, battery temperature/level, thermal status (सब सिस्टम से असली)। साथ में इसी app का UI fps और CPU भी। **Game का FPS/ping नहीं दिखाता**, क्योंकि game यह जानकारी किसी app को नहीं देता।
- **Aim training:** अलग screen। Easy/Normal/Hard, 30s/60s, hits, accuracy, औसत reaction (ms), best record सेव होता है।
- सारे switch/slider तुरंत सेव होते हैं और panel दोबारा खोलने पर वापस आ जाते हैं।
- Crosshair/FOV/HUD वाली layer touch नहीं पकड़ती (opacity 0.8)। इसलिए game के controls सामान्य रूप से काम करते हैं।

## "Enemy Location" क्यों नहीं है
Free Fire या किसी भी बड़े mobile game की ऐसी कोई authorized API नहीं है जो दुश्मन की location किसी बाहरी app को दे।
ऐसा feature बनाने का एकमात्र तरीका game memory पढ़ना या anti-cheat से बचना है, और वह cheat है। इसलिए यह हिस्सा जानबूझकर नहीं बनाया गया।

## Ban के बारे में सच
यह app game को छूता नहीं है। यह game की memory या files नहीं पढ़ता और network से नहीं जुड़ता, सिर्फ़ screen के ऊपर drawing करता है। Play Store पर ऐसे crosshair overlay apps आम हैं।
फिर भी किसी game की policy पर मेरा नियंत्रण नहीं है, इसलिए "कभी ban नहीं होगा" की गारंटी कोई नहीं दे सकता।
