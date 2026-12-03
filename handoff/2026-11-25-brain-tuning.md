# 2026-11-25: Music Brain measured on real public listening data (branch brain-tuning)

## What changed

- **New tool `tools/eval/` (Gradle `:eval`, JVM only, depends on `:brain`).** Downloads ~70 public ListenBrainz listeners (CC0,
  generic User-Agent, 1 req/s, raw JSON cached gzipped in `tools/eval/cache/`, git-ignored), maps listens to `PlayEvent`s with a
  documented skip proxy, tags tracks through the bundled atlas exactly like DnaAssembler, and replays each listener through the
  brain's real code. `./gradlew :eval:run --args="all"` (or `fetch` / `eval` / `tune` / `hitcheck`). Details: `tools/eval/README.md`.
  Numbers: `tools/eval/RESULTS.md`.
- **`:brain`, no behaviour change:** `Reward.Trust` (the 4.3 trust factors and 5.5 skip strengths as one value with the current
  numbers as defaults), `Reward.grade(e, ctx, t = Trust.DEFAULT)`, `Reward.skipStrength(..., t)`, `GradeTracker(completions, trust)`,
  and `Ranker.update/applyEvent(..., stepClip = STEP_CLIP, hFloor = H_FLOOR)`. Only the tool passes other values. Golden files are
  unchanged (brain/ is byte-identical in behaviour; `:brain:test` green).
- `docs/brain-spec.md` 14.6, "Every hyperparameter" row: what was measured.

## Constants: old -> new

**None changed.** Measured and rejected (tuning on 49 listeners, decided on 21 held-out):

| group | candidate | held-out result | why not |
|---|---|---|---|
| A, M0 | [2] 1.0->0.7, [3] 0.4->-0.2, [4] 0.8->0.2, [12] -1.5->-0.9, [14] -0.1->-0.7, [15] 0.1->-0.5, [16] 0.2->-0.4, [22] 0.8->0.5, [23] -1.0->-1.6, [24] -1.0->-2.2 | AUC prior +0.036 [0.021, 0.052], learned LL +0.9% | prior log-loss +4.6% with CI [-6%, +14%]; 4 of 21 listeners >1% worse; since_last shift likely ListenBrainz selection bias (listeners re-pick tracks on purpose) |
| B, trust | own skip 0.6->1.5, passive12 0.25->0.5, h under half 0.2->0.4 | LL prior +3.2%, learned +3.7% (CIs > 0) | next-artist hit@20 -0.8 pt prior, next-genre -0.8 pt prior / -2.0 pt learned, CIs exclude 0 |
| C, learner | stepClip 0.25->0.1, hFloor 0.02->0.005 | +0.06% LL | no gain |

So **iOS has nothing to copy** for constants or goldens. If iOS ports `Reward.Trust` / the `stepClip`, `hFloor` parameters, it must
keep the same defaults.

## Caveats for whoever reads the numbers

- ListenBrainz users are not Spotify users (self-hosted players like Navidrome dominate; heavy, album-oriented listeners).
- The skip proxy is weak: scrobblers only submit after ~50% or 4 min, so a proxy "skip" is mostly a track left at 50-90%. Many get
  `r >= 0.8` under 4.3 and so are not skips to the engine. Learned log-loss on the proxy label is hurt by that mismatch (it trains on `r`).
- The phone's own test 6 "passes" for 69/70 with a ~50% gain: an artefact. Under engine labels (`r = 1` vs `r <= 0.1`) almost every
  graded play is a finish and the prior's `p0` is clipped at 0.8, so learning the bias alone wins. Do not quote it as evidence.
- No engine picks, likes, seeks, prev, radio ranks, graph, islands or audio features in this data: engine-surface trust bases,
  features 5-11, 19-21, 27-47 and the flow weights were not measurable.
- Next step that would actually settle M0: run `tools/eval` logic on the owner's own export (`RealExportTest6` path) or on Spotify
  extended history, which has real `ms_played`.

## 2026-11-26: the next-artist gap (no constants changed)

- Why the brain trails the artist-rate baseline on next-artist / next-genre hit@20: the since_last one-hots (features 12-13, -1.5 / -0.6)
  sink every artist whose last tracks were played in the last day, which is most of the artists people go back to. The score predicts
  "will they finish it", not "will they pick it", and the 4 h hard constraint of 6.4 already keeps just-played tracks out of lists.
- Tried (tuning listeners) and measured on the report listeners: since_last 12-16 -> 0, track_aff 1.2 -> 0.4, artist_aff_recent
  0.4 -> 1.0, tag_aff 0.8 -> 0.4, sess_tag_pen -1.0 -> -0.5. It beats the baseline on both hit metrics (prior and learned), but learned
  AUC falls (0.5925 -> 0.5821 median), prior log-loss is +1.3% (noise, 9/21 listeners worse) and the share of cold or barely known
  artists in the top 20 drops from 0.195 to 0.051 (learned). Not shipped. Numbers: tools/eval/RESULTS.md, last section.
- An artist listening-share feature (21-day or 120-day, log scale) was tried in the eval only (slot 9): it raises hits less and costs the
  prior log-loss; the learner does not keep its weight. Not added (a new feature means D 51 -> 52 and a learner reset on both apps).
- Tool only: `eval ablate --split=tune --set="12:0,13:0;..."` (prior M0 experiments, prints the medians and the learned weights) and
  `eval pair --split=test --set=...` (paired before/after on one split). Run hits now also report the cold share of the top 20.
- If someone ships the candidate later: bump `LearnReplay.VERSION` (saved learners replay from the new prior), regenerate goldens, and
  iOS must copy M0 and the version. The trade it buys is familiarity for discovery; the owner should pick it, not the metric.

## 2026-11-26 (later): two lanes, shipped

- **`:brain` behaviour change.** Every list StationPlanner builds (autoplay, stations, mixes, Endless) now orders its familiar lane
  (`inLibrary`) by a choice score: `Ranker.choiceWeights(w) = w + CHOICE_SHIFT` with `w` the weights that rank the list (prior, learned
  mean or posterior sample). `CHOICE_SHIFT`: [1] -0.8, [3] +0.6, [4] -0.4, [12] +1.5, [13] +0.6, [14] +0.1, [15] -0.1, [16] -0.2,
  [24] +0.5 (prior = the 11-26 candidate M0). Station pull and `boostLn` are added to it like to `z`. `ListBuilder.Scored` has
  `zChoice` / `pChoice` (default `z` / `p`) and `laneZ` / `laneP`; opener, bridge, familiar, closer and liked slots read the lane score,
  novel slots read `z` / `p`. Home rows and First Listen are all novel: unchanged.
- **Unchanged by construction:** skip prediction, reward, served `pQ`, the learner and `LearnReplay` (no second model, so
  `LearnReplay.VERSION` stays). The learner moves the choice score through the shared weights (why no second model: the eval's
  "choice learner" variant did worse than the offset and would need a new persisted model on both apps).
- Goldens regenerated: lists, mixes, session, stage2a, eval (+ MANIFEST). Spec 5.7 ("Two lanes") and 6.5 ("lanes").
- **iOS must port:** `choiceShift` values (literals, add in index order), `zChoice`/`pChoice` on its Scored, the lane rule in its list
  builder and planner, then match the new goldens.
- Tool: `eval compose` (tools/eval/Compose.kt); numbers in RESULTS.md "Two lanes". Composed lists beat the artist-rate scorer composed
  the same way on next-artist and next-genre hit@20 (report split: +0.035 [0.019, 0.054] / +0.021 [0.003, 0.037]); cold share stays the
  novelty share (0.25); finish log-loss / AUC identical. All lists are below the plain artist-rate ranking (0.284) because of the 4 h rule
  and the discovery slots; read RESULTS.md before quoting.

## 2026-12-03: finish scorer (skip prediction), nothing shipped

- **`:brain` unchanged**, no golden moved, `LearnReplay.VERSION` unchanged; iOS has nothing to port.
- Tool only: `eval finish --split=... --set="...;..." [--hits=true]` (Main.kt `Report.finish`), `Exp` in Replayer.kt: spec features the
  engine does not compute yet (30 weekend, 42 passive_ctx, 43 position), eval-only probes (session minutes, hour of day, daypart finish
  rate, duration, session finish share), prior SD overrides, learned / prior temperatures, and `LR` (label by the engine's `r >= 0.8`,
  measurement only). Shipped config is bit-identical to before (`Exp.NONE` takes the old code paths).
- Findings (numbers in tools/eval/RESULTS.md, "Finish scorer"): the learned model's worse proxy log-loss is the proxy label, not the
  learner: under the engine's own completion rule it is calibrated and beats the prior (-0.051 log-loss on report). A temperature fixes the
  proxy log-loss but is fitting the proxy, AUC 0. Spec features 30/42/43 do nothing; wider prior SDs, hour-of-day and duration together
  reach +0.010-0.011 learned AUC on report but cost prior next-artist hit@20 and the learned cold share (both CIs below 0), and duration is
  a proxy artefact. No candidate met the bar.
- Next real step: the same `finish` command on data with real `ms_played` (owner export / Spotify extended history), where duration and
  context can be measured without the proxy.
