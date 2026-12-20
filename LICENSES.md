# LICENSES.md – Third-Party License Inventory

**App:** Pilcrow · **Module:** `:app` · **Variant analyzed:** `release` (the shipped APK)  
**Generated:** 2026-06-12 · **Tooling:** `com.jaredsburrows.license` v0.9.8 (`./gradlew :app:licenseReleaseReport`) + manual inventory of fonts and vendored source.  
**Machine report source of truth:** `app/build/reports/licenses/licenseReleaseReport.{json,csv}`

> **Scope & disclaimer.** This is a *factual inventory classified by declared license*, not a legal opinion. Pilcrow is distributed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**. This document records each bundled dependency's license and confirms it is compatible with distributing the app as a **combined work under GPL-3.0-or-later**. Tiers indicate that compatibility.

**Tier legend (compatibility with a GPL-3.0-or-later combined work):**
- **PERMISSIVE** (MIT/Apache-2.0/BSD/ISC/OFL/zlib/CC0/TextMate Bundle License) → GPL-3.0-compatible; combines freely.
- **WEAK COPYLEFT** (LGPL/MPL-2.0/EPL) → per-component conditions (attribution, unmodified use, corresponding source available). EPL-2.0 components are covered by the additional permission in `LICENSE-EXCEPTION`.
- **STRONG COPYLEFT** (GPL/AGPL) → same copyleft family as the project license; aligned by construction, since the whole app is GPL.
- **UNKNOWN** → investigate.

---

## 1. Summary

**Shipped runtime dependencies (release variant, from plugin): 121**

| Tier | Count |
|------|-------|
| PERMISSIVE | 117 |
| WEAK COPYLEFT | 3 |
| STRONG COPYLEFT | 1 |
| UNKNOWN / UNDECLARED | 0 |

Plus, from manual inventory (not visible to the Gradle plugin): **6 bundled font families (12 files), all OFL-1.1 → PERMISSIVE**, **21 vendored source files (TextMate grammars): 20 → PERMISSIVE (13 MIT, 1 Apache-2.0, 6 MIT AND TextMate Bundle License), 1 → WEAK COPYLEFT (TOML, MIT AND MPL-2.0, see §3)**, **1 build-time bundled script (Mermaid `mermaid.min.js`, MIT, with permissive inlined dependencies) → PERMISSIVE**, and a **native in-app Open-source Licenses screen** (displays all deps + license texts). See §3–§4a.

### Compatibility notes

Because Pilcrow itself is GPL-3.0-or-later, copyleft dependencies are *aligned with* – not in tension with – the project license. The non-permissive licenses below are each confirmed compatible with the combined work:

**GPLv2 with Classpath Exception – 1:**
- ✅ **`ru.noties:jlatexmath-android:0.2.0`** – Declared **GPL-2.0** in its POM, but the upstream source ships under **GPLv2 *with* Classpath Exception**. The Classpath Exception removes the linking restriction, so the library combines freely into Pilcrow's GPL-3.0-or-later work. The exception text is bundled in the app at `licenses/JLaTeXMath-GPLv2-Classpath-Exception.txt` and shown in the in-app Open-source Licenses screen. See §2 and §4a.

**WEAK COPYLEFT – 3:**
- 🟡 **`io.github.rosemoe:editor:0.24.5`** – **LGPL-2.1** (Sora Editor core). LGPL-2.1 is GPL-compatible and explicitly permits combination into a GPL-licensed work. Because Pilcrow ships as open source under GPL-3.0-or-later with its corresponding source available, LGPL §6's relink provision is satisfied by construction (users have the source and the published dependency coordinate/version, and can rebuild with a substituted editor). Used as an unmodified binary artifact, with LGPL-2.1 attribution and license text retained.
- 🟡 **`io.github.rosemoe:language-textmate:0.24.5`** – **EPL-2.0** (Eclipse TM4E code). The POM says LGPL-2.1, but the source files are EPL-2.0. Covered by the additional permission in `LICENSE-EXCEPTION`.
- 🟡 **`org.eclipse.jdt:org.eclipse.jdt.annotation:2.4.100`** – **EPL-2.0**, transitive compile-time nullness annotations (via Sora). Covered by the additional permission in `LICENSE-EXCEPTION`; used unmodified with its notice retained.

**UNKNOWN / UNDECLARED:** none found – the plugin resolved a declared license for all 121 dependencies.

---

## 2. Flagged items – detail

### ✅ `ru.noties:jlatexmath-android:0.2.0` – GPL-2.0 vs GPLv2-with-Classpath-Exception

- **How it enters the build:** transitive dependency of `io.noties.markwon:ext-latex:4.6.2` (LaTeX math rendering – native, no WebView).
- **POM metadata (the shipped 0.2.0 artifact, from the Gradle cache):** `<name>GNU General Public License, version 2</name>` – no exception recorded.
- **Upstream reality:** the `noties/jlatexmath-android` `pom.xml` (android branch) and the underlying `opencollab/jlatexmath` declare **"GPLv2 with Classpath Exception"**. The Classpath Exception explicitly allows linking the library into an independent work.
- **Handling:** The Classpath Exception is documented verbatim in `licenses/JLaTeXMath-GPLv2-Classpath-Exception.txt`, bundled in the APK, and surfaced in the in-app Open-source Licenses screen when the user views the jlatexmath license text. The exception permits linking into Pilcrow's GPL-3.0-or-later combined work; modifications to JLaTeXMath itself remain under its own terms.
- **Bundled fonts:** the AAR ships math fonts under `assets/org/scilab/forge/jlatexmath/fonts/licences/`: `Knuth_License.txt`, `License_for_dsrom.txt`, `OFL.txt` (and, per upstream docs, some Greek glyphs are GPLv2). These ship inside the APK and carry their own (mostly permissive) terms.

### 🟡 Sora Editor – `io.github.rosemoe:editor` (LGPL-2.1)

- **How it enters the build:** declared directly as the chosen native code-editor engine (the `:language-textmate` module is EPL-2.0, see next entry). Consumed as **unmodified binary Maven artifacts** via `editor-bom:0.24.5`.
- **GPL compatibility:** LGPL-2.1 is compatible with the GPL and may be combined into a GPL-licensed work. Since Pilcrow is distributed as open source under GPL-3.0-or-later with corresponding source available, the LGPL §6 relink obligation is inherently met – users have the full source plus the exact dependency coordinate/version and can rebuild the app with their own editor build.
- **Compliance:** used unmodified, kept as a separate `.aar` dependency at a published coordinate/version, with LGPL-2.1 license text + attribution included (and shown in-app).

### 🟡 `io.github.rosemoe:language-textmate:0.24.5` (EPL-2.0)

- **How it enters the build:** declared directly, with the Sora editor, as an unmodified binary Maven artifact.
- **Licence:** the POM declares LGPL-2.1, but the source files are EPL-2.0 (Eclipse TM4E code). Treated as EPL-2.0.
- **Handling:** covered by the additional permission under GPL section 7 in `LICENSE-EXCEPTION`.

### 🟡 `org.eclipse.jdt:org.eclipse.jdt.annotation:2.4.100` (EPL-2.0)

- **How it enters the build:** transitive, compile-time nullness annotations pulled via Sora `language-textmate`.
- **EPL-2.0**, covered by the additional permission in `LICENSE-EXCEPTION`. The artifact is unmodified and its notice is retained.

---

## 3. Bundled fonts (manual – not seen by the Gradle plugin)

Font binaries live in `app/src/main/res/font/`, except the formula text fonts (last row), which live in `app/src/main/assets/org/scilab/forge/jlatexmath/fonts/`. The project ships **only OFL-licensed fonts**; the inventory confirms all bundled families are **SIL OFL 1.1 → PERMISSIVE**. `FontSet.kt` groups the reading fonts into four selectable sets (Classic / Book / Modern / Roboto).

| Font family | Files | SPDX | Tier | License file in repo | Modified? |
|-------------|-------|------|------|----------------------|-----------|
| Pilcrow Serif (from Source Serif 4: the files bundled since 2026-06, v4.004, plus letters from 4.005R, https://github.com/adobe-fonts/source-serif/releases/tag/4.005R, `source-serif-4.005_Desktop.zip` SHA-256 `549fdb8f9a682bd06944298621404969f6de77c2e422ff3b8244a1dcd6a0c425`, `VAR/SourceSerif4Variable-Roman.ttf` SHA-256 `14d360ee1b76655da9276628b229e11671bc1f5d1083636144db6677d452cf55`) | `source_serif_4_{regular,bold}.ttf` (the "Classic" reading font) | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-SourceSerif4.txt` (upstream `LICENSE.md`, same text) | **Yes**: a Modified Version. The earlier files were already one: Source Serif 4 v4.004 instanced at optical size 14 and subset to 231 characters, still named "Source Serif 4" (this row said "No evidence", which was wrong). `docs/tools/s8a158-pilcrow-serif.py` keeps those 231 glyphs byte-identical as stored and adds 642 characters they lacked (Latin Extended, Cyrillic, Greek, maths; not the superscript and subscript letters), taken from the 4.005R variable font instanced at optical size 14, weight 400 and 700, with the layout features the old files already had. The result is renamed "Pilcrow Serif" in the name table (IDs 1, 2, 3, 4, 6, 16, 17 set; 21, 22, 25 removed) because the licence reserves the name "Source". ID 0 keeps Adobe's copyright, adds the 4.005 notice and one line. The resource file names keep `source_serif_4` (Android resource names, not font names) |
| JetBrains Mono | `jetbrains_mono_{regular,bold}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-JetBrainsMono.txt` | No evidence |
| IBM Plex Mono | `ibm_plex_mono_{regular,bold}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-IBMPlexMono.txt` | No evidence |
| Merriweather | `merriweather_{regular,bold}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-Merriweather.txt` | No evidence |
| Atkinson Hyperlegible | `atkinson_hyperlegible_{regular,bold}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-AtkinsonHyperlegible.txt` | No evidence |
| Roboto (Roboto 3 classic v3.016, `android/static/` files of the release zip from https://github.com/googlefonts/roboto-3-classic/releases/tag/v3.016) | `roboto_{regular,bold}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-Roboto.txt` (upstream `OFL.txt`, verbatim) | No (renamed lowercase for Android res naming only). Roboto 2 was Apache-2.0; Roboto 3 is OFL-1.1, so the OFL-only rule holds |
| Pilcrow Math Text Greek, Pilcrow Math Text Cyrillic (from CMU Serif Roman, CTAN `cm-unicode` 0.7.0) | `app/src/main/assets/org/scilab/forge/jlatexmath/fonts/jlm_pilcrowtext_{greek,cyrillic}.ttf` | OFL-1.1 | PERMISSIVE | ✅ `licenses/fonts/OFL-PilcrowMathText.txt` (upstream `OFL.txt`, verbatim) | **Yes**: converted to TrueType outlines and subset to the Greek and Cyrillic blocks by `docs/tools/m197-genpkg.py`, for JLaTeXMath's `\text{}` letters (M-197). The licence reserves the family name "Computer Modern Unicode fonts", so the subset is renamed: neither its name table nor its file names use "Computer Modern Unicode" or "CMU". The JLaTeXMath package XML beside them is generated by the same script, not copied from upstream |

**OFL-1.1 conditions (all satisfied):** ⚠️ the OFL license text must accompany the distribution – ✅ included in `licenses/fonts/` and surfaced in-app; ⚠️ the fonts' **Reserved Font Names** must not be used for modified glyphs – the two modified fonts (Pilcrow Serif, Pilcrow Math Text) carry their own names, the others are unmodified, and lowercasing a *filename* for Android resource rules is not a font modification and does not trigger the Reserved Font Name clause. The OFL permits bundling fonts inside distributed software.

**Status:** ✅ All seven fonts have OFL-1.1 license texts in `licenses/fonts/` (Source Serif 4, JetBrains Mono, IBM Plex Mono, Merriweather, Atkinson Hyperlegible, Roboto, Pilcrow Math Text) and are surfaced in the in-app Open-source Licenses screen (native Compose modal). If any TTF was actually re-hinted/subset, confirm the internal font name was changed to avoid the Reserved Font Name. Pilcrow Serif (today's Source Serif 4 subset plus letters from 4.005R) and Pilcrow Math Text (a subset) are the two modified fonts, and both are renamed (rows above). Pilcrow Math Text's in-app entry shows the upstream `OFL.txt` with its copyright lines, from `app/src/main/assets/licenses/OFL-PilcrowMathText.txt`.

---

## 4. Vendored source (manual – copied into the repo, not via Gradle)

| Path | Origin | SPDX | Tier | Notes |
|------|--------|------|------|-------|
| `app/src/main/assets/textmate/markdown/markdown.tmLanguage.json` | `microsoft/vscode-markdown-tm-grammar` (commit `0812fc4`, recorded in the file's `version` field) | MIT | PERMISSIVE | TextMate grammar used by the Sora editor for Markdown syntax highlighting. One regex changed so joni compiles it: the `strikethrough` rule's closing check moved before the closing run, same condition (NEW-27). License text: ✅ `licenses/MIT-VSCode-Markdown-Grammar.txt`. |
| `app/src/main/assets/textmate/shellscript/shell-unix-bash.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/shellscript/syntaxes/`; converted from `jeff-hykin/better-shell-syntax` `35020b0` (recorded in the file's `version` field) | MIT | PERMISSIVE | Reader colours for `sh`/`bash`/`shell`/`zsh` fences (M-136). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-Shell-Grammar.txt` (VS Code + upstream). |
| `app/src/main/assets/textmate/typescript/TypeScript.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/typescript-basics/syntaxes/`; converted from `microsoft/TypeScript-TmLanguage` `48f6086` | MIT | PERMISSIVE | Reader colours for `ts`/`typescript` fences (M-136). One regex changed so joni compiles it: two redundant look-behind alternatives dropped from the `using` declaration's `end` (NEW-27). License text: ✅ `app/src/main/assets/licenses/MIT-TypeScript-Grammar.txt`. |
| `app/src/main/assets/textmate/rust/rust.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/rust/syntaxes/`; converted from `dustypomerleau/rust-syntax` `ca34cf3` | MIT | PERMISSIVE | Reader colours for `rs`/`rust` fences (M-136). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-Rust-Grammar.txt`. |
| `app/src/main/assets/textmate/ruby/ruby.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/ruby/syntaxes/`; converted from `Shopify/ruby-lsp` `e044408` | MIT | PERMISSIVE | Reader colours for `rb`/`ruby` fences (M-136). One regex changed so joni compiles it: the block-parameter `begin`'s `{\s+`/`do\s+` look-behinds spelled out for one to four whitespace characters (NEW-27). License text: ✅ `app/src/main/assets/licenses/MIT-Ruby-Grammar.txt`. |
| `app/src/main/assets/textmate/powershell/powershell.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/powershell/syntaxes/`; converted from `PowerShell/EditorSyntax` `23eed76`, which carries a third-party notice for Guillermo López-Anglada's Sublime Text PowerShell package | MIT | PERMISSIVE | Reader colours for `powershell`/`ps`/`ps1`/`pwsh`/`posh` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-PowerShell-Grammar.txt` (VS Code, EditorSyntax, and its third-party notice). |
| `app/src/main/assets/textmate/bat/batchfile.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/bat/syntaxes/`; converted from `mmims/language-batchfile` `6154ae2` | MIT | PERMISSIVE | Reader colours for `bat`/`batch`/`cmd`/`batchfile` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-Batch-Grammar.txt`. |
| `app/src/main/assets/textmate/julia/julia.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/julia/syntaxes/`; converted from `JuliaEditorSupport/atom-language-julia` `dbaa993`, itself based on `JuliaLang/Julia.tmbundle` | MIT | PERMISSIVE | Reader colours for `julia`/`jl` fences (M-243). Unmodified; one pattern (the `as` keyword's look-behind) does not compile in joni, so `as` stays plain. License text: ✅ `app/src/main/assets/licenses/MIT-Julia-Grammar.txt` (VS Code, atom-language-julia's MIT "Expat", Julia.tmbundle). |
| `app/src/main/assets/textmate/docker/docker.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/docker/syntaxes/`; from `moby/moby` `c2029cb`, `contrib/syntax/textmate/Docker.tmbundle` | Apache-2.0 (VS Code's wrapper MIT) | PERMISSIVE | Reader colours for `dockerfile`/`docker`/`containerfile` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/Apache-Docker-Grammar.txt` (VS Code's MIT, moby's NOTICE in full, moby's Apache-2.0 LICENSE). |
| `app/src/main/assets/textmate/graphql/graphql.json` | `graphql/graphiql` `e19ba2d`, `packages/vscode-graphql-syntax/grammars/` | MIT | PERMISSIVE | Reader colours for `graphql`/`gql` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-GraphQL-Grammar.txt`. |
| `app/src/main/assets/textmate/http/http.tmLanguage.json` | `Huachao/vscode-restclient` `0773d56`, `syntaxes/` | MIT | PERMISSIVE | Reader colours for `http`/`rest` fences (M-243). Unmodified; its embedded JSON and XML bodies stay plain (those grammars do not ship). License text: ✅ `app/src/main/assets/licenses/MIT-HTTP-Grammar.txt`. |
| `app/src/main/assets/textmate/csv/csv.tmLanguage.json`, `…/csv/tsv.tmLanguage.json` | `mechatroner/vscode_rainbow_csv` `82f1b82`, `syntaxes/` | MIT | PERMISSIVE | Reader colours for `csv` and `tsv` fences (M-243). Unmodified; the reader maps its column scopes to its own colour cycle. License text: ✅ `app/src/main/assets/licenses/MIT-CSV-Grammar.txt`. |
| `app/src/main/assets/textmate/regex/MagicRegExp.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/python/syntaxes/`; converted from `MagicStack/MagicPython` `c9b3409` | MIT | PERMISSIVE | Reader colours for `regex`/`regexp` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-Regex-Grammar.txt`. |
| `app/src/main/assets/textmate/toml/toml.tmLanguage.json` | `tamasfe/taplo` `08f343b`, `editors/vscode/`; 18 of its 30 distinct regexes also appear in `oovm/vscode-toml` (MPL-2.0, `e9edfdb`) | MIT AND MPL-2.0 | WEAK COPYLEFT (MPL-2.0: file-level; the grammar ships unmodified as source in the APK and in this public repository, with the full MPL-2.0 text in its notice) | Reader colours for `toml` fences (M-243). Unmodified. License text: ✅ `app/src/main/assets/licenses/MIT-MPL-TOML-Grammar.txt` (Taplo's MIT; oovm/vscode-toml's authors and the full MPL-2.0 text). The repository also keeps that MPL-2.0 text as `licenses/MPL-2.0.txt`, which the licence test compares the notice against. |
| `app/src/main/assets/textmate/r/r.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/r/syntaxes/`; converted from `REditorSupport/vscode-R-syntax` `b199996`, which continues `REditorSupport/vscode-R` `b0781fe` (MIT), converted from `randy3k/R-Extended` (no licence of its own; the same file ships in `randy3k/R-Box` `dfff2aa` under MIT), which draws on `textmate/r.tmbundle` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `r`/`rscript` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-R-Grammar.txt` (VS Code, vscode-R-syntax, vscode-R, R-Box, r.tmbundle). |
| `app/src/main/assets/textmate/php/php.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/php/syntaxes/`; converted from `KapitanOczywisty/language-php` `d94fd6b`, itself derived from `textmate/php.tmbundle` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `php` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-PHP-Grammar.txt` (VS Code, language-php (with its own TextMate-bundle note), php.tmbundle). |
| `app/src/main/assets/textmate/ini/ini.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/ini/syntaxes/`; converted from `textmate/ini.tmbundle` `2af0cbb` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `ini`/`cfg`/`dosini` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-INI-Grammar.txt` (VS Code, ini.tmbundle). |
| `app/src/main/assets/textmate/lua/lua.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/lua/syntaxes/`; converted from `sumneko/lua.tmbundle` `b295d83` (MIT), a continuation of `textmate/lua.tmbundle` `8ae5641` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `lua` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-Lua-Grammar.txt` (VS Code, sumneko/lua.tmbundle, textmate/lua.tmbundle). |
| `app/src/main/assets/textmate/perl/perl.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/perl/syntaxes/`; converted from `textmate/perl.tmbundle` `a85927a` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `perl`/`pl` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-Perl-Grammar.txt` (VS Code, perl.tmbundle). |
| `app/src/main/assets/textmate/jsonc/JSONC.tmLanguage.json` | `microsoft/vscode` `21232ac`, `extensions/json/syntaxes/`; converted from `microsoft/vscode-JSON.tmLanguage` `9bd83f1` (MIT), which builds on `textmate/json.tmbundle` | MIT AND TextMate Bundle License | PERMISSIVE | Reader colours for `jsonc` fences (NEW-35). Unmodified. The TextMate bundles publish no copyright line; the notice uses the `<bundle> project authors` form VS Code's notices use. License text: ✅ `app/src/main/assets/licenses/MIT-TMBundle-JSONC-Grammar.txt` (VS Code, vscode-JSON.tmLanguage, json.tmbundle). |
| `assets/mermaid/mermaid.min.js` (generated at build time, not in the repo) | npm `mermaid@11.17.2`, tarball SHA-256 `6ad2f42c3fc26bbf9e45cbb6d11898972573ea52b33a5f4ff51952899f950ffd`, fetched and checked by `app/build.gradle.kts` (section "Offline Mermaid") | MIT | PERMISSIVE | The Mermaid diagram engine, run in the app's one hidden WebView to draw diagrams offline (M-70). Shipped unmodified. Inlined dependencies, all permissive: MIT (most, e.g. cytoscape, dagre-d3-es, dayjs, marked, khroma, roughjs, stylis, uuid, katex, langium, lodash-es, @braintree/sanitize-url, es-toolkit), ISC (d3 modules), BSD-3-Clause (d3-sankey and the older d3-array 2, d3-path 1 and d3-shape 1 it pulls in, d3-ease, rw), Apache-2.0 (chevrotain), MPL-2.0 OR Apache-2.0 (DOMPurify; Apache-2.0 elected), Unlicense (robust-predicates). License text: ✅ `assets/licenses/MIT-Mermaid.txt` (the package's own LICENSE, extracted at build time); licence texts of every inlined library: ✅ `app/src/main/assets/licenses/Mermaid-Bundled-Notices.txt` (generated from the npm trees of mermaid 11.17.2 and of langium 4.2.1 / chevrotain 11.1.2, which @mermaid-js/parser pre-bundles). Also listed, at the bundle's exact versions: path-browserify 1.0.1 (MIT, inside vscode-uri's build) and the other source-map packages the npm tree carries at a newer version, and the bundle's own preserved legal comments (DOMPurify, Lodash, cytoscape's Thenable, jQuery event, Bezier and Runge-Kutta notices) in a final section (S8-A68). Bumping: change version and hash together, then re-run `docs/tools/mermaid-notices.py` (see its header), update `app/src/test/resources/mermaid-bundled-packages.txt` and the notices file from its output, and re-check these licences. |
| `app/src/main/assets/emoji/shortcodes.tsv` | `github/gemoji` `v4.1.0` (`5476a66`), `db/emoji.json` | MIT | PERMISSIVE | The reader's `:shortcode:` names (M-247). Converted, not copied: every alias with its emoji, one per line, by `docs/tools/gemoji-to-shortcodes.py`; the header line records the tag and commit. License text: ✅ `app/src/main/assets/licenses/MIT-Gemoji.txt`. |
| `app/src/main/assets/textmate/md-dark.json` | Own work (`"name": "Pilcrow Dark"`) | n/a (first-party) | – | Editor color theme authored for this project; no third-party obligation. |
| `app/src/main/assets/textmate/md-amoled.json` | Own work (`"name": "PilcrowMD AMOLED"`) | n/a (first-party) | – | Editor color theme for the AMOLED theme (M-92): `md-dark.json` with a black background and warm off-white text; no third-party obligation. |

The Mermaid row is the one entry not copied into the repository: the build downloads it and refuses it unless the hash matches, so `app/build.gradle.kts` is the record of which file ships.

No vendored Kotlin/Java source was found – `app/src/main/java/**` is first-party (no copied-in third-party files, no foreign license headers). The Prism syntax grammars are generated at build time by `io.noties:prism4j-bundler` (kapt) and derive from PrismJS (MIT); the shipped runtime artifact is `io.noties:prism4j` (Apache-2.0, in §5).

**Status:** ✅ MIT license text + copyright for the VSCode Markdown grammar is documented in `licenses/MIT-VSCode-Markdown-Grammar.txt` and included in the in-app Open-source Licenses screen. The four reader grammars (M-136) have their VS Code and upstream texts in `app/src/main/assets/licenses/MIT-{Shell,TypeScript,Rust,Ruby}-Grammar.txt`; each has a curated MIT entry in the in-app screen whose detail view shows that file, copyright lines included (NEW-26). The nine M-243 grammar notices follow the same pattern, one curated entry each (CSV and TSV share one), in `app/src/main/assets/licenses/MIT-{PowerShell,Batch,Julia,GraphQL,HTTP,CSV,Regex}-Grammar.txt`, `Apache-Docker-Grammar.txt` and `MIT-MPL-TOML-Grammar.txt` (NEW-28). The six NEW-35 grammars (R, PHP, INI, Lua, Perl, JSONC), each derived from a TextMate bundle, have one curated `MIT AND TextMate Bundle License` entry each, in `app/src/main/assets/licenses/MIT-TMBundle-{R,PHP,INI,Lua,Perl,JSONC}-Grammar.txt`; the licence test compares their bundle text against `licenses/TextMate-Bundle-License.txt`, which is not shipped.

---

## 4a. In-app Open-source Licenses screen

**Purpose:** Native Compose modal accessible from Settings → About → "Open source licenses ›" row. Displays all 121 runtime dependencies from the bundled JSON report, plus 29 curated entries (7 fonts, 20 vendored-grammar notices, Mermaid, 1 emoji-data notice). Each entry is tappable to view full license text.

**Implementation:**
- **Screen file:** `app/src/main/java/com/pilcrowmd/ui/components/LicensesScreen.kt` (native Compose, zero WebView)
- **JSON source:** `app/src/main/assets/open_source_licenses.json` (bundled by license plugin task dependency: `licenseDebugReport → mergeDebugAssets`, `licenseReleaseReport → mergeReleaseAssets`)
- **Bundled license texts:** `app/src/main/assets/licenses/{OFL-1.1,Apache-2.0,MIT,LGPL-2.1,GPL-2.0-Classpath-Exception}.txt`; the reader grammars' own notices, `MIT-{Shell,TypeScript,Rust,Ruby}-Grammar.txt` (M-136), the nine M-243 notices and the six NEW-35 notices listed in §3; the formula text fonts' notice, `OFL-PilcrowMathText.txt` (M-197); Mermaid's `MIT-Mermaid.txt` (generated at build time from the npm package) and `Mermaid-Bundled-Notices.txt` (M-70); the gemoji notice, `MIT-Gemoji.txt` (M-247)
- **Curated entries (always shown, never skipped):**
  - 7 fonts (all OFL-1.1): Source Serif 4, JetBrains Mono, IBM Plex Mono, Merriweather, Atkinson Hyperlegible, Roboto, Pilcrow Math Text Greek and Cyrillic (subset of CMU Serif, M-197)
  - 5 grammars (MIT): VSCode Markdown TextMate Grammar; the Shell, TypeScript, Rust and Ruby TextMate grammars (M-136)
  - 9 grammar notices (M-243): PowerShell, Batch File, Julia, GraphQL, HTTP, CSV and TSV, Regular Expression (MIT); Dockerfile (Apache-2.0 AND MIT); TOML (MIT AND MPL-2.0)
  - 6 grammar notices (NEW-35, MIT AND TextMate Bundle License): R, PHP, INI, Lua, Perl, JSON with Comments
  - 1 Mermaid (MIT, M-70): its detail view shows `licenses/MIT-Mermaid.txt`, then the licence text of every library inlined in `mermaid.min.js` from `licenses/Mermaid-Bundled-Notices.txt` (read off the main thread, shown as a lazy list)
  - 1 data notice (M-247, MIT): Emoji shortcode names (gemoji)
- **Special notes displayed in detail view:**
  - **jlatexmath:** "Note: This library is licensed under GPLv2 with the Classpath Exception, which permits linking into other applications. See the full license text for details."
  - **Sora Editor:** "Note: Sora Editor is licensed under LGPL-2.1 and used as an unmodified binary dependency. The app's full source code and the exact dependency version are published, so users may rebuild the app with a modified editor if they wish."

**Graceful degradation (never crashes):**
- If JSON parsing fails: show curated entries only, skip JSON deps, never crash.
- If a license-text file is missing/malformed: show "License text not available — see LICENSES.md" instead of crashing.

**Navigation:**
- Main screen → Settings (modal, independent from other modals via `rememberSaveable`)
- Settings → expand About card → tap "Open source licenses ›" row
- Opens LicensesScreen (full-screen modal, replaces Settings)
- Tap dependency row → shows license-text detail
- Back button → returns to list
- Close button → returns to main screen / Welcome screen

**Design:**
- Token-driven colors only (`PilcrowColors.*`); no hardcoded hex
- Matches SettingsScreen styling (border, rounded corners, padding)
- LazyColumn for efficient scrolling
- Tappable rows with ChevronRight affordance
- Responsive to the font-scale preference (inherited from theme tokens)

---

## 5. All shipped runtime dependencies (release variant)

121 dependencies, from `licenseReleaseReport.json`. Flagged (non-permissive) rows first.

| Dependency (group:artifact) | Version | SPDX | Tier |
|------------------------------|---------|------|------|
| ru.noties:jlatexmath-android | 0.2.0 | GPL-2.0-only *(POM declaration; upstream ships GPLv2-**with**-Classpath-Exception – see §2)* | STRONG COPYLEFT *(linking permitted by the Classpath Exception)* |
| io.github.rosemoe:editor | 0.24.5 | LGPL-2.1-only | WEAK COPYLEFT |
| io.github.rosemoe:language-textmate | 0.24.5 | LGPL-2.1-only | WEAK COPYLEFT |
| org.eclipse.jdt:org.eclipse.jdt.annotation | 2.4.100 | EPL-2.0 | WEAK COPYLEFT |
| androidx.activity:activity | 1.9.3 | Apache-2.0 | PERMISSIVE |
| androidx.activity:activity-compose | 1.9.3 | Apache-2.0 | PERMISSIVE |
| androidx.activity:activity-ktx | 1.9.3 | Apache-2.0 | PERMISSIVE |
| androidx.annotation:annotation-experimental | 1.4.1 | Apache-2.0 | PERMISSIVE |
| androidx.annotation:annotation-jvm | 1.9.1 | Apache-2.0 | PERMISSIVE |
| androidx.appcompat:appcompat-resources | 1.6.1 | Apache-2.0 | PERMISSIVE |
| androidx.arch.core:core-common | 2.2.0 | Apache-2.0 | PERMISSIVE |
| androidx.arch.core:core-runtime | 2.2.0 | Apache-2.0 | PERMISSIVE |
| androidx.autofill:autofill | 1.0.0 | Apache-2.0 | PERMISSIVE |
| androidx.collection:collection-jvm | 1.5.0 | Apache-2.0 | PERMISSIVE |
| androidx.collection:collection-ktx | 1.5.0 | Apache-2.0 | PERMISSIVE |
| androidx.compose.animation:animation-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.animation:animation-core-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.animation:animation-core-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.animation:animation-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.foundation:foundation-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.foundation:foundation-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.foundation:foundation-layout-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.foundation:foundation-layout-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material3:material3-android | 1.3.1 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material3:material3-desktop | 1.3.1 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-icons-core-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-icons-core-desktop | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-icons-extended-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-icons-extended-desktop | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-ripple-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.material:material-ripple-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.runtime:runtime-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.runtime:runtime-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.runtime:runtime-saveable-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.runtime:runtime-saveable-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-geometry-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-geometry-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-graphics-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-graphics-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-text-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-text-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-tooling-preview-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-tooling-preview-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-unit-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-unit-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-util-android | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-util-jvmstubs | 1.7.5 | Apache-2.0 | PERMISSIVE |
| androidx.concurrent:concurrent-futures | 1.1.0 | Apache-2.0 | PERMISSIVE |
| androidx.core:core | 1.13.1 | Apache-2.0 | PERMISSIVE |
| androidx.core:core-ktx | 1.13.1 | Apache-2.0 | PERMISSIVE |
| androidx.customview:customview | 1.0.0 | Apache-2.0 | PERMISSIVE |
| androidx.customview:customview-poolingcontainer | 1.0.0 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-android | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-core-android | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-core-jvm | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-core-okio-jvm | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-jvm | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-preferences-android | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-preferences-core-jvm | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.datastore:datastore-preferences-jvm | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.emoji2:emoji2 | 1.3.0 | Apache-2.0 | PERMISSIVE |
| androidx.exifinterface:exifinterface | 1.3.7 | Apache-2.0 | PERMISSIVE |
| androidx.graphics:graphics-path | 1.0.1 | Apache-2.0 | PERMISSIVE |
| androidx.interpolator:interpolator | 1.0.0 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-common-java8 | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-common-jvm | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-livedata-core | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-process | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-runtime-android | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-runtime-compose-android | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-runtime-desktop | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-runtime-ktx-android | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-android | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-compose-android | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-compose-desktop | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-desktop | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-ktx | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.lifecycle:lifecycle-viewmodel-savedstate | 2.8.7 | Apache-2.0 | PERMISSIVE |
| androidx.profileinstaller:profileinstaller | 1.3.1 | Apache-2.0 | PERMISSIVE |
| androidx.recyclerview:recyclerview | 1.3.2 | Apache-2.0 | PERMISSIVE |
| androidx.savedstate:savedstate | 1.2.1 | Apache-2.0 | PERMISSIVE |
| androidx.savedstate:savedstate-ktx | 1.2.1 | Apache-2.0 | PERMISSIVE |
| androidx.startup:startup-runtime | 1.1.1 | Apache-2.0 | PERMISSIVE |
| androidx.tracing:tracing | 1.0.0 | Apache-2.0 | PERMISSIVE |
| androidx.vectordrawable:vectordrawable | 1.1.0 | Apache-2.0 | PERMISSIVE |
| androidx.vectordrawable:vectordrawable-animated | 1.1.0 | Apache-2.0 | PERMISSIVE |
| androidx.versionedparcelable:versionedparcelable | 1.1.1 | Apache-2.0 | PERMISSIVE |
| com.atlassian.commonmark:commonmark | 0.13.0 | BSD-2-Clause | PERMISSIVE |
| com.atlassian.commonmark:commonmark-ext-gfm-strikethrough | 0.13.0 | BSD-2-Clause | PERMISSIVE |
| com.atlassian.commonmark:commonmark-ext-gfm-tables | 0.13.0 | BSD-2-Clause | PERMISSIVE |
| com.google.code.gson:gson | 2.13.2 | Apache-2.0 | PERMISSIVE |
| com.google.errorprone:error_prone_annotations | 2.41.0 | Apache-2.0 | PERMISSIVE |
| com.google.guava:listenablefuture | 1.0 | Apache-2.0 | PERMISSIVE |
| com.squareup.okhttp3:okhttp | 4.12.0 | Apache-2.0 | PERMISSIVE |
| com.squareup.okio:okio-jvm | 3.9.0 | Apache-2.0 | PERMISSIVE |
| io.coil-kt:coil | 2.7.0 | Apache-2.0 | PERMISSIVE |
| io.coil-kt:coil-base | 2.7.0 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:core | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:ext-latex | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:ext-strikethrough | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:ext-tables | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:ext-tasklist | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:html | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:inline-parser | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:linkify | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:recycler | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties.markwon:syntax-highlight | 4.6.2 | Apache-2.0 | PERMISSIVE |
| io.noties:prism4j | 2.0.0 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin:kotlin-android-extensions-runtime | 1.9.22 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin:kotlin-parcelize-runtime | 1.9.22 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin:kotlin-stdlib | 2.3.10 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin:kotlin-stdlib-jdk7 | 1.8.21 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin:kotlin-stdlib-jdk8 | 1.8.21 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.8.1 | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm | 1.8.1 | Apache-2.0 | PERMISSIVE |
| org.jetbrains:annotations | 23.0.0 | Apache-2.0 | PERMISSIVE |
| org.jruby.jcodings:jcodings | 1.0.64 | MIT | PERMISSIVE |
| org.jruby.joni:joni | 2.2.7 | MIT | PERMISSIVE |
| org.snakeyaml:snakeyaml-engine | 3.0.1 | Apache-2.0 | PERMISSIVE |

> Note on the `*-jvmstubs` / `*-desktop` Compose entries: these are Compose-multiplatform stub coordinates that the BOM resolves; the Android `*-android` variants are what actually execute on device. All are Apache-2.0 regardless.

---

## 6. Build-time-only components (NOT distributed – completeness only)

These are Gradle plugins, annotation processors, and test/debug dependencies. They are **not packaged into the release APK**, so they impose **no distribution obligation** on the shipped app. Licenses below are from declared metadata / general knowledge (the release report does not cover them by design).

| Component | Version | Scope | License (approx.) | Tier (informational) |
|-----------|---------|-------|-------------------|----------------------|
| com.android.application (AGP) | 8.7.3 | Gradle plugin | Apache-2.0 | PERMISSIVE |
| org.jetbrains.kotlin (android/compose) | 2.3.10 | Gradle plugin | Apache-2.0 | PERMISSIVE |
| org.jlleitschuh.gradle.ktlint | 14.2.0 | Gradle plugin | MIT | PERMISSIVE |
| io.gitlab.arturbosch.detekt | 1.23.8 | Gradle plugin | Apache-2.0 | PERMISSIVE |
| io.github.takahirom.roborazzi (plugin) | 1.63.0 | Gradle plugin | Apache-2.0 | PERMISSIVE |
| com.jaredsburrows.license | 0.9.8 | Gradle plugin (this tooling) | Apache-2.0 | PERMISSIVE |
| io.noties:prism4j-bundler | 2.0.0 | kapt (annotation processor) | Apache-2.0 | PERMISSIVE |
| com.squareup.leakcanary:leakcanary-android | 2.14 | debugImplementation | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-tooling | (BOM 2024.10.01) | debugImplementation | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-test-manifest | (BOM 2024.10.01) | debugImplementation | Apache-2.0 | PERMISSIVE |
| junit:junit | 4.13.2 | testImplementation | EPL-1.0 | WEAK COPYLEFT (test-only, not shipped) |
| org.robolectric:robolectric | 4.16.1 | testImplementation | MIT | PERMISSIVE |
| io.github.takahirom.roborazzi:roborazzi(-compose) | 1.63.0 | testImplementation | Apache-2.0 | PERMISSIVE |
| androidx.compose.ui:ui-test-junit4 | (BOM 2024.10.01) | testImplementation | Apache-2.0 | PERMISSIVE |
| androidx.test:runner | 1.5.0 | androidTestImplementation | Apache-2.0 | PERMISSIVE |
| androidx.test:rules | 1.5.0 | androidTestImplementation | Apache-2.0 | PERMISSIVE |

The only non-permissive build-time item is **JUnit 4 (EPL-1.0)** – test scope, never in the APK, so not distribution-relevant.

### 6a. Test-only fixtures (NOT distributed)

The round-trip tests keep third-party files under `app/src/test/resources/roundtrip/`, byte-for-byte as
downloaded and unmodified: the **CommonMark and GFM specs** (CC BY-SA 4.0) and six project READMEs (MIT,
Apache-2.0, Unlicense, GPL-2.0-or-later). They are test resources, **not packaged into the APK**. Each file's
source, revision, licence and copyright line are in
[`app/src/test/resources/roundtrip/README.md`](app/src/test/resources/roundtrip/README.md).

---

## 7. How to regenerate

```bash
./gradlew :app:licenseReleaseReport
# Outputs: app/build/reports/licenses/licenseReleaseReport.{json,csv,txt}
```

The plugin's default "copy HTML report into `src/main/assets/`" behavior is **disabled** in `app/build.gradle.kts` (`copyHtmlReportToAssets = false`) so the report is never bundled into the shipped APK. Fonts and vendored source (§3–§4) are manual and must be re-checked when font files or `assets/` change.
