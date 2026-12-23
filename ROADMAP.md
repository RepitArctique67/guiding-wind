# Roadmap

What is being worked on, and where help is welcome. No dates. To start on something, open an issue or comment on the one that exists. Read [CONTRIBUTING.md](CONTRIBUTING.md) first.

## Now: code that is easier to change

Players see no difference from this work.

- [x] Checks on GitHub for every pull request, code formatter, contributor guides
- [x] Shorter functions in the settings screens, the book pages and the 3D previews
- [ ] Shorter functions on the server side: prices, structure and biome previews
- [ ] Shorter functions at startup: registration, network messages, commands
- [ ] `WindGuide` and `MobGuide`: group the values they keep in static fields

Please do not send large changes to these files until their line is ticked: they would conflict.

## Next release

- The book draws about eight times faster
- Packs and add-ons are allowed by the license, and explained in the wiki

## Help wanted

- Wind packs: `look.height` is read from the file but changes nothing. Make it work, or remove it.
- Translations. The mod is in English and French (`src/main/resources/assets/guidingwind/lang`).
- Bubbles of the wind cannot be seen under water with Iris and Complementary. Find out why, and whether it also happens without shaders.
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
