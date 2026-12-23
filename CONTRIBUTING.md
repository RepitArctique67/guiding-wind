# Contributing

How to build, run and test the mod. To find your way in the code, read [ARCHITECTURE.md](ARCHITECTURE.md).

The mod is All Rights Reserved: read [LICENSE](LICENSE) first, it also says what the author may do with a contribution. Open an issue before a large change.

## Setup

You need Java 21 and Git. Any IDE that opens Gradle projects works.

```bash
git clone https://github.com/RepitArctique67/guiding-wind
cd guiding-wind
./gradlew build
```

The first build downloads Minecraft and takes a few minutes. The jar is in `build/libs/`.

## Commands

| Command | What it does |
|---|---|
| `./gradlew runClient` | Starts the game with the mod |
| `./gradlew runGameTestServer` | Server tests, no window |
| `./gradlew clientTest` | Tests in a real, hidden client, with Windy. Report in `build/clienttest/report.txt`, pictures in `build/screenshots/` |
| `./gradlew clientTest -Plw=server` | The same with Living Wind |
| `./gradlew clientTest -Pbench` | Performance figures in `build/bench.txt`, 2 minutes. Run nothing else meanwhile |
| `./gradlew spotlessApply` | Formats the code. `build` fails if a file is not formatted |

`-Pquests=none`, `questlog`, `ftb` or `both` picks the quest mods present. Run the server tests with `none` too: every integration is optional.

## Rules

1. **Optional stays optional.** Classes of another mod are used only in `compat/` or `mixin/`, and loaded only when that mod is present.
2. **No fix for one mod.** Find what is common (a tag, a registry, a missing check) and fix that.
3. **Never trust the client.** A packet is a request. Check it again on the server.
4. **Never freeze the game.** Work over many blocks or chunks goes in a `SearchJob`, a background thread or a time budget per tick.
5. **Saved names are final.** Config keys, registry names, item data, packet fields and the journey format are read by players' worlds and packs. Add, don't rename. In `CompassFeature`, add at the end only.
6. **Every text in both languages.** `en_us.json` and `fr_fr.json`. A setting needs a name and a `.tooltip`; a test checks it.
7. **Client code stays in `client/`.** A dedicated server must never load it.
8. **Guides change with the code.** Update this file and [ARCHITECTURE.md](ARCHITECTURE.md) when you move something. `spotlessApply` copies them to the wiki pages in `docs/docs/code`.
9. **The "For creators" pages stay true.** Packs, guides, loot and the calls for other mods are explained in `docs/docs/creators`. Their examples are real files (`docs/examples`, `AddonGameTest`) that the tests load: change the page, the example and the code together.
10. **Visual changes are announced.** The wiki lists every change to `client/`, textures, models, particles and shaders in [Interface and visual changes](https://moddedmc.wiki/en/project/guidingwind/latest/docs/visual_changes), and shows the drawings in "For artists". A script of the author writes both. `build` warns you when they are behind: say in your pull request what looks or works differently, the author adds it.

## Before you send a change

- `./gradlew spotlessApply build`
- Server tests with `-Pquests=both` and `-Pquests=none`
- `clientTest` if you touched the book, the wind or a guide, then look at the pictures
- `clientTest -Pbench` before and after, if you touched what runs every tick or frame
- A test for each bug fixed

One subject per pull request. Say what changes for the player.
