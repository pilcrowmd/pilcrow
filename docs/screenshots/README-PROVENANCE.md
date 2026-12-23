# Where the tablet pictures come from

The three `tablet-*.png` pictures in this folder are shown in the project README. They were shot
for 1.1.7. The store folder `fastlane/metadata/android/en-US/images/tenInchScreenshots/` had the
same frames then; since 1.1.8 it has newer ones, with their own `PROVENANCE.tsv`.

| File | What it shows |
|---|---|
| `tablet-two-pane-dark.png` | Landscape, Dark theme, Reading width Medium: the Recent tab beside the open note |
| `tablet-reading-width-wide.png` | Landscape, Dark theme: the same note with Reading width set to Wide |
| `tablet-portrait-files-open.png` | Portrait, Dark theme, Reading width Medium: the file panel opened from the toolbar |

- **Device:** Samsung Galaxy Tab S9+ (SM-X816B), a real tablet, not an emulator.
- **Build:** release candidate rc126 (package `com.pilcrowmd.debug.rc126`), made from commit
  `9dcb392d`. Release 1.1.7 was cut from that commit, with only the docs and the date added, so
  the screens are the same. The rc is debug-signed, not the signed release build.
- **Date:** 21 December 2026, 09:53 to 09:55 local time, retaken with the corrected demo file.
- **Content:** demo files only. The open note is `samples/showcase-everything.md` from this
  repository; the file names in the panel belong to demo notes made for these pictures.
- **Changes:** none. Each file is the unedited screen capture (2800 x 1752 landscape,
  1752 x 2800 portrait).
