# Lyrics "looks wrong" sweep (2026-12-03, branch lyrics-look)

Owner item 4: since the duet fix the lyrics sometimes look wrong (fonts, alignment, spacing,
cut-off lines, translation rows). The dynamic lyrics style is unchanged; only placement bugs were
fixed. iOS got the same fixes on its `lyrics-look` branch (docs/handoff/2026-12-03-lyrics-look.md
there).

## How it was audited: real renders

New JVM render test **`LyricsRenderShotsTest`** (`app/src/test/.../lyrics/render/`): Robolectric
native graphics + Roborazzi draw the real `KaraokeLyricsView` (font, word fill, emphasis, glow,
blur, edge fade) and write one PNG per case to `app/build/outputs/roborazzi/lyrics/`. Nothing is
compared; the pictures are for looking at. CI uploads them as the **`lyrics-render-shots`**
artifact of every Android CI run. Runs locally on Windows too:

    ./gradlew :app:testDebugUnitTest --tests "com.theveloper.pixelplay.presentation.lyrics.render.LyricsRenderShotsTest"

- Songs: `LyricsDemoContent` (test sources) is the iOS screenshot demo line for line (`words`,
  `duet`, `lines`) plus two new ones shared with iOS: `stress` (19-word line, over-wide words,
  Spanish / French accents, Vietnamese incl. upper case, translation rows; drawn in the lyrics face)
  and `scripts` (Japanese, Korean, Arabic, Chinese, Vietnamese, Cyrillic with romanization and
  translation; the whole song falls back to the system font, as in `LyricsSheet`).
- Cases: 31 shots at 360 / 411 / 440 dp, start / center / end alignment, text scale 1.3, under
  stand-ins for the sheet's chrome at its real insets (24 + 78 dp header, 48 dp top fade, 190 dp
  controls, 96 dp bottom fade). Same frozen times as the iOS `LyricsScreenshotTests`.
- Build: `robolectric` 4.18.1, `roborazzi` / `roborazzi-compose` 1.81.0 (test only),
  `unitTests.isIncludeAndroidResources = true`, test system properties `roborazzi.test.record`
  and `robolectric.pixelCopyRenderMode=hardware` (app/build.gradle.kts). `@Config(application =
  Application::class)` keeps Hilt's application out of the test.

## Bugs found and fixed

1. **Translation / romanization rows of a right-to-left line sat on the other side.** Solo songs
   used `TextAlign.Start / End` for all three blocks, and each block resolved its own direction:
   an Arabic line sat right but its English translation left (and an English line with an
   Arabic AI translation got a right-aligned translation). Now `LyricLineAlignment.textAlign`
   is physical (Left / Right / Center), decided by the main line, and the rows reuse it. Same
   placement as before for every left-to-right line; the scale pivot already followed the main
   line. Shot: `scripts-arabic` (translation now flush right under its line).
2. **Interlude dots in duets followed the "right" preference.** `InterludeDots` used
   `row.alignEnd || alignment == END`, so in a duet with the "right" preference every dot group
   sat on the right, also before singer one's lines (duets ignore the preference everywhere
   else). And the row's scale pivot (`RowsHolder.pivots`) was 0 unless `alignEnd`, so centred or
   right-aligned dots slid sideways while the row scaled. Both now use
   `LyricLineAlignment.interludePivotX` (duet: side of the next line; otherwise the preference).

## Checked with the renders, no bug

- One face per song: every line, background vocal, translation and romanization row of a
  covered song is Google Sans Flex (ROND 0, wdth 100, opsz = drawn size); the `scripts` song is
  system font throughout. No weight change on the active line (alpha only); the word pieces use
  the main style.
- Clipping: emphasis scale / spread / glow at the right edge (duet and "end" alignment, 360 dp),
  upper-case Vietnamese marks under the lift, long words: nothing cut. Over-wide words break
  inside the word (no hyphen, as designed).
- Spacing: 15 dp above / below each line, 4 dp before each translation / romanization row, half
  for background vocals; no doubled gaps. Lines never draw under the header or the controls
  (cleared by the insets).
- Duet sides, background vocals and their rows: as in the 2026-11-25 duet handoff.

## Left / differences to iOS

- Line breaking differs by platform: Android balances wrapped lines (`LineBreak.Heading`),
  SwiftUI breaks greedily, so iOS sometimes leaves one word on the last row ("bay"). Not changed.
- Translation / romanization rows use `LineBreak.Paragraph` and can end with one word ("sky");
  iOS avoids some of those. Not changed (would be a restyle).
- Robolectric draws CJK with its own fallback font set (the Japanese line looks lighter than on a
  phone); judge CJK weight on a device.
- Not looked at on a phone; the renders are Robolectric's real Skia / Minikin pipeline.
