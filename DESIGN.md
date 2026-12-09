# Masthead: design

A Paper plugin that writes a daily AI newspaper about a Minecraft server: who played, deaths, PvP, awards, a Police Blotter of
players messing with each other's stuff, a player mailroom, player stat cards, and a roast column about the server owner.
It publishes to a web page (with a QR code), to an in-game written book, and to the join message.

Player-submitted tips are news leads for the editor. Checked anonymous tips run in Letters to the Editor, not the
automatic Police Blotter. The stored `kind: tip` format and existing mailroom isolation/validation rules stay unchanged.

Reference implementation: the Java code ports an earlier Python version of the pipeline and its companion plugin.
PORT ITS BEHAVIOUR, don't reinvent. The current Java pipeline allows up to two rewrites and
validated section/sentence salvage before the plain fallback. Never copy real IP addresses, chat or player data into test
fixtures or logs.

## Targets
- Java 21 bytecode (`--release 21`), compiled against `paper-api 1.21.8`, targeting 1.21.8+ and 26.x.
  Runtime-tested on Paper 1.21.8 and 1.21.11 (Java 21), on Paper and Purpur 26.3 and on Paper 26.4 build 57 (Java 25); see the README table. `plugin.yml api-version: '1.21.8'`
  is the loading minimum. Paper introduced dialogs in 1.21.7; its guide is fully accurate for 1.21.8
  (https://docs.papermc.io/paper/dev/dialogs/). The host JVM must meet Paper's own requirements.
- No shaded deps. Gson + Adventure come with Paper. The Anthropic Java SDK is declared in `plugin.yml libraries:` (Paper downloads it
  from Maven Central at startup) and is only touched by `writer/AnthropicWriter.java`.
- Build: `build.sh` (javac + jar; no Maven/Gradle needed). Compile classpath = `lib/compile/*.jar` (paper-api 1.21.8 + its deps,
  anthropic-java + deps). `tools/fetch-libs.sh` downloads them (checksummed) from Maven Central / repo.papermc.io.
  `./build.sh test` also compiles and link-checks the plugin against the newest server's Paper API and Adventure
  (`lib/link/*.jar`, never shipped), so a method a newer Paper removed fails the build, not a server.

## Packages (`src/main/java/io/github/eastmadc/masthead/…`)
| package | what |
|---|---|
| `Masthead.java` (root) | JavaPlugin: lifecycle, config load, scheduler, commands, wiring |
| `config/` | `Settings` record tree parsed from config.yml (+ validation, defaults) |
| `game/` | join message, `/news` (qr, paper book), `/awards`, `/stats`, QR map, `Mailroom` (dialog, /letter) |
| `collect/` | in-game recorders: `Recorder` (deaths, advancements, joins → events/DATE.jsonl; health), `DeathText` (name tags and renamed items out of death messages), `Blotter`, `StatsSnapshot` (copy stats files at edition time, all-or-nothing) |
| `facts/` | **port of Python collect()**: reads snapshots/events/blotter/readership → `Facts` JSON (same keys as Python) |
| `edition/` | **port of Python check/render/desk-validate**: `StylePrompt`, `FactCheck`, `WordGate`, `HtmlClean`, `MailDesk`, `Splice`, `Pages` (index/players/owner html), `GameEdition` (book/join json), `Fallback` |
| `construction/` | construction news: `Collector` (block changes), `Fold` (builds, kinds, damage, the Building check), `Projector` (what may print, alerts, the Town Survey register), `KindDesk` (the build-kinds AI call), `BuildCommands` (`/news build`) |
| `writer/` | `Writer` interface + `AnthropicWriter` (SDK), `OpenAiCompatibleWriter` (Java's own HTTP client), `CommandWriter` (stdin→stdout process, e.g. `claude -p`), `ExchangeWriter` (request/response files for a host helper), `NoWriter`; `Spend` (the paid-AI ledger) |
| `web/` | `WebServer` (JDK HttpServer, static files, safe paths, access log for readership) or folder mode |
| `notify/` (Settings.alerts) | owner push: ntfy URL / Discord webhook (optional); `Concerns`: the worried-letter path |
| `qr/` | vendored Nayuki QR Code generator (MIT, with license header) + `QrMap` rendering |
| `pipeline/` | `EditionJob`: the daily run, in the original pipeline's order; `Attempts` (retries), `State` (state.yml), `Housekeeping` (private modes, retention, a one-time clean-up of older files) |

Each package compiles standalone against `lib/compile/*` + Gson; cross-package calls only through the interfaces below.

## Data folder layout (`plugins/Masthead/`)
```
config.yml
stats/DATE/<uuid>.json, usercache.json   # snapshot copied at each edition time (Python: state/stats/DATE)
events/DATE.jsonl                        # {"t":epoch,"k":"join|death|adv","p":name,...}; newer death lines carry "v":2
                                         # 1.1.0 adds "dk" (the death message's key), "self"/"hunted" on deaths, "id" on advancements
blotter/DATE.jsonl                       # unchanged format from the original Blotter
mailroom/DATE.jsonl                      # the original Mailroom format, plus "wb":true on a worried letter
health/DATE.jsonl                        # {"t":epoch,"tps":19.98,"on":2}
data/DATE.json                           # Facts (Python keys), on disk without mailbag_candidates and circulation.who
editions/DATE.html                       # sanitized fragment with eyebrow label (as Python)
web/index.html players.html owner.html   # published pages (or written to web.folder)
today.json                               # game edition (same shape as Python game.json)
desk/DATE.json  mailbag-done.txt  mailbag-printed.jsonl  mailbag-carry.txt  # mailroom bookkeeping
mailbag.json                             # last desk result; concern entries are id + name only
concern/<DATE>-<hex>.json                # helper-pushes-concerns only: one worried letter each, [{"id","name","note","text"}]
concern-outbox/  concern-sent.txt        # worried-letter alerts waiting / already sent (ids and names, 10 days)
preview/                                 # everything /masthead preview writes (index.html, editions/, desk/, stats/)
ai/requests/ ai/responses/               # exchange-mode files: <date>-t<seconds>-<16 hex>.txt
notified.txt                             # mailroom "your letter ran" memory
construction/                            # construction news: raw/, sites.json, players.json (register), out/DATE.json, alerts/DATE.json (owner only)
data/spend.json  state.yml               # paid-AI ledger; day done, tries, hidden-player UUIDs, game notes already sent
```

## Interfaces
```java
// facts/
public final class FactsBuilder {                 // pure: no Bukkit calls; works on files only (testable outside a server)
  public FactsBuilder(Path dataFolder, Settings settings);
  public JsonObject build(LocalDate date, LocalTime editionTime) throws IOException;  // writes data/DATE.json too
}
// edition/
public final class StylePrompt { public static String build(Settings s); }               // Python style(cfg), generalized by Settings
public final class FactCheck { public static List<String> problems(JsonObject facts, String draftHtml, LocalDate date); } // numbers + banned phrases
public final class WordGate  { public static List<String> bad(String text, Collection<String> names, boolean mail, String language); }
public final class HtmlClean { public static String clean(String html); public static String cleanReply(String html); }
public final class MailDesk  { public static String prompt(Settings s, JsonObject facts);   // null if no candidates
                               public static Result validate(JsonObject data, String deskRaw, boolean usedAi, Settings s, LocalDate date); }
public final class Splice    { public static String apply(Settings s, String frag, List<String> letters, List<String> tips, String plug); }
public final class Render    { public static Rendered render(Settings s, JsonObject data, LocalDate date, String draft, String deskRaw, Inputs in, LocalDate updated); }
// writer/
public interface Writer extends AutoCloseable { String name(); String write(String system, String user, Duration timeout) throws Exception; } // system = cached style text, user = facts; throws on failure (RefusalException carries the category)
```

## Generalization (Settings)
- `paper.name`, `paper.server-name`, `paper.tagline`, `paper.theme` (the running joke, one sentence),
  `paper.awards.good`, `paper.awards.bad`, `paper.readers` (who reads it).
- `tone.audience` all-ages|teens|adults (caps the next three; the cap lives in the `Settings.Tone` constructor), `tone.voice`
  newsroom|group-chat|sportscast|classic, `tone.spice` mild|medium|spicy|savage, `tone.language` clean|pg13|strong, `tone.slang`
  off|light|heavy, `tone.length` short|normal|long, `tone.bits` list, `tone.lexicon.add/remove` (the shipped list is
  `lexicon.yml`; `edition/Lexicon` gates each word on the day's facts). Public defaults: all-ages, medium, clean, light.
  The floor (`WordGate.FLOOR*`) and the claim-word gate run on every draft through FactCheck.
- `owner.name` (optional; empty → no owner desk), `owner.desk-title`, `owner.lore` list, `owner.hours-ok`, `owner.pronoun`.
- `privacy.hide-players` (never named), `privacy.never-mention` (extra topics), hard lines fixed in code.
- `schedule.time` (05:30), `schedule.zone` (server default), `writer.mode` anthropic|openai-compatible|command|exchange|none,
  `writer.anthropic.*` (model `claude-opus-5-5`, effort, batch, api-key-file / env `ANTHROPIC_API_KEY` / api-key),
  `writer.openai-compatible.*` (base-url, model, key, prices, extra-body), `writer.monthly-budget-usd`, `writer.command` (list), `writer.timeout-seconds`.
- `web.mode` builtin|folder|off, `web.port`, `web.bind`, `web.folder`, `web.public-url` (used in links and the QR code).
- `features.mailroom`, `features.blotter`, `features.readership`, `alerts.ntfy-url`, `alerts.discord-webhook`.
- The animal column is optional: `tone.bits: animal-watch` follows `paper.watch-animal`.

## Hard rules carried from the Python version (do not weaken)
Fact-constrained writing; the fact check (3+ digit numeric values, selected claims and banned phrases) → up to two rewrites
→ revalidated section/sentence salvage → plain fallback. Numeric membership is not complete semantic or attribution verification.
Whole-edition word gate; HTML allow-list;
mailroom isolation (main writer never sees letters or reader names; editor desk is a separate call; Python-side checks: quote is whole or
a word-boundary prefix + "…", tips name no player except a sender's own build credit (names only in one credit list, every one nameable by construction news; besides the names only credit words, a date and the sender's own build name; no harm word), numbers in data, word gate; concern letters never printed, owner pushed by name only);
player text only ever via Component.text; no IPs/chat/times of day in the paper; readership names only in the owner push.

## Safety fixes (kept in every later version)
- **Preview** writes only under `preview/` (one `Outputs` object tells `EditionJob` and `Render` where things go).
- **A day is done only when its paper is published.** Tries are noted in state.yml (`edition-attempt-*`); 3 tries
  about 10 minutes apart, then the plain edition, then a "today's paper failed" note to the owner. Any error from the
  AI library (also `LinkageError`) means the plain edition, not no paper.
- **Player-typed text stays out of the facts**: name tags and renamed items become the type; the fact check's list of
  allowed numbers ignores death lines; the plain edition goes through the word filter.
- **Worried letters** are marked when stored and reported at once (name + fixed sentence; Discord: no name), whether or
  not the desk or the paper runs. Failed pushes wait in `concern-outbox/`. No alert channel = no mailroom.
- **Retention and modes**: no letters or reader names on disk in `data/`; `data/` and `stats/` pruned after
  `privacy.retention-days`; files 600 and folders 700, never `editions/` or the web output.
- **Release hygiene**: `mailtest` and `blottertest` are gone; plugin.yml has no fixed aliases (`commands:` in config.yml).
- File formats stay readable by older builds (state.yml keys, last-edition.json shape, mailroom lines), so going back works.

## New game content and Minecraft updates
What Masthead does when Minecraft (or a datapack) adds mobs, blocks, items, stats, advancements or death messages. The
reviewed lists ship inside the jar, in `src/main/resources/`: `custom-stats.txt`, `stat-renames.txt`,
`known-blocks.txt`, `known-deaths.txt` and `tested-up-to.txt`. Each reviewed answer there (a held stat, a ground or
built block, a goofy death) carries its reason. There are no owner overrides: a person reads each new line when
Masthead adopts a Minecraft version.

**Stats**
- Masthead reads every mob, block and item id in the players' stats files. New mobs, blocks and items count from the
  first day, as ordinary kills and blocks. Nothing marks them as new: the writer may say "first time" only when the data
  says so.
- Items picked up and dropped are not read (that is just moving items around). A stat type Minecraft adds later is not
  printed, and `/masthead status` names it.
- The game's own counters (`custom-stats.txt`): a new distance prints at once, such as a ride on a new mount. Any other
  new counter waits until a Masthead update has reviewed it, and status names it. Never printed: time counters (play
  time reaches the paper only as minutes played), sleeping and bed counters, logouts (`leave_game`) and items thrown
  out (`drop`).
- Each player's day shows at most 5 of the other counters: the ones they did most of today, compared with all their
  time on the server. A player's first day shows none.
- Biomes, effects and enchantments have no game stats, so the paper does not track them (datapack ones too).
- Eggs thrown counts every egg the game tags as an egg (white, blue and brown). A new egg on a newer Minecraft counts
  in items used, but not in eggs thrown until Masthead is updated.

**Renamed stats**
- When Minecraft renames a stat, the numbers carry over if the rename is in `stat-renames.txt`, which comes from the
  game's own update code (for example chain to iron chain in Minecraft 1.21.9).
- A rename Masthead does not know costs that player one quiet day in that part of their stats: the day's numbers are
  left out, never wrong or negative. A restore from a backup can do the same.
- On that day an award reason for a stat is skipped for everyone when that number was left out for anyone, and server
  totals leave out those parts: a small undercount on a rare day, never a gain.
- On a Minecraft version newer than Masthead, a renamed stat the paper names (an ore, eggs, jumps) can read 0 until
  Masthead is updated; play time keeps counting from the game's other play-time clock. A renamed counter shows in
  status; a renamed ore or egg shows nothing until then. Minecraft last renamed a stat the paper names in 1.17.
- A forced custom stat value (Paper's `stats.forced-custom-stat-values`) never changes after it is set. The day each
  player first meets it shows a quiet day for their counters or a one-day jump in that number, and from then on that
  number stops counting.

**Friendly kills (the most-chaotic-play award, Fumble of the Day by default)**
- Killing a friendly mob (a villager, a pet, a golem) scores toward the most-chaotic-play award. A new mob scores only
  once a Masthead update has given it a weight; until then its kills are ordinary kills.
- 1.1.0's answers for the mobs added since 1.21.8, and the happy ghast (1.0.3 gave it no weight): copper golem 10 (a
  fragile helper, like a snow golem) and happy ghast 15 (a mount players raise, like a horse). No weight: the nautilus
  (hunted for its shell, which a conduit needs; killing a tamed one is already a Police Blotter line), the sulfur cube
  (its hot and explosive kinds hurt on contact, so a kill can be self-defence), and the hostile frostbite, parched,
  camel husk and zombie nautilus.

**Building news**
- With an AI writer, a farm of a new zombie- or skeleton-type mob (Frostbite, Parched) is recognised as a mob farm
  instead of a house or another build; the paper calls it a zombie or skeleton farm only with
  `construction.detail: full`. At each start Masthead asks the server which mobs the game groups as zombies, skeletons
  and raiders, and the build-kinds call names those mobs. If that read fails, status names "recognising new mob farms"
  and Masthead uses its built-in mob lists. Without an AI writer, such a farm gets one of the kinds Masthead works out
  by itself, and none of those is a zombie or skeleton farm.
- With an AI writer, 1.1.0 asks once more about every saved build kind, at most 30 builds per paper, so the kind printed
  for an older build can change.
- Blocks Masthead does not know count when placed, but breaking them is never reported as damage to a build. Status
  lists them.
- Each block added since 1.21.8 that the world generates, or that no recipe makes, was read by a person
  (`known-blocks.txt`). Breaking a natural one never counts as damage to a build: brittle ice, ice crystal, sulfur,
  cinnabar and potent sulfur by their lines, and icicles, sulfur spikes and the new plants through the game's own block
  groups. 24 builder's blocks count as built: the copper oxidation stages, the copper golem statues, two poplar wall
  signs, two potted plants and chiseled soulshale. A block that the world places from code, not from its data files,
  and that also has a recipe is found only by the person reading the update report.
- Building news never names 26.x's new block families, because each hints at a place: calcite (stony peaks or geodes),
  packed ice bricks and chiseled packed ice (ice biomes), snow bricks (snowy biomes), chiseled soulshale (ancient city
  loot only, the deep dark), and sulfur and cinnabar with their polished, chiseled and brick forms (sulfur caves).
- A trade-off: with construction news on, a private builder's first craft or first mining of a block that hints at a
  place (snow bricks crafted, calcite mined) can be among their top crafted or mined items, up to 5 each. The crafted
  list carries such hints on every server already, the mined list gives no position, and the private-builder promise
  is about where blocks are placed.
- Block and mob groups are read once per start, so a datapack that changes block or mob tags reaches building news
  after a restart. If the block groups look wrong (a datapack replaced one Masthead relies on), building news stops,
  status says why, and it starts again by itself at a restart once that is fixed. The rest of the paper keeps going.

**Goofy deaths**
- A death can be goofy only when its type is marked goofy in `known-deaths.txt`, the game's death message names nobody,
  no player hit the victim just before, and no mob was after them when they died. So a kid who falls into lava near a
  mob farm whose mobs are after them is not roasted. Known limit: on Minecraft 1.21.8 a hoglin that is after a player
  does not count (the game does not report its target there), so that death can still be roasted; on 26.4 it counts.
- 1.1.0 keeps 19 of 1.0.3's goofy death types, each with its 1.0.3 label: falls (and falls off ladders, vines and
  scaffolding), lava, drowning, cactus, berry bushes, walking into fire, suffocating in a wall, explosions, anvils,
  falling blocks, the "floor was lava" magma death and flying into a wall. Another player can set up any of them as a
  trap; each line says how. Never goofy now: burning to death, freezing, falling out of the world, starving, being
  crammed, and being finished off after a fall ("fell too far and was finished by ...").
- A death type Masthead has not reviewed is never goofy; status lists it.
- On a Minecraft version newer than Masthead, no death is goofy until you update, and status says so. A hotfix such
  as 26.4.1 is not newer.
- Death messages written by another plugin are never goofy, and status says so.
- A datapack damage type that reuses a vanilla death message (a quicksand that uses the "suffocated in a wall" message)
  is scored like the vanilla one.

**Advancements**
- Advancements that show in chat are listed in Achievements and score toward the best-play award: a datapack's own
  advancement 10, whatever its title or type; one with a price in Masthead's list that price (What Goes Around Comes
  Around, new in 26.x: 40); any other vanilla one by type: challenge 50, goal 30, task 10. A datapack advancement
  placed under `minecraft:` scores like a vanilla one. Lines recorded by 1.0.3 carry no advancement id: they score
  their price from Masthead's list, or 10.
- If Minecraft renames a priced advancement, the next Masthead lists the new title; a server still on the older
  Minecraft then scores it by type.
- Ties: when two reasons score the same, the one added first wins: construction news, then advancements in the order
  they were earned, then PvP, then stats.

**Telling the owner**
- `/masthead status` always shows a "Game content:" line: what Masthead held back on this server and why, or "nothing
  held back." Until the first paper or preview after a start, it says the rest is checked at the next paper.
- It can say: a stat type or counter not known, distances printed as distances, no player stats files while players
  joined (or files it could not match to names, or files in a layout it cannot read), building news stopped, blocks
  not known, death types not known, goofy deaths paused, death messages from another plugin, and a part of Masthead
  that does not work on this server version.
- Each new note is also sent once with the paper-is-out alert (ntfy or Discord) and shown in the console line when the
  paper is published. On a Minecraft version newer than this Masthead, one line after the notes says so.

**Adding a Minecraft version** (for maintainers)
1. Run `tools/content.sh <version> <server.jar> <paper-api classpath>`. It reads the game's own data (no server boot)
   and adds new ids to the lists. Read its report, and the "kept for older servers" lines in the `./build.sh test` logs
   under `build/`.
2. Clear every `?` line; the build fails until you do.
   - A new counter: does it say anything about real-world time, logins, sleep or beds, where someone built, or anything
     the paper never says? Is it a gauge? Then `hold` with a reason. Write a unit only where the game's differs from the
     name rule.
   - A new block: if it occurs in nature, `ground` with a reason (or a tag rule); otherwise `built` with a reason. Then,
     for every new block in the report: does it grow or generate in the world?
   - A new death type: `goofy` only when the player does it to themselves, with nobody else, no mob and nothing about
     the body, with a label and how another player could still cause it. At every version, check every goofy mark: can
     anything new cause it with nobody named? Then write `marks-checked <version>`.
3. In the code: name a new block family only if it says nothing about a place (`Families`); give a new advancement a
   price above its type only if it is a real feat; give a new mob a friendly-kill weight only if it is a pet, helper,
   mount or friendly mob that is not killed for a drop players need; add a new egg to `Stats.EGGS`.
4. Keep the oldest and the newest fixture, and delete the one in between.
5. Bump the newest server's Paper API and the Adventure jars it ships, together, in `tools/fetch-libs.sh` and
   `tools/LIBS.md`, run `tools/fetch-libs.sh --pin` (it removes the old jars), then `./build.sh test`, and read the
   deprecation list it prints. Copy the class renames in the new Paper server's `Commodore` class into
   `LinkCheck.REWRITTEN`: Paper makes them in the plugin at load, so the check cannot see them in the API jar.
   26.4's answer: the two vanish reads (`MetadataValue`) stay, as nothing replaces them and a removal fails safe. In
   Listener classes (Recorder, Blotter, InGame), no method uses an Adventure component subtype or anything marked for
   removal in its signature: Paper drops every handler of a class when one such type is missing.
6. Boot every README row with `tools/boot-check.sh`; a row whose boot fails comes off the README.
- A change to the wording of the build-kinds lines raises `Kinds.LIST`, so every saved answer is asked once more. A new
  mob that reaches those lines through the game's groups needs no change: a farm of it is asked fresh.
- A hotfix (26.4.1) needs none of this.
- Raising the oldest supported version: move plugin.yml `api-version`, the compile paper-api and `--release` together,
  and run content.sh on the newest version again; `./build.sh test` then names the ids no supported version has.

## Product name
**Masthead** — listing title "Masthead – the AI newspaper for your server". Admin command /masthead. plugin.yml description
must say "AI newspaper" (shown by /version Masthead). Player commands must be configurable (/news, /letter, /stats collide
with other plugins).
