# Version history

## V1.19 — Shortest Path reminder

- Show a brief message below **Start guided run** when Shortest Path is not installed or
  is turned off, saying which one to fix.

## V1.18 — Guided runs for everything

- Guide every farm run: allotments and flowers, trees, hardwoods, hops, bushes, cacti,
  specialty patches, **Tree + Fruit Tree**, **Compost Run** and **All**.
- Check the quest, diary, Farming level and Sailing level each new location needs, and
  the number of spirit trees the character may plant.
- Finish a stop only when every patch of that type there is growing. Bushes and cacti
  finish once picked, spirit trees once checked, and compost bins once closed.
- Visit each location once on built-in routes. Custom routes keep their order.
- Leave out seeds and payments for bushes, cacti and trees that are already planted. Add
  diving equipment for seaweed and coral, a gardening trowel and saltpetre for grapevines,
  and each compost bin's supplies.
- Continue from the bank once it is closed after taking items, so a run that needs more
  than one inventory no longer leads back to it.

## V1.17 — Guided farm runs

- Add **Start guided run** to the side panel for **Herb Run** and **Fruit Tree &
  Calquat Run**. It uses the Shortest Path plugin to draw a path to each patch on the
  active route in turn, and moves on once the patch is planted. **Show path**,
  **Skip** and **Stop** control the run.
- Visit only patches the character can reach and plant, based on completed quests, the
  Elite Morytania Diary and Farming level. Locations turned off under **Patch locations**
  and patches that are still growing are skipped too. The panel lists what was
  skipped and why.
- Route through a bank first when seeds, saplings, gardener payments, tools, compost
  or chosen teleports for the run are still in the bank.
- Add a **Seed dibber needed** setting. Turn it off if you can plant by hand after
  barbarian training, and the dibber is left out of checklists, highlights, the bank
  filter and guided runs.

## V1.16.1 — Checklist progress

- Count harvest-ready herb patches toward the next planting on the active route.
- Reduce the remaining compost requirement when a supported patch is confirmed
  treated, before or after planting. Calculations follow the active route.

## V1.16 — Custom Route Manager

- Save named routes by character and farm run. Create, duplicate, rename, delete,
  preview or activate them from **Route & Teleports**.
- Keep route edits as drafts until **Save changes** and show the selected route's
  teleport requirements while editing.
- Keep the V1.15.2 route active on upgrade when present, and preserve its original
  save keys for rollback. Named routes use a separate versioned record.
- Preserve disabled stops and valid teleport choices in named routes. Deleting an
  active named route falls back to the previous saved route or the built-in default.

## V1.15.2 — Development benchmark suite

- Opt-in development launcher flag adds a collapsible benchmark beneath the checklist, with manual scenario presets, timed capture, recent patch-render history and live sampled metrics.
- Measure inclusive elapsed times at plugin entry points, cache hits/misses/invalidation, sampled FPS, process CPU and JVM heap; retain bounded recent samples for percentile analysis.
- Export local CSV/JSON and compare complete matching captures with advisory regression thresholds. Partial captures can be exported but not used for comparison.
- Keep recorder, report and dashboard in the test source set, with inactive hooks in the production JAR; no persistence changes, new dependencies or game input automation.
- V1.16 custom route manager remains separate.

## V1.15.1 — Advanced optimization candidate

- Reuse scene-space patch groups, tile footprints and exterior boundaries while the eligible geometry and crop recommendation are unchanged. Reproject each frame so the outline follows camera movement.
- Clear cached geometry on scene/profile reset; keep observed crop state, colors and countdowns live.
- Reuse bounded timer lookup results (including misses), invalidating them on timer mutations and profile changes. Skip irrelevant object observations when no timer or pending planting exists.
- Resolve the selected patch type once per anchor search and look up the planted contract at most once per eligible frame.
- Reduce countdown formatting, font metric and known-location allocation overhead.
- Add deterministic regression checks for lookup reuse, invalidation, bounds, key separation, footprint edges and countdown boundaries.
- Retain V1.15 interface, all existing persistence formats, and manual-only gameplay; V1.16 custom route management remains separate.

## V1.15 — Side-panel interface and efficiency candidate

- Replace the three-line flashing storage reminder with one compact, steady, storage-specific instruction.
- Add an expandable checklist near the top of the scrollable side panel, with live progress, supplies, teleports and compost groups; retain the independent on-screen overlay toggle.
- Make the fixed header more compact and reuse the same cached checklist presentation across both views.
- Update checklist rows and contract quantities without rebuilding patch cards on inventory-only changes; stop the panel refresh timer while hidden.
- Avoid repeated timer card border updates and unchanged text formatting, and allow cards to resize with content.
- Add headless Swing regression tests for collapsed and expanded layout, progress, large quantities and row reuse.

## V1.14 — Reliability candidate

- Validate persisted patch and compost records, preserving valid records and retaining damaged originals for recovery.
- Preserve malformed contract data before using the existing Time Tracking fallback; validate route keys and preserve malformed route values before editing.
- Require a fresh observed planting transition before starting a planted timer, rather than trusting a click.
- Reject invalid growth-stage messages, prevent old crop care from carrying into a newly inspected crop, and recognize observed regrowth.
- Keep the existing persisted record layout and route settings, with additive recovery keys only.
- Add regression tests for persistence, planting, growth-stage parsing and route data.

## V1.13 — Stability candidate

- Bind timer, compost, contract and route persistence to the character profile being edited; discard stale queued character actions.
- Keep character data across region loads and world hops, and reset transient state on logout and plugin restart.
- Restore already-visible patch objects and storage snapshots when enabled in-game; clean up bank controls and side-panel timers on disable.
- Expire interrupted patch actions; preserve previous timers on invalid inspection data.
- Coalesce panel refresh requests without losing changes that arrive during a rebuild.
- Preserve V1.12 performance caches and existing saved-data formats; add stability regression tests and a test-only CI workflow.

## V1.12 — Performance candidate

- Reuse generation-scoped crop, tool, remedy, compost, teleport, route and checklist results across overlays and bank filtering.
- Invalidate on relevant inventory, equipment, storage, farming level, profile, contract, route, timer and setting changes.
- Reuse sorted timer views and compost object lists when unchanged; skip empty ground overlay work.
- Ignore duplicate and unrelated item-container updates when requesting side-panel rebuilds.
- Preserve the existing profile keys, crop selection, timer persistence and manual game interactions.
- Add regression tests for cache reuse, invalidation and item matching.

## V1.11 — 2026-09-26

- Fixed stuttering and short freezes when **All** is selected in the Farm Run
  side panel.
- The panel now preserves its existing cards and updates countdowns, growth
  stages, status colors, and compost timers in place once per second.
- Full card reconstruction now happens only when the underlying patch,
  contract, compost-bin, inventory, route, or plugin-setting data changes.
- Hidden side panels no longer perform periodic visual refresh work.

## V1.10 — 2026-09-24

- Added a **Farm run** selector inside **Route & Teleports** containing every
  enabled crop-run option currently available in the side-panel dropdown.
- Switching runs inside the pop-out now loads that run's independent patch
  order, membership, and teleport selections without closing the editor.
- Keeps edits for every visited run as drafts and saves them together only when
  **Save route** is selected; **Cancel** still discards all changes.
- Each selected patch continues to offer only travel methods that reasonably
  serve its location, allowing players to choose the method they own and use.
- Groups allotment and flower patches at the same farming location into one
  route stop displaying only the location name. The shared teleport choice is
  applied to every underlying allotment and flower patch at that stop.
- Added **Reset selected run**, which restores the active run's default order,
  membership, and `None / no item needed` teleport choices when the editor is saved.
- Added regression coverage for run-selector availability, combined tree runs,
  and lossless grouped-stop expansion.

## V1.9 — 2026-09-24

- Fixed the RuneLite client appearing frozen when **Compost Run** was opened by
  making the compost target config enum accessible to RuneLite's config proxy.
- Removed the duplicate fill quantity from compost action text. Filling bins now
  show the amount once in `Status: FILLING x/x`, followed by a clean action such
  as `Add Watermelon`.
- Confirmed in-game on Sir_deadmeat that standard and big-bin capacities, state
  transitions, timers, persistence, settings synchronization, scene highlights,
  movable checklist, bank-side checklist, and bank filter all work correctly.

## V1.8 — 2026-09-24

- Added a dedicated **Compost Run** to the Farm Run dropdown for Falador,
  Morytania, Catherby, Ardougne, Kourend, the Farming Guild, Civitas illa
  Fortis, and Prifddinas.
- Added character-specific compost-bin state tracking using RuneLite's current
  standard and big-bin farming varbits. Cards show contents, fill amount,
  processing countdown, readiness, and the next useful action.
- Added clean whole-bin scene outlines: gray when empty or unknown, orange while
  filling, white while processing, and green when ready or being collected.
- Added configurable compost targets, individual bin locations, ground
  highlights, and supply/bucket checklist controls under **Compost bins**.
- Added compost-run supplies to the movable checklist, bank-side checklist,
  bank filter, and item highlights. Compost potion bottles count their actual
  doses, and an owned bottomless compost bucket replaces ordinary buckets.
- Based the state ranges and regional transmit varbits on RuneLite's open-source
  Time Tracking farming implementation, with regression tests for standard and
  Farming Guild big compost-bin states.

## V1.7 — 2026-09-18

- Fixed the Civitas illa Fortis patch changing from `READY` to `DEAD` when
  harvesting began. A temporary `Clear` action during a confirmed harvest now
  remains a live harvest transition.
- Explicit dead and diseased states still take priority, and completed timers
  are removed only after the patch object becomes genuinely empty.
- Refreshes the pending harvest state on every harvest or pick action so
  multi-pick crops continue to be evaluated from their latest object state.

## V1.6 — 2026-09-18

- Audited every protection payment used by the plugin against the current Old
  School RuneScape Wiki, including allotments, hops, bushes, trees, fruit trees,
  hardwoods, special patches, cacti, seaweed, and coral. All 51 existing payment
  item IDs and quantities were correct.
- Updated payment labels to use exact in-game item names where the checklist had
  used informal plurals, such as `Coconut`, `Watermelon`, and `Ground tooth`.
- Added an exhaustive regression test for every payable crop in the catalog and
  for crops that correctly have no gardener protection payment. Grape-vine
  saltpetre remains a planting requirement, not a protection payment.

## V1.5 — 2026-09-18

- Added **New custom route**, **Add patches**, and **Remove selected** controls
  to **Route & Teleports**. Players can build a route from enabled patches in the
  selected run, then arrange them by dragging or with the move buttons.
- Limited each patch's teleport dropdown to travel choices that reasonably serve
  that patch's area. `None / no item needed` remains available everywhere.
- Invalid older teleport selections safely fall back to no required item, while
  disabled route stops retain their saved position and membership.

## V1.4 — 2026-09-18

- Fixed living, harvestable cactus and potato cactus patches being marked dead
  when their object actions include both a harvest option and `Clear`.
- Explicitly dead plants and non-harvestable plants whose only applicable patch
  action is `Clear` continue to use the red `DEAD` state.

## V1.3 — 2026-09-17

- Corrected all five hardwood growth timers to match RuneLite's 640-minute
  growth cycles: teak 4,480 minutes; mahogany, camphor, and ironwood 5,120;
  rosewood 5,760. Inspected stage estimates now use the same cycle length.
- Added checks for planted and inspected stage calculations for every hardwood.
- Existing saved hardwood timers using the old estimates are corrected when that
  character's timers load; unrelated timer values are left intact.
- These are maximum estimates until a character's growth-tick offset is known;
  RuneLite Time Tracking can predict a more precise completion time.

## V1.2 — 2026-09-17

- Sidebar patch and contract cards now grow to fit wrapped text instead of relying
  on fixed heights, including long names, payment details, timers, and teleports.
- Compact header buttons fit the RuneLite sidebar; the route editor adapts its
  scroll area to the available screen and wraps long stop names.
- Local visual polish pending in-game confirmation.

## V1.1 — 2026-09-17

- Added a Route & Teleports editor with drag ordering, up/down controls, default
  order, Save, and Cancel; preferences belong to each character and run selection.
- Custom routes follow enabled patches and locations, with matching panel and
  ground-label patch numbers. Disabled stops retain saved choices.
- Added teleport checklist sections, equipped-item detection, and bank filter/highlight
  support for chosen supplies. Reusable items are deduplicated and tablets count per visit.
- Local update; in-game verification and publication are pending.

## V1.0 — 2026-09-17

Established the current local plugin as the V1.0 baseline, including the existing
Morytania patch-matching fix, performance optimizations, and harvest-status changes.
These local changes still require in-game confirmation and publication.

Teleport checklist and custom route ordering are preview concepts and are not
included in V1.0. The next update will be V1.1, followed by V1.2, V1.3, and so on.
