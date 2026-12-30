# Farming Patch Advisor

Current version: **V1.19**. See [version history](CHANGELOG.md).

### Guided farm runs

Needs the [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) plugin
from the Plugin Hub. Choose any farm run, open your bank once, then select **Start guided
run**. Shortest Path draws the way to the first stop of your active route. When that stop
is done, the path moves to the next one.

| Stop | Done when |
| --- | --- |
| Most patches | Every patch of that type there is planted and growing |
| Bushes and cacti | Picked during the run, or replanted |
| Spirit trees | Planted, or checked once grown |
| Compost bins | Filled and closed |

If supplies on your checklist are still in the bank, the first path goes through a bank
and shows what to withdraw. It continues to the patch once you carry everything, or once
you take some items and close the bank. Compost bin supplies are collected one bin at a
time because each bin fills most of an inventory. Gardener payments can be withdrawn as
notes.

Built-in routes visit all the chosen patches at a location together. A custom route keeps
your order.

Only places your character can use are visited:

| Location | Needs |
| --- | --- |
| Morytania | Priest in Peril |
| Troll Stronghold | My Arm's Big Adventure |
| Harmony Island allotment | The Great Brain Robbery |
| Harmony Island herb patch | Elite Morytania Diary, with the reward claimed |
| Weiss | Making Friends with My Arm |
| Prifddinas | Song of the Elves |
| Lletya | Mourning's End Part I |
| Etceteria | The Fremennik Trials |
| Civitas illa Fortis, Aldarin, Auburnvale, Kastori | Children of the Sun |
| Avium Savannah | The Ribbiting Tale of a Lily Pad Labour Dispute |
| Fossil Island, Seaweed | Bone Voyage |
| Great Conch | Troubled Tortugans |
| Anglers' Retreat | 51 Sailing |
| Farming Guild allotments, flower, bush, cactus, compost bin | 45 Farming |
| Farming Guild herb, tree, anima, Hespori | 65 Farming |
| Farming Guild fruit tree, celastrus, redwood, spirit tree | 85 Farming |

Locations not listed need no unlock. Every patch also needs the level to plant something
there. Spirit trees stop at the number your level lets you plant: one at 83, two at 88,
three at 93, four at 96 and no limit at 99.

Locations turned off under **Patch locations** and patches that are still growing are
skipped. Hover over the run status to see why each stop was left out. A patch with no
timer is visited because it may be empty. If it turns out to be growing, inspect it or
select **Skip**. **Show path** redraws the path if you cleared or replaced it.

Shortest Path chooses the travel method from its own settings, so it may not use the
teleport saved in your route. A few places need more from you:

- **Seaweed:** Shortest Path cannot route underwater from land. The path leads to the
  rowboat north of Fossil Island, then to the patches after you dive.
- **Anglers' Retreat:** Shortest Path only knows the rowboat from Corsair Cove. Sail there
  yourself if you have not built it.
- **Entrana:** leave weapons and armour behind.

### Compost runs

Choose **Compost Run** in the **Farm Run** dropdown to track every enabled compost
bin in an efficient route. The panel shows each bin's contents, fill amount, processing
countdown, readiness, and next action. Visible bins receive one clean ground outline,
with gray for empty or unknown, orange for filling, white for processing, and green
when ready to collect.

The movable checklist and bank-side checklist include the selected compost ingredient,
volcanic ash, compost-potion doses, and buckets when needed. A bottomless compost bucket
replaces ordinary buckets when the player owns one. Configure the target product,
checklist supplies, highlights, and individual locations under **Compost bins**. Bin
states are saved separately for each character and are refreshed from RuneLite's live
farming varbits whenever the location is visited.

### Custom routes and teleports

Choose your run in **Farm Run**, then open **Route & Teleports**. The editor has a
**Farm run** selector and a **Saved route** selector. **Default** is the built-in
route. **Current saved route** preserves your setup from V1.15.2 when one exists.
Both can be duplicated into an editable named route. **New** starts with an empty
route, and **Duplicate** copies the selected route's stops and teleport choices.

For named routes, use **Add patches**, **Remove selected**, drag stops, or use
**Move up / Move down**. Each location offers only viable teleports, including
`None / no item needed`. Allotment and flower patches at the same location can
share one displayed stop. The teleport preview shows the supplies for the draft.

Choose **Use for this run**, then **Save changes** to activate the selected route.
Opening another route in the editor only previews it. Edits across runs are held
until **Save changes**. **Cancel** discards them. Named routes are kept separately
for each character and run. Disabled stops retain their positions and teleports.
Deleting an active route returns to **Current saved route**, or **Default** if
there is no previous route. V1.15.2 continues to read its original saved routes.

Chosen supplies appear under **Teleports** in the main and bank checklists and are
included in **Farm Run Filter**. Equipped teleport items count as carried. The Seed
Vault checklist stays seed-focused. Choose **None / no item needed** for walking,
portals, or travel you do not want included. Tablet choices require the actual tablets,
not spell runes. Charged jewellery accepts its charged variants; check remaining charges
and daily teleport limits yourself. Reusable items count once, while consumables count
once per visit (consecutive patches at the same location with the same teleport share a visit).

All things Farming in one place: plan and track every farming patch, Farming Guild contracts, persistent timers, customizable settings, patch highlights, crop recommendations, bank and Seed Vault support, protection payments, and patch-care reminders.

## How to use

1. **Configure settings.** Choose a **Seed recommendation**, set any **Crop overrides**, configure **Compost bins**, select the patch types for each run, and disable locked areas under **Patch locations**.
2. **Set up overlays.** Enable **Show timer overlay** and **Show run checklist**, then hold `Alt` in RuneLite to move them. Enable **Bank-side checklist** and choose its side and height for a compact checklist beside the bank or Seed Vault.
3. **Scan your storage.** Open your bank and the Farming Guild Seed Vault once so recommendations and checklist quantities reflect the seeds, saplings, tools, compost, and payments you own.
4. **Choose a run.** Open the **Farm Run** side panel and select a run from the dropdown. Patch highlights, timers, checklists, and the bank filter follow that selection.
5. **Plant and inspect.** Follow the highlighted patches and checklist. Planting starts persistent timers, while inspecting an existing crop updates its crop, stage, health, and estimated time remaining.
6. **Care for patches.** Follow the compost and water reminders above supported patches. Diseased and dead patches receive colored outlines and remedy guidance.
7. **Use the bank filter.** Open a bank or the Seed Vault and select **Farm Run Filter** to show only the items needed for the selected run and active Farming Guild contract.

## Features

- Labels recognized empty or weedy farming patches with one outline around the complete patch and displays the recommended crop, quantity, and Farming level.
- Highlights recommended seeds and saplings in the bank, inventory, and Farming Guild seed vault.
- Selects either the highest available crop or the highest crop unlocked by the player's Farming level.
- Provides a crop override dropdown for every patch category, allowing choices such as Ranarr instead of the automatic herb recommendation.
- Highlights the standard planting kit (rake, seed dibber, spade, and optionally ultracompost) in blue. Turn off **Seed dibber needed** if you can plant by hand after barbarian training.
- Starts a persistent per-patch countdown when a seed or sapling is used on a patch. The movable timer overlay pulses red when a crop is ready and clears harvested patches.
- Adds a Farm Run side panel with patch location, patch type, planted crop, planting time, growth stage, and live countdown, grouped into efficient run categories.
- Inspecting an already-planted patch reads its `x/x` growth stage and creates a conservative maximum-time estimate for that stage. A timer captured at planting always takes precedence.
- Automatically advances inspected growth-stage estimates as time elapses.
- Provides a movable, configurable full-run checklist using `inventory / still needed` quantities. Planting reduces the required seed or sapling count, and reusable tools disappear once they are in the inventory.
- Includes exact gardener protection payments, including filled sacks and baskets, and counts noted payment items through RuneLite's item-variation mapping.
- The side panel has a one-click checklist control and per-patch right-click reset actions. Settings can include or exclude individual patch types, inaccessible locations, tools, compost, and protection payments.
- Tracks the current Farming Guild contract from Guildmaster Jane (with RuneLite Time Tracking fallback), shows its crop, patch, seed, payment, inventory count, and timer in the Farm Run panel, and highlights the matching guild patch and required items.
- Adds a `Farm Run` button above the bank incinerator controls that filters the bank to the current checklist.
- Shows a compact missing-items checklist beside the bank or seed vault, with configurable side and vertical alignment, while temporarily hiding the primary movable checklist.
- Supports allotment, flower, herb, hops, bush, tree, fruit tree, hardwood, cactus, mushroom, belladonna, calquat, spirit tree, seaweed, grapevine, celastrus, redwood, Hespori, anima, crystal tree, and coral patches.
- Works offline and uses RuneLite `gameval` item constants rather than hard-coded item IDs.
- Adds a dedicated **Compost Run** for standard and Farming Guild big compost bins, with live state decoding, persistent timers, whole-bin highlights, per-location controls, and bank/checklist supplies.

Automatic recommendations do not attempt to optimize Grand Exchange profit. Use the per-category crop overrides when a specific crop is preferred.

## Development

Requires Java 11.

```text
./gradlew test
./gradlew run
```

For Jagex-account login in the development client, follow RuneLite's [Using Jagex Accounts](https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts) guide.

## License

BSD 2-Clause. See `LICENSE`.


### Development benchmark (opt-in)

Launch with `./gradlew run -Pbenchmark` (Windows: `.\gradlew.bat run -Pbenchmark`).
The collapsible Developer benchmark section appears below the checklist only with this launcher flag.
Select a scenario and duration, start the recording, then play manually. Stop early for a partial
report, or wait for the capture to finish; export CSV/JSON into `.runelite/farming-patch-advisor/benchmarks`.
Use **Compare CSV** with a complete prior capture of the same scenario and duration.

Timing metrics are inclusive wall-clock durations, not CPU time, and nested timings overlap.
Percentiles are calculated over the most recent 16,384 samples per metric (whole-capture counts,
mean and max are retained). FPS is sampled on game ticks; process CPU and JVM heap are sampled
approximately once per second, not attributed to this plugin alone. Use external graphics and JVM
profiling for real frame times, allocation/GC and baseline versions without instrumentation.
The normal production JAR contains only inactive hooks; recorder, report and benchmark panel are
test-source classes. No input automation or network requests are added.
