# Roadmap

What is being worked on, and where help is welcome. No dates. To start on something, open an issue or comment on the one that exists. Read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## Planned features

The same list as cards: [roadmap board](https://github.com/users/RepitArctique67/projects/4).

- **Storms change the wind.** With a storm or weather mod, the guiding wind bends and speeds up in a storm, and still shows the way.
- **Visual effects with Veil.** Optional wind effects and lights for players who have Veil. The mod will not need it.
- **Better balance of XP prices.** Fairer prices for structures and biomes, with a few mods or with hundreds.

Being thought about, not decided:

- A bounty board where guide posters can be taken down, and guides bought and sold

Ideas that may never be made:

- Full Cobblemon support: be led to a Pokémon's habitat, or have a Pokémon as your guide
- A small lantern that stores the guides you captured and stays with you after death
- Choosing a place in another dimension leads you to the nearest portal you know
- An option for a darker book

## Done: code that is easier to change

Players see no difference from this work.

- [x] Checks on GitHub for every pull request, code formatter, contributor guides
- [x] Shorter functions in the settings screens, the book pages and the 3D previews
- [x] Shorter functions on the server side: prices, structure and biome previews
- [x] Shorter functions at startup: registration, network messages, commands
- [x] `WindGuide`: what a journey knows is one object, replaced at its end
- [x] `MobGuide`: the creature's way, its progress and its flight over an obstacle are three objects
- [x] `WindGuide.tick` in named steps; where the wind appears is in its own file, `WindSource`
- [x] Shorter functions in `MobGuide`, the cave search, the streaks, the sky rune and the Living Wind link: none is over 60 lines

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

NeoForge 1.21.1 only. No other version or loader is planned for now.
