# Stats-reaching rename fixes in the 26.4 jar, data versions 4441 to 5136

A one-time listing for Masthead 1.1.0 (design J0, lane C). Report only: nothing reads this file.

**Why.** FixProbe only asks the fixer about ids a committed fixture or control file holds (1.21.8 and 1.21.11 ids, and the
controls). This listing covers the rest: an id added after 1.21.8 and renamed before 26.4 final, which no fixture holds.

**How it was made.** `javap -c -p -constants net.minecraft.util.datafix.DataFixers` on the final 26.4 server jar
(`versions/26.4/server-26.4.jar` inside server.jar sha256 `1b7108022d738aa558ae4834cc361f9fc0082f63b9d4962f21b191866e62465d`,
the jar the 26.4 fixture records). Every `DataFixerBuilder.addFixer` call (430 in all) was read with the schema version
it is added under, the fix class it builds and the strings it passes. Each fix class in the range was checked with `javap`
for its superclass. A fix reaches stats keys when it is `ItemRenameFix` or `LegacyBlockRenameFix` (items and blocks),
`StatsRenameFix` (custom stats) or a subclass of `SimplestEntityRenameFix` (entity types), as the 1.1.0 stats research
found by running old stats files through the game's loader. That research listed the same fixes from a decompiled 26.4
release candidate; this listing reads the final jar's bytecode with the JDK's own tool, and finds the same 52 item,
block and custom-stat rename fixes at the same data versions.

## The stats-reaching fixes

| Data version | Fix | Renames |
|---|---|---|
| 4541 | `LegacyBlockRenameFix` "Rename chain to iron_chain" | chain → iron_chain |
| 4541 | `ItemRenameFix` "Rename chain to iron_chain" | chain → iron_chain |
| 5012 | `ItemRenameFix` "Rename explorer map items" | ocean_explorer_map → ocean_monument_map, swamp_explorer_map → swamp_hut_map, trial_explorer_map → buried_trial_chambers_map, woodland_explorer_map → woodland_mansion_map, jungle_explorer_map → jungle_pyramid_map |

No `StatsRenameFix` and no `SimplestEntityRenameFix` subclass is added in the range.

- **4541** is on stat-renames.txt already: the probe found chain → iron_chain in mined and every item category.
- **5012**: the five old ids were made by `ExplorerMapItemFix` at 5008 and existed only in 26.3 snapshots; no release
  (1.21.8, 1.21.11 or 26.4) has them, so no fixture or control holds them and stat-renames.txt does not list them. A world
  played on a 26.3 snapshot with one of those maps in a stat gets one quiet used or picked_up day after the update.
- **Past 5135:** the last schema with a fix is 5125, so nothing lands past 5135. The 26.4 release candidate (5135) and the
  final (5136) have the same stats fixes, and no fix renames an id added in 1.21.9 to 26.3 after 5135.

## The other fixes in the range (none touch stats keys)

AddNewChoices (new entities and block entities: copper golem, shelf, mannequin, nautilus, parched, camel husk, sulfur cube,
potent sulfur, poplar boats, cushion, frostbite), CopperGolemWeatherStateFix, ChunkDeleteLightFix, LegacyWorldBorderFix,
WorldSpawnDataFix, PlayerRespawnDataFix, TridentAnimationFix, DebugProfileOverlayReferenceFix, OptionsGraphicsModeSplitFix,
OptionsSetGraphicsPresetToCustomFix, WorldBorderWarningTimeFix, GameRuleRegistryFix, OptionsMusicToastFix,
DebugProfileLookingAtSplitFix, VillagerSetVillagerDataFinalized, ZombieVillagerSetVillagerDataFinalized, DayTimeToClockFix,
NamespacedTypeRenameFix and AdvancementsRenameFix (stonecutter recipes), LevelDatDifficultyFix,
LevelDatToSavedDataPreparationFix, RemoveBlockEntityTagFix, RenameNameplateToNameTagFix (an attribute),
PotDecorationsComponentUnflatteningFix, PotDecorationsBlockEntityUnflatteningFix, DebugProfileRenameEntryFix, SignsOpFlagFix,
BlockStateFieldNamesFix, SwingAnimationComponentSplitFix, ExplorerMapItemFix (item stacks only), RemoveDataComponentFix,
BlendingDataNoValueHeightFix, MergeTerrainChunkStatusFix, RemoveBlockTransformerComponentFix, UnfilledBuriedTreasureMapFix,
MoveNoiseBiomesFix, OptionsForceDefaultGraphicsApiFix, OptionsRenameFieldFix, BlendingDataFix, WriteAndReadFix,
FluidRenameFix (fluids, not stats keys), DefaultComponentSoundRemainderFix.
