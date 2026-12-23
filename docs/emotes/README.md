<!--
  This file is part of THM Addons — https://github.com/Magnus-Krill/THM-Addons
  Copyright (c) THM Addons contributors. Credit the devs, keep the link.
  By using this code you agree to the license terms and to keep your repo public.
By using this code you agree to the license terms and to keep your repo public.

-->





# Making emotes

Emotes are Blockbench animations in Bedrock format (`.animation.json`). You don't need to write code.

## Animate

1. Open [player.geo.json](player.geo.json) in [Blockbench](https://www.blockbench.net/).
2. Switch to **Animate**. To start from the existing emotes, import
   [emotes.animation.json](../../src/main/resources/assets/thm-addon/emotes/emotes.animation.json).
3. Add an animation. Use its emote name in lowercase, such as `wave`.
4. Animate the bones, then save the animation file.

- `root` moves the whole player. Its pivot is at the feet.
- Bones you don't animate keep their normal movement, such as looking around or walking.
- Loop mode **Play Once** ends by itself. **Loop** and **Hold On Last Frame** run until the player moves.
- Emotes blend in and out over 0.25 seconds, so you don't need to animate that.
- Use linear, smooth or step keyframes. Molang expressions, new bones and bent elbows or knees don't work.

## Preview in game

Save the file in `meteor-client/thm/emotes/` inside your Minecraft folder and run `.emote <name>`.
The file is read again each time you play an emote, so you don't need to restart. Errors appear in chat.
Only you see your own files until the emote ships with the addon.

## Add a song

1. Export a mono `.ogg`. Stereo files ignore distance. It loops, so match its length to the animation.
2. Save it as [`sounds/emotes/<name>.ogg`](../../src/main/resources/assets/thm-addon/sounds/emotes) and add
   `emote.<name>` to [sounds.json](../../src/main/resources/assets/thm-addon/sounds.json).

Only ship music you made or may redistribute. For private use, put the same two files in a resource pack;
only you hear them.

## Ship it

1. Add the animation to `emotes.animation.json`.
2. Add its name to the end of
   [ids.json](../../src/main/resources/assets/thm-addon/emotes/ids.json). Never reorder or remove names:
   the position is what other players receive. There is room for 62.
3. Run `./gradlew test --tests '*EmotesTest'`.

Other players need an addon version that includes the emote.
