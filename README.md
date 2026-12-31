![Baithak: your calls, turned into notes, on your phone](docs/pictures/banner.png)

# Baithak

[![Latest release](https://img.shields.io/github/v/release/Jashuvo/baithak)](https://github.com/Jashuvo/baithak/releases/latest) ![Android: 12+](https://img.shields.io/badge/Android-12%2B-3ddc84) ![AI: on device](https://img.shields.io/badge/AI-on%20device-fec22d) ![license: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue)

**[Download the APK](../../releases/latest)** · [What you get](#what-you-get) · [How it works](#how-it-works) · [Privacy](#privacy) · [Questions](#questions) · [Inside Baithak](docs/INSIDE.md)

Baithak is an Android app that listens to a call you are in, from WhatsApp, Telegram, Messenger or any other calling app, writes down what is said, and turns it into notes: the main topics with what came of each, decisions, to-dos with their days, and open questions. When somebody shows how something is done, the notes become instructions: the tools and where to find them, what you need first, every step with its commands and field names, and what to do when something goes wrong. The words, the voices and the notes are all worked out on the phone. There is no account, no server and no tracking. বৈঠক (*boithok*) is Bangla for sitting together to talk.

## What you get

| After a call | |
|---|---|
| **Main topics** | what was talked about, and what came of each |
| **Decisions and to-dos** | with their days, and a list of to-dos across calls |
| **Open questions** | what nobody answered |
| **Step by step** | when somebody shows how something is done: tools, what you need first, each step with commands and field names, what to do when it goes wrong |
| **Transcript** | every word, your side and theirs |
| **PDF** | the notes, to save and share |

## How it works

```mermaid
flowchart LR
  A[A call in WhatsApp, Telegram,<br>Messenger or another app] --> B[Small helper started through<br>Wireless debugging]
  B --> C[Words written down<br>on the phone]
  C --> D[Language model on the phone<br>writes the notes]
  D --> E[Checked against<br>what was said]
  E --> F[Notes, to-dos, PDF]
```

Your side and theirs are kept on two separate channels. [Inside Baithak](docs/INSIDE.md) has the details.

## Screenshots

### Notes and transcript

![A long call being sorted, its main topics, a short work call, and every word](docs/pictures/1-calls-and-notes.png)

### Step by step

![Somebody shows how something is done: the tools, the steps with their commands and warnings, what to do when it goes wrong, and the PDF](docs/pictures/4-step-by-step.png)

### While you call

![A running call, a group call, saying who is in it, and a rule for each app](docs/pictures/2-running-and-group-calls.png)

### By night

![By night: the calls, the to-dos, a person, and how it runs on the phone](docs/pictures/3-by-night.png)

All people, calls and figures in the pictures are made up.

## Questions

**Does anything leave my phone?** No. The internet is used to download the models you choose. See [Privacy](#privacy).

**Do the others know they are recorded?** Not from Baithak. Ask them first.

**Why is it not on Google Play?** Its rules forbid recording calls this way.

**Does it work with normal phone calls?** It can, once you turn it on. It is off by default, and some phones give only one side or nothing.

**Does it understand Bangla?** Speech in Bangla is hardly tested. The figures below are for English.

**My phone only gives my side.** The calling app may mark its sound as not to be recorded, and Baithak does not get round that. Please [open an issue](../../issues/new/choose) with your phone, Android version and app.

## Before you use it

- **Ask the others first.** Baithak records the call and tells nobody. In many places the law wants everyone's consent to a recording, and it is fair everywhere. Asking is up to you.
- **It needs Wireless debugging.** Android lets no ordinary app hear the other side of a call. Baithak starts a small helper with the rights of Android's debugging shell, through *Wireless debugging* in the developer options, which you turn on yourself. That is a powerful switch: whatever you pair with it can do a lot on your phone. Pair only what you know, on a Wi-Fi you trust. If USB debugging is on too, you can turn Wireless debugging off again once the helper runs. During the set-up Baithak also gives itself the right to change Android's secure settings, and uses it for one thing: to switch Wireless debugging on for a moment after a restart, start the helper, and switch it off. Uninstalling Baithak takes that right away. Some banking apps refuse to open while developer options are on.
- **It stands on its own.** Baithak has no tie to WhatsApp, Telegram, Messenger or any other app it works beside. It doesn't change them, read their messages or get round an app that marks its sound as not to be recorded; it then hears only your side and says so. Using it may still be against the terms of an app you call with.
- **It is young.** Every part is tested on a computer, with recorded calls and with the finished app file. How well a given phone hands over the sound of a call can only be seen on that phone, and there it has only been tried on one so far. Versions before 3.1 recorded and wrote down a call on a phone but never finished its notes. Speech in Bangla is hardly tested. Don't rely on it for anything that matters without checking the recording.

## What it needs

| | |
|---|---|
| Both sides of a call | Android 14 or newer, Wi-Fi for the first set-up |
| A call on loudspeaker, or a recording you share to it | Android 12 or newer |
| Processor | 64-bit ARM, which nearly every phone has |
| Space | 36 MB for the app, about 620 MB for English speech with voices, 2.5 or 3.5 GB more for proper notes |
| Memory | about 1 GB free while words are written down; 6 GB in all or more for proper notes |

## Installing

1. Download `Baithak-3.5.1.apk` from [Releases](../../releases) on the phone and open it. Android asks whether to allow apps from this source.
2. Open Baithak and tap **Begin**. It walks you through Wireless debugging and the download of a speech model.
3. Take the second download too, the language model: it is what sorts a call into its topics or steps. Without it you get sentences picked from the call.
4. Make a call. When it ends, the notes are there a little later. How long that takes depends on the phone: the graphics chip writes them where that works, else the processor, with a rest after every short piece of work, so that the phone stays quick and cool while you use it. The warmer it gets, the longer the rests. You can close the app meanwhile, it goes on by itself, or pause the notes from the notification.

On Android 16 and newer the running call and the way to its notes are Live Updates: beside the clock, on the lock screen, and with buttons to pause and stop. Some phone makers leave them out.

It can't be on Google Play, whose rules forbid recording calls this way.

## How well it does

- **Words:** 12.6% of words differ from the human transcript on ten real company calls straight from the line, 18.3% when the phone lies on a table on loudspeaker, 33.1% across a room. That is each sentence heard alone; since version 3.5 neighbouring sentences are heard together, which takes about one mistake in six away on loudspeaker.
- **Who said it**, once you turn it on in Settings: 93%, 86% and 81% of words go to the right person on the same calls, with five to seven people talking.
- **Notes:** a language model on the phone (Gemma 4 E4B, or E2B where there is less memory) reads the whole call and writes one document: its main topics, decisions and to-dos, or step by step what somebody showed. You can save it as a PDF. The bigger one first puts right what was misheard, like "km installed" for KVM installed. Every name, figure, day and command is held against what was said, and each call says which model wrote its notes, and when. On messy meetings it still leaves gaps. Without it, sentences are picked from the call by rules, which is thin for anything longer than a short call.

Measured on a computer. [Inside Baithak](docs/INSIDE.md) says how, and what was compared.

## Privacy

Calls, words and notes stay in the app's own storage until you share or delete them, and are left out of Android's backup. The internet is used for one thing: downloading the models you choose, from GitHub and Hugging Face. Those sites see the address you download from, as with any download. Voice prints, which tell people apart in a group call, are thrown away when the notes are done.

## Building and helping

`tools/libs.sh` fetches the ready-made libraries, and then `gradle :core:test -PcoreOnly` runs the tests of the thinking part on any computer with Java 21. Building the app, with or without the Android SDK, is in [Inside Baithak](docs/INSIDE.md#building).

The most useful help is a real call on a phone that isn't on any list yet: which phone and Android version, which app, and whether both sides were heard. Settings › *How it runs on this phone* has figures you can add to an issue. Please never attach a recording or a transcript of other people.

[CONTRIBUTING.md](CONTRIBUTING.md) says how to help, and [SECURITY.md](SECURITY.md) how to report a security hole privately.

## License

[Apache License 2.0](LICENSE). [NOTICE](NOTICE) names everything Baithak stands on, above all [JemRec](https://github.com/jemcik/jemrec), which worked out how to hear both sides of a call, [scrcpy](https://github.com/Genymobile/scrcpy), [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [ONNX Runtime](https://github.com/microsoft/onnxruntime), [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) and [llama.cpp](https://github.com/ggml-org/llama.cpp).
