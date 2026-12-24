# Contributing

How to build, run and test the mod. What is planned and where help is welcome: the [roadmap board](https://github.com/users/RepitArctique67/projects/4).

The mod is All Rights Reserved, but you may fork it and change it to prepare a pull request. Read [LICENSE](LICENSE) first, it also says what the author may do with a contribution. Open an issue before a large change, or talk about it on [Discord](https://discord.gg/5cRpsH6Rpn).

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
| `./gradlew clientTest -Ponly=ScreensClientTests` | One test class, about 30 seconds |
| `./gradlew clientTest -Pbench` | Performance figures in `build/bench.txt`, 2 minutes. Run nothing else meanwhile |
| `./gradlew spotlessApply` | Formats the code. `build` fails if a file is not formatted |
| `./gradlew installInProfile` | Copies the jar and the optional mods into a game folder of yours |
| `./gradlew artistPages` | Writes the wiki pages for artists. Only for the person who merges |

`-Pquests=none`, `questlog`, `ftb` or `both` picks the quest mods present. Run the server tests with `none` too: every integration is optional.

## Where things are

How a journey works, where to change what, and the difficult parts: [How the code works](https://moddedmc.wiki/en/project/guidingwind/latest/docs/code/how_it_works).

In `src/main/java/com/repit/guidingwind/`:

| Folder | Holds | Start with |
|---|---|---|
| `guide` | Journeys, prices, captured guides | `GuidingWindApi`, `GuideManager` |
| `search` | Finding structures, biomes and the way in and out of caves | `SearchScheduler`, `CaveExitPlanner` |
| `value` | Automatic prices, 3D previews | `AutoPricing`, `StructurePreview` |
| `quest`, `mission` | Journeys of quests, the Missions and Bestiary chapters | `Quests`, `Missions` |
| `network` | Packets | `Network` |
| `client` | Wind, creature guides, particles, sky | `WindGuide`, `MobGuide` |
| `client/screen` | The book | `CompassScreen`, `BookPage` |
| `client/wind` | Wind packs and the workshop | `WindPacks`, `WindDef` |
| `compat`, `mixin` | Links with other mods, changes to other classes | One folder per mod |

The tests are in `src/gametest`: server tests in `test`, tests that need the real game in `client`. The build refuses a server test that uses a client class.

## Rules

1. **Optional stays optional.** Classes of another mod are used only in `compat/` or `mixin/`, and loaded only when that mod is present.
2. **No fix for one mod.** Find what is common (a tag, a registry, a missing check) and fix that.
3. **Never trust the client.** A packet is a request. Check it again on the server.
4. **Never freeze the game.** Work over many blocks or chunks goes in a `SearchJob`, a background thread or a time budget per tick.
5. **Saved names are final.** Config keys, registry names, item data, packet fields and the journey format are read by players' worlds and packs. Add, don't rename. In `CompassFeature`, add at the end only.
6. **Every text in both languages.** `en_us.json` and `fr_fr.json`. A setting needs a name and a `.tooltip`; a test checks it.
7. **Client code stays in `client/`.** A dedicated server must never load it.
8. **Guides change with the code.** Update this file and `docs/docs/code/how_it_works.mdx` when you change something they describe. `spotlessApply` copies this file to the wiki.
9. **The "For creators" pages stay true.** Packs, guides, loot and the calls for other mods are explained in `docs/docs/creators`. Their examples are real files (`docs/examples`, `AddonGameTest`) that the tests load: change the page, the example and the code together.
10. **Visual changes are announced.** The wiki lists every change to `client/`, textures, models, particles and shaders in [Interface and visual changes](https://moddedmc.wiki/en/project/guidingwind/latest/docs/artists/visual_changes), and shows the drawings in "For artists". `tools/artist_pages` writes both. Do not run it in your pull request: say what looks or works differently, and the person who merges adds it.

## Code style

`spotlessApply` takes care of the layout. The rest:

- A name says what the thing is: `player`, `target`, `distance`. One letter only for coordinates, sizes (`w`, `h`), loop counters, `e` for an exception, and lambdas of a line or two.
- A settings screen makes its buttons with `Leather.button`, one method per group of buttons.
- A colour used more than once has a name: `Palette` for the settings screens, `Ink` for the book.
- A `catch` that ignores an error says why in a comment. If the player or the author should know, it writes to the log.
- A comment goes above the line it explains, or after it if both fit on one line. It says why, not what.
- A method that no longer fits on a screen (about 60 lines) should be split. Some older ones are still longer.

## Your own settings

`local.properties`, at the root of the project, is never committed. It is optional:

```properties
# game folder used by installInProfile
profile=/path/to/the/game/folder
```

## Before you send a change

- `./gradlew spotlessApply build`
- Server tests with `-Pquests=both` and `-Pquests=none`
- `clientTest` if you touched the book, the wind or a guide, then look at the pictures
- For a settings screen, compare `build/clienttest/screens.txt` before and after: every button, and what a click on it changes
- For a page of the book or the choice of a wind, compare `build/clienttest/drawings.txt` (`-Ponly=DrawingClientTests`): everything drawn, what changes under the mouse, and what each click does. Pictures in 3D are not in it: look at the screenshots
- For something a wind pack can set, measure what it does to a particle, as `HeightClientTests` does
- `clientTest -Pbench` before and after, if you touched what runs every tick or frame
- A test for each bug fixed

## Pull requests

1. For more than a small fix, open an issue first and say you are working on it, so that two people do not do the same thing.
2. Fork the project, make a branch, and send a pull request to `main`. One subject per pull request, as small as possible.
3. Say what changes for the player.
4. GitHub builds the mod and runs the server and game tests. The pictures and the log of the game tests are in the `game-tests` file of the run.
5. Repit or a reviewer reads it, then it is merged. All the commits of a pull request become one.

## Who decides

- Repit decides on new features, the look of the mod, the license and the releases. Open an issue before you write a new feature.
- A reviewer approves bug fixes, tests, translations, documentation and cleanups. There is no reviewer yet besides Repit.
- After a few merged pull requests, Repit can invite you as a reviewer. You get write access to the repository and a line in `.github/CODEOWNERS`. Reviewers do not approve their own pull requests.

## For the person who merges

- After a merge that changes `client/`, a texture, a model, a particle or a shader: `python3 tools/artist_pages/write.py --note "What changed, in one sentence"`, then push. It needs `pip install -r tools/artist_pages/requirements.txt`. The check "Wiki pages for artists" on `main` is red until then.
- With `maintainer=true` in `local.properties`, `spotlessApply` writes these pages too, and `build` refuses them when they are behind.

## Releases

Only Repit publishes. A version that is out is never replaced: a fix gets a new number.

1. The checks on `main` are green, and the points of [Try these in the game](https://github.com/RepitArctique67/guiding-wind/issues/24) that the release touches have been played.
2. Change `mod_version` in `gradle.properties` through a pull request.
3. Publish a GitHub release named after the version (`v1.28.0`), with the jar and notes written for players.
4. Start the workflow "Publish to CurseForge" by hand. A GitHub release does not start it.
