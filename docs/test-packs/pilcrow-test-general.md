---
title: PilcrowMD test pack – General
pack: general
version: 1
tags: [overview, markdown, test]
---

# PilcrowMD test pack – General

**What this is.** One file that touches almost everything PilcrowMD can show, so you can see in a
few minutes how it looks on your phone. Open it, read it top to bottom in reading mode, then tap
**Edit** and look at the same text as source.

**What to look for**

- The small card at the very top: that is the *front matter* (the lines between `---` at the start
  of the file). It should show as a tidy key/value card, not as raw text.
- Every section below should look finished: no stray `*`, `#` or `|` characters, nothing cut off at
  the right edge, nothing overlapping.
- Change **Settings → Theme** and **Reading text size**, then come back. Everything should still
  fit and stay readable.
- Open the headings drawer: every heading in this file should be listed, in order.
- Search for the word *lighthouse*. It appears three times: in this line, in section 4 and in section 8.
- The very last line of the file says **End of the General pack**. If you can read it, nothing
  was lost on the way.

**Known gaps in version 1.1.5** – we know about these, no need to report them:

- A web address written without angle brackets (`https://…`) is not a link; `<https://…>` is.
- Task boxes cannot be ticked in reading mode (by design: reading mode never changes your file).
- Gantt charts (Mermaid) are drawn very small.
- A new note made with New file and not yet saved has no kept copy: if the app is closed before
  its first save, the text is lost.
- A link in a note that is not inside a folder you added does nothing, with no message.
- In a cloud folder such as Google Drive, a change made on another device in the 2 minutes after
  you save a note is not marked in My folders if the file size stays exactly the same. This also
  holds when you reopen the note in those 2 minutes.
- In a cloud folder, if you leave PilcrowMD within 20 seconds of saving a note and do not come
  back to My folders within 2 minutes, your own save can mark that note as updated.
- A file in Downloads that another app changes is reloaded only after Android scans it again; file
  managers and sync apps do that, a raw write from a computer does not.
- If another app replaces the file with a new copy instead of changing it, PilcrowMD says the file
  was deleted.
- A single list item over 8,000 characters breaks its line early, at the cut.
- A table or a code block inside a very long quote stays whole, even when the quote is cut.

Found something not on this list? Please open an issue at
<https://github.com/pilcrowmd/pilcrow/issues> and say which pack and which section.

---

## 1. Headings

# Heading level 1
## Heading level 2
### Heading level 3
#### Heading level 4
##### Heading level 5
###### Heading level 6

An underlined heading
=====================

A smaller underlined heading
----------------------------

## 2. Text styles

Plain text, *italic*, **bold**, ***bold italic***, ~~struck out~~, and `inline code`.
Underscores work too: _italic_ and __bold__. A word_with_underscores stays one word.

A line that ends with two spaces  
continues on the next line. A line that ends with a backslash\
does the same. A plain line break
just joins the lines into one paragraph.

Escaped characters stay literal: \*not italic\*, \# not a heading, \[not a link\].

## 3. Lists

- A bullet
- Another bullet
  - A nested bullet
    - Nested once more
- Back to the top level

1. First step
2. Second step
   1. A sub-step
   2. Another sub-step
3. Third step

7. A list that starts at seven
8. and carries on at eight

- [x] A finished task
- [ ] A task still to do
  - [x] A finished sub-task

## 4. Quotes and callouts

> A plain quote. The keeper of the lighthouse wrote everything down before deciding what it meant.
>
> > A quote inside a quote.

> [!NOTE]
> A note: useful background.

> [!TIP]
> A tip: a better way to do something.

> [!IMPORTANT]
> Important: do not skip this.

> [!WARNING]
> Warning: something could go wrong.

> [!CAUTION]
> Caution: this could cause damage.

## 5. A table

| Item         | Left    | Centre | Right |
| :----------- | :------ | :----: | ----: |
| Lantern      | brass   |   ✓    |  12.5 |
| Logbook      | paper   |   ✓    |   3.0 |
| Spare wick   | cotton  |        |   0.4 |
| Foghorn      | steel   |   ✓    | 140.0 |

## 6. Code

```kotlin
fun beam(degrees: Int): String =
    if (degrees % 360 == 0) "full turn" else "$degrees°"
```

```json
{ "tower": "North Point", "range_km": 33, "lit": true }
```

A long line in a code block either scrolls sideways or wraps, depending on
**Settings → Wrap long lines in code blocks**:

```text
2026-10-02 06:00:00 lamp=on rotation=10s range_km=33 fog=false visibility_km=18 operator_note="calm sea, light wind from the west, all lenses clean"
```

## 7. Maths

Inline: the area of a circle is $A = \pi r^2$, and $e^{i\pi} + 1 = 0$.

Display:

$$
\sum_{k=1}^{n} k = \frac{n(n+1)}{2}
$$

## 8. Footnotes

The lighthouse lamp turns once every ten seconds.[^turn] Its light reaches about thirty kilometres on a clear
night.[^range]

[^turn]: Tap the small number to jump here, and the arrow to jump back.
[^range]: The distance depends on the height of the tower and the weather.

## 9. A collapsible section

<details>
<summary>Tap to open: the keeper's checklist</summary>

1. Wind the clockwork.
2. Trim the wick.
3. Polish the lens.

</details>

## 10. Links and a picture

An ordinary link: [PilcrowMD website](https://pilcrowmd.com).
An angle-bracket link: <https://example.org/>. An email address: <hello@example.org>.

![A white tower on a rocky point at dusk](https://example.org/tower.png)

The picture above is on the web, so it shows as a placeholder box: PilcrowMD never downloads
pictures. A picture stored with your note, or embedded in it, does show.

## 11. A diagram

```mermaid
flowchart LR
    Dusk --> Light[Light the lamp] --> Watch --> Dawn --> Off[Lamp off]
```

## 12. Many languages and symbols

Polski: zażółć gęślą jaźń. Français : où est la gare ? Deutsch: Größe, Straße. Ελληνικά: φάρος.
Русский: маяк. 日本語: 灯台. 中文: 灯塔. 한국어: 등대. हिन्दी: प्रकाशस्तंभ.

Right to left: العربية: منارة — עברית: מגדלור — mixed with numbers 12.5 km.

Emoji: 🌊 🗼 🌙 ⭐ 👩‍🚀 👨‍👩‍👧. Symbols: ± ≤ ≥ ≠ ∞ → ° µ Ω ‰ “quotes” ‘single’ — dash – dash … ellipsis.

## 13. Tricky input

None of the lines below should break the rest of the page.

<div>A tag that is never closed.

<b><i>Tags closed in the wrong order</b></i>

A link with no end: [half a link](https://example.org

`code that never closes

- Level 1
  - Level 2
    - Level 3
      - Level 4
        - Level 5
          - Level 6
            - Level 7
              - Level 8: still readable, nothing cut off at the right edge.

> 1
> > 2
> > > 3
> > > > 4
> > > > > 5
> > > > > > 6: six quotes deep.

---

**End of the General pack.** This file is public domain (CC0 1.0). Copy, change and share it freely.
