# Where the tablet pictures come from

The three `tablet-*.png` pictures in this folder are shown in the project README. The two landscape
ones were shot for 1.1.9, because the Files button now shows in landscape too; they are the same
frames as `b01` and `b04` in the store folder
`fastlane/metadata/android/en-US/images/tenInchScreenshots/`, which has its own `PROVENANCE.tsv`.
The portrait one is from 1.1.7.

| File | What it shows |
|---|---|
| `tablet-two-pane-dark.png` | Landscape, Dark theme, Reading width Medium: the Recent tab beside the open note |
| `tablet-reading-width-wide.png` | Landscape, Dark theme: the same note with Reading width set to Wide |
| `tablet-portrait-files-open.png` | Portrait, Dark theme, Reading width Medium: the file panel opened from the toolbar |

- **Device:** Samsung Galaxy Tab S9+ (SM-X816B), a real tablet, not an emulator.
- **Build, landscape:** picture build rc129 of 1.1.9 (package `com.pilcrowmd.debug.rc129`), made from
  commit `93c916c3`.
- **Build, portrait:** release candidate rc126 of 1.1.7 (package `com.pilcrowmd.debug.rc126`), made
  from commit `9dcb392d`.
- Both are debug-signed, not the signed release build.
- **Date:** landscape 31 December 2026, 15:12 to 15:14 local time; portrait 21 December 2026.
- **Content:** demo files only. The open note is `samples/showcase-everything.md` from this
  repository; the file names in the panel belong to demo notes made for these pictures.
- **Changes:** none. Each file is the unedited screen capture (2800 x 1752 landscape,
  1752 x 2800 portrait).
