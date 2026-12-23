# Roadmap

What is being worked on, and where help is welcome. No dates. To start on something, open an issue or comment on the one that exists. Read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## Now: code that is easier to change

Players see no difference from this work.

- [x] Checks on GitHub for every pull request, code formatter, contributor guides
- [x] Shorter functions in the settings screens, the book pages and the 3D previews
- [x] Shorter functions on the server side: prices, structure and biome previews
- [x] Shorter functions at startup: registration, network messages, commands
- [x] `WindGuide`: what a journey knows is one object, replaced at its end
- [x] `MobGuide`: the creature's way, its progress and its flight over an obstacle are three objects
- [x] `WindGuide.tick` in named steps; where the wind appears is in its own file, `WindSource`
- [x] Shorter functions in `MobGuide`, the cave search, the streaks, the sky rune and the Living Wind link: none is over 60 lines

Please do not send large changes to these files until their line is ticked: they would conflict.

## Next release

Nothing yet: only code since 1.28.1.

## Help wanted

- Translations. The mod is in English and French (`src/main/resources/assets/guidingwind/lang`).
- Playing the list below and reporting what goes wrong.

## To try in the game

The automatic tests cover the server, the screens and the drawing. They do not say how the mod feels, and these have not been checked by a player yet:

- Several players on one server, each with their own wind
- Living Wind: strength and direction of the wind, caves, the Nether, the End
- Windy during a journey, with and without Living Wind
- A creature as a guide: the way it walks, a Blockbench model, a GeckoLib model without animation
- Dimensions of other mods, such as the Aether
- The map of the book with Antique Atlas and Surveyor
- A real airship from Create: Aeronautics
- A quest from start to finish

## Minecraft versions

NeoForge 1.21.1 only. No other version or loader is planned for now: the code is being tidied first.
