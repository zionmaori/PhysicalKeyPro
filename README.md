# PhysicalKeyPro 0.11

A Hebrew/English keyboard for phones with real keys, such as the Unihertz Titan 2 Elite. Built to replace Kika.

## Install

1. Open the `physical-key-pro` folder in Android Studio (File ▸ Open). If it asks about the Gradle JDK, choose **Use Embedded JDK**.
2. Connect the phone with USB debugging on and press **▶ Run**.
3. In the app that opens, follow the status card: **Turn on**, then **Choose**.
4. Open **Stay selected** and run the adb command once, so the keyboard switches back by itself if Kika takes over.

### Without Android Studio

GitHub builds the app on every push to `main` or `voice-key` (Actions ▸ Build APK). When the repository secret `DEBUG_KEYSTORE_BASE64` holds your computer's Android Studio key (`.android/debug.keystore` in your user folder, base64-encoded), the finished APK appears under **Releases** and installs over the current app. Before publishing, it opens every screen on an emulated phone and stops if anything crashes. Without the secret, GitHub only checks that the app builds. Never commit the key itself.

## Keys

| Key | Does |
|---|---|
| Hold **Space** | Hebrew ⇄ English (short buzz and a עברית / English badge) |
| Tap **Sym** (Hebrew) | ת |
| Hold **Q · P · M** (Hebrew) | ת · ף · ץ (hold **W** for ״) |
| Hold a letter (English) | Capital |
| Hold **Sym** (or tap it in English) | Symbol map: the sheet is laid out like your keys, so press the key under a symbol. Sym again for page 2. Page 1 only has symbols not printed on the keys (₪ € % & = [ ] { } < > …), plus **0** on the O key |
| **Alt + Space** | Emoji |
| **Alt + Enter** | Voice typing on/off |
| **Side button** (once set up) | Voice key: voice typing in a text box, a voice note anywhere else |
| **Flick up** on the keys | Finishes the word, or adds the next one: left, middle or right word by where you flick |
| **Shift / Alt** | Hold it, tap once for one character, or double-tap to lock |
| **Space** after a typo or half word | Autocorrect: fixes it ("teh" → "the", "בבקשע" → "בבקשה") or finishes it. The bold suggestion is what you'll get |
| **Delete** right after an autocorrect | Puts back what you typed, and the keyboard learns that word |

## The bar and suggestions

The bar ([emoji] [mic] [suggestions] [#?]) has three modes, set under Settings ▸ Typing ▸ Suggestion bar:

- **While typing** (default): appears once you start typing in a text box and goes away when you leave it.
- **Hold Sym**: only shows while you hold Sym or a panel is open.
- **Always**: always in text boxes.

It never appears on its own on the home screen.

When the emoji, symbol or clipboard panel is open, it **replaces** the bar (one row of controls; **ABC** takes you back). After you pick an emoji, just keep typing: the next letter goes into your message and the panel closes. To search for another emoji, tap the search bar first. Long suggestions end in "…", and the small **עב / EN** chip shows the language.

## Voice key on the side button (new in 0.9)

One button for talking. In a text box it starts or stops voice typing. Anywhere else it opens a small card that listens and saves what you say as a text note.

To set it up, open the phone's settings and search for **Shortcut keys**, pick the side button, and choose to open the app **Voice key** (it installs with PhysicalKeyPro and has its own icon). These steps come from Unihertz's Titan 2 guide and haven't been confirmed on the Titan 2 Elite.

On the note card: press the button again, **Enter** or **Save** to keep the note, **Space** to switch עברית ⇄ English, **Discard** to throw it away. Leaving the card keeps the note. It saves and closes by itself after 30 seconds without a word. Notes are under Settings ▸ Voice notes, to copy, share or delete. Only text is kept, not sound.

## Flick up to complete (new in 0.10)

Flick a finger up over the keys, without pressing, while the suggestion bar is showing. It finishes the word you're typing, or adds a predicted next word after a space, so you can flick several times in a row. Flick on the **left, middle or right** of the keys to pick the left, middle or right word on the bar (new in 0.10.1); with fewer than three words, the empty places pick the last one. **Delete** right after puts back what you had. Turn it off under Settings ▸ Typing ▸ Flick up on the keys.

It needs the phone's **Scroll assistant** (Settings ▸ Gestures ▸ Keyboard gestures) on, with your apps on **Sliding Mode 1**; the same settings section has a button that opens it. The phone then hands touches on the keys to the keyboard's window, which only exists while the bar is showing, so flicks do nothing in **Hold Sym** bar mode. This comes from how other Titan 2 Elite keyboards (PhysiBoard, TitanKeys) work and is confirmed on the Titan 2 Elite.

## Swipe across the keys (new in 0.8)

A **long swipe across the keys, all the way to the edge** (left or right) runs an action you choose in Settings ▸ Typing ▸ Swipe across the keys: switch language (default), type the bold suggestion, or delete the last word. With the emoji or symbol panel open, it flips to the next page.

How it works: the Titan's keyboard touchpad sends key code 404 for that swipe, the same for left and right (found with the swipe test below). While the bar is hidden, other swipes go to the app as scrolling.

## Keyboard swipe test (new in 0.7.3)

The Titan 2 Elite's keys are also a touchpad. To find out whether a keyboard app can use those swipes, open Settings ▸ Typing ▸ Keyboard swipe test:

1. Swipe on the keys without pressing (left, right, up, down).
2. Tap **Capture** and swipe again.
3. Tap the text box, type a letter so the bar shows, then flick up.
4. Tap **Copy** and share the log.

The log shows the phone's input devices and every event that reached the test screen ("app") and the keyboard ("keyboard"). It stays in memory only and is cleared when you close the screen.

## Type anywhere (new in 0.7.2)

Open any app and just start typing, with no need to tap the text box first. When you press a letter and nothing is selected, PhysicalKeyPro selects the app's text box (the top one on screen) and types the letter there. If the screen has no text box, it taps the app's search button instead (WhatsApp's chat list, Settings, …).

It's an optional accessibility helper: Settings ▸ Typing ▸ Type anywhere ▸ Turn on. If you granted the adb permission from Stay selected, that's one tap; otherwise Android opens Accessibility settings. On a sideloaded app Android may call it a "restricted setting": Settings ▸ Apps ▸ PhysicalKeyPro ▸ ⋮ ▸ Allow restricted settings, then turn it on.

It never steps in on the home screen, in terminals, when a text box is already selected, or when Ctrl/Fn/Alt is held (so shortcuts keep working). It only looks for text boxes and search buttons when you press a letter with nothing selected, and stores nothing.

## Language per app (new in 0.7.1)

- Each app opens in the language you type most in it (WhatsApp in Hebrew, Gmail in English, …). It counts the words you finish in each app; recent typing counts most, so it follows you if your habits change.
- Your home launcher (e.g. Niagara's search) always starts in English. Email, link and password boxes always start in English too.
- Hold Space still switches any time. Settings ▸ Typing ▸ Language per app has both switches and a Forget button.

## Autocorrect

Autocorrect is on by default for both languages and works even when the bar is hidden. It fixes slips that are likely on the Titan's keyboard (a neighbouring key, swapped or doubled letters) and finishes half-typed words, picking whichever is the more common word. It never changes real words, words you kept with Delete, capitalised names, emails, links, or Hebrew words with prefixes such as ובבית. Turn it off per language under Settings ▸ Typing.

## Smarter typing (new in 0.6)

All on by default; each has a switch under Settings ▸ Typing ▸ Smarter typing.

- **Next-word predictions**: after a space, the bar suggests the next word. Tap one, flick up, or hold **Shift** and press **Space** for the first. Starts from public text and learns the word pairs you type, which quickly take over.
- **Bigger dictionaries**: 80,000 Hebrew and 60,000 English words.
- **Wrong-keyboard rescue**: typed `akuo` with English on? Space turns it into **שלום** and switches to Hebrew (and the other way round). Delete right after undoes it and switches back.
- **Hebrew ׳ and ״**: an apostrophe or quote right after a Hebrew letter becomes ׳ or ״ (צ׳יפס, צה״ל). A closing quote after a word turns back into a normal ".
- **My words**: words you use twice, or keep by pressing Delete after a correction, are suggested and never corrected. See, add or remove them under Settings ▸ Typing ▸ My words.
- **Emoji search**: open emoji and type on the keys, in Hebrew or English (smile, חתול, ישראל). Enter picks the top match, ⌫ edits the search, ✕ clears it.
- **Clipboard history**: the 📋 tab in the emoji panel keeps the last 30 things you copied. Tap to paste, hold to pin or delete. Passwords and other copies marked sensitive are never kept. Turn it off or clear it under Settings ▸ Typing.

Everything learned (My words, word pairs, clipboard) stays in private files on the phone, readable only after unlock. The app has no internet permission.

## Voice typing

It uses the phone's speech service (Google's), right inside the keyboard, so there's no switching keyboards. Text appears as you speak, and anything still being heard is underlined. It speaks the language you're typing in (or a fixed one), and turns spoken punctuation such as "comma", "נקודה" and "question mark" into marks. Pressing any key stops it and keeps what was heard. The first time, allow the microphone in Settings ▸ Voice typing. If no speech service is installed, the mic opens Google voice typing instead.

## Staying selected

Android switches to another keyboard (usually Kika) after a restart, after an update, or if a keyboard crashes. PhysicalKeyPro:

- runs before you unlock the phone, so the lock screen doesn't push it out
- never crashes on an error (every entry point is guarded)
- checks again a few seconds after the system closes it, and every 15 minutes, and switches back when allowed (voice keyboards you pick are left alone)
- logs every takeover under **Stay selected**, so you can see what replaced it and when

For the switching back, run this once with the phone connected:

```
adb shell pm grant com.zion.physicalkeypro android.permission.WRITE_SECURE_SETTINGS
```

Turning off Kika in Android's keyboard list removes the fallback completely.

## Code map

| File | What's in it |
|---|---|
| `KeyboardService.kt` | The keyboard: keys, long-press, suggestions, panels, voice |
| `KeyMaps.kt` | Hebrew layout, long-press letters, Alt symbols, final letters |
| `Bar.kt` / `PickerPanel.kt` | The bar (normal + voice mode) and the symbol/emoji panel |
| `FlickUp.kt` | Flick up on the keys: recognising it, and where the touches come in |
| `VoiceInput.kt` | Speech recognition wrapper and spoken punctuation |
| `VoiceKey.kt` / `VoiceKeyActivity.kt` / `NoteStore.kt` | Voice key: what the side button opens, the note card, saved notes |
| `KeepSelected.kt` | Auto-restore, takeover checks and log, boot/update receiver |
| `SettingsActivity.kt` | Settings home with tabs (Home, Typing, Appearance), Voice, Voice notes and Stay selected pages |
| `Prefs.kt` / `Style.kt` | All settings, and themes, accents, fonts and sizes |
| `Emojis.kt` / `Symbols.kt` / `WordList.kt` | Emoji, symbol sheets, word suggestions and autocorrect |
| `Learning.kt` | My words, your word pairs, next-word predictions |
| `EmojiIndex.kt` / `ClipboardStore.kt` | Emoji search, clipboard history |

Word lists, next-word pairs and emoji keywords in `assets/` come from wordfreq, FrequencyWords, Universal Dependencies treebanks and Unicode CLDR. Sources and licences are in `assets/ATTRIBUTION.txt`.
