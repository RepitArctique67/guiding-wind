<p align="center"><img src="branding/icon_512.png" alt="Guiding Wind" width="160"></p>

# Guiding Wind

**A universal compass and its grimoire. Choose any structure, biome, creature or place, from any mod, and the wind shows you the way.**

Minecraft 1.21.1 · NeoForge · Client and server

**Download:** [Modrinth](https://modrinth.com/mod/guiding-wind) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/guiding-wind)

**Wiki:** [moddedmc.wiki/en/project/guidingwind](https://moddedmc.wiki/en/project/guidingwind/docs)

**Discord:** [discord.gg/5cRpsH6Rpn](https://discord.gg/5cRpsH6Rpn)

---

## Features

- **The Guiding Compass.** Hold it and wind streaks drift through the landscape toward your target. They flow around hills, follow caves and cross water. Left-click (or press G) for a gust, right-click to open the grimoire.
- **The Grimoire of Winds.** A book of medallions and pages to pick where to go:
  - **Structures, biomes and groups.** Every structure and biome of the game and of all your mods is detected automatically and priced in XP levels.
  - **3D previews.** Each structure is shown in real blocks, turning in the book. A structure you have never visited stays a locked black silhouette until you set foot in it, or until you pay emeralds to reveal it.
  - **Biome previews.** Each biome is shown as a floating island grown by its own generation; caves as an open rock bubble, seas as a slice seen through a porthole, with their fish.
  - **Guides.** Pick who shows the way, like a character: a wind, or a creature on a poster with its own name, story and held item. Capture creatures with the Wind Lasso, keep each guide to some places, trade them as items. Four guides to begin with: a fox, a glowing allay, a dolphin and a strider.
  - **Dimensions.** Every dimension of every mod, hidden until you visit it, each page in its own colours.
  - **Bestiary** (with Field Guide). Track any creature you have scanned, by glowing footprints.
  - **Missions** (with Bountiful, QuestLog or FTB Quests). Bounties and quests, with routes worked out for you.
  - **Atlas** (with Antique Atlas). Your hand-drawn map inside the book, your landmarks one click away.
  - **Caves.** A 3D ink map of the cave around you, and a way out.
  - **Divination, soul lanterns and astronomy.** Darker arts for finding players and treasure. (Still in progress)
  - **Aircraft** (with Create: Aeronautics). Put the compass in a Navigation Table: the table steers toward any destination of the book, even another aircraft in flight.
- **Bookmarks.** Chapters are leather bookmarks to find or craft and slip into the book. Slide them to any edge of the book.
- **Creature guides that swim.** A guide dives with you under water and comes back up when you do.
- **Automatic compatibility.** Nothing is hard-coded per mod. Modded structures, biomes and creatures work out of the box.

## Dependencies

**Required:**

| Mod | Version |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1.200 or newer |

Guiding Wind must be installed on both the server and the client.

**Optional:**

None of these is required. Each one adds features when it is present.

| Mod | Adds | Tested with |
|---|---|---|
| [QuestLog](https://modrinth.com/mod/questlog) | Quests in the Missions page; quests that lead to their objectives, with their own guide and wind | 3.6.0 |
| [FTB Quests](https://www.curseforge.com/minecraft/mc-mods/ftb-quests-forge) | The same, with tasks and rewards in its editor | 2101.1.42 |
| [Bountiful](https://modrinth.com/mod/bountiful) | Bounties in the Missions page | 8.0.0-beta.2 |
| [Field Guide](https://modrinth.com/mod/field-guide) | The Bestiary: scanned creatures can be tracked | 1.27.2 |
| [Antique Atlas 4](https://modrinth.com/mod/antique-atlas-4) + [Surveyor](https://modrinth.com/mod/surveyor) | The map in the book; found places written on your atlas. Fabric mods: they need [Sinytra Connector](https://modrinth.com/mod/connector) and Forgified Fabric API | AA4 3.1.2, Surveyor 1.2.4 |
| [Create: Aeronautics](https://modrinth.com/mod/create-aeronautics) | The compass in the Navigation Table, remembered aircraft | 1.3.3 |
| [Spyglass Astronomy](https://modrinth.com/mod/spyglass-astronomy) | Constellations you discover give echo fragments | 1.0.20 |
| [Windy](https://modrinth.com/mod/windy) | The guiding wind drawn in Windy's style; Windy's own wind blows toward your target | 1.1.1 |
| Living Wind (or its client edition, never both) | Its wind and plants lead you to your target | 1.5.1 |
| [JEI](https://modrinth.com/mod/jei) | The bookmark recipes shown in the recipe viewer | 19.76.1 |

Known issue: Create: Aeronautics bundles Veil 4.3.2, and Sodium 0.8.15 refuses any Veil older than 4.5.3. Use Sodium 0.8.13 with Aeronautics until Sable ships a newer Veil. This conflict is between Sodium and Veil, not with Guiding Wind.

## Configuration

Everything can be changed in game: **Mods → Guiding Wind → Config**. You can also edit the files in `config/` and `serverconfig/`.

| File | Contents |
|---|---|
| `guidingwind-common.toml` | Turn each feature on or off: Dimensions, Groups, Bestiary, caves, missions, gusts, soul lantern, divination, astronomy, Atlas and Aeronautics bridges, bookmarks to collect |
| `guidingwind-server.toml` (per world) | Search radius, blacklist, XP prices and auto-pricing, preview locking and reveal cost, soul lantern |
| `guidingwind-client.toml` | Look of the wind, the guide and the book, quests, Living Wind |

The defaults are made for normal survival play.

## Building

```bash
./gradlew build
```

The jar is written to `build/libs/`. Java 21 is required.

To change the code: [CONTRIBUTING.md](CONTRIBUTING.md) and [ARCHITECTURE.md](ARCHITECTURE.md). What is planned and where help is welcome: [ROADMAP.md](ROADMAP.md) and the [roadmap board](https://github.com/users/RepitArctique67/projects/4).

## License

**All Rights Reserved.** Copyright (c) 2026 Repit.

The source is public so you can read it and propose changes: you may fork it and modify it to prepare a pull request. You can play the mod and put it in free modpacks. You can make and share packs and add-ons for it, without its code or textures. You may not republish it or make a separate mod from it. See [LICENSE](LICENSE) for the exact terms.
