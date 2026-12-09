# Handoff: the brain measured on the owner's own export (2026-12-09)

## What changed
- `tools/eval`: new command `eval owner --export=<path to play-events.jsonl>` (`Owner.kt`, wired in `Main.kt`, documented in
  `tools/eval/README.md`). It reads one phone export, grades it with the app's own `Reward` / `GradeTracker`, replays it through
  `LearnReplay.run`'s loop (checked bit-equal, served vectors included) and writes aggregates only to `tools/eval/cache/RESULTS-owner.md`
  (git-ignored).
- No `:brain` code or constant changed.

## Privacy
The export and the results file are private and never committed. Do not put the export's path, rows, ids or keys in the repo; the
numbers live only in the git-ignored results file and in the report to the owner.

## For the next agent
- Run: `./gradlew :eval:installDist`, then from `tools/eval`: `build/install/eval/bin/eval owner --export=<path>`.
- One listener, a few hundred plays: test 6 needs 2,000 graded plays, so no constant should move on this export alone. Re-run on a
  later, larger export and pool it with the ListenBrainz results before changing the trust factors (own skip, streak discount).
- Recorder gaps found: `pServedQ` is never written on served picks (always 0), `otherAids` is always empty. Proposed export additions
  (track facts with atlas tags, impressions) are listed in section 5 of the results file.
