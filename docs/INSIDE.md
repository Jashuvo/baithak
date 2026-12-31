# Inside Baithak

How it works, why it was built this way, and how to build and test it. The [README](../README.md) says what it is for.

## How it hears a call

Android lets no ordinary app hear the other side of a call. It does let the phone's own debugging shell copy it, from Android 14 on. So the app starts a small helper through **Wireless debugging**, on the phone itself, once:

- **Them:** an audio policy copies what the calling app plays as "voice communication". The call still plays in your ear.
- **You:** the microphone, opened as "not private", so the calling app never loses it. If it ever did, the helper lets go at once.

Two separate channels, so your words and theirs are never mixed up. A restart of the phone ends the helper; the app starts it again by itself when there is Wi-Fi.

**Which apps.** Android says which app holds a call, so every call carries its app's name and icon. `core/wire/Callers.kt` lists the apps that are known to be for calling; each can have its own rule (take notes, ask, never). An app that isn't on the list is asked about at its first call, and left alone after two asks without an answer. Games are never noted unasked. An app may mark its sound as not to be copied. The helper doesn't get round that: it hears the microphone only, and the call says so.

**Phone calls** over the SIM card are off until you turn them on. They don't pass through an app's sound at all, so the helper asks Android for the call itself (`VOICE_CALL`, which the shell may open). Some phones give both sides on two channels, some mix them, some give one side or nothing; the app notices each and says so.

If a phone refuses, two ways are left: the microphone, for a call on loudspeaker (Accessibility › "calls on loudspeaker" has to be on), and any recording shared to the app.

If a call is stopped by hand and goes on, the app offers to go on too, and both parts are one note.

## Words

English is written down by Cohere Transcribe 2 Nano (Apache 2.0, a download of 516 MB), run by `core/speech/Cohere.kt` through ONNX Runtime. It is told that the talk is English. The times of the words come from where its decoder looks; `Looks` adds the names of four attention layers to the model file once, after the download, and `Slim` packs its large tables from 32 bits to 8, which halves the memory it takes and changes one word in two thousand. Bangla with English, and two smaller English models for older phones, run through sherpa-onnx.

A call on loudspeaker reaches the microphone faint and full of the room. Before the app looks for speech, `Leveler` evens the loudness and GTCRN (0.5 MB, inside the app) takes the noise off; the speech model itself gets the evened sound, not the cleaned one, because it makes fewer mistakes that way.

Words that differ from the human transcript, first minute of ten real company calls (Earnings-21), the poor ones made by playing them through a modelled phone loudspeaker and room:

| | version 1.1 | version 2.0 |
|---|---|---|
| straight from the call | 13.5% | 12.6% |
| phone on the table | 35.9% | 18.3% |
| phone across the room | 100% (no speech found) | 33.1% |

**Neighbours together.** Until version 3.4 each stretch of speech was written down alone. Since 3.5 up to 28 seconds of neighbouring stretches of one side go to the model at once (`Together`), and what it writes is given back to them by the time of every word. It costs nothing, and the model understands more. On the same calls, counted in another way than above: straight from the call 15.6% before and 15.8% after, phone on the table 24.4% and 20.6%, across the room 38.1% and 34.3%. The bigger model of the same family was tried as well: 16.5%, 21.6% and 33.9%, for two to three times the work. It isn't worth it.

**Misheard names.** A speech model writes what it hears; it doesn't know that "Gloria manager" is the Cloudera Manager that was right three minutes before. Gemma 4 E4B does. Before it writes the notes it is asked which words were misheard (`Mend`), and the notes are then written from the better ones. It also errs, so a change is made only where both sound alike, the words really stand there, and no figure, day or month is touched. In talks about software about nine changes in ten were right ("vet install" to virt-install, "my toaster" to metastore); on ten earnings calls it found next to nothing to change, and made nothing worse. E2B finds little and turns in circles, so it isn't asked. On the processor alone it is left out, because the talk is read once more for it.

`HearTool`, `WordsTool`, `VoicesTool` and `NotesTool` in the tests of `core` do each step for a recording of your own.

## Summaries

The notes are made by rules in `core/Engine.kt`, within a second, from the words and who said them. On a phone with 6 GB of memory or more the app also offers proper ones, by topic: `data/Models.kt` fetches Gemma 4 (Apache 2.0, in the form that Google makes for phones) and goes on after a break, and `core/brain` has it note each call. A phone sold with 12 GB of memory gets E4B (3.5 GB), which leaves out less and puts the steps in better order; every other gets E2B (2.5 GB). If the bigger one is stopped three times for want of memory, the smaller one takes over. It never works while a call goes on, and between two questions it waits when Android says that the phone is warm.

**What runs it.** Google's own LiteRT-LM, since version 3.2. `work/Quick.kt` keeps it in a process of its own, so that a slip in a graphics driver ends that process and not the app. The first time, the graphics chip gets a short talk and two questions whose answers are known: some Adreno chips reckon wrongly with some drivers and report nothing. If it answers wrongly, stops or hangs, the processor does the work, and if that can't either, the model of an earlier version stays in use. `app/src/main/c/lm.c` is the bridge, some hundred lines without a C library, so that `tools/lm.sh` builds it with an ordinary clang. Settings › "How it runs on this phone" says which of them wrote the last notes and how fast. A `.gguf` model of your own still runs, through llama.cpp.

**The screen comes first.** Left to itself LiteRT-LM asks the driver of the graphics chip for its highest speed (`CL_PERF_HINT_HIGH_QCOM` on Adreno), for no lower place in the queue than the screen has, and then keeps the chip busy for minutes. Version 3.5 did just that: a strong phone got hot, and everything on it stuttered. The library has settings for it and no way to reach them from outside. But it looks up every function of the driver by name, through one pointer, and since 3.5.1 the bridge turns that pointer to itself (`found` in `lm.c`). It hands out the driver's own functions with three small differences: the work gets the lowest place (`CL_PRIORITY_HINT_LOW_QCOM`), the chip chooses its own speed, and after every short piece of work, 6 ms while somebody looks at the screen, there is a rest. What is reckoned stays the same to the last bit, and where any of this can't be done, the library works as before. How long the rests are is up to `Ease`: a third of the time on a cool phone, up to four fifths on a warm one, a halt at 43 °C or when Android says that the phone is too hot, less when the screen is off. The speech model rests between two stretches in the same way, except during a call. While notes are written the app itself draws as little as it can: its glass is plain, nothing moves by itself, and the page and the notification are redrawn every two seconds at most.

On four threads of an ordinary computer this engine reads 290 pieces of words a second and writes 30, where llama.cpp reads 310 and writes 17, with the same model. A small helper model in the same file guesses the next few, and the big one checks them. Google reports three to four times that on the graphics chip of a new phone; nothing here can measure that.

**One document, asked for at once.** Up to version 3.3 the model was asked for one list after another, about a quarter of an hour at a time: the topics, the steps, the tools, the to-dos. On long and messy calls that went wrong: the same work came back in several places, buttons were listed as tools, and the order was the order of the talk. Now `Writer` gives it the whole talk, or as much as it can hold (6,500 pieces of words at a time), and asks for the finished document: the subject, what it is about, the tools with their addresses, what is needed first, the steps in the order the work is done, what to do when something goes wrong, what is good to know, what is left to do. A call in which nobody shows any work is asked for its decisions, main topics and to-dos instead. The same model writes far better that way, because it sees what belongs together.

- **Nobody is counted.** Only people with a name are told to the model by name; where another person begins to speak there is a dash. A "Speaker 11" helps no reader, and a small model begins to write about the people instead of the matter.
- **What it passed over.** With its own document before it, it is asked once more whether anything that matters is missing. That finds most of the forgotten warnings and checks. Each goes to the step whose words it shares, because the model counts steps badly. A warning stays right after the action it was said about.
- **Going in circles.** In long lists a small model may write the same line again and again. `Writer.circle` sees that by the fourth time, stops it, throws the repeats away and asks for what comes after.
- **Long calls.** Each part begins with the last lines of the one before. The notes of the parts then become one document in a last question. A step, a command, a warning or a to-do that gets lost there is put back (`Written.mend`).
- **Many topics.** Where a meeting still has more than eight, a short last question asks which belong together, and small ones that share their rare words with another go into it. E2B leaves up to fifteen of a long meeting apart, which is better than putting the wrong ones together.
- **Held against the talk.** `Check` drops every line with a figure or name that wasn't said, and ties each line to the moment it speaks of. Days come from the rules and not from the model. If the model gives nothing of use, the rules' notes stay. A to-do that was ticked, changed or removed stays that way when a call is told anew.

**What is typed.** `Typed` first turns "slash etc slash hosts" and "df dash h" into what is typed, because a small model makes such things up when it has to work them out. `Guide` then looks at whatever stands between \` marks: it must have been said, or it is put right from what was, or the line goes. Only a file may get a name put together from words of the talk, as in `show-date.mp3`. Whether somebody shows a work at all it knows by the words people use then ("click", "you go to", "log in", "paste").

**The way before.** A model of your own in a `.gguf` file, which answers in a fixed shape, and calls in Bangla still go list by list (`Scribe`). A two-hour meeting comes back from that in some forty small subjects, and `Subjects` puts neighbours together until four to ten are left: people who talk about one thing use the same words, so it goes by the words that are rare in the rest of the call. Held against 27 research and company meetings that people had divided into topics (QMSum), it finds which stretches belong together with an F1 of 0.53; cutting the call into equal lengths gives 0.39.

**It always ends.** Every answer of the model is kept on the phone (`Kept`) until the notes are done, so a call that was interrupted, by another call or because the phone stopped the app, goes on where it was. `WorkJob` has Android come back for unfinished notes every fifteen minutes, and opening the app does too. Its owner can pause it, on the page or from the notification: the model stands still in the middle of its answer and goes on from there, and after three minutes it gives its memory back. The notes can be read while they are being written: every eight seconds or more what is there so far is held against the talk and shown. Whatever goes wrong, the call ends with something to read, says so, and the next one gets its turn (`Bench`).

**Why these models.** Five were asked the same way about the same two calls, a tidy one of two people and a messy meeting of four (Qwen3.5 only about the first), on four threads of an ordinary computer:

| Model | File | Memory | Reads, words a second | Writes, words a second | Notes |
|---|---|---|---|---|---|
| Gemma 4 E2B, through llama.cpp | 3.3 GB | 3.0 GB, 1.6 GB of it its own | 240 | 13 | clear, by subject, right days; missed the price of the product in one of two runs of the messy meeting |
| Qwen3.5 4B | 2.7 GB | 3.7 GB | 60 | 5 | good, but gave some to-dos to the wrong side |
| Qwen3 4B (the first one offered) | 2.5 GB | 3.4 GB, was 5.5 GB | 48 | 6 | right to-dos but a thin summary on the tidy call; caught the price on the messy one, then called the project finished |
| LFM3 1.7B | 1.1 GB | 1.5 GB | 150 | 13 | good on a tidy call, muddled on a messy one |
| MiniCPM5 2B | 1.6 GB | 1.8 GB | 80 | 9 | good on a tidy call, small talk on a messy one |

The rest of Gemma's memory is the file itself, which Android can take back at any time. A messy meeting of four people who often talk past each other is still told with gaps by every one of them, and none was tried on real Bangla.

E4B came later, and was held against E2B with the new question, on a made-up handover, a made-up work call and a public meeting of 45 minutes. It keeps a warning beside the step it speaks of, writes a command whole, repeats itself less, and makes three topics of a meeting where E2B makes ten. Both are far better than either was list by list. On this computer it writes 10 to 20 pieces of words a second, where E2B writes 19 to 34; Google reports 22 a second for it on the graphics chip of a new phone, and up to twice that where it guesses ahead.

Whoever has another model keeps using it until the new one is here; it is removed once the new one has written its first notes, and the latest calls are written anew: at once where only the rules wrote them, and else the next time the phone is on its charger, unless you ask for it. Until then the notes they have stay in sight, and a small line says how far the newer ones are. At its end each note says which model wrote it, when, and how long that took.

`FullerTest` runs the way from the tap to the notes with any small model (`-Dbaithak.fuller=model.gguf -Dbaithak.llama=folder of llama.cpp`), and with the offered one (`-Dbaithak.real=gemma-4-E2B-it.litertlm -Dbaithak.lm=folder`, with Google's library for Linux and the bridge that `tools/lm.sh folder` puts beside it). `chips` in it plays a graphics chip that reckons wrongly, one that stops and one that isn't there, and `noRoom` a phone that is too small for the bigger model.

## Quiet

While a call goes on the app makes no sound, no buzz and no pop-up, and it never writes to anyone. Telling the others that notes are taken is up to the owner; in many places the law asks for it.

## Beside the clock

From Android 16 on, an ongoing notification can ask to be a Live Update: a chip beside the clock and a card on the lock screen. `LiveUpdate` asks for two things only, the running call and the notes that follow it, because Google wants them kept for what somebody started and follows. The chip of a call is a clock that Android moves by itself, so a long call costs no redrawing; the notes show how far they are on the whole way, as a line with a stretch for each step that this call still needs, as long as that step takes. `Way` reckons that from what this phone needed for the calls before, and anew from the pace of this one, so the app and the notification give the same figure and the same time left. The question at the start of a call, a download and finished notes stay ordinary notifications.

What may become one depends on the Android: since late 2025 it takes the wish and no colour over the whole card, while the first Android 16 knew no wish and wanted that colour. So `built` asks the phone (`hasPromotableCharacteristics`) instead of going by a version. On a lock screen that hides private things the card has no name on it, and what is still open from the last call is only counted.

## The look

White paper, black ink, one typeface (Google Sans, drawn for Latin and Bangla together), and colour only where it says something: gold is you, and everyone you talk to has one flat colour of their own on every page. A call opens on that colour with the one sentence it came to. `ui/Look.kt` holds the colours and sizes, `ui/Shapes.kt` the faces with the app's icon at their corner, `ui/Bits.kt` the controls, `ui/Motion.kt` the springs.

What floats is glass (`ui/Glass.kt`): the bar at the bottom of the first page, the player on a call's page, and the heading while a page is scrolled. The page is drawn once into a `RenderNode`, and the glass shows a small, blurred copy of the part beneath it, so it costs little more than a flat bar. While you scroll down the bar draws itself in, and opens again on the way up. The menu grows out of the plus, and the page behind steps back. With battery saver on, or where nothing is drawn by the graphics chip, all of it is plain and still.

## Quick to open

After an install Android interprets much of an app's code, until it has seen what is used and the phone lies on its charger at night. The helper has the rights to ask for that at once, so since version 3.5 it has the app translated soon after an update, while the screen is off and no call is on (`Ear.ahead`). Without the helper Android does it in its own time. The models' weights are read straight from the file, so Android can take that memory back whenever something else needs it; most of what the figures page shows as memory during a call is that.

## Who said what

The calling app hands over the others as one sound. In a call with several people, each stretch of it can go to a person by voice, after the call and on the phone. Since version 3.4 this is off until you turn it on in Settings › *Tell voices apart*: the notes are about the matter, and without it they are there sooner.

1. A network marks who talks when, up to eight people in every 27 seconds.
2. Voice prints join the same person across the whole call. They are thrown away when the call is done.
3. Words carry their moment, so a line is cut where the voice changes. A sentence stays with one person unless both parts of it are long.
4. Names come from the talk ("This is Priya") and are shown with a question mark until you confirm or change them. If you say who was in the call, that list caps the number of voices, spells the names, and names the last one by itself.

On ten four-minute pieces of the same calls, with five to seven people, the right person got 93% of the words straight from the call, 86% with the phone on a table and 81% across a room.

## Where things are

| Folder | What it is |
|---|---|
| `core/` | The thinking, in plain Kotlin: echo removal, speech cutting, recognition, dates and numbers in English and Bangla, the notes, telling voices apart, the phone's debugging protocol, the line between app and helper |
| `app/…/ear` | The helper. Runs as the phone's shell |
| `app/…/work` | The service, the queue that turns sound into notes, file import |
| `app/…/setup` | Pairing and starting the helper |
| `app/…/data`, `app/…/ui` | The database and the screens |
| `here/`, `tools/` | Running, drawing and packing the app without the Android SDK |
| `testdata/` | Six written meetings, all made up, and the tool that speaks them |

## Building

With the Android SDK: `tools/libs.sh` once, then `gradle :app:assembleRelease`, or open the folder in Android Studio. The published app was packed the second way, below; this first one has not been tried yet.

Without it, on Ubuntu (`apt install openjdk-21-jdk gradle llvm clang lld aapt dalvik-exchange dexdump zipalign apksigner unzip zip python3`):

```sh
tools/setup.sh build/here                  # once: the libraries, the tools and the app's resources
OUT=$PWD/build/here gradle :here:compileKotlin -Phere
KEYS=/path/to/key.jks tools/apk.sh build/here   # makes build/here/Baithak.apk; the key's password is in key.jks.pass
tools/opens.sh build/here                  # opens that file as Android would, before it goes out
```

After a change in `app/src/main/res`, run `tools/res.sh build/here build/here/framework.apk` again. `keytool -genkeypair -keystore key.jks -alias baithak -keyalg RSA -keysize 3072 -validity 10000` makes a key.

The tests run on the code before it is packed, so they can't see a class that packing left out or renamed. `opens.sh` runs on the packed classes and the finished file. As it stands it opens the file as on a new phone and presses the buttons. Given the folders for it, it also opens it with calls (`KEPT=`), with what an older version left (`BEFORE=`), with a call still to be written (`OVER=`), with calls that wait for their notes (`LEFT=`) and with a call heard by a pretend microphone (`MIC=`). Once `:core:icuTest` has run, the packed classes run on Android's own text engine here too: that is how version 3.0 was made to hang on a computer as it does on a phone.

Updates must be signed with the same key as the first install. The build repeats itself: from the same source, everything in the packed file but the signature comes out the same, so you can check the published app against this code.

## Tests

`tools/libs.sh`, then `gradle :core:test -PcoreOnly`: these run without Android.

`gradle :core:icuTest -PcoreOnly` runs them once more on ICU. Android's `java.util.regex` stands on it and refuses some patterns that Java takes: one such pattern, `\b?`, kept every version before 3.1 from finishing any notes on a phone, while all tests passed. It rewrites the classes to call ICU itself (`tools/icu`), and needs Linux, a C compiler and libicu. Run it after any change to a pattern.

After `tools/setup.sh`, `OUT=$PWD/build/here gradle :here:test -Phere` opens every page (the pictures land in `build/here/shots`) and, with the speech models named in `core/…/speech/Speech.kt`, takes a made call through the whole app. `-Dbaithak.group=call.wav,2,9` takes a real group call through the app, `-Dbaithak.fetch=folder` tries the real download.

What is too big for the source goes into a folder `local`, which git leaves alone. A test that misses something there does nothing and passes, so without it the tests say less:

| In `local/` | What it is |
|---|---|
| `native/` | For Linux: `sherpa-onnx-native-lib-linux-x64-2.0.4.jar` of sherpa-onnx's release, unpacked, and copies of `silero_vad.onnx` and `gtcrn.onnx` from `app/src/main/assets` |
| `native/ort/` | `libonnxruntime4j_jni.so` out of `onnxruntime-1.28.0.jar` (Maven Central), after `tools/ortver.py FILE VERS_1.28.0 VERS_1.28.2`, and links to sherpa-onnx's `libonnxruntime.so` under that name and as `libonnxruntime.so.1` |
| `models/` | A folder for each speech model, named as in `Speech.kt` |
| `llama/` | llama.cpp for Linux |
| `calls/` | Made with `testdata/make_call.py` |

## What is left to the phone

No test here can show that a given phone hands over the sound of a call, from an app or over the SIM card. That takes a real call.

Settings › "How it runs on this phone" shows what the app measured there: time to open, speed of writing, battery per call and for its notes, warmth, how much the graphics chip rested, memory at each stage and frames drawn late. Figures only, nothing from a call.

Not for Google Play: its rules forbid recording calls this way. Install it directly.
