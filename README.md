# Rambo – Sasta Jarvis 🤖⚡

A personal voice assistant for Android. Say **"Oye Rambo"**, wait for the beep, then speak in Urdu/English:

| Say | Rambo does |
|---|---|
| "Kal subah 7 baje ka alarm laga do" | Sets the alarm in your Clock app |
| "10 minute ka timer lagao" | Starts a timer |
| "Aadhe ghante baad yaad dilana k chai band karni hai" | Reminder: notification + says it out loud |
| "Atif Aslam ka gana chalao" | Plays the top YouTube result (or YT Music / Spotify) |
| "Instagram kholo" | Opens any installed app |
| "WhatsApp pe Billa ko bolo k main aaj nahi aa raha" | Opens Billa's chat, types the message, presses **Send** |
| "Ammi ko call karo" | Calls the contact |
| "Torch on karo", "Volume full karo" | Phone controls |
| "Germany yahan se kitni door hai?" | Answers questions (Gemini AI, free) |

### New in v2.0
| Say | Rambo does |
|---|---|
| "Agla gaana" / "Gaana ruko" | Controls Spotify / YouTube music |
| "Screenshot lo" / "Phone lock karo" | Screenshot or lock (needs the helper switch) |
| "Lahore ka raasta dikhao" | Starts Google Maps navigation |
| "Wifi / Bluetooth kholo", "Brightness full karo" | Settings panels and brightness |
| "Rambo kahan ho?" | Phone rings loudly for 20 seconds |
| "Mere messages sunao", "Usay bolo 10 minute mein aa raha hun" | Reads new WhatsApp/SMS and replies by voice |
| "Kis ki missed call aayi thi?" | Missed calls from the last 24 hours |
| "Asr kab hai?" | Namaz times (Hanafi) + reminders before each namaz |
| "Kal barish hogi?", "Dollar rate?", "Taaza khabrein" | Live weather, USD to PKR, Dawn / BBC Urdu headlines |
| "Yaad rakho chabi drawer mein hai", "To-do mein likho..." | Rambo's memory and your to-do list (Brain tab) |
| "Aaj ka din kaisa hai?" | Morning briefing |

### New in v3.0
- **Rambo Vision**: "Yeh kya hai?" (camera), "Meri screen samjhao" (screenshot), homework solver, photo translate
- **Calls**: "Billa ki call aa rahi hai" + say "Utha lo" / "Kaat do"
- **Busy / driving auto-reply** on WhatsApp, **share my location**, **SOS** to emergency contacts
- **Routines**: Good night, Good morning, Driving + your own routines
- **Kharche** tracker, **Calendar** events, **personalities** (Dost / Serious / Funny / Coach), **translator mode**
- **Chat tab**, **floating bubble**, **5 themes**, **app lock**

### New in v3.1
- **Animated Rambo face**: blinks, looks around, thinks, talks, smiles and frowns
- **Jarvis sounds & vibration** made in code
- **Interrupt**: say "Stop" / "Wait" or tap while Rambo talks
- **This week dashboard**: commands per day, streak, most used, kharcha, open tasks

Plus: conversation mode, message announcements, battery alerts, Groq backup brain, a home-screen widget and a Quick Settings tile.

**Cost: Rs 0.** The wake word runs offline on the phone (Vosk), speech uses Android's built-in recognizer, and the brain is Google's free Gemini API tier.

---

## A. Build the APK with GitHub (one time, about 10 minutes)

You do this on a **laptop/PC** browser (it's much easier than on a phone).

1. Unzip `Rambo.zip`. You'll get a folder `rambo-assistant`.
2. Go to **https://github.com/new** (log in to your own account).
   - Repository name: `rambo-assistant`
   - **Public** (Actions are free and unlimited for public repos; no secrets are in the code)
   - Don't tick "Add a README" → **Create repository**
3. On the new empty repo page, click the link **"uploading an existing file"**.
4. Open the `rambo-assistant` folder on your PC, select **everything inside it** (`app`, `.github`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `README.md`, `.gitignore`) and drag it into the GitHub page.
   - Drag the **contents**, not the `rambo-assistant` folder itself.
   - On Windows, if you can't see `.github`: in File Explorer, go to View → Show → Hidden items.
5. Wait until all files are listed → click **Commit changes**.
6. Check that the repo has a **`.github/workflows/build.yml`** file. If it's missing, go to **Add file → Create new file**, type the name `.github/workflows/build.yml`, paste the contents of the `build.yml` file from the zip, and **Commit**.
7. Open the **Actions** tab. You'll see "Build Rambo APK" running 🟡. Wait about 5–8 minutes for ✅.
   - ❌ red? Click it → click the failed step → copy the red error lines → send them to Claude.
8. Your APK is ready. Open the link below **on your phone**, replacing `YOUR-USERNAME` with your GitHub username:
   `https://github.com/YOUR-USERNAME/rambo-assistant/releases/latest/download/Rambo.apk`
   (or: repo page → **Releases** on the right → `Rambo.apk`)

Every time a file in the repo changes, GitHub builds a new APK automatically. Installing it updates Rambo; you don't need to uninstall the old one.

## B. Get your free Gemini key (2 min)

1. Open **https://aistudio.google.com/apikey** and log in with Google.
2. **Create API key** → copy it. Keep it private (don't put it on GitHub).

## C. Install & set up on the phone (5 min)

1. Open the downloaded `Rambo.apk`. If asked, allow **"Install unknown apps"** for your browser/files app. If Play Protect warns you, tap **More details → Install anyway** (it's your own app, so this is normal).
2. Open **Rambo** and fill in **Your settings**: your name, paste the Gemini key, choose a language (keep *Urdu + English mix*) → **Save settings**.
3. Tap every button in **One-time phone setup** until each shows ✅:
   - **Allow permissions** → allow mic, contacts, phone, location, notifications
   - **Accessibility** → find *Rambo WhatsApp helper* → turn ON
     - Greyed out / "Restricted setting"? → **Open Rambo app info** → ⋮ (top right) → **Allow restricted settings** → try again
   - **Display over other apps** → allow (lets Rambo pop up from anywhere)
   - **Battery saver** → allow / Unrestricted
   - **Exact reminders** → allow
4. Tap **Start "Oye Rambo" listening**. A "Rambo is listening" notification appears.
5. Say **"Oye Rambo"** → beep → say your command. 🎉

### Extra phone settings (Xiaomi / Oppo / Vivo / Infinix / Tecno / Realme)
These phones kill background apps aggressively. In Settings → Apps → Rambo:
- **Autostart: ON**
- **Battery: No restrictions**
- In the Recent apps screen, long-press Rambo → **Lock** 🔒

### Optional
- **Settings → Apps → Default apps → Digital assistant app → Rambo**: holding the home button then opens Rambo.
- After a phone restart, tap the "Rambo is sleeping" notification once (Android doesn't let the mic start by itself after boot).

## Voice
- **Voice engine → Real (ElevenLabs):** a very human-sounding voice. Free plan = about 10 minutes of speech a month. Make a free key at elevenlabs.io (Profile → API Keys → Create; turn on *Text to Speech: Access* and *Voices: Read*), paste it in the app, tap **Load my ElevenLabs voices**, pick one, then **Test voice**. When the credits run out or there's no internet, Rambo switches to the phone voice by itself.
- **Rambo talks as a:** Girl (default) or Boy. This changes the Urdu grammar too ("kar rahi hun" / "kar raha hun").
- **Rambo's voice:** pick one and press **Test voice**. The *"Hindi/Urdu … natural, online"* voices sound the most human. Rambo writes its replies in Hindi/Urdu script for these voices, so the accent sounds local instead of robotic.
- No Hindi/Urdu voices in the list? Phone Settings → search *Text-to-speech* → engine **Speech Services by Google** → ⚙ → **Install voice data** → Hindi (and Urdu).

## Tips & limits
- Say **"Oye Rambo"**, pause for the beep, *then* speak. One breath doesn't work.
- The wake word uses a small offline English model, so say "Rambo" clearly. A quiet room helps.
- Listening all day uses some battery (similar to "Hey Google"). Stop it from the notification when you don't need it.
- WhatsApp auto-send needs the Accessibility switch ON and your phone in English. Without it, Rambo types the message and you just tap Send.
- The free Gemini tier has a daily limit (plenty for personal use). Google may use free-tier prompts to improve its products.

## Project structure
```
app/src/main/java/com/zuii/rambo/
  WakeWordService.kt   always-on offline "Oye Rambo" listener (Vosk)
  AssistActivity.kt    pop-up that hears the command and shows/speaks the reply
  Brain.kt             Gemini call -> JSON action (+ offline fallback parser)
  Actions.kt           alarm, timer, open app, call, ...
  WhatsApp.kt / RamboAccessibility.kt   WhatsApp message + auto Send
  Music.kt             YouTube / YT Music / Spotify
  Reminders.kt         reminders, boot handling
  MainActivity.kt      setup screen
.github/workflows/build.yml   builds Rambo.apk on GitHub for free
```
