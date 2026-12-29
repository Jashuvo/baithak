# Helping with Baithak

Thank you for looking in. Three kinds of help matter most, in this order.

## Try it on your phone

The best thing you can give is a real call on a phone nobody has tried yet. Open a [phone report](../../issues/new?template=phone-report.yml) and say which phone, which Android version, which calling app, and whether both sides were heard. In the app, *Settings › How it runs on this phone* has figures you can add. They hold nothing from a call.

Tell the others on the call before you record it.

## Report what went wrong

Open a [bug report](../../issues/new?template=bug.yml) with the steps, what you expected and what happened.

**Never attach a recording, a transcript or a picture with other people's names or words in it.** Issues here can be read by everyone. If a transcript came out wrong, describe the kind of mistake, or make up a call that shows it.

A hole in security goes the private way, as [SECURITY.md](SECURITY.md) says.

## Change the code

1. For anything bigger than a small fix, open an issue first, so that nobody works in vain.
2. `tools/libs.sh` fetches the ready-made libraries, and `gradle :core:test -PcoreOnly` tests the thinking part on any computer with Java 21. Building the whole app is in [Inside Baithak](docs/INSIDE.md#building).
3. Add a test with the change where one can show it. Calls in tests are made up, never real.
4. Keep these three as they are: nothing from a call leaves the phone, nothing sounds or pops up during a call, and an app that marks its sound as not to be recorded is respected.

What you send in comes under the [Apache License 2.0](LICENSE), like the rest. If you add a library, a model or a font, name it and its license in [NOTICE](NOTICE).
