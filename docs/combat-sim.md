# Combat Simulator

A standalone, seeded 1v1 simulator that re-runs the plugin's damage pipeline (see [damage-calculations.md](damage-calculations.md)) outside a server. It answers "how does setup A do against setup B" and searches for setups that hold up against a field. It never touches the plugin's runtime, config or world, and it is not part of the shipped jar.

Model version string: `combat-sim-v1 (melee, bow)`.

## 1. Build integration

- Sources live in separate Gradle source sets: `sim` in `paper/src/sim/java` (package `dev.sypherxn.customenchantments.sim`) and `probes` in `paper/src/probes/java` for long-running analysis probes. `sim` reads the plugin's `main` output one way: `sim` sees `main`, `main` never sees `sim` (`paper/build.gradle.kts`).
- The jar and `shadowJar` are built from `main` only. Tests see the sim through `testImplementation(sim.output)`; the sim tests are in `paper/src/test/java/dev/sypherxn/customenchantments/sim`. Probes see `main` and `sim` through the `probes` source set and run with `:paper:probe`, outside `:paper:test`.
- `:paper:simulate` is a `JavaExec` task with `workingDir` = repository root, so example paths are written `paper/sim-examples/...`.
- Tuning is read from the real plugin resources (`Enchantments.yml`, `config.yml`, `strength.yml`, `sets.yml` in `paper/src/main/resources`), so the sim follows config changes.
- Jar exclusion is verified by hand, not by a test. After a build, inspect the versioned artifact (for example `paper-2.8.1.jar`; the local `paper.jar` may be stale):

```powershell
jar tf (Get-ChildItem paper/build/libs/paper-*.jar | Sort-Object LastWriteTime | Select-Object -Last 1).FullName | Select-String "customenchantments/sim/|sim-examples"
# prints nothing
```

## 2. Commands

Run from the repository root. Quote the whole `--args` value.

```powershell
.\gradlew.bat :paper:simulate -q --args="matchup --a paper/sim-examples/sword-phantom.yml --b paper/sim-examples/axe-yeti.yml --trials 200 --seed 1"
```

### `matchup`

`matchup --a <setup.yml> --b <setup.yml> --trials <N> --seed <S>` plus optional policy flags:

| Flag | Meaning |
| --- | --- |
| `--stance STANDING\|CROUCHING` | Shared stance for both fighters (default `CROUCHING`, so `Crouch` is active). |
| `--time-limit <ticks>` | Duel cap in ticks (default 1200). |
| `--max-combo <1-4>` | Most consecutive attack windows one side may win (default 4). `1` strictly alternates. |
| `--durability on\|off` | Enable armor wear and breakage (default `on`). |
| `--armor-impact-rank <0-20>` | mcMMO Axes Armor Impact rank (default 20; 0 disables Impact only). |
| `--armor-impact-chance <0-100>` | Armor Impact chance per worn piece per landed axe hit, in percent (default 25). |
| `--threads <n>` | Worker threads for the trials (default: available processors; 1..256). Speed only: results and output are identical for every value. |
| `--ce-slot-cap <n>` | Custom enchant slots **per item**, not per fighter. Defaults to the Slot Crystal ceiling (12 shipped) for `matchup`. |
| `--bow-range <blocks>` | Distance to the target (default 10). |
| `--bow-interval-ticks <ticks>` | Bow release cycle (default 25). |
| `--bow-full-draw-ticks <ticks>` | Time to full draw (default 20). |
| `--bow-hold-ticks <ticks>` | Extra hold after the draw (default 5). |
| `--bow-aim UNIFORM\|HEAD\|BODY` | Where arrows land on the target (default `UNIFORM`). |
| `--bow-main-hit ALWAYS_HIT\|MISS` | Whether the main arrow is allowed to hit (default `ALWAYS_HIT`). |

If `--bow-full-draw-ticks` or `--bow-hold-ticks` is given without `--bow-interval-ticks`, the interval becomes draw + hold. Flags override values from the setup files; two setup files that disagree on a `policy` key are an error.

Verified runs (output trimmed to the result lines):

```text
matchup --a paper/sim-examples/sword-phantom.yml --b paper/sim-examples/axe-yeti.yml --trials 200 --seed 1
  Wins A: 40, Wins B: 158, Draws: 2
  Rates: pWinA=0.200000 pWinB=0.790000 pDraw=0.010000 scoreA=0.205000 scoreB=0.795000

... --stance STANDING              (same pair; Crouch is inactive)
  Wins A: 64, Wins B: 135, Draws: 1

... --max-combo 1                  (same pair; default CROUCHING, the two sides strictly alternate)
  Wins A: 65, Wins B: 132, Draws: 3

matchup --a paper/sim-examples/bow-sniper.yml --b paper/sim-examples/bow-tank.yml --trials 200 --seed 1 --bow-aim HEAD
  Wins A: 194, Wins B: 6, Draws: 0
```

The output also prints the effective policy, which conditional effects are inactive, `Model:` and `Roster:`.

`Draw split` distinguishes timeouts from double KOs. Each `Closeness` line reports that fighter's mean/min/max over the relevant trials:

- `minOpponentHp`: the lowest actual HP divided by the opponent's **current** max HP at any point in the duel, excluding absorption. A successful save does not count as reaching 0 HP. Lower means closer to a kill.
- `damageDealt`: total actual opponent HP and absorption spent on damage, including damage over time and retaliation, after mitigation and excluding overkill. Healing does not subtract from this total.
- `timeoutHp`: the fighter's **own** final HP fraction, only for timeouts.
- `killTicks`: elapsed ticks to the opponent's death, only for kills (both sides count in a double KO). The first action is at tick 0; 20 ticks = 1 second.

`n/a` means there were no trials of the required outcome. Metrics do not change outcomes, draws, or scores.

### `search`

`search --field <field.yml> --budget <N> --trials <N> --seed <S> --out <best.yml>` plus `--strategy random|hill-climb|both` (default `both`), `--start <setup.yml>`, `--ce-slot-cap <n>` and `--threads <n>` (default: available processors; speed only, never changes the result). Standalone search defaults to the Slot Crystal ceiling, like `matchup`; the cap is a maximum, not a minimum. `--ce-slot-cap 9` rejects over-cap field and start setups rather than editing them.

- `random`: `budget` random setups (a random walk over legal one-step mutations), each scored against the whole field.
- `hill-climb`: starts from `--start` (or, without it, from the best of a random phase of `budget` setups), proposes one-step mutations and keeps a mutation when its score is not worse. `budget` counts every evaluation including the start.
- `both`: the random phase, then hill-climb from the random winner. `Evaluations` is the sum of both phases.
- A field may mix melee and bow setups, and the start setup may face either category. Random candidates use the category of the first field entry (melee or bow); hill-climb keeps the start's category.
- The best setup is written to `--out` with its full effective policy, so `matchup --a <best.yml> ...` reproduces the search's numbers.

Verified runs:

```text
search --field paper/sim-examples/field-bow.yml --strategy hill-climb --budget 3 --trials 20 --seed 1 --start paper/sim-examples/bow-sniper.yml --out best-bow.yml
  Worst-case score: 0.800000     Evaluations: 3     Steps: 2
  vs bow-sniper: ... scoreA=0.950000
  vs bow-poison: ... scoreA=0.800000
  vs bow-blast:  ... scoreA=1.000000

search --field paper/sim-examples/field-melee.yml --strategy both --budget 3 --trials 20 --seed 1 --out best-melee.yml
  Worst-case score: 0.050000     Evaluations: 6     Steps: 2
```

(Budgets and trial counts here are tiny on purpose; real searches need far larger values, and a score of 0.05 at budget 3 only means no candidate was good enough yet.)

Errors print `error: ...` and exit with status 2. Bad inputs fail before any trial runs.

### `balance`

```powershell
.\gradlew.bat :paper:simulate --no-daemon --console=plain -q '--args=balance --out reports/balance --ce-slot-cap 9 --trials 4000 --seed 20260101 --threads 32 --search-budget 300 --search-trials 500 --pair-trials 200'
```

The command writes `report.md` and full TSV tables. Set `--examples` to override the sample directory. `--search-budget 0` skips search; `--pair-trials 0` skips pairs and placements. The budget is per restart. Results are seeded; worker count only changes runtime.

- Balance melee candidates, opponents, weapon matrices and search mutations use only **netherite sword and netherite axe**. Bows have their own field. Standalone `matchup` and `search` still accept diamond weapons. Rage is sword-only in all simulator modes. Set comparisons always hold the weapon constant (sword/sword, axe/axe or bow/bow); same-set weapon comparisons hold the set constant (same set on both sides, including none/netherite Protection IV) and vary only the netherite sword vs axe.
- `balance` defaults to `Default-Base-Limit` (9 shipped). `--ce-slot-cap 12` uses the shipped `Default-Limit` ceiling with Slot Crystals. An explicit number from 0 to the configured ceiling overrides the command's default. Limits count distinct custom enchants on the weapon and on each of the four armor pieces separately; vanilla enchants do not use these slots. Programmatic runs can use `SimTuning.withCeSlotCap(n)`; the raw `SimTuning.load(...)` snapshot keeps the configured ceiling.
- `max-vanilla.tsv` compares Protection IV/VI, Sharpness or Power V/VII, Fire Aspect 0/IV, Flame 0/III, and Unbreaking 0/V, alone and in combinations, against plain and max-Protection fields. `gearsets-max.tsv` crosses set, weapon and max vanilla with durability on/off. `durability.tsv` tests axe versus sword, including rank 0/1/5/10/20 with and without the defender's Unbreaking V.
- The isolated and pair sweeps are **sparse**: they add one or two enchants per item against plain opponents. Placement tables compare one, two, and all eligible pieces. Synergy is `pair − single A − single B + baseline`; rankings are exploratory, not corrected for multiple comparisons.
- The **full-cap** matrices and search use exactly the active cap on each of the five items (45 custom enchants per build at cap 9). Balance trims over-cap sample items using a fixed per-template seed and fills spare slots with seeded legal max-level enchants. It preserves retained levels. `field.tsv` lists the fitted samples and their filled variants. `full-cap-loadouts.tsv` compares the samples before and after filling against the same full-cap opponents.
- Exhaustive loadouts are impractical: roughly 90 roster enchants, slot-specific legality, and five items, before levels, vanilla enchants, and sets. Balance runs three seeded hill-climbs per category on full-cap builds; removals are refilled on the same item. The best training result is exported. A separate seed with four times the trials tests repeatability against the same opponents, not a new field.
- `timeouts.tsv` reports trials, draws, actual timeouts and double KOs for each matrix matchup (each mirror or pair counted once) and search holdout matchup. The summary reports the observed range and the highest pairs. Only a duel still running at the tick cap is a timeout; both kinds of draw still receive half credit for balance scores.
- `report.md` renders every table in full (no row truncation), so every shipped enchant appears in the roster audit and in the split `enchant-impact-weapon.tsv` / `enchant-impact-armor.tsv` tables, grouped as modeled, naturally inert or out-of-model.
- Controlled comparisons: gear-set matrices (`gearset-matrix-sword.tsv`, `gearset-matrix-axe.tsv`, `gearset-matrix-bow.tsv`) hold the weapon constant on both sides and vary only the set; `weapon-matrix.tsv` is the matched same-set-none (netherite Protection IV) sword-vs-axe comparison, and `weapon-matrix-by-set.tsv` repeats sword vs axe for every gear set including none with both fighters wearing the same set and only the weapon differing. Bows stay a separate category.
- Defensive enchants are evaluated on a controlled same-weapon/same-set threat field (`defensive-threats.tsv`, `defensive-impact.tsv`): attacker and defender use the same weapon and set (none = netherite Protection IV, Sharpness/Power V), the attacker adds only a specific threat (Fire Aspect/Flame, Piercing, Infernal/Explosive blasts, Boom, Poison Shot, sword Poison/Wither, Assassin pressure, axe pressure, Lifesteal healing), and the defender gains one defensive/counter enchant at max level. The plain-field impact tables remain plain-facing and can show n.s. for enchants whose trigger is absent, such as Obsidianshield against fire, Creeper Armor against blasts, Arrow Deflect/Heavy against arrows, and Ender Walker against poison/wither.

### `compare`

```powershell
.\gradlew.bat :paper:simulate --no-daemon --console=plain -q '--args=compare --spec paper/sim-examples/compare/ender-shift.yml --threads 8'
```

`compare --spec <compare.yml>` pits any named candidate builds against any named opponent builds (or `matrix: all` for every build against every build) using the normal duel engine. Optional flags: `--id <id>` (default: timestamp + spec-name slug), `--root <dir>` (default `reports/comparisons`), `--threads <n>` (speed only), `--ce-slot-cap <n>` (overrides the spec's cap; default configured base limit 9), and `--force`. Mixed melee-vs-bow pairs are supported, and every setup goes through `SetupSpace` validation (slot cap, item type, `MaxPower`, enabled flag, gear-set completeness).

- Study defaults: 720 s (`14400` ticks), crouching, durability on, max combo 4, default bow policy, `ce-slot-cap: 9`, seed `20261217`, and per-pair seeds `SetupSearch.matchupSeed(seed, candidate, opponent)`. These match the 720 s probes, so a spec using the same builds and policy reproduces their cells.
- Trial conventions (same as `EnchantAnalysisProbe`): `trials` ordinary cells (default 64), `baseline-trials` for cells where either side is the `baseline` build (default `4 x trials`, 256), and `mirror-trials` for baseline vs baseline (default `16 x trials`, 1024). Without a `baseline` build every cell uses `trials`.
- Output lands in `reports/comparisons/<id>/`: `cells.tsv`, `summary.tsv`, and a short `README.md` with policy, defaults, build list, summary and provenance. Numbers are deterministic for a seed; `--threads` never changes them.
- `cells.tsv` keeps its original columns (candidate, opponent, trials, wins, losses, draws, pWin, pDraw, score), then adds `timeouts`, `double_kos`, and `_mean`, `_min`, `_max` for each `candidate_` and `opponent_` metric: `min_opponent_hp`, `damage_dealt`, `timeout_hp`, `kill_ticks`. These use the same definitions as `matchup`; missing outcome samples are empty fields. To find close fights, sort by `candidate_min_opponent_hp_mean` for consistency or `candidate_min_opponent_hp_min` for the closest single attempt.
- `summary.tsv` keeps candidate, opponents, mean_score, worst_score and delta_vs_baseline, then adds the mean of each candidate's cell means for minimum opponent HP and damage (all opponents weighted equally), plus the lowest opponent HP fraction reached in any trial.
- Each run appends an entry to `reports/comparisons/LOG.tsv` and `reports/comparisons/LOG.md`. If an identical spec (by content hash), seed, slot cap and tuning fingerprint is already logged and its output has the current cell columns, `compare` reuses it. Legacy results without closeness columns are not reused. Pass `--force` to rerun and append a new entry or to reuse an existing `--id`.

### `compare-log`

```powershell
.\gradlew.bat :paper:simulate --no-daemon --console=plain -q '--args=compare-log'
```

`compare-log [--root <dir>]` lists the log entries and their headline results. Each entry stores date, spec path/hash, summary, policy, trial counts, seed, slot cap, git commit + dirty flag, output path, and a tuning fingerprint (SHA-256 of `Enchantments.yml` + `sets.yml`). Entries whose fingerprint differs from the current config are flagged `[STALE]`; backfilled historical studies show `[n/a]` (their tuning was not fingerprinted). `config.yml` and `strength.yml` are not part of the fingerprint.

New headlines also show the candidate with the lowest mean of the per-duel opponent HP lows, its best HP low and mean damage, and the timeout, double-KO and kill totals across reported cells. Historical log entries and TSV columns are unchanged.

The log at [`../reports/comparisons/LOG.md`](../reports/comparisons/LOG.md) is the place to check what has already been compared before starting a new run; it starts with backfilled entries for `reports/enchant-analysis-netherite-720s` (and `-rerun`, `-endershift`), `reports/enchant-pairs-netherite-720s`, `reports/optimized-gearsets-720s`, `reports/optimized-loadouts-720s` (plus the 240 s and 60 s variants), and `reports/balance`. The original single-enchant report predates the current tuning and is noted as stale in its entry.

### Incremental enchant-analysis probe

`EnchantAnalysisProbe` (gated on `EA_STAGE`, never runs in the normal suite) builds the full single-enchant matchup matrix in `p1` and derives the tables with `analyze,retest,verify`. Set `EA_ONLY` to a comma-separated enchant list to re-simulate only cells involving those enchants (as candidate or opponent, every lane and placement, plus the plain mirror/baseline cells they need). All other computed cells are reused from `EA_BASE` (default `reports/enchant-analysis-netherite-720s-rerun`), and the merged matrix is written to a fresh `EA_OUT` (must differ from `EA_BASE`). Fixed per-pair seeds make untouched cells bit-identical to a full run; derived files are recomputed over the whole merged matrix, so other enchants may shift slightly.

```powershell
$env:EA_STAGE="p1,analyze,retest,verify"
$env:EA_ONLY="Ender Shift,Cactus"
$env:EA_OUT="reports/enchant-analysis-netherite-720s-endershift"
$env:EA_SCRATCH="build/ea-scratch-endershift"
$env:EA_N=512; $env:EA_NBASE=2048; $env:EA_NMIRROR=8192
.\gradlew.bat :paper:probe --tests "*EnchantAnalysisProbe*" --console=plain
```

Omit `EA_ONLY` for a full run. `EA_OUT`, `EA_SCRATCH`, `EA_N` (ordinary cells), `EA_NBASE` (baseline row/col cells) and `EA_NMIRROR` (none-vs-none) configure the output, work directory and trial counts.

## 3. YAML schema

Unknown keys are errors. YAML duplicates are errors. Levels are validated against the plugin's `Enchantments.yml` (`MaxPower`, item type, enabled flag) and the CE slot cap.

### Setup file

```yaml
name: Bow Sniper              # optional, shown in output
policy:                       # optional patch, see below
  stance: CROUCHING
weapon:
  type: BOW                   # DIAMOND_SWORD | NETHERITE_SWORD | DIAMOND_AXE | NETHERITE_AXE | BOW
  power: 5                    # bows only; melee uses `sharpness`. Both 0..7
  flame: 1                    # bows only, 0..3
  fire-aspect: 2              # swords only, 0..4
  enchants:                   # name: level (1..MaxPower)
    Sniper: 5
armor:
  set: phantom                # optional gear set from sets.yml; then all four pieces are required
  head:                       # head | chest | legs | feet, each optional without a set
    material: NETHERITE       # DIAMOND | NETHERITE (default NETHERITE; GEAR_SET with `set`)
    protection: 4             # 0..6
    projectile-protection: 4  # 0..6
    thorns: 0                 # 0..5
    unbreaking: 5             # 0..5
    enchants: { Heavy: 5 }
```

A setup may instead be nested under a `setup:` key beside `name` and `policy`. The writer emits the flat form.

### Field file

```yaml
name: field-bow
policy: { stance: CROUCHING, time-limit: 1200, bow-range: 10 }   # optional
setups:                       # non-empty; each entry is a setup (flat, or under `setup:`) plus `name`
  - name: bow-sniper
    weapon: { type: BOW, power: 5 }
```

### Compare spec file

Used by `compare`. Unknown keys, duplicate YAML keys and invalid builds are errors before any trial runs.

```yaml
name: Ender Shift vs a few opponents   # optional; default is the file name
trials: 64                             # ordinary cell trials (default 64)
baseline-trials: 256                   # cells with baseline on one side (default 4 x trials)
mirror-trials: 1024                    # baseline vs baseline (default 16 x trials)
seed: 20261217                         # default 20261217
ce-slot-cap: 9                         # default configured base limit; CLI flag overrides
policy: { time-limit: 1200 }           # optional; defaults to the study policy (14400 ticks etc.)
baseline: plain                        # optional build name; enables delta and baseline trial rules
templates:                             # optional reusable setup mappings (setup schema)
  netherite-sword:
    weapon: { type: NETHERITE_SWORD, sharpness: 7, fire-aspect: 4 }
    armor:
      head: { material: NETHERITE, protection: 6, unbreaking: 5 }
      chest: { material: NETHERITE, protection: 6, unbreaking: 5 }
      legs: { material: NETHERITE, protection: 6, unbreaking: 5 }
      feet: { material: NETHERITE, protection: 6, unbreaking: 5 }
builds:                                # required, non-empty; each entry is a setup or template + add
  plain:
    template: netherite-sword
  ender-shift:
    template: netherite-sword
    add:
      feet: { Ender Shift: 3 }         # slots: weapon | head | chest | legs | feet
  full-loadout:
    template: netherite-sword
    add:
      weapon: { Rage: 6, Execute: 7 }  # ...up to ce-slot-cap enchants per item
      head: { Overload: 5, Cactus: 3 }
candidates: [ender-shift]              # or matrix: all (every build vs every build)
opponents: [plain, cactus, poisoned]
```

A build is either a full setup (`weapon` + optional `armor`, same schema as the setup file), or `template: <name>` plus an optional `add:` mapping. `add` merges enchants into the named item: `weapon`, or an existing armor piece from the template; levels and legality are validated with the normal `SetupSpace` rules. `matrix: all` sets both lists to every build in definition order and cannot be combined with explicit `candidates`/`opponents`. A spec may mix swords, axes and bows in the same comparison; mixed melee-vs-bow pairs are played on each side's own weapon cadence. Examples live in `paper/sim-examples/compare/` (`ender-shift.yml`, `bleed-devour.yml`).

### Policy keys (setup or field `policy:`)

| Key | Values | Default |
| --- | --- | --- |
| `stance` | `STANDING`, `CROUCHING` | `CROUCHING` |
| `time-limit` (or `time-limit-ticks`, not both) | ticks >= 1 | 1200 |
| `max-combo` | integer 1..4 | 4 |
| `durability` | `true`, `false` | `true` |
| `armor-impact-rank` | integer 0..20 | 20 |
| `armor-impact-chance` | integer 0..100 (percent) | 25 |
| `bow-range` | blocks > 0 | 10 |
| `bow-interval-ticks` | ticks >= 1 | 25 |
| `bow-full-draw-ticks` | ticks >= 1 | 20 |
| `bow-hold-ticks` | ticks >= 0 | 5 |
| `bow-aim` | `UNIFORM`, `HEAD`, `BODY` | `UNIFORM` |
| `bow-main-hit` | `ALWAYS_HIT`, `MISS` | `ALWAYS_HIT` |

Examples: `paper/sim-examples/` has `sword-*.yml`, `axe-*.yml`, `bow-sniper|poison|blast|tank.yml`, `field-melee.yml` and `field-bow.yml`.

## 4. Programmatic use

The snippets below are compiled and run by `CombatSimDocSnippetsTest` (`paper/src/test/.../sim/CombatSimDocSnippetsTest.java`), and the numbers match the CLI runs above. Everything is `public`; run from the repository root (`paper/` paths) or adjust the paths.

```java
SimTuning tuning = SimTuning.load(Path.of("paper/src/main/resources"));
Setup a = ScenarioIO.readSetup(Path.of("paper/sim-examples/sword-phantom.yml"), tuning);
Setup b = ScenarioIO.readSetup(Path.of("paper/sim-examples/axe-yeti.yml"), tuning);

Matchup matchup = new Matchup(tuning, DuelPolicy.DEFAULT, new CombatResolver());
WinRate rate = matchup.run(a, b, 200, 1L);     // trials, seed
double scoreA = rate.scoreA();                  // (winsA + 0.5 * draws) / trials  -> 0.205
```

`DuelPolicy(stance, bow, timeLimitTicks, maxCombo)` keeps the default durability settings; the three-argument constructor also defaults max combo to 4. The full constructor adds `(durability, armorImpactRank, armorImpactChance)` at the end. A crouching duel and a no-combo duel:

```java
DuelPolicy crouching = new DuelPolicy(Stance.CROUCHING, DuelPolicy.DEFAULT.bow(), 1200, 4);
DuelPolicy alternating = new DuelPolicy(Stance.CROUCHING, DuelPolicy.DEFAULT.bow(), 1200, 1);
```

The same matchup on 8 threads gives the identical `WinRate`:

```java
WinRate parallel = new Matchup(tuning, DuelPolicy.DEFAULT, new CombatResolver(), 8).run(a, b, 200, 1L);
```

A bow policy is the same call with a different `DuelPolicy`:

```java
DuelPolicy headshots = new DuelPolicy(Stance.STANDING,
        new BowPolicy(10.0, 25, 20, 5, AimMode.HEAD, MainArrowHit.ALWAYS_HIT), 1200, 4);
WinRate bowRate = new Matchup(tuning, headshots, new CombatResolver()).run(sniper, tank, 200, 1L);
```

Search:

```java
Field field = ScenarioIO.readField(Path.of("paper/sim-examples/field-bow.yml"), tuning);
SearchConfig config = new SearchConfig(Strategy.HILL_CLIMB, 3, 20, 1L,
        field.entries().stream().map(FieldEntry::setup).toList(), start, field.policy());   // start may be null
SearchResult result = SetupSearch.run(new SetupSpace(tuning), config,
        SetupSearch.matchups(tuning, field.policy()));
// result.best(), result.score(), result.opponents(), result.evaluations(), result.history()
```

`Matchup.run` validates both setups, supports both same-weapon and mixed melee-vs-bow duels, and is deterministic for a given seed. `SetupSearch.matchups` is the production evaluator; pass any `SetupSearch.Evaluator` to test the search itself.

### Parallel runs

Trials in a matchup are independent, so they run on several threads without changing a single number:

- Trial seeds are drawn in trial order before running each chunk, and outcomes are added up in trial order. A given `(setups, policy, trials, seed)` gives the same `WinRate` on 1, 4 or 32 threads. Enabling durability can change the fixed-seed results, including by consuming extra rolls.
- `search` also scores its random-phase candidates in parallel and folds the scores in generation order; hill-climb steps stay sequential (each depends on the last), but each step's matchup trials still use all threads. The best setup, score, history, `Evaluations` and output file are identical for every `--threads` value.
- The programmatic API stays sequential unless asked: `new Matchup(tuning)` and the three-argument constructor use one thread, `new Matchup(tuning, policy, resolver, threads)` or `matchup.withThreads(n)` opt in, `SearchConfig`'s seven-argument constructor uses one thread and the eight-argument form takes `threads`, and `SetupSearch.matchups(tuning, policy, threads)` builds a parallel evaluator. With more than one thread, a custom `HitResolver`, hook or `Evaluator` must tolerate concurrent trials (the built-in `CombatResolver` does: all per-trial state lives on the fighters).
- Measured on a 32-thread machine, 400,000 trials of sword-phantom vs axe-yeti took about 91 s on 1 thread and about 24 s on 8 (both include roughly 7 s of Gradle/JVM start-up); 32 threads were no faster than 8 (not profiled; the resolvers' shared, synchronized per-fighter state maps are the likely limit, and 32 hardware threads may be 16 cores). Use `--threads` to fit the machine; it never needs tuning for correctness.

## 5. Reading results

- `WinRate(winsA, winsB, draws)`: a draw is the time limit expiring, or both fighters dead.
- `Matchup.runDetailed(...)` returns the same `WinRate` plus the exact timeout count, so double KOs are `draws - timeouts`.
- `pWinA = winsA / trials`. `scoreA = (winsA + 0.5 * draws) / trials` (a draw is half credit). `scoreA + scoreB = 1`.
- A mirror match (same setup both sides) should score about 0.5; the regression tests pin this on a fixed seed.
- Swapping A and B gives the same trials with the counts mirrored; the sim canonically orders the pair, so results do not depend on argument order.
- Search score = the candidate's **worst-case** `scoreA` over every field opponent, so a setup is only as good as its worst matchup. Per-opponent rates are printed for the best setup. Matchup seeds depend only on the master seed, the candidate and the opponent, never on the strategy or evaluation order.
- Sampling error is real: at 200 trials the standard error near 50% is about 3.5 points. Compare setups with the same seed and enough trials.

## 6. What is modeled

**Fixed policy: strict straight-on 1v1.**
- Two fighters, static, no movement, knockback, line of sight or third parties. Each trial seeds which fighter acts first (fixed for that trial); expiry of timed effects at tick `t` is processed before either fighter acts.
- **Attack windows and combos.** Fights are not strict one-for-one trades. A melee-vs-melee duel has an attack window every 10 ticks (0.5 s), starting on tick 0; a bow-vs-bow duel has one every `bow-interval-ticks`. At each shared window exactly **one** side attacks, chosen by a fresh 50/50 draw, and the other side does not hit that window. The same side may win up to `max-combo` windows in a row (default and maximum 4, so fights contain streaks of 1-4 consecutive hits); after that many the next window goes to the other side, and the streak resets when the side changes. `max-combo: 1` strictly alternates. The streak state belongs to one duel, never to the next trial. Everything else still runs every tick for both fighters: timed-effect expiry, Poison/Wither/Fire/Bleed pulses, cooldowns and arrows already in flight. Melee uses the legacy 1.8-style fixed weapon damage with no attack-cooldown scaling. For bows the chosen side starts its draw at the window and the arrow is released one `bow-interval-ticks` later, so there is one arrow per window.
- **Mixed melee-vs-bow.** Each fighter attacks on its own weapon cadence: melee every 10 ticks, bow every `bow-interval-ticks` (for example 25 for a full draw or 12 for a short release). A bow side starts a draw at each of its due windows and releases/flies independently of the melee side's hits; neither side is throttled to the other's cadence. When both are due on the same tick the lead side (from the same seeded opening coin) resolves first, then the follow side, with a death check between them. There are no shared-window `AttackWindows` draws and `max-combo` is unused in mixed duels; RNG still comes from one seeded trial stream, consumed in that deterministic per-tick order. Mixed duels resolve melee and arrow lanes against the opposing weapon category, so e.g. Greatsword applies to a bow-holding defender while Longbow still requires a bow-holding victim.
- **Escapes pause the fight and heal the escaper.** A Rocket Escape or Feign Death proc starts a 2.5 s window (`EscapeWindow.PAUSE_TICKS = 50`). In same-weapon duels **no new shared attack windows run for either side** (the paused window consumes no side draw and does not count toward a combo); in a mixed duel only the paused fighter's own due windows are skipped, while the opponent keeps attacking. The escaper heals 4 HP/s (`HEAL_PER_TICK = 0.2`, 10 HP in total, capped at max health; dead fighters are never healed). Poison/Wither/Fire/Bleed pulses, cooldowns, timed-effect expiry and arrows already drawn or in flight keep ticking. A second proc inside a window keeps the original heal start and extends the end to the later of the two. With no proc nothing changes. The values are fixed constants, not policy keys.
  - **Rocket Escape** (boots, levels 1-3, no chance roll) follows the plugin's `ArmorEnchantments`: on a direct melee hit, when the wearer's health before the hit is at or below `Trigger-PP` (30% of max) and the per-wearer cooldown (30 / 25 / 20 s at I / II / III, from acceptance) is over, it triggers; a dead wearer never does. The sim models the pause and heal, not the launch or fall immunity; in the live plugin an accepted launch also heals 10 HP at 0.2 HP/tick over 50 ticks (capped at current max health, with no combat pause), while Feign Death has no live heal. Arrows never trigger it because the plugin's armor loop skips non-living damagers, so it never fires from the bow's arrows in a mixed duel.
  - **Feign Death** keeps its trigger, cooldown and 6 s hidden state (the hidden state ends early on hits exactly as before); the pause and heal are added on a successful proc, for melee and arrows (sim only; the live plugin does not heal Feign Death). Save cooldowns and hidden state live on each fighter, so in mixed duels a Feign triggered by an arrow is visible to and cleared by that fighter's outgoing melee hits (and vice versa). The 6 s hidden state outlasts the 2.5 s pause and still does not change targeting, so attacks resume after 50 ticks even while the fighter is hidden.
- One shared stance for both fighters: `CROUCHING` (default) or `STANDING`. `Crouch` is gated on `CROUCHING` and is reported inactive when standing. `Rogue` is always inactive (nobody can be behind a facing target). `Assassin` always counts as close (2 blocks); Anti Gank, Aegis and similar multi-attacker effects have only one attacker to count.
- Time limit: 1200 ticks by default.

**Melee lanes** follow the plugin's `HIGHEST` order: server base, Tenacity, Strength trim, Bulwark; then Block/Inversion gates, incoming reduction, Deathbringer, Rage, Sword (Fast Turn, Assassin/Enrage/Greatsword, Execute, Thundering Blow, Double Strike roll), Feign Death, armor lanes, Last Stand, axe lanes, GearSets, finalizer rounding, then the monitor stage (Double Strike cooldown claim, Bleed, Undying). A landed, uncancelled hit with positive health loss whose Double Strike roll succeeded immediately resolves a separate same-tick `MeleeResolver` pass seeded with `50%` of the first hit's captured pre-Rage base as `SERVER` (skipping `serverMelee` and its crit, then running Tenacity, Strength trim, Bulwark, shared incoming/Deathbringer, Rage, sword bonuses, Feign, armor/axe/gear, on-hit effects and monitor again); the second pass does not roll Double Strike. This matches Paper's next-tick real second hit, which clears the victim's hurt window before calling `victim.damage(...)`. DoTs (Poison, Wither, Fire, Bleed) tick without the CE lanes. Greatsword's bonus applies when the sword attacker faces a bow-holding defender, which is now reachable in mixed duels.

**Bow** (bow attackers in bow-vs-bow and mixed duels). Draw force uses the vanilla pull curve over `bow-full-draw-ticks`; an arrow is released one `bow-interval-ticks` after its window, flies at 3 blocks/tick scaled by velocity and lands after `ceil(range / speed)` ticks. Maximum reach is `40 * velocity^2` blocks, so a short draw can fall short at long range. Base damage is the vanilla arrow value with Power; arrows get no crit and no Strength. **Quickdraw** matches the plugin's `onQuickdraw`/`onBowShoot`: a partial draw at or above the level's threshold is scaled to full velocity (so it flies and reaches like a full draw and deals full-draw base damage) and counts as fully drawn for **Sniper**, for the main arrow and every Multi Arrow extra. It also counts as fully drawn for **Overdraw**: a Quickdraw draw at or above the threshold starts Overdraw's ramp at the pull curve's time to reach that threshold, `t = sqrt(1 + 3*force) - 1`, multiplied by `Overdraw`'s `Full-Draw-Seconds` (Quickdraw III at 0.5 is about 0.5811 s; Quickdraw I at 0.7 is about 0.7607 s). This applies to partial releases and to shots held to full draw, so holding past force 1.0 keeps the earlier start. A shot below the threshold, or a bow without active Quickdraw, still needs the original draw to be a real full draw (force >= 0.999) held past the full-draw second. Overdraw's ramp is `(heldSeconds - thresholdSeconds) / Ramp-Seconds` clamped to 0..1, with no bonus at or before `thresholdSeconds`. Sniper itself needs an effective force of at least its 0.9 minimum draw force (a Quickdraw shot counts as 1.0) and a headshot. Overdraw, Multi Arrow (geometric spread), Sniper (headshot by `bow-aim`), Piercing, Longbow (victim must hold a bow or crossbow), Venom/Virus/Poison Shot, Unfocus, Arrow Lifesteal, Infernal/Explosive (folded into the hit; Explosive is always-on with a shared `3.0s` per-fighter cooldown that only a landed, non-cancelled hit that did health loss or absorbed damage spends, for arrows and melee alike; it consumes no chance roll and ignores a stale `Chance-System` block in the YAML, as Paper does), Hellfire (direct-target ignite + Cauterize), Boom, Flame and the defenses (Heavy, Marksman, Arrow Deflect, Creeper Armor, Protection vs Projectile Protection, shared saves) are modeled. `BowResolver.ORDER` documents the arrow lane order.

**Roster.** `SetupSpace.roster()` is the setup allowlist; anything else is rejected as `unmodeled enchantment`. `EnchantAudit` and the generated `roster-audit.tsv` account for every bundled custom enchant, not just admitted ones. `CoverageGapsTest` checks the audit against the actual `Enchantments.yml` keys. Rejected entries have explicit reasons (e.g. block or food mechanics, kill rewards after the duel ends, or a third party). Nine accepted entries have no modeled effect in a straight-on 1v1: the seven in the table below, plus Clarity and Gears, which are accepted for explicit loadouts only and have no effect on fixed targeting or cadence. Pacify, Arrow Break and Ninja stay accepted but unmodeled (Pacify and Arrow Break because current locked loadouts do not carry them; Ninja because its double-jump dash needs spatial movement):

| Entry | Why it has no modeled effect in a legal duel |
| --- | --- |
| Aegis | halves hits only from attackers ranked beyond `8 - level` distinct recent attackers; a duel has one |
| Anti Gank | bonus needs more than `6 - level` distinct recent attackers on the wielder; a duel has one |
| Lightning | strikes entities near the arrow except its direct victim and the shooter, so it never hurts the target it hit (see open question 7 for near-miss landings) |
| Pacify | accepted but unmodeled: current locked bow loadouts do not carry it, and no bow lane freezes a melee defender's Rage gain |
| Arrow Break | accepted but unmodeled: current locked axe loadouts do not carry it, and a held axe does not cancel incoming arrows in the sim |
| Rogue | needs a hit from behind; the fighters never turn or move |
| Ninja | the double-jump dash needs spatial movement and has no worn stat contribution; a static duel has nothing for it to do |

The enchants that used to be silent gaps are now modeled:

- **Poisoned** and **Voodoo** (armor, melee hits): per worn piece, in the plugin's potion loop *before* that piece's Dodge and Crouch, a chance proc (`Enchantments.yml` chance system) puts a potion on the attacker with amplifier = level, so status level `level + 1`: Poison for 3 s (an ordinary DoT, attributed to the wearer) or Weakness for 5 s. Arrows skip the plugin's loop, so they are inert against bows.
- **Weakness** is a new status with one damage rule: each level removes 4 attack damage from the weapon before Strength's multiplier, never below zero (`CombatMath.WEAKNESS_DAMAGE_PER_LEVEL`). Melee only. This is vanilla's rule; the server jar's own value is not in the repository (see open question 6).
- **Blessed** (axe): on a chance proc right after Berserk in the axe lane, removes the wielder's timed Poison, Wither, Weakness and Slowness (Bleed is not a potion and is kept).
- **Overload** (armor): a worn passive, Health Boost at the enchant's level, i.e. +4 max HP per level; the strongest piece counts, pieces never add, and the fighter starts at full (raised) health.
- **Blood Lust** (chestplate): heals `0.5 HP × victim's current Bleed stacks` on the wearer's own landed melee hit or on a landed enemy Bleed tick within radius 3. No stacks means no heal or cooldown claim. Both triggers share one 1 s cooldown; Blight reduces the heal before it is capped at max HP. A melee hit uses the stacks already present before it applies its own Bleed. Arrows are not direct melee hits.
- **Ender Shift** adds its own Health Boost at low health only if another source is not supplying it (Overload is the other worn source), applies its configured Regeneration amplifier while shifted, and polls for its clear threshold once per second. **Implants** uses its configured interval to heal while the helmet is worn; food and Speed are outside the model. **Ninja** no longer contributes Health Boost or Speed, and its double-jump dash is outside the static arena.
- **Blight** and Hellfire's **Cauterize** reduce healing, including enchanted healing, for their configured windows. They keep separate windows, the strongest active reduction applies, each expires on its own deadline, and neither changes direct health assignments for Death God or Undying. **Angelic** combines piece chances into one roll on a landed hostile hit and schedules its heal pulses without restarting an active run.
- **Destruction** deals `3 HP` on proc to the sole hostile fighter if inside the configured radius; default 2-block melee is in range, default 10-block bows are not. **Plague Carrier** models its separate low-health poison, cooldown and rearm threshold; the creeper spawn/fuse damage is outside the arena.
- **Bow defenses:** Tank and Armored require the matching melee weapon; Marksman and Deathbringer affect bow damage and are covered by lane tests. The sim applies Creeper Armor to folded splash and Boom, not plain arrows. Boom is a separate explosion after a landed melee or arrow hit: it rolls only once the normal hit has resolved, removed health and left the target alive, then applies vanilla-mitigated blast damage (Creeper Armor reduction and heal included) and never re-rolls itself. A melee hit rolls it the same way, but Boom is a bow enchant: normal setup validation accepts it only on bows, and the melee path models a command-added Boom on a sword or axe (tests build that fighter directly). Missed-arrow and block impacts remain outside the model: in the plugin Boom and Explosive also fire when an arrow hits a block (and Explosive spends its cooldown there), which the sim does not simulate. Likewise the plugin's status-only bow enchants on Boom's blast bystanders have no sim counterpart: the 1v1 arena has no bystanders, and the direct target already took the hit's own statuses.
- **Lifesteal** (sword) rolls its chance in the sword lane like the plugin, but heals only after the hit's mitigated damage is applied: `Damage-Share[level]` (20/30/40/50/60% at I-V) of `min(healthLoss, defender health before the hit)`, capped at the attacker's max health and reduced by Blight/Cauterize through `FighterState.heal`. A hit cancelled after the proc, or with zero health loss (absorbed or fully mitigated), heals nothing. **Vampire** stays the flat delayed heal.
- **Curse** is no longer simulated: it now gives the attacker Mining Fatigue, which slows digging and attack speed and has no effect on the fixed-cadence duel (listed under `EnchantAudit.EXCLUDED`; the old low-health buff ticker and the `Curse` entry in `sword-yijki.yml` are gone). **Virus** also raises the amplifier of the victim's running Poison/Wither (a higher sim status level ticks faster), so a Venom or Poison Shot plus Virus loadout deals more damage. The four fishing rod enchants (**Auto Reel**, **Bait**, **Hook**, **Trophy**) are out of scope and excluded. **Arrow Lifesteal** defaults to a 15% chance at level I, increasing by 5 percentage points per level, and heals the shooter for 50% of the target's actual health loss, up to the shooter's max health. Lethal hits count only the target's remaining health before impact.
- **Movement-triggered armor effects** are modeled as periodic pulses while both fighters are treated as moving, using the plugin's configured cadence, chance, shared piece cooldown and range rules: **Nursery** heals its configured HP every `Interval-Ticks` below max health (first successful piece only); **Protection** grants the wearer Regeneration I (3 s, 1 HP per 50 ticks) once per second (no allies exist); **Hell Forged** rolls each worn Hell Forged piece once per second and repairs the first successful piece by its level (weapons do not wear); **Blizzard**, **Acid Rain**, **Sand Storm**, **Radiant** and **Intimidate** pulse on their 3-second aura cooldown against an enemy within their configured radius, applying their Slowness, Poison, Blindness, Fire and Weakness effects respectively. Blizzard and Sand Storm only apply statuses that do not change the fixed cadence or targeting in this model; the other four affect damage, healing or armor wear.

Rocket Escape (boots) is modeled for direct melee hits only; see the escape rules above, and it never triggers from arrows.

### Armor durability and fire

- Armor starts fresh each trial. Maximum durability (head/chest/legs/feet) is netherite **407/592/555/481**, diamond **363/528/495/429**, and gear set **480/680/640/560**. A landed, damaging direct melee or arrow hit (including damage absorbed by absorption) wears every surviving piece. The sim approximates incoming wear as `max(1, floor(pre-mitigation hit damage / 4))`, then uses the shipped `durability.yml` settings: multiplier 0.15, floor 1, no cap, no skip, and stochastic rounding via `DurabilityMath`. The sim does not read local durability config at runtime.
- After scaling and rounding, each vanilla wear point is ignored with probability `L / (L + 1)` for Unbreaking level `L`. This is a simplified per-point rule, not the vanilla armor-specific probability or event order. An axe hit then independently rolls Armor Impact against each remaining piece, at 25% by default. The extra wear is `floor(6.5 * rank * (0.6 + 0.4 / (Unbreaking + 1)))`, capped at that piece's maximum durability. This is **130** wear at rank 20/Unbreaking 0 and **86** at rank 20/Unbreaking V. Rank 0 disables Armor Impact; `durability: false` disables both wear models.
- At maximum wear the piece disappears: its armor, toughness, Protection, Projectile Protection, Thorns, and custom enchants no longer apply. The first broken set piece ends the active set bonus; remaining pieces keep their own stats. Dodge, Block, canceled hits and periodic damage do not wear armor.
- **Disintegrate**, **Demon Forged**, and **Eagle Eye** apply the plugin's strongest-only vulnerability to modifier-scaled armor wear; Eagle Eye uses the fixed arrow travel distance. **Hardened** can skip each remaining vanilla wear point, not direct mcMMO Armor Impact. A landed **Blacksmith** proc keeps its full damage and asks extra wear (1/1/1/2/2) on each worn enemy piece through the same durability scaling, Unbreaking and Hardened as ordinary wear. It runs after ordinary wear and Armor Impact, and only the bonus wear that actually landed (never more than the request or a piece's remaining durability) repairs the wearer's damaged surviving armor, evenly helmet to boots and at most the request per piece. The default 0.15 scaling with floor 1 collapses a request of 2 to 1 landed point.
- Fire Aspect sets a burn for 80 ticks per level (320 at IV); any Flame level, including III, ignites for 100 ticks. Molten, Infernal, and Hellfire also ignite. Explosive does **not** ignite. Hellfire carries no blast damage or bystanders. Direct melee and arrow damage, including folded Infernal/Explosive blasts, is not treated as fire-tagged damage. Regular Resistance reduces fire ticks (20% per level, after Protection); fire ticks bypass armor points and toughness.
- **Obsidianshield I** on any worn piece grants Fire Resistance, which blocks fire ticks completely without clearing the burn timer. Copies do not stack, but one surviving copy is enough. An existing burn starts hurting again if the last shield piece breaks before the burn expires. Fire does not directly damage armor; its HP damage can change how long a fighter survives to take armor-damaging hits.

**Excluded mechanics:** allies and extra targets, summoned mobs, positional chase and terrain, block/gathering/mining/loot/XP rewards, food, weapon durability, and utility/economy/tool enchants. Mixed melee-vs-bow matchups, fields, `Matchup.run`, `compare` pairs and CLI commands are supported; same-weapon duels keep their shared attack windows. Slowness, Mining Fatigue, Blindness, Trap/Tether sprint locks and Feign's visibility do not change the fixed cadence or targeting; Paralyze is modeled only as its `5.0` HP burst (its lightning and Mining Fatigue have no effect here, and it no longer applies Slowness).

### Strength model

Strength follows the live pipeline. The server stage multiplies the weapon damage (minus 4 per Weakness level, floored at zero) by `1 + 0.65 * L` (Sakura), then applies crit and flat Sharpness. Then `dev.strengthmodifier.StrengthDamage` trims it: `max(0, damage - (3.0 - perLevel) * L)`, with `perLevel` = `strength-damage-per-level` from `strength.yml` (shipped `1.0`; values outside `0.0..3.0` or non-numeric fall back to `1.0`). The sim calls the plugin's own `StrengthDamage`, so the two cannot drift. Arrows get no Strength.

### Accepted approximations

- Sharpness is added as flat `0.5 * L + 0.5` after Strength and crit and before the trim (the exact vanilla/Paper ordering of crit and Strength was not inspected; this is also called out in `damage-calculations.md` section 8).
- Damage-over-time uses one pulse timer per effect with no vanilla hurt-timer or invulnerability frames.
- Multi Arrow spread is modeled on one lateral axis with a 0.6-block hitbox; arrow speed (3 blocks/tick) and the reach formula are modeling choices, not measured plugin values.
- Mixed-duel worn-effect range: there is no single separation in the abstract mixed arena because melee resolves at 2 blocks while the bow resolves at `bow-range`. Range-gated worn effects on each wearer (auras, Destruction, Plague Carrier) use the wearer's own weapon range (2 blocks for melee, `bow-range` for bow), preserving each fighter's same-weapon behavior rather than inventing one shared distance.
- Gear-set potion effects other than combat statuses (SPEED) and the PvE effects (`mob-damage-dealt`, `mob-xp-multiplier`, `mob-drops-multiplier`) are not applied; `ParityTest` pins this list so a new unclassified set effect fails the build.

## 7. Open questions

1. **Bow cadence and draw score.** The default cycle is 25 ticks (20 draw + 5 hold) and the draw/hold model is the sim's own; the plugin only has a real draw. Confirm the intended cadence before comparing bow results with live play.
2. **Worked example, step 1.** `damage-calculations.md` offers several raw values for the example (20.0, 19.0, 15.0, 16.0) and then assumes 16.0. The sim reproduces everything from 16.0 onward exactly (`ParityTest`: 7.664, 11.496, 14.37 after the sword lane, 14.37 after the gear-set lane, rounded 14.37) and checks Strength separately.
3. **Unmodeled gear-set effects.** Grinder's mob/XP/drops effects and the SPEED potion on Phantom and Ranger have no combat effect here; knockback is parsed but nothing moves.
4. **Escape pause and heal.** The 2.5 s pause and 4 HP/s heal are the sim's modeling defaults. The live plugin now gives Rocket Escape the same 50-tick, 0.2 HP/tick heal (10 HP, capped at current max health) after an accepted launch, without pausing combat; Feign Death has no live heal. The Rocket Escape launch itself, its fall immunity and the escaper's movement are not modeled, and only direct melee hits trigger it. Tune `EscapeWindow.PAUSE_TICKS` / `HEAL_PER_TICK` if live data disagrees.
5. **Combo model.** The 50/50 side draw and the cap of 4 are a modeling choice for "fights are not strictly one-for-one", not a measured PvP distribution. Real streak lengths and who wins each exchange depend on movement and reach the sim does not have.
6. **Weakness damage (LOW confidence).** Voodoo applies Weakness at status level `level + 1` (Voodoo I is Weakness II), and the sim removes 4 damage per level (vanilla), so one Voodoo proc can zero an 8-damage sword for 5 s. The server jar may use a different value; the analysis flags Voodoo results as provisional.
7. **Missed-arrow landings.** The sim resolves AoE-on-impact enchants only for arrows that hit. Near misses (Multi Arrow extras drift up to about 0.7 blocks at a full draw, more at a partial draw) would, in the plugin, still land within Lightning's 2-block, Boom's 3-block and the blast enchants' radii and could hurt the target. Not modeled for any of them (Lightning, Boom, Infernal, Explosive on block impact), so Multi Arrow builds that carry them are undervalued.

## 8. Extending the model

Adding an enchant or a lane:

1. Make sure the enchant exists and is enabled in `Enchantments.yml`; read its numbers from `tuning.enchant(name).tuning()` rather than hard-coding them. Add the name to `ROSTER` in `SetupSpace` (the constructor fails if tuning lacks it).
2. Implement it in the right place: `MeleeLanes` / `MeleeEffects` / `MeleeStateEffects` / `MeleeSaves` for melee, `BowResolver` / `BowEffects` / `BowDefense` / `BowBallistics` for arrows. Proc rolls go through `MeleeLanes.procs` so the chance system and stance gating apply.
3. If it is a new lane, add it to `MeleeResolver.Lane` (or `BowResolver.Lane`) in its correct position and emit the trace so tests can read it.
4. Add tests next to `MeleeCoreTest` / `BowHitLanesTest` / `BowDefenseTest` using the scripted-roll probes.

Guard tests that must stay green (update them deliberately when the order really changes):

- `CombatOrderGuardTest`: source guard on the call order in `MeleeResolver.highest()` / `resolve()`, the `Lane` enum, the bow lane relationships, and the plugin's listener registration order in `CustomEnchantments.java`.
- `ParityTest`: the documented 14.37 worked example, Strength parity with `StrengthDamage` and `strength.yml`, and the gear-set effect classification against `sets.yml`.
- `SimRegressionTest`: 10-tick melee windows (one attacker each), stance behaviour, seeded 1,000-trial mirrors (about 0.5), mixed melee-vs-bow determinism/swap symmetry and determinism.
- `ComboWindowsTest`: one attack per window, per-tick hooks for both fighters, streaks never above `max-combo` and longer ones occurring, `max-combo: 1` alternation, fresh combo state per trial, swap symmetry and determinism for every cap, single-sided bow windows.
- `MixedMatchupTest`: sword-vs-bow and axe-vs-bow in both orders, independent melee 10-tick and bow-interval cadences, deterministic simultaneous windows, real arrow release/impact cadence onto the melee defender, melee lanes hitting the bow defender, and escape pauses isolated to the paused fighter.
- `CoverageGapsTest`: every roster entry is modeled or in the pinned naturally-inert list (with the reason checked by a duel), and behavior tests for Poisoned, Voodoo/Weakness, Blessed, Overload, Blood Lust and the movement-pulse armor enchants (Nursery, Protection, Hell Forged, Blizzard, Acid Rain, Sand Storm, Radiant, Intimidate).
- `EscapeWindowTest`: Rocket Escape roster/validation, threshold and per-level cooldown, the 50-tick pause for both sides while DoTs and arrows keep ticking, healing (cap, escaper only, dead ignored), Feign Death pause/heal for melee and arrows, and a real duel with both enchants.
- `ParallelDeterminismTest`: identical `WinRate` for melee and bow across thread counts and the 16,384-trial chunk boundary, a pinned seed result, identical search results across thread counts, `Parallel` loop edge cases, and the `--threads` flag.
- `DurabilityTest` and `DurabilityPolicyTest`: wear formulas, Unbreaking V, axe-only Impact, break and set loss, fire timers, and CLI/YAML round trips.
- `FireResistanceTest`: Resistance reduces fire ticks, Obsidianshield makes them zero, direct blast damage is preserved, and a live burn resumes after the last shield piece breaks.
- `BalanceAnalysisTest`: seeded output, report sections, full report row coverage of every enchant and split impact table, controlled set/weapon comparison tables, defensive threat-field tables, restart coverage and thread-count invariance for the analysis.
- `MaxComboPolicyTest`: the `max-combo` key in YAML, writer, merge, summary and both CLI commands.
- `CompareCliTest`: compare spec parsing (compact `template` + `add`, full setups, `matrix: all`, mixed melee/bow specs), validation errors (slot cap, item type, `MaxPower`), deterministic output and thread-count invariance, log append/reuse/`--force`, backfill `n/a` entries and stale fingerprint detection.
- `CombatSimDocSnippetsTest`: the snippets in this document.

Validation (full suite and build):

```powershell
.\gradlew.bat :paper:cleanTest :paper:test :paper:build --no-daemon --console=plain
jar tf (Get-ChildItem paper/build/libs/paper-*.jar | Sort-Object LastWriteTime | Select-Object -Last 1).FullName | Select-String "customenchantments/sim/|sim-examples"   # must print nothing
```
