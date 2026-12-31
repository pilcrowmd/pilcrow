# Changelog

All notable changes to Pilcrow are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.1.9] - 2026-12-31

### Added

- **Select text across the whole note.** In Read mode, hold a word and drag over as many paragraphs, headings and lists as you like; near the top or bottom edge the page scrolls along. The menu has Copy, **Select all** (the whole note, also what is off screen) and **Share**, then the entries of your other apps, such as a translator. Share and those entries take up to 100,000 characters at a time. You get the words as you see them, lists with their markers and tables ready to paste into a spreadsheet. Plain text files can be selected too. A table or a code block is always taken whole, and you cannot start inside one. Turning the screen ends the selection. With TalkBack, every paragraph has the actions "Copy paragraph" and "Copy whole note"; in a plain text file, "Copy paragraph" takes the part TalkBack reads in one go, up to several hundred lines (#45).
- **Favorites keep up with moved files.** When you show the app where a folder of My folders went (Find again), its Favorites and Recent files come along, as long as they lie in the same place inside it. A tap on a favorite that can't be found now offers Find again too: pick the file, and it keeps its place in the list. Favorites also show a file's present name whenever the app can still reach it (#58).
- **Notes from other apps open again from Recent.** Most apps lend a file only once, so its row turned grey as soon as you closed the note. PilcrowMD now keeps its own copy of such a note, up to 1 MB. A tap opens the file itself while that is possible, else the copy, which is read only (Save makes a new file) and says "Saved copy" with its date. The copies stay on your device and are left out of phone backups. **The text of such a note stays on your device even after the original is deleted**, until the note leaves Recent: removing it there deletes the copy too. To switch this off, turn off "Keep copies of notes from other apps" under General in Settings: that also deletes the copies already there. A tap on a note that can't be opened now says why and offers Find again.
- **A tablet held sideways can give the note the whole screen.** The Files button in the top bar now hides and shows the file panel there too, in Read and Edit, and the app remembers your choice; with no note open the panel shows as before.

### Changed

- **A note opened from another app shows as soon as it is ready,** without waiting for the logo animation to end.
- **In a note inside one of My folders, a link without http that looks like a web address opens your own file first:** `example.com/page` opens the note or file of that name when the folder has it, otherwise the web page as before. Outside your folders, a link such as `example.com/robots.txt` did nothing; it now opens the web page.

### Fixed

- **A note opens where you left it, also when you use My folders.** After Android had closed the app, the note could come back at its top, and the place was lost.
- **Pictures, formulas and diagrams no longer make the page jump.** In Read mode they closed up when they left the screen and opened again on the way back, so the text moved under your eyes. Now they keep their place, pictures and formulas also when you jump to the end of a note and scroll up. A Mermaid diagram, a picture from a cloud folder, or a formula in a note that defines its own commands can still move the text the first time.
- **A table in the PDF is cut between its rows, not through a cell.** A page used to end inside a row and leave a strip of it on the next page. Now a row that fits on one page stays whole, and the header stays with the first row; a row longer than a page is cut between its lines. In a quote, or as the first thing in a list item, wrapped cells no longer print over the rows below.
- **A table in a quote, or at the start of a list item, shows all its columns,** in Read mode and in the PDF; its last column was cut off at the right edge. A table in a callout is no longer squeezed.
- **The text stays where it is when you show or hide the file panel** on a tablet. In a long paragraph, a plain text file or Edit mode, other lines used to be on the screen after a tap on the Files button.
- **Turning the phone after opening a note from another app shows the note at once.** The screen could stay black for almost a second.
- **A small tablet held sideways, or a narrow window, no longer squeezes the document beside the file panel.** Below 761 dp of width the document has the whole screen, as on a phone: My folders is in the ⋮ menu, and the file panel shows when no file is open.
- **The chosen button under Reading & code font and Reading width is easier to read,** most of all in the Dark theme.
- **Long font names in Settings keep clear of the edge of their button.** In Polish at the largest system font size they almost touched it on a small phone; where a name needs the room, the buttons now stand one below the other.
- **The arrows on the license screens are easier to tap,** and a long title no longer squeezes the arrow at large font sizes.
- **The font credit names the reading font as shipped:** Pilcrow Serif, based on Source Serif 4.
- **Texts with a time or a date in them read correctly in every language.** The question about kept edits said "at Dec 5, 14:32", and the same in six other languages; it now gives the time or the date in brackets. TalkBack says how long ago a note was added or changed with the right word form in Ukrainian, German and Hindi. In the file panel, a date has its missing word in German, French, Spanish and Hindi ("Geöffnet am 3. Dezember").
- **Save asks before it writes over another file or version in two more cases.** When the open file was deleted or moved and another file now has its name, and when unsaved text was restored onto a file that had changed meanwhile, Save now shows the question "Write over the other version?" first.
- **Only two fingers change the text size in Read mode.** A tap that stopped the moving page, followed at once by a swipe, could make the text much larger or smaller and keep it so.
- **Edit goes to the word you searched for in Read mode.** After a search in Read, Edit opens with the current match selected; it used to open at the reading place with nothing selected. Next and Previous in Edit also select the right word after a formula, a link, a picture or a diagram, and in code inside a quote or a list; there they could select other letters.
- **The app no longer starts with "Couldn't open that file"** when the file you had open last was moved, renamed or deleted; the start screen opens, and a file that is gone says so in its row, now also when its whole folder was renamed or moved.
- **The list of a folder in My folders keeps up better:** a new first file is in view when you are at the top, the list follows while many files arrive in a row, and a subfolder shows what changed in it when you open it.
- **The question before a missing file leaves Recent or Favorites** no longer says that the file stays on your device.

## [1.1.8] - 2026-12-23

### Added

- **Statistics.** In the ⋮ menu, in Read and Edit mode: how long the open document is, in words, characters (with and without spaces), paragraphs, lines, headings and reading time. It counts the text as Read mode shows it, so Markdown signs, link addresses and front matter are left out, and it includes unsaved edits. Plain text is counted as written (#51).
- **Formulas written as `\( … \)` and `\[ … \]`,** as AI chats write them, are drawn in Read mode and the PDF, like `$ … $` and `$$ … $$`. Ordinary escaped brackets such as `\[not a link\]` stay text.
- **Start tab.** Settings, General: choose which tab of the file panel opens when the app starts, Recent (as before), Favorites or My folders.
- **PDF margins.** Settings, next to PDF colors: Normal (as before) or Narrow, about half the margin on all four sides, so more text and wider tables fit on each page (#49).
- **Code ligatures.** Settings, under Edit text size: turn off the joined symbols the code font draws for pairs like `->` and `!=`, so code shows the characters as typed in Edit mode, Read mode and the PDF. On by default; the Book fonts have none (#53).
- **Long-press an icon to see its name.** Every button that shows only an icon now tells its name on a long press, as Read/Edit did: the top bar, the formatting and search bars, the reader, the file panel, Settings, licenses and notices. The press never triggers the button, and grayed-out buttons answer too (#56).

### Changed

- **Scrolling and typing do less work.** Read mode stores your place when you stop scrolling, not on every step, and typing in a long note is lighter. Your place is kept for the last 200 files you read.
- **The labels beside the file panel's buttons go away once you know them.** Each label shows until you have tapped its button once; after that a long press shows the name.
- **A long press on a line's empty space in Read mode selects the nearest word.** Beside the end of a sentence it used to select only the full stop, and at a line break an empty strip. This also works in the indent of a list.
- **A tapped link opens another app only for web and e-mail addresses.** Links that start with `http://`, `https://` or `mailto:` work as before, now also when written in capitals. Any other kind (phone, SMS, map, or a link into another app) does nothing when tapped. Links to headings, and to notes and files in your folders, are unchanged.
- **Tapping a file in the file panel (Recent, Favorites or a folder) while another file is still loading does nothing.** In Recent and Favorites it used to open the row's menu or the Remove question. A long press still opens the menu.

### Fixed

- **PDF export prints wide tables whole.** Columns past the right margin used to be missing. Now the wide columns wrap; if that is not enough, the table's text gets smaller, and only then are long words broken. Tables that fit print as before, and Read mode still scrolls wide tables sideways.
- **Centred table columns print centred in the PDF.** A column marked `:---:` was printed at the left. Left and right columns print as before.
- **Code blocks in the PDF hold all their text and stay in one piece.** In a list, quote or callout the coloured frame ended before the code did, and a short block could be split over two pages. Now the frame runs to the right edge of the text, long lines wrap inside it, and a block that would be split but fits on one page moves to the next page whole; outside lists and quotes a heading right above it goes along. Longer blocks still run on over the page. Code in a list has the same panel and colours as in Read mode, and a Mermaid diagram there is drawn; a code block that is the first thing in its item, or is in a quote, has a plain frame without the panel. Outside lists, code blocks and the front matter card used to stick out past the text at both sides; they now line up with it.
- **A table inside a list is drawn as a table** in Read mode and the PDF, set in under its list item. A table that is the first thing in its item, or is in a quote there, looks as before (#49).
- **Code blocks inside a list look like other code blocks in Read mode,** with the panel, Copy, colours and sideways scrolling, and a Mermaid diagram there is drawn. A code block that is the first thing in its item, or is in a quote there, looks as before.
- **A new note you never saved is no longer lost when Android closes the app.** Text you typed or shared into a new note is now kept like the unsaved edits of a file, and the next start asks: Restore, Save a copy or Discard (#34).
- **A wide table opens at its left edge.** After you had moved another table sideways, the next one could open already moved.
- **Search in Read mode finds every word on the page, also in notes with `$` signs that are not formulas.** Text between two `$$` in different paragraphs, list items or table cells was skipped. The source of a real formula is still not searched. In a numbered list, Next and Previous in Edit mode now select the right letters at a match that comes after a formula.
- **Search goes to the right row in very long tables.** When the header held the searched word too, Next could stop at the header instead of the row.
- **Switching between Read and Edit lands on the right place after a paragraph with very many formulas or emoji names.** It was one block off.
- **Files in My folders and Favorites no longer lose access because many other files were opened over time.** Android keeps only a limited number of file permissions for an app. The app now gives one back when a file is in neither Recent nor Favorites and is not open.
- **Recent shows at once whether its files can be opened** after a folder is removed from My folders or found again.
- **Removing a folder from My folders also removes the favorites that opened only through it.** They used to stay in Favorites and could not be opened. A favorite you opened on its own stays. Favorites left behind before this version stay until you remove them (#54).
- **A note that was deleted or renamed in one of your folders shows as missing** in Recent and Favorites (#55).
- **Turning the phone while "Undo" shows in the file panel no longer makes the removal final.** On a phone held sideways, "Undo" is now shown at all.
- **Shared text no longer disappears when you close the "Unsaved changes" question.** It is kept as its own note and offered once the open note is saved or closed.
- **Choosing a name in the Save dialog after Android closed the app behind it now saves your note** instead of leaving an empty file.
- **Voice Access and other accessibility tools that replace the whole text no longer add line breaks to long paragraphs or cut long notes.** In a note with a paragraph over 2,000 characters on one line, such an edit put a line break into it every 2,000 characters on the next save, and a note over 100,000 characters came back cut to its start. Now the tool gets the file's own text, its edit can be undone, and a note too long for the tool is left as it is.
- **Search in Edit mode finds the right letters after you type.** Next and Previous used to select text beside the match once the note had changed, and typing then replaced the wrong letters. They now search again first, from where you are typing.
- **A save the disk refused is no longer reported as "Saved".** A write error or a full disk at the last step of a save now shows the save as failed and keeps your text for the next start. Storage apps that cannot confirm a write, such as Drive, save as before.
- **Save asks before writing over a version another app has just saved.** A Save in the few seconds before the app noticed the change used to write over it without the Overwrite question. A file whose storage app did not answer when it was opened is now checked for changes as soon as it answers.
- **Text shared from another app is no longer lost when the open note has unsaved changes.** It used to be dropped without a word. Now the app asks, as when another app opens a file: Save keeps your note and opens the shared text as a new file, Discard opens it, and tapping outside keeps your note as it is.
- **A save kept aside because another app had changed the file is no longer written into the file on a later start.** It stays in the recovery list for you to save as a copy or discard, and a save that is tried again no longer adds the same copy to the list each time.
- **A save that fails as the file is closed now reports the failure and keeps your text for the next start.** Before, with some storage apps, the copy kept for recovery was already gone when the failure was reported.
- **Unsaved edits kept from an earlier session are no longer removed by Save As or Allow editing** done right after opening the file. They are offered again the next time you open it.
- **Read mode and PDF export draw code in the code font of your reading font.** Code blocks, inline code and `<code>` or `<kbd>` text now use JetBrains Mono, or IBM Plex Mono with Book, as Edit mode does, instead of the phone's own monospace font. PDF export always uses Classic, so its code is in JetBrains Mono. Signs such as `->` and `!=` are now joined in Read mode and PDF as well (#52).
- **Edit mode colours bold and italic text up to the closing marker.** With `*` and `**` the colour stopped right after the opening marker (#48).
- **Very deeply nested notes have more room before they could crash the app** when they open or are exported to PDF on some Android versions.
- **A new note opens ready to type** also when you first had to save or discard changes in another file.
- **Live reload goes on after Save a copy and Allow editing.** The app stopped checking the file for changes made by other apps once it had moved to the new file. Saving something else also no longer hides such a change.
- **Save stays available after Keep mine and Undo,** as long as the file on disk still holds the other app's version.
- **The offer to restore unsaved edits goes away with its file** when you close the file or start a new one. The edits stay stored and are offered again the next time you open it.
- **A file with a tab or a line break in its name stays in Recent.**
- **Pinch to zoom on a tablet keeps your place** when it starts in the margin beside the text.
- **The highlight on the place you jumped to fades by itself,** also when you do not touch the screen.
- **A second PDF export started while one is still running is ignored,** so the two can no longer mix.
- **TalkBack reads the arrows in Open source licenses as buttons.**
- **A language picked in Settings now shows on Android 8-12 when the app came from Play.** Play installed only the phone's own language, so picking Polski (or any other) left the app in English. All nine languages now come with every install.
- **No crash when no file picker opens.** On a phone whose Files app is disabled or missing, Open file, Save a copy, Export as PDF and Add folder now say "Can't open the file picker on this device" instead of closing the app. Rate on Play in a work profile that blocks the Play Store opens the web page instead of crashing.
- **A licence's page in Open source licenses no longer crashes the app** when the phone is turned or the app goes to the background.
- **Undo on a removed Favorite or Recent row:** if you star the file again or reopen it before the Undo message goes, it stays in the list.
- **A PDF export that fails no longer leaves an empty file** where you chose to save it.
- **Smoother scrolling with a long Recent list.** The app no longer asks the system about each recent file's access on every scroll.
- **TalkBack reads "Save, unsaved changes" in your language,** not in English.
- **A formula that does not parse is no longer written to the system log;** only its length is.

## [1.1.7] - 2026-12-20

### Added

- **Roboto reading font (#39).** Settings, Reading font now offers Roboto beside Classic, Book and Modern, and shows the four as a 2 x 2 grid. Roboto is bundled with the app, so it looks the same on every phone. Code stays in JetBrains Mono, and PDF export is unchanged.
- **Polish.** The app is now available in Polish. It follows the phone's language, or pick Polski in Settings > Language.
- **A new start screen: the file panel.** With no file open, the app now shows three tabs instead of the Welcome screen: **Recent** (the last 30 files you opened, up from 8), **Favorites** (files you star from the reader's toolbar or with the star on any row) and **My folders** (the folders you added; open one to browse it a level at a time). Each action is a button with an icon and a short label beside it: **Open file** (one tap opens the file picker) and **New file** on Recent, **Add folder** on My folders, and **New file here** inside a folder. At the end of Recent, "Can't see your file? Browse all files" opens the file picker too. An empty tab shows a picture of how it looks once you use it. Closing a note brings you back to where you opened it, and Back steps out of a folder before it leaves the app. On a tablet in landscape the panel stays beside the open note; in portrait a toolbar button shows it. Each row reads the same in every tab: file icon, name, "folder · opened 2 h ago" and a star that adds or removes it from Favorites in one tap. Swipe a Recent row left to remove it, with Undo; the first time Recent has a file, a one-time tip shows the swipe. The tab's name sits under the top bar, and the bottom bar's selected label is easier to read. Every tab, row, star and action has TalkBack labels, in all nine languages (#42).
- **Reading width on tablets.** Settings > Reading width offers Narrow, Medium and Wide; Medium is the default. The text column now keeps its width when you change Reading text size, so a smaller size fits more words on a line instead of narrowing the column. Phones are unchanged.

### Changed

- **In Edit mode, Save shows unsaved changes by its colour.** While the file has unsaved edits (its name ends in "*"), the Save icon takes the theme's accent colour, and TalkBack reads "Save, unsaved changes". With nothing to save, and while saving, it looks as before (#12).

### Fixed

- **The Classic reading font has the letters it was missing.** Classic, the default reading font and the font of PDF export, now includes Polish letters such as ą, ł and ż, Cyrillic, Greek and common maths signs, drawn in its own style. Before, the phone filled these in from another font, so they did not match the text around them. The letters Classic already had are unchanged. Because the font file is changed, it is now named Pilcrow Serif, as its licence asks; in the app it is still called Classic.
- **PDF export no longer leaves most of a page blank after a heading.** A list, paragraph, table or code block that does not fit in the rest of a page now starts on that page and continues on the next, cut between two lines, instead of moving whole to the next page. A heading still moves to the next page when not even the first line under it fits, so a page never ends on a heading (#43).

## [1.1.6] - 2026-12-13

### Added

- **Theme: Follow system.** Settings > Theme can now follow the phone's dark mode: Light by day, and at night Dark or AMOLED, whichever you pick under Theme at night. It switches as soon as the phone does (#32; idea and mockup by MadameMinty).
- **Confirm before exit can be turned off.** A new Settings > General switch, on by default. Off, a single Back on the start screen leaves the app instead of asking for a second press (#20; idea and first version by q2333gh).

### Fixed

- **Large Mermaid diagrams stay sharp when zoomed.** The full-screen diagram viewer now draws the diagram for its deepest zoom, so text and lines stay crisp at 5x instead of turning into a blurry, enlarged picture (#31; sample diagram by estiaksoyeb).
- **Back returns to the app you opened a file from.** Opening a Markdown file from a file manager and pressing Back now goes back to that file manager instead of PilcrowMD's home screen (#21).
- **Files from more file managers open.** Files from apps such as Solid Explorer and MiXplorer, sent with an unusual file type or only as a stream, now open; without permission to edit they open read-only, with Save a copy (#33). Text shared on its own opens as a new, unsaved note, and Back asks before it is lost, also after an edit and undo.
- **Web addresses are links again.** An address written as plain text, starting with `http://`, `https://` or `www.`, and an e-mail address can be tapped again in the reader. File names such as `README.md`, phone numbers and dates stay plain text (#35).
- **The keyboard closes when you leave the editor.** Switching from Edit to Reader, or closing the file, now hides the keyboard; undo history is kept (#41).
- **A new sentence starts with a capital letter in the editor.** The keyboard now offers a capital at the start of a line and after `.`, `?` or `!`, but not after a list marker such as `- ` or `1. ` (#40).
- **Inline maths that starts with a number now renders.** `$100\,^\circ\text{C}$` used to show as plain text; a `$…$` that starts with a digit is now maths when it holds a backslash, `^`, `_` or `{`. Prices such as `$5 and $10` stay text.
- **About: the month in Italian, French, Spanish and Ukrainian is written in lower case,** as it is mid-sentence in those languages ("dicembre 2026").

## [1.1.5] - 2026-12-08

### Fixed

- **Very long lists and heavily formatted paragraphs open without freezing.**
- **Very long quotes and callouts open without freezing.**
- **HTML tables are shown as rows.** A `<table>` in a note used to run together on one line; the caption and each row now sit on a line of their own. A table with more than 2,000 table tags is shown as before.
- **The cursor position of one document could be saved into the next.**
- **A fast swipe no longer opens a link the finger ends on.**
- **Italian: clearer Settings wording. About: the month follows the app language.**
- **Highlighted text and search hits: the colour now fits the text.** The colour behind `==text==` and behind search hits used to fill the whole line, so more of it showed under the words than above. It now runs from the top of the letters to the bottom of their tails, in the reader and in PDF export. No text moves.

## [1.1.4] - 2026-11-13

### Added

- **Live reload of the open file.** While a file is on screen, the app checks every 5 seconds, and when you come back to it, whether another app changed it, with no time limit; nothing runs in the background. With no unsaved edits the new version opens by itself at the same reading position, with a small "Updated by another app" notice. With unsaved edits nothing is replaced: the banner offers Reload or Keep mine, and any Save asks whether to save a copy or overwrite the other version. A file deleted by another app shows a notice and its text stays on screen; a cloud app that is offline is not taken for a delete. Any file whose app reports a date or a size is checked, not only folder notes. Cloud folders show a change only once their app tells Android.
- **Pictures in PDF export.** Pictures your note can show now print in the PDF: embedded `data:` images, `content://` pictures and relative paths in a folder you have given access to. They print at their natural size, never larger than the text column, centred when alone in a paragraph, and a very tall one is shrunk to fit one page instead of being cut. Colours are untouched in both PDF colour options. A picture that cannot print (a web address, no folder access, broken, or over 50 MB) prints its alt text as before, and the export never asks for anything or uses the network.
- **Highlighted text.** `==text==` now shows the text on a soft highlight colour with the markers hidden, in the reader and in PDF export. The editor still shows the markers, coloured. `a == b` with spaces stays plain, and your file is saved exactly as you wrote it.
- **PDF colors setting.** Settings, PDF colors: **Light for printing** (the default, the same PDF as before) or **Match app theme**, which gives the PDF the colours of the theme you read in.

### Changed

- **Search in large documents no longer runs out of memory.** Search now uses the document the reader has already prepared instead of reading it a second time, and stops at 10,000 matches, shown as "10,000+". In a task list, search no longer matches the hidden `[ ]` and `[x]` marks.
- **Spanish wording improved, thanks to a volunteer.** 24 texts read more naturally, including Limpiar for clearing the Recent list.
- **Footnotes open in a sheet.** A tap on a footnote number shows the note over the page instead of jumping to the end, and the numbers are bigger and easier to tap.
- **Open and Save start in the last folder used.** Open file, Browse all files, Save As and Export as PDF open Android's file picker in the folder of your latest file that the app still has permission for. With none, the picker opens wherever Android chooses.
- **Clearer translated words.** German and Spanish now call the Contents panel "Inhaltsverzeichnis" and "Índice"; the Ukrainian PDF export label is "Експорт у PDF".
- **Contents panel title stays whole.** A long translated title no longer breaks mid-word; the Collapse all button moves to its own line when both do not fit.

## [1.1.3] - 2026-11-05

### Added

- **Seven languages: German, French, Spanish, Chinese (Simplified), Italian, Ukrainian, Hindi.**
  Pick one under Settings, Language, or let the app follow the phone.
- **A Language setting.** Settings offers **System default** (the default), English, Deutsch,
  Français, Español, 中文 (简体), Italiano, Українська and हिन्दी. The app's language can also be set
  in Android 13+ system settings, App languages.

### Changed

- **Headings that wrap to two or more lines are set tighter.**
- **Settings says how the hidden bars come back in full-screen reading:** swipe in from the top or
  bottom edge.
- **Allow editing opens Android's file picker in the file's own folder,** also for a file opened from
  Samsung My Files.
- **Clearer names, the same as in the Mac app:** the Welcome buttons are **Open file** and
  **New file**; the headings panel and its button are **Contents**; **Export as PDF**; the Settings
  size for reading is **Reading text size**; the Welcome list header is **Recent** and its row
  action **Remove from Recent**; one spelling, **Open source licenses**.

### Fixed

- **No second "Unsaved changes" dialog after you confirm Reload.** Reloading a file that changed
  outside PilcrowMD over your unsaved edits now drops those edits, as the question says, instead of
  offering them back a moment later.

## [1.1.2] - 2026-11-03

### Added

- **Allow editing for files opened read-only from another app, such as Samsung My Files.** Save
  offers **Allow editing**: pick the same file once in Android's file picker, and PilcrowMD saves
  straight into it from then on, also after a restart. **Save a copy** is still there.
- **Contents panel: fold a heading to hide its sub-headings; Collapse all / Expand all.**
- **A * after the file name shows unsaved changes; Save, Undo and Redo are greyed out when there
  is nothing to do (GitHub #19).**

### Changed

- **Open source licenses: complete notices for the libraries inside the diagram engine.**
- **Bold text stands out more in Dark and AMOLED themes.**

### Fixed

- **Very long lines without spaces no longer freeze the app.**
- **Files with one very long line no longer freeze in Edit mode.**
- **Code blocks with a very long line no longer freeze, with line wrapping on or off.** With it off,
  such a line shows as stacked rows that scroll sideways together.
- **Copying a very large code block no longer crashes the app.** It says "Too large to copy" instead.

## [1.1.1] - 2026-10-29

### Fixed

- **Saving a note in a Google Drive folder no longer marks it as updated.**

### Added

- **A notice when a note changes on another device just after you open it.** For 30 seconds after
  you open a note from My folders, PilcrowMD checks whether the file changed and shows
  "This file was just changed outside PilcrowMD. Tap to reload." If you have unsaved edits, it
  shows "This file was just changed outside PilcrowMD." and asks you to choose: Reload (it asks
  again first, as your edits will be lost) or Keep mine. This was tested with Google Drive folders
  added in My folders; Dropbox and OneDrive folders have not been tested.

## [1.1.0] - 2026-10-27

### Added

- **Notes folders.** Add a folder of notes and browse it in the new My folders screen, from Welcome
  ("My folders") or from the reader's menu. Folders stay in the order you added them, the list
  updates when files change, and new or updated notes carry a small mark until you open them.
  Closing a note you opened there takes you back to My folders, except after you followed a link
  to another note: closing that one with X goes to Welcome. Adding or browsing a folder never
  changes, renames or deletes your files.
- **Links between notes.** In a notes folder, tap a link to another note to open it, at its heading
  if the link names one, and press Back to return to the note you came from. Links to files with
  spaces in their names work too.
- **The name of the open file now shows above the text.** For a note inside a folder you added,
  it also shows the folders it sits in.
- **Full-screen reading.** A new switch in Settings hides the top bar, the status bar and the
  navigation bar while you read. Swipe in from the top or bottom edge to bring them back for a few
  seconds; the top bar stays while its ⋮ menu is open. It is off until you turn it on.

### Fixed

- **Formulas inside a line of text now sit on the same line as the words.** Before, a formula such as
  `$x_1$` or `$\frac{a}{b}$` could be drawn a few pixels lower or higher than the text around it.
- **Very large files, tables or diagrams no longer crash the app, and a file that crashed it is not
  reopened at start.** A file over 20 MiB (about 21 MB) now shows "This file is too large to open"
  instead.
- **Back on a license page now returns to the list of licenses.**

### Changed

- **Settings: all switches in one place, and one Email us entry for ideas and questions.**
- **The notice for files opened from another app can now be closed, and looks calmer.**
- **The Open source licenses screen now shows the Eclipse Public License text, and the extra
  permission for the EPL libraries.**

## [1.0.17] - 2026-10-24

### Added

- **Your unsaved edits survive a crash.** While you type, PilcrowMD keeps a private copy of your
  text on your phone. If the app is closed by the system or crashes before you save, the next
  time you open that file it offers to put your text back, save it as a copy, or discard it. Your
  file stays as it is until you save.
- **Unsaved edits of a file that is gone are listed under "Recover unsaved files".** If the file
  was deleted or moved, you can still save a copy of your edits or discard them. Once you do, the
  file is also gone from Recent.

### Fixed

- **A file changed by another app is no longer written over.** If a save was cut short and another
  app changed the file before PilcrowMD started again, the kept text now waits under "Recover
  unsaved files" for you to save a copy, instead of replacing the other app's changes.
- **A save that fails no longer deletes an older kept copy.** The older copy stays until a newer
  save has really written the file.

## [1.0.16] - 2026-10-21

### Added

- **See how far you are in a long document.** While you scroll a document more than six screens
  long, a small number in the top corner shows how far in you are, from 0% to 100%. It fades out
  when you stop.
- **Email us, or report an issue on GitHub, from Settings.** Both are under Feedback. They open
  your mail app or your browser; PilcrowMD itself still has no internet access.

### Changed

- **A bigger Read and Edit button.** The Read and Edit switch in the top bar has a larger icon and a
  wider touch area, so it is easier to find and tap.

### Fixed

- **Switching between Read and Edit keeps your place.** If you scrolled in Read, Edit opens at the
  line that was in the middle of the screen. If you did not, Edit comes back exactly where you left
  it, with undo still working. If you moved the cursor in Edit, Read opens at the text around it.
  A file you open again in the same session returns to the line you last edited. (Issue #15)

## [1.0.15] - 2026-10-19

### Added

- **Mermaid diagrams are drawn on your phone, offline.** The diagram text is no longer sent to a
  web service, and the app no longer has the internet permission. Diagrams follow your theme and
  print in PDFs. A diagram that cannot be drawn shows its source instead.
- **Tap a diagram to see it full screen.** Pinch to zoom, drag to move, double-tap to zoom in or
  back out.
- **AMOLED theme**, a pure black theme next to Dark and Light, in Settings > Appearance.
- **Emoji shortcodes** such as `:smile:` and `:tada:` show as emoji in the reader and in PDFs.
  Unknown names, times like `10:30`, code and formulas stay as written.
- **Callouts can have their own title**, as in `> [!NOTE] My title`. The fold signs `[!TIP]-` and
  `[!TIP]+` are accepted and the callout is shown open. `!!! note` and `:::` blocks from other
  Markdown tools show as the same boxes.
- **A card to rate PilcrowMD on Google Play**, in Settings, and once on the welcome screen after
  you have used the app for a while. It only shows when the app came from Google Play.
- **A note on the welcome screen when your version is more than two months old**, so you know to
  look for an update.

### Changed

- **The app is about half the size** (APK 16.5 MB to 7.6 MB).
- **Search no longer counts text inside Mermaid diagrams**, since a diagram is shown as a picture.
- **Diagrams in a PDF are at most 60% of the page width** and never taller than a page.
- **The Mermaid switch and the LaTeX row are gone from Settings.** Diagrams and maths are always
  drawn.
- **Better with TalkBack:** buttons read as buttons, Settings section names are headings, each
  screen says its name when it opens, and the "More actions" menu has a name.
- **"Tap to show" on a picture that has not loaded is in the normal text colour.**
- **With a keyboard, the Contents drawer keeps focus** while it is open, and focus goes back where
  it was when it closes.

### Fixed

- **Tapping Edit on a very large file no longer closes the app.** Over 2 million characters the
  editor opens without colours; over 10 million the file can be read and searched but not edited.
- **Search no longer crashes** on some documents with inline code or escaped characters.
- **Long code blocks are coloured to the last line, and opening one no longer freezes the reader**
  (#17). A block over 10,000 characters or 2,000 lines shows plain at first and takes its colours a
  moment later. A reading position saved inside or after such a block moves once after this update.

## [1.0.14] - 2026-10-12

### Changed

- **One Read/Edit button** replaces the two-part switch. It shows what it does: **Edit** in the
  reader, **Read** in the editor. Save shows in the editor, and Contents has a new icon.
- **Links, footnotes and Contents scroll to their target** instead of jumping, so you can see
  where you went.
- **The reader leaves two lines of space after the end**, not a fifth of a screen.

### Fixed

- **Very large files open without freezing or crashing the reader.** The reader now gets a
  document ready in the background, once, and keeps it through pinch zoom, font, theme changes
  and a trip to the editor. A Markdown file over 10 million characters opens as plain text, with
  a notice, instead of running out of memory.
- **A paragraph with thousands of formulas or formatted words no longer freezes the app when it
  opens.** Such a paragraph is shown in several pieces, with a short line at each cut; text
  selection covers one piece at a time, and search does not find a phrase that runs across a cut.
  PDF export prints it whole.
- **Edit to Read with the keyboard open keeps the line you just typed in view**, above the
  keyboard.

## [1.0.13] - 2026-10-09

### Added

- **Select and copy text.** Long-press in a paragraph, list, quote or heading to select text
  inside that block, with the usual handles and Copy. Code blocks and tables stay scrollable
  sideways and are not selectable. A second finger ends the selection, so pinch zoom still works.
- **Formatting bar above the keyboard** in the editor: bold, lists, links and more. It can be
  turned off in Settings.
- **Lists and quotes continue when you press Enter** in the editor.
- **The editor works with TalkBack:** it reads the text and its file name, speaks typing and
  deleting, and moves by character, word and line.
- **Diff code blocks tint added lines green and removed lines red across the whole line**, on
  screen and in PDFs.

### Changed

- **Table cells show bold, italics, links and maths.**
- **Numbered lists keep their own style:** `1)` stays `1)`, as well as `1.`.
- **The reader leaves a fifth of a screen after the last block**, not a whole empty screen.
- **HTML `<code>` and `<kbd>` look like inline code.**
- **Plain `.txt` files open in the editor without Markdown colours.**
- **A very long code block (over 10,000 characters) is shown without colours**, so it opens
  without a freeze.
- **TalkBack:** the Welcome and Settings controls read correctly, and the jump buttons can be
  reached.
- **A note opened from a file manager or another app** whose folder Android does not name now
  offers *Pick folder* to show its pictures.
- **PilcrowMD is listed when a file manager shares a `.md` file** with a generic file type.

### Fixed

- **Pinch zoom keeps the text under your fingers**, also while they move, and a paragraph pushed
  off the screen during a pinch comes back at its normal size.
- **Saving keeps a lone carriage return before a Windows line ending exactly as it was.**
- **Save As keeps the editor open with its undo history.**
- **Search:** counts and highlights match what is shown, words in very deeply nested notes are
  found, a match in the summary line of a closed details section opens it, the search field takes
  focus when search opens, and an unfinished search no longer shows results after you close it or
  open another file.
- **Maths:** spaced `\ce` coefficients, `\tag` equation numbers, and Greek or Cyrillic inside
  `\text{}` render.
- **Code blocks:** common language-name aliases such as `python3`, `kt` and `yml` get their
  colours, and in a ` ```markdown ` block a quote line indented after the `>` is no longer
  coloured as code.
- **PDF export:** links and task boxes use the light teal on every device, and heading rules run
  to the edge of the text.
- **The contents list keeps inline code and line breaks** in heading names.
- **A table-of-contents jump runs once**, not again the next time the note opens.
- **An open details section at the end of a note no longer leaves a tall blank.**
- **A long run of plain text with no blank line no longer freezes the reader.**
- **Opening a document while the app restores the last one** no longer brings the old one back.

## [1.0.12] - 2026-10-05

### Added

- **Pictures inside notes.** Pictures stored next to your note show inside it. The first time, the
  app asks once for access to the note's folder (*Tap to show*). Pictures embedded in the file show
  too. Pictures from the web are never downloaded: they get a placeholder box. The app keeps no
  copies of your pictures.
- **Links inside a document jump to their heading**, including Chinese and other non-Latin
  headings. A link to a heading that does not exist does nothing, and web links still open the
  browser. Tapping a link can no longer crash the app.
- **Code colours for 19 more languages:** bash, TypeScript, Rust, Ruby, PHP, PowerShell, batch,
  Julia, Dockerfile, GraphQL, HTTP, CSV, regex, TOML, INI, JSONC, Lua, Perl and R.
- **PDF export prints code on a light panel, in colour**, with readable inline code. Exported PDFs
  no longer have dark code panels.

### Changed

- **The jump-to-top and jump-to-bottom buttons hide while you read** and appear while you scroll,
  so they no longer cover text. With TalkBack on they stay visible.
- **Light theme:** clearer colours for links, task boxes, editor links and footnote markers.
- **Long file names** in Recent and in the *Recover unsaved files* dialog show their start, "…" and
  their last 8 characters on one line, so `draft-v2` and `draft-v3` look different.
- **TalkBack reads each Settings switch as one item, with its on or off state.**
- **Welcome screen:** the logo and the Open button stay in place.

### Fixed

- **Code blocks no longer show another block's text** after fast scrolling.
- **The search bar no longer keeps an old result** after you open another file.
- **Maths:** `cases` blocks get proper column spacing, and a formula that cannot be drawn is shown
  as its source, wrapped over as many lines as it needs, instead of running off the screen.
- **A ` ```yaml ` code block is no longer shown as the document-info card.**
- **The contents list, search and footnote links land on the right block.** They could land one
  block off.

## [1.0.11] - 2026-10-01

### Added

- **GitHub-style callouts.** A quote that starts with `[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`,
  `[!WARNING]` or `[!CAUTION]` is shown as a coloured callout with its icon and title, as on GitHub.
  Any other quote stays a plain quote.
- **Collapsible sections.** `<details>` with a `<summary>` is shown as a row you tap to open and
  close. It starts closed unless the tag says `open`. Search, the headings drawer and footnote links
  open a closed section when they jump into it. Exported PDFs print every section open.

### Fixed

- **Files in older text formats are never overwritten.** Opening a file saved as Windows-1252, Latin-1 or
  UTF-16 and pressing Save used to write it back as UTF-8, with a replacement character (�) in place
  of every byte the reader could not decode. Now the file opens with a notice, Save offers a new file
  (*Save a copy*), and the original is never touched, including when you pick the original again
  from Recent. The copy still shows � where the original had characters PilcrowMD could not read.
- **Opening a file can no longer replace a document you are editing without asking.** If a file
  arrived from another app, or an older open finished late, while you had unsaved changes, it could
  replace your document. You are now asked to save or discard first, and when two opens overlap,
  the one you started last wins.
- **Text typed during a save is no longer lost or marked as saved.** Words typed while a save was
  still writing could be dropped by *Save and close*, or the document could be marked saved without
  them. The document now stays open with your new text, and asks you to save or discard it before
  closing.
- **A keystroke can no longer land in the wrong file.** A change typed in the instant another file
  opened could be written into the newly opened file, and a later Save would have saved it there.
  Such a change is now dropped.
- **A document cannot be closed while it is being saved.** The save still reports "Saved" when it
  finishes.
- **A file that fails to open leaves the open document exactly as it was.** Before, a failure part
  way through could leave the new file's settings, headings or scroll position applied to the old
  document.
- **Maths follows the reading size.** Equations stayed at 100 % when you changed the text size in
  Settings, while everything around them grew or shrank. They now scale with the rest of the text,
  on screen and in exported PDFs.
- **Tall formulas are no longer cut off in exported PDFs.** An integral with limits, a matrix or a
  sum with limits could be clipped and drawn over the lines around it. The reader on screen was not
  affected.
- **A formula that calls itself no longer hangs the app.** A `\newcommand` whose body uses itself
  kept a background thread busy and used up memory on screen, and made *Export PDF* wait for ever.
  It now shows its source, like any formula that cannot be drawn.
- **A document nested very deeply no longer crashes the app.** Quotes or lists nested more than 100
  levels deep are shown as plain text, in the reader and in exported PDFs. Your file is not changed.

## [1.0.10] - 2026-09-25

### Added

- **A setting to wrap long lines in code blocks.** *Settings → Wrap long lines in code blocks.*
  With it on, a long line in a code block wraps inside the block in the reader, instead of
  scrolling sideways. **Off by default** – side-scrolling stays exactly as it was unless you turn
  this on. The editor already wraps, and exported PDFs already wrap code, so neither changes.
  Requested by **[HuevosKicker](https://github.com/HuevosKicker)**. It is off by default because
  **[unoukujou](https://github.com/unoukujou)** asked for side-scrolling to stay.

### Changed

- **Headings are sized as a clear, even scale.** The top headings are a little smaller and the lower
  ones larger, so no heading is ever smaller than the body text: H1 to H6 now run 29, 23, 21, 19, 18
  and 17 sp, where H5 and H6 used to be smaller than a paragraph. Headings also get more room above
  them and a little below. Pinch-to-zoom scales headings and text together, as before. Exported PDFs
  use the same sizes.
- **The light theme is light all the way through.** In the light theme, code blocks, inline code and
  a diagram shown as source used to keep the dark theme's dark background inside the cream page.
  They now use light backgrounds with readable colours. The headings drawer and the shade behind it
  are light too, where before they stayed dark, and footnote markers have their own colour. The dark
  theme and exported PDFs are unchanged.

### Fixed

- **Markdown code blocks are highlighted.** A ```` ```markdown ```` block used to render in one flat
  colour. Headings, emphasis, links, list markers and inline code are now coloured. Other languages
  gain colour for tokens that were left plain, such as CSS selectors, regular expressions and
  built-ins. Reported by **[HuevosKicker](https://github.com/HuevosKicker)**.
- **Diff blocks are highlighted.** ```` ```diff ```` and ```` ```patch ```` blocks now show added
  lines in green, removed lines in red, and `@@` hunk headers in their own colour. Exported PDFs are
  unchanged by this and the entry above. Reported by **[HuevosKicker](https://github.com/HuevosKicker)**.
- **Turning the phone no longer re-opens the file you launched the app with.** If Pilcrow was
  opened from another app with *Open with*, that file was opened again every time the screen
  rotated or the system switched between light and dark mode. On a document you had not edited,
  it replaced whatever you had opened since, with no warning. On an edited document, you were
  asked whether to discard your changes for a file you had not asked to open. The launch file is
  now opened once.
- **Opening a file from another app now opens that file, not the last one you had open.** If
  Pilcrow was not already running, *Open with* on a file often showed the file you had open last
  time instead, because the app's reopening of that last file finished after the new one and
  replaced it. The file you open now takes priority over reopening the last one.
- **With *Open in edit mode* on, opening a document no longer shows the reader first.** It used to
  appear in the reader for a moment before switching to the editor, and on a large file the app could
  pause briefly while it prepared a view it was about to throw away. Right after the app starts, the
  reader can still show for a moment before the editor.
- **While Pilcrow reopens your last document, the buttons you cannot use yet now look disabled.**
  *Open MD File*, *Create MD File*, *Browse all files* and your recent files are dimmed until it has
  finished. Before, they looked normal but did nothing when tapped.
- **A metadata card that falls back to plain text keeps its own look.** If the reading font fails to
  load, the card at the top of a document with front matter shows its text plainly, as designed. It
  could also pick up a code block's monospace font and background and lose its line spacing. It now
  keeps the card's own background and spacing and uses the standard font.

## [1.0.9] - 2026-09-21

### Fixed

- **Saving a copy can no longer attach the new file to the wrong document.** If another document
  opened while *Save a copy* was still writing – a file arriving from another app, or discarding
  changes to open a pending one – the new file's name and location were attached to whichever
  document had just appeared, rather than the one whose text had been written. The next save then
  wrote that document over the copy you had just made, destroying it. The copy itself was always
  written correctly; it was the *next* save that did the damage. Saving a copy now attaches the new
  location only to the document whose text actually went to disk.
- **Starting to open a file no longer unlocks the controls during a save.** The check that stops a
  second save, a close or an export from starting mid-write shared its state with file loading, so
  beginning to open a document switched every one of those guards back on while the write was still
  running. Each guard now reads a dedicated flag that only a write can hold.
- **The system Back button no longer closes a file while it is being saved.** The toolbar's close
  button was already disabled during a save; Back was not, so it could close the document mid-write
  – after which the file you had just closed was added back to your recent files and reopened on the
  next launch. Back now does nothing during a save, exactly as the close button does. Dismissing
  search or the drawer with Back is unaffected.

## [1.0.8] - 2026-09-18

### Added

- **You can start a new document without finding a file first.** The welcome screen has a second
  button, **Create MD File**, which opens a blank document straight in the editor. Write first,
  then save it wherever you like – the file is created when you save, not before.
- **A setting to open documents ready to write.** *Settings → Open in edit mode.* With it on, a
  document opens in the editor instead of the reader, so writing no longer costs a tap on every
  file. Off by default, and the reader is still one tap away.

### Fixed

- **Pinch-to-zoom in the reader no longer leaves blocks at different sizes.** While your fingers
  were still on the screen, headings and paragraphs could drift apart – a title could even end up
  smaller than before you started – and everything then snapped to one size the moment you let go.
  Text now grows and shrinks together throughout the gesture, so what you see while pinching is
  what you get when you release. Reading size only; your file is never touched.
- **Right-to-left text in the editor now starts at the right edge.** Arabic and other right-to-left
  lines were laid out from the left, which is the wrong side of the screen to begin reading on. The
  characters themselves were always in the correct order – only the alignment of the row was wrong.
  Left-to-right lines are unchanged, and so are your file's contents. Reported and fixed by
  **[yshalsager](https://github.com/yshalsager)** (Youssif Shaaban Alsager).
- **A document you start while your last file is still opening is no longer overwritten.** When
  Pilcrow reopened your most recent file at startup, the welcome screen stayed fully usable while
  that file was still being read. You could tap **Create MD File** and begin writing – and the
  moment the old file finished loading it took the screen, silently discarding what you had just
  typed. The screen now tells you a document is opening and waits: **Open**, **Create MD File**,
  **Browse all files** and the recent files become available again as soon as it has finished. Only
  those few seconds are affected, and nothing already saved to disk is touched.

## [1.0.7] - 2026-09-08

### Fixed

- **Tapping a footnote now lands on the footnote.** It used to stop about a screen short of the
  definition, which looked like the jump half-working – and because a footnote definition is always
  the last thing in a document, this happened to every footnote in every document. The definition
  you asked for is now at the top of the screen, and is briefly highlighted so your eye finds it.
- **Footnote markers are easier to tap.** The raised number is small, and a tap that just missed it
  did nothing. A near miss now counts. **The number itself is unchanged in size** – only the area
  that responds to your thumb grew.
- **Your recent files are visible when you open the app.** With a few files in the list, the RECENT
  heading and the list itself sat below the bottom of the screen in portrait, so every launch began
  with a scroll. They are now in view, and the "Open MD File" button stays fully on screen.

## [1.0.6] - 2026-09-02

### Changed

- **The app is now called PilcrowMD.** The name under the icon and the wordmark on the welcome
  screen both change. The icon itself, the app's identity on your device and your files are
  unaffected – this is a name change and nothing else.
- **The paragraph mark behind the welcome wordmark sits higher, and is back to its original
  size.** It had been enlarged and moved down, which left it crossing the wordmark in portrait
  and running below the bottom of the screen in landscape.

### Fixed

- **The "Open MD File" button could sit completely off screen with the phone held sideways**,
  with nothing to indicate it was there. The space above the button now gives way when the
  screen is short, so the button stays reachable in landscape.

## [1.0.5] - 2026-08-25

No user-facing changes – the app behaves exactly as 1.0.4.

### Changed

- The complete corresponding source for this release is published.
- The Gradle distribution is pinned by SHA-256 checksum, so the build verifies the contents of
  the toolchain it downloads and not only its URL – a prerequisite for reproducible builds.
- Store listing metadata is now tracked in the repository alongside the source.

## [1.0.4] - 2026-08-24

### Added

- **Footnotes** – `[^1]` references and `[^1]: …` definitions now render, with tap-to-jump
  and a link back to the reference. Definitions render in place; references renumber 1..n by
  first use.
- **Plain text files** – `.txt` files open in the reader, with a per-file long-line overflow
  toggle.
- **Chemistry formulas** – `\ce{…}` (mhchem) notation renders inside math.

### Fixed

- **A long-standing freeze when opening large files.** Line-ending detection scanned the
  document twice with a regex on the main thread, which degraded quadratically – a 1.3 MB file
  could block the app for tens of seconds and a 3 MB file for minutes. Detection is now a single
  linear pass off the main thread. Present since 1.0.0.
- **A crash when entering the editor** on some devices, caused by the shared editor view being
  re-attached while still parented.
- **Inline code and raw HTML were silently dropped inside table cells** in every previous
  release. Table cell rendering now recurses into unrecognised nodes by default rather than
  discarding them.
- **Search match counts** in documents containing math no longer over-count.

## [1.0.3] - 2026-08-19

Build metadata removed from the APK so F-Droid can reproduce the build byte-for-byte. No functional
changes.

## [1.0.2] - 2026-08-19

### Fixed

- **An unrenderable paragraph no longer takes the whole document down.** One rendering path was
  missing the guard the others had, so a single paragraph that failed to render could bring down
  the reader instead of just itself. It now shows a short placeholder in place of that paragraph
  and the rest of the document renders normally.

### Changed

- Crash reports from the store now arrive with readable stack traces. Build-only change: the app's
  behaviour, size and performance are unchanged.

## [1.0.1] - 2026-07-24

### Added

- **Inline math with single dollars** – `$…$` now renders inline LaTeX alongside the existing
  `$$…$$` form (currency-aware, so `$5 and $10` stays plain text).
- **Save As** – save the open document to a new location, including brand-new documents that don't
  have a file on disk yet.
- **Branded launch splash** – a brand-dark splash screen in both light and dark appearances.
- **Pinch-to-zoom in the reader** – live text reflow anchored at the gesture focal point, kept in
  sync with the Settings text size.
- **Clear-Recents confirmation** – clearing the Recents list now asks first.
- **GitHub-integration teaser** in Settings – a roadmap note with an email interest link. It only
  opens your email app; nothing is sent unless you tap send.
- **Crash-recovery escape hatch** – if recovered unsaved changes can never be committed back to the
  original file, the app now offers a way out instead of blocking the document forever.

### Fixed

- In-document search counts matches in the rendered text, and the reader makes room for the
  keyboard while searching.
- The close-without-saving confirmation dialog now survives device rotation.
- Back navigates within the app instead of exiting it.
- The file picker soft-filters to Markdown files, and its Browse-all fallback makes every file
  selectable.
- Status and navigation bars follow the app theme, so their icons stay legible in the light theme.
- The active Reader/Editor mode is unmistakable in the toolbar (accent chip on the active side).

## [1.0.0] - 2026-06-16

The first release: the initial v1 feature set.

### Added

- **Native Markdown reader** – GitHub-Flavored Markdown rendered to native Android views (no
  WebView): headings, lists, task lists, tables, blockquotes, code blocks with syntax highlighting,
  links, and images-as-alt-text on the offline path.
- **LaTeX math** rendering (inline and block) and **opt-in cloud Mermaid diagrams** (off by default;
  degrades to a code block when disabled or unavailable).
- **YAML frontmatter** shown as a metadata card rather than a raw code block.
- **Editor** built on the Sora editor with Markdown syntax awareness.
- **PDF export** of the rendered document, including long-line wrapping for code.
- **Table of contents** drawer that jumps to headings.
- **Settings**: font sets (Source Serif 4 / JetBrains Mono), separate reader/editor zoom, theme, and
  the optional Mermaid toggle.
- **Storage Access Framework** integration for scoped, user-granted file access.
- **Dark and light themes** driven entirely by a design-token layer.

### Safeguards

- **Atomic saves** – a failed save aborts cleanly and never leaves a truncated or corrupted file.
- **Round-trip fidelity** – saving writes back exactly what you wrote; line endings (LF/CRLF) and
  frontmatter are preserved, with one documented bound: a file with mixed line endings is written
  back uniformly in its dominant style.
- **Crash-resistant rendering** – unsupported or malformed syntax degrades gracefully instead of
  throwing or mangling surrounding content.

### Privacy

- No accounts, analytics, ads, or telemetry. The reading path makes no network requests by default;
  cloud Mermaid rendering is the only optional networked feature and is off by default.

[Unreleased]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.9...HEAD
[1.1.9]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.8...v1.1.9
[1.1.8]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.7...v1.1.8
[1.1.7]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.6...v1.1.7
[1.1.6]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.5...v1.1.6
[1.1.5]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.4...v1.1.5
[1.1.4]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.3...v1.1.4
[1.1.3]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.2...v1.1.3
[1.1.2]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.1...v1.1.2
[1.1.1]: https://github.com/pilcrowmd/pilcrow/compare/v1.1.0...v1.1.1
[1.1.0]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.17...v1.1.0
[1.0.17]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.16...v1.0.17
[1.0.16]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.15...v1.0.16
[1.0.15]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.14...v1.0.15
[1.0.14]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.13...v1.0.14
[1.0.13]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.12...v1.0.13
[1.0.12]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.11...v1.0.12
[1.0.11]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.10...v1.0.11
[1.0.10]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.9...v1.0.10
[1.0.9]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.8...v1.0.9
[1.0.8]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.7...v1.0.8
[1.0.7]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.6...v1.0.7
[1.0.6]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.5...v1.0.6
[1.0.5]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.3...v1.0.5
[1.0.3]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.2...v1.0.3
[1.0.2]: https://github.com/pilcrowmd/pilcrow/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/pilcrowmd/pilcrow/releases/tag/v1.0.1
