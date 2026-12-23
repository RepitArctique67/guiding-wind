# Architecture

Paths are inside `src/main/java/com/repit/guidingwind/`. Each folder has a `package-info.java` that says what it holds.

## The idea

The **server** decides: it finds the place, takes the price, follows the journey and says when the player arrives.
The **client** shows: it receives a position and draws the way there by itself.

## A journey, from click to arrival

| # | Side | Where | What happens |
|---|---|---|---|
| 1 | Client | `client/screen/SplitPage` | The player clicks *Begin journey*. Sends `SelectTargetPayload` |
| 2 | Server | `network/ServerRequests.selectTarget` | Checks the target, the bookmark and the price, then takes the levels |
| 3 | Server | `guide/GuidingWindApi.searchAndGuide` | Creates the search. Gives the price back if it finds nothing |
| 4 | Server | `search/SearchScheduler` | Runs the `SearchJob` in the background, or a little each tick |
| 5 | Server | `guide/GuideManager.start` | Remembers the journey. Sends `GuidePayload` (START) |
| 6 | Client | `client/ClientHooks`, `client/WindGuide` | Holds the journey (target, way in, way out of a cave) in one object, `Journey`. Each tick, decides who shows the way (`tick` lists the steps); `client/WindSource` makes the wind appear around the player |
| 7 | Client | `client/WindField` | Works out where the wind can flow: over hills, through caves |
| 8 | Client | `client/MobGuide` | Walks the creature, if one leads |
| 9 | Server | `guide/GuideManager.step` | Checks the distance. On arrival, sends ARRIVED and fires `JourneyEvent.Arrived` |

Quests, commands and other mods join at step 3 or 5, through `GuidingWindApi`.

## Folders

| Folder | Holds | Start with |
|---|---|---|
| `guide` | Journeys, prices, divination, astronomy, captured guides | `GuidingWindApi`, `GuideManager` |
| `search` | Finding structures, biomes and cave exits | `SearchScheduler`, `StructureSearchJob` |
| `value` | Automatic prices, 3D previews | `AutoPricing`, `StructurePreview` |
| `quest` | Journeys of quests, the same for all quest mods | `Quests`, `Journey`, `QuestSource` |
| `mission` | Missions and Bestiary chapters, server side | `Missions` |
| `network` | Packets | `Network` |
| `client` | Wind, creature guides, particles, sky | `WindGuide` |
| `client/screen` | The book | `CompassScreen`, `BookPage` |
| `client/wind` | Wind packs and the workshop | `WindPacks`, `WindDef` |
| `compat`, `mixin` | Links with other mods, changes to other classes | One folder per mod |
| `item`, `block`, `registry`, `config`, `command`, `target` | What their names say | |
| `src/gametest`, `src/clienttest` | Server tests, client tests. Not in the released jar | |

## The big parts, file by file

| Part | Files |
|---|---|
| The book | `CompassScreen` (opens, searches, passes the mouse and keys), `BookCover` (the object: cover, page that turns, quill), `Ribbons` (bookmarks), `BookMenu` (the gear), `Suggestions` (mods proposed after a #), `Ink` (panels, buttons, lines) |
| A chapter | `BookPage`, then `ListPage` (a list), then `SplitPage` (a list and a right page) |
| The Guides chapter | `GuidesPage` (what a click or a key does), `PosterBoard` (left page), `PosterSheet` (right page) |
| Creature guide | `MobGuide.Way`, `Progress`, `Flight` (what it holds), `MobGuide.lead` (when it appears, when it is lost), `plan` and `take` (its way), `walk` (one tick: `advance`, `followPlayer`, `wantedSpeed`, `easeSpeed`, `step`, `swim` or `onLand`), `WayShape` (geometry of the way) |
| Missions | `Missions` (the list and the choice), `MissionRoutes` (the ways to reach a goal), `Bounties` (Bountiful) |
| Biome preview | `BiomePreview` (the shape), `IslandGround` (surface, ores), `IslandPlants` (trees, flowers) |
| Structure preview | `StructurePreview` (builds it), `PreviewLevel` (the pretend world), `PreviewQueue` (who waits for what), `Voxels` (what is sent) |
| Previews on screen | `PreviewView` (a structure or a biome in the book), `PreviewMesh` (its blocks, sent once to the graphics card), `WindPreview3D` (a wind over a patch of grass), `PreviewSprites` (the mod's own winds there), `PreviewParticles` (a mix), `GuidePreview` (a creature guide on its path) |
| Packets | `Network` (the list), `ServerRequests` (answers on the server), `client/ClientHooks` (answers on the client) |

## Threads

| Thread | Runs | Careful with |
|---|---|---|
| Server | Packets, `GuideManager`, prices | Nothing long |
| Background | Searches, previews | No change to the world, no message to a player: go back to the server thread first |
| Client | Wind, book, creature guide | Runs every tick or frame: no allocation in loops, respect the time budgets |

Time budgets are constants near the top of the class (`WindField.TICK_BUDGET_NS`, `MobGuide.BUDGET_NS`) or settings (`search.tickBudgetMs`).

`./gradlew runClient` logs the client cost every 10 seconds (`guidingwind.perf`). `./gradlew clientTest -Pbench` measures everything in 2 minutes: the wind, a creature guide, a cave, each page of the book, the previews.

## Where to change what

| To | Do |
|---|---|
| Add a setting | Add it to `ClientConfig`, `CommonConfig` or `ServerConfig`, with a name and a `.tooltip` in both lang files |
| Add a chapter | A `Category` in `CompassScreen.CATEGORIES` and a `BookPage` in `newPage`. If a bookmark opens it: a constant at the end of `CompassFeature` and a recipe |
| Support a quest mod | Implement `QuestSource`, register it like `QuestlogCompat` in `GuidingWind` |
| Support another mod | A folder in `compat/`, started from `GuidingWind` only if the mod is loaded |
| Add a kind of search | Implement `SearchJob`: one small step per call |
| Add a packet | A `Payload` record, one line in `Network`, and its answer in `ServerRequests` (with its checks) or `ClientHooks` |
| Change a price | `value/AutoPricing` (automatic), `guide/XpEconomy` (fixed prices and settings) |
| Change the look of the wind | `client/WindStreakParticle`, or a wind pack without any code |

## Hard parts

- **Caves** (`WindField`): a search through the air around the player, cut by a time budget. It keeps its path while it stays open, to avoid flickering.
- **Drawing the book** (`Ink`): each `fill` sent alone is one draw call. Group them with `Ink.together`, and draw items and text outside the group, or they end up under the fills.
- **Structure previews** (`StructurePreview`): build the real structure away from the world, piece by piece, with a time limit. When it fails, only an outline is shown.
- **Creature guide** (`MobGuide`, `GuidePath`, `GuideRoute`): exists on the client only. No entity is added to the world.
- **Links by reflection** (`compat/aeronautics`, `compat/surveyor`, `client/SpyglassBridge`): a new version of those mods can break them. They switch off instead of crashing.
- **`Tiers`** is not used. It stays until it is decided whether tiers come back.
