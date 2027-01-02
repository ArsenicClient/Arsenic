# [Arsenic](https://arsenicclient.github.io/)

Arsenic is a Minecraft 1.8.9 client built around the Hypixel and Prediction anti-cheats. Anything that flags gets removed from the base client.

**Now also on [OneClient](https://polyfrost.org)!** Arsenic works with Forge, Vanilla, Lunar Client and Polyfrost's OneClient.

The philosophy of this client is to make the experience for the user as simple as possible.
Because of this we have tried to minimise the amount of settings for each module, making sure they 'just work' and the user should not need to spend time configuring them.
We have an extremely open addon system, such that if you want more customisation, you can easily add more modules.

## Installing

Arsenic is loaded into a game that is already running (Forge, Vanilla, Lunar Client or OneClient). It is no longer a mod: never put
the jar in `.minecraft/mods`. This needs a JDK installed (any of 8, 17, 21...).

Three ways in:

- **Forge/Vanilla**: Start Minecraft 1.8.9, then double-click the jar. Pick the game in the window and press Inject.
- **Lunar Client**: Double click the downloaded jar. Click "inject into lunar", this will close lunar client if its open. Reopen Lunar and play 1.8.9 optifine.
- **OneClient**: Create a 1.8.9 instance in OneClient first. Double click the jar and press **Inject** on the OneClient line. This closes
  OneClient and any game running in it. Reopen OneClient and launch your 1.8.9 instance. Press **Remove** to undo. This needs the
  `sqlite3` command line tool.

Configs, addons, themes and everything else Arsenic saves live in one `Arsenic` folder in your home folder
(`C:\Users\<name>\Arsenic` on Windows, `~/Arsenic` elsewhere), so they are the same whichever launcher you play on.
An `Arsenic` folder left in a game folder by an older version is copied there the first time.
  

## Launch count

Each start adds 1 to a daily total, so we know how much Arsenic is used. It sends the client's version, its edition and
whether the game is Lunar, Forge or vanilla, and nothing about you: no name, UUID or ID. The server sees an IP address, as
any website does, but never reads or stores it, so launches cannot be linked to each other. It is on by default; switch it off with **Count launches** on the launcher's Settings
screen (the sliders icon at the top). The server's code is in
[`tools/launch-counter`](tools/launch-counter).

## Addons (make your own with AI)

Addons are plain `.java` modules in `~/Arsenic/addons/` (`C:\Users\<name>\Arsenic\addons` on Windows). They are compiled when the client starts, or when
you run `.addon reload` in chat. Full reference: [ADDONS.md](ADDONS.md).

### The fast way: let an AI write it

Give any AI (Claude, ChatGPT, ...) the link to [ADDONS.md](https://raw.githubusercontent.com/ArsenicClient/Arsenic/main/ADDONS.md)
and describe what you want. That is the whole prompt:

> Download and read the whole of https://raw.githubusercontent.com/ArsenicClient/Arsenic/main/ADDONS.md 
> Write me an AutoWaterBucket clutch addon. Give me the complete `.java` file.

Then:

1. Save the file as `AutoWaterBucketClutch.java` (the name of the public class) in `~/Arsenic/addons/`.
2. Run `.addon reload` in game. Compile errors are printed in chat; paste them back to the AI to fix them.
3. Enable the module in the ClickGUI.

## Building and editing the client

### Setting up (IntelliJ, Windows or macOS/Linux)

The build uses Gradle 4.9 and ForgeGradle 2, which only run on **JDK 8**. Newer JDKs fail the Gradle sync, and
that is what shows up as errors in `build.gradle` and as unresolved imports like `arsenic.module.Module`.

1. Install **JDK 8** (Eclipse Temurin 8 from adoptium.net). Point `JAVA_HOME` at it.
2. Clone the repository and check out the branch you work on.
3. Run `setup.bat` (`setup.command` on macOS/Linux) from the project folder. The first run downloads Minecraft and
   Forge and takes a few minutes. It runs `setupDevWorkspace`, `idea` and `genIntellijRuns`.
4. In IntelliJ, open the generated **`Arsenic.ipr`** (File > Open). This loads the module that `gradlew idea`
   wrote, with `src/main/java`, every addon folder and the Minecraft libraries as roots.
   - If you import the Gradle project instead, set **Settings > Build > Gradle > Gradle JVM** to a JDK 8, and untick
     **Create separate module per source set**. Otherwise the addons sit in their own module and cannot see the client.
5. Start developing.

If something still shows as unresolved, run `gradlew idea` again from the project folder and reopen `Arsenic.ipr`.
Check that **Project Structure > Modules > Arsenic** lists `src/main/java` as a Sources folder. Build from the
command line with `gradlew build` to confirm the project compiles.

Helpful docs:

- [ADDONS.md](ADDONS.md): addon system, HUD elements, packs, the Addon Manager
- [UTILITIES.md](UTILITIES.md): shared helper classes (timers, maths, colours, rendering, fonts). Check it before writing a helper.

Default addons live in [`src/addons`](src/addons): loose ones in `java/`, packs in `packs/<id>/`. They are written
exactly like user addons.

## Credits

Thanks to everyone who has contributed:

- **Kv**
- **Lily**
- **Stephen**
- **Cosmic**

Reach out to `@kv.dev` on Discord if you need help with the setup.
