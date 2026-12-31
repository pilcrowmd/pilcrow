// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.ui.theme.mdColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * LicensesScreen: Native Compose modal displaying all third-party dependencies and their licenses.
 *
 * Loads dependency list from bundled JSON (121 runtime deps) + 26 curated entries (5 fonts + 20 vendored grammars
 * + Mermaid).
 * Tappable rows → detail view with full license text. Token-colored. Graceful degradation on missing assets.
 */
@Composable
fun LicensesScreen(modifier: Modifier = Modifier, onClose: () -> Unit) {
    val context = LocalContext.current
    var selectedLicense by rememberSaveable { mutableStateOf<License?>(null) }
    // S8-A38: system Back from a licence's page goes to the list, as its arrow does. Registered here,
    // after MainScreen's handler, so it answers first; off on the list, where MainScreen's answers.
    BackHandler(enabled = selectedLicense != null) { selectedLicense = null }

    if (selectedLicense != null) {
        LicenseDetailView(
            license = selectedLicense!!,
            onBack = { selectedLicense = null },
        )
    } else {
        LicensesListView(
            modifier = modifier,
            context = context,
            onSelectLicense = { selectedLicense = it },
            onClose = onClose,
        )
    }
}

/**
 * A single license entry (from JSON or curated).
 *
 * [textAsset] names the entry's own notice file in assets (copyright lines + licence text); without
 * one, the detail view shows the generic text for [license].
 *
 * Serializable (S8-A165, F-05): the open licence is kept with `rememberSaveable`, which can only save
 * what a Bundle takes; without it, rotating or leaving the app on a licence's page crashed.
 */
data class License(
    val name: String,
    val version: String? = null,
    val license: String,
    val description: String? = null,
    val textAsset: String? = null,
) : java.io.Serializable

/**
 * Licenses list (LazyColumn of all deps + curated entries).
 */
@Composable
fun LicensesListView(
    modifier: Modifier = Modifier,
    context: Context,
    onSelectLicense: (License) -> Unit,
    onClose: () -> Unit,
) {
    val c = mdColors()
    val dependencies = remember(context) { loadDependencies(context) }
    val listTitle = stringResource(R.string.licenses_pane_title)

    Column(
        modifier = modifier
            .fillMaxSize()
            // M-309: TalkBack speaks the pane title when the screen appears.
            .semantics { paneTitle = listTitle }
            .systemBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .background(c.primaryBackground),
    ) {
        // One scrolling list holds the title, the app's own notice, the section 7 permission and the rows,
        // so a large font or landscape cannot leave the rows without a viewport.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.licenses_title),
                        color = c.primaryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        // The rest of the width, so a long title wraps and never squeezes the arrow.
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                    )
                    // The list's side padding leaves 16 dp to the icon; its touch area reaches 12 dp into it.
                    LeaveArrow(stringResource(R.string.licenses_close), onClose, Modifier.offset(x = 12.dp))
                }
            }

            // The app's OWN license (GPL-3.0-or-later) — kept distinct from the third-party notices below.
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.secondarySurface)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = "PilcrowMD",
                        color = c.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(R.string.licenses_app_notice),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.licenses_third_party_notice),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
            }

            // The GPLv3 section 7 permission for EPL-2.0 libraries, as the repo file words it.
            item {
                val exception = remember(context) { loadLicenseException(context) }
                if (exception.isNotEmpty()) {
                    Text(
                        text = exception,
                        color = c.secondaryText,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.secondarySurface)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    )
                }
            }
            items(dependencies) { license ->
                LicenseRowItem(
                    license = license,
                    onSelect = { onSelectLicense(license) },
                )
            }
        }
    }
}

/** The arrow that leaves a licence screen: a 24 dp icon in a 48 dp button (S8-A194). */
@Composable
private fun LeaveArrow(name: String, onClick: () -> Unit, modifier: Modifier) {
    ButtonName(name, modifier) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = name,
                tint = mdColors().secondaryText,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * A single license row (clickable).
 */
@Composable
fun LicenseRowItem(license: License, onSelect: () -> Unit) {
    val c = mdColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.secondarySurface)
            .clickable(role = Role.Button) { onSelect() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = license.name,
                color = c.primaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            if (license.version != null) {
                Text(
                    text = stringResource(R.string.licenses_version_and_license, license.version, license.license),
                    color = c.secondaryText,
                    fontSize = 12.sp,
                )
            } else {
                Text(
                    text = license.license,
                    color = c.secondaryText,
                    fontSize = 12.sp,
                )
            }
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = c.secondaryText,
            modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * Detail view: shows full license text for a selected dependency.
 */
@Composable
fun LicenseDetailView(license: License, onBack: () -> Unit) {
    val c = mdColors()
    val context = LocalContext.current
    val licenseText = licenseTextFor(context, license)

    Column(
        modifier = Modifier
            .fillMaxSize()
            // M-309: the page is named by the licence it shows.
            .semantics { paneTitle = license.name }
            .systemBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .background(c.primaryBackground),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(
                    text = license.name,
                    color = c.primaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (license.version != null) {
                    Text(
                        text = stringResource(R.string.licenses_version_and_license, license.version, license.license),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        text = license.license,
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
            }
            LeaveArrow(stringResource(R.string.licenses_back), onBack, Modifier.offset(x = 12.dp))
        }

        Spacer(modifier = Modifier.height(8.dp))

        // License text (scrollable)
        val panel = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.secondarySurface)
            .padding(12.dp)
        if (license.textAsset == MERMAID_LICENSE_ASSET) {
            MermaidLicenseText(licenseText, panel)
            return@Column
        }
        Box(modifier = panel.verticalScroll(rememberScrollState())) {
            Column {
                Text(
                    text = licenseText,
                    color = c.primaryText,
                    fontSize = 11.sp,
                )

                // Special notes for certain licenses
                if (license.license.contains("GPL", ignoreCase = true)) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.licenses_gpl_note),
                        color = c.primaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (license.name.contains("Sora", ignoreCase = true)) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.licenses_sora_note),
                        color = c.primaryText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * Mermaid's own licence, then the licence texts of the libraries inlined in mermaid.min.js (M-70).
 * Those run to thousands of lines, so they are read once, off the main thread, and laid out lazily,
 * one library at a time.
 */
@Composable
private fun MermaidLicenseText(licenseText: String, modifier: Modifier) {
    val c = mdColors()
    val context = LocalContext.current
    val notices by produceState(initialValue = emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(MERMAID_BUNDLED_NOTICES).bufferedReader().use { it.readText() }
            }.getOrNull()?.split(NOTICE_SECTION_START).orEmpty()
        }
    }
    LazyColumn(modifier = modifier) {
        item { Text(text = licenseText, color = c.primaryText, fontSize = 11.sp) }
        items(notices) { section ->
            Text(
                text = section,
                color = c.primaryText,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/** Splits the notices before each library's opening rule (a rule line followed by its name line). */
private val NOTICE_SECTION_START = Regex("\n(?==+\n[^=\n])")

/** Mermaid's LICENSE, copied from the npm package into assets at build time (M-70). */
private const val MERMAID_LICENSE_ASSET = "licenses/MIT-Mermaid.txt"

/** The libraries inlined in mermaid.min.js and their licences, shown under Mermaid's own. */
private const val MERMAID_BUNDLED_NOTICES = "licenses/Mermaid-Bundled-Notices.txt"

/**
 * The reader's TextMate grammars (M-136, M-243, NEW-35). Each shows its own notice file, so the copyright
 * lines on screen are the ones the app ships, not a copy that can drift.
 */
private val READER_GRAMMAR_LICENSES = listOf(
    // M-136, from VS Code.
    License(
        name = "Shell TextMate Grammar (better-shell-syntax)",
        license = "MIT",
        textAsset = "licenses/MIT-Shell-Grammar.txt",
    ),
    License(
        name = "TypeScript TextMate Grammar",
        license = "MIT",
        textAsset = "licenses/MIT-TypeScript-Grammar.txt",
    ),
    License(
        name = "Rust TextMate Grammar (rust-syntax)",
        license = "MIT",
        textAsset = "licenses/MIT-Rust-Grammar.txt",
    ),
    License(
        name = "Ruby TextMate Grammar (ruby-lsp)",
        license = "MIT",
        textAsset = "licenses/MIT-Ruby-Grammar.txt",
    ),
    // M-243 reader grammars. Dockerfile's shows moby's NOTICE and Apache-2.0 text; TOML's names
    // MPL-2.0 as well, for the regexes it shares with oovm/vscode-toml.
    License(
        name = "PowerShell TextMate Grammar (EditorSyntax)",
        license = "MIT",
        textAsset = "licenses/MIT-PowerShell-Grammar.txt",
    ),
    License(
        name = "Batch File TextMate Grammar (language-batchfile)",
        license = "MIT",
        textAsset = "licenses/MIT-Batch-Grammar.txt",
    ),
    License(
        name = "Julia TextMate Grammar (atom-language-julia)",
        license = "MIT",
        textAsset = "licenses/MIT-Julia-Grammar.txt",
    ),
    License(
        name = "Dockerfile TextMate Grammar (moby)",
        license = "Apache-2.0 AND MIT",
        textAsset = "licenses/Apache-Docker-Grammar.txt",
    ),
    License(
        name = "GraphQL TextMate Grammar (graphiql)",
        license = "MIT",
        textAsset = "licenses/MIT-GraphQL-Grammar.txt",
    ),
    License(
        name = "HTTP TextMate Grammar (REST Client)",
        license = "MIT",
        textAsset = "licenses/MIT-HTTP-Grammar.txt",
    ),
    License(
        name = "CSV and TSV TextMate Grammars (Rainbow CSV)",
        license = "MIT",
        textAsset = "licenses/MIT-CSV-Grammar.txt",
    ),
    License(
        name = "Regular Expression TextMate Grammar (MagicPython)",
        license = "MIT",
        textAsset = "licenses/MIT-Regex-Grammar.txt",
    ),
    License(
        name = "TOML TextMate Grammar (Taplo)",
        license = "MIT AND MPL-2.0",
        textAsset = "licenses/MIT-MPL-TOML-Grammar.txt",
    ),
    // NEW-35 reader grammars, each derived from a TextMate bundle: MIT plus the bundle's licence.
    License(
        name = "R TextMate Grammar (vscode-R-syntax)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-R-Grammar.txt",
    ),
    License(
        name = "PHP TextMate Grammar (language-php)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-PHP-Grammar.txt",
    ),
    License(
        name = "INI TextMate Grammar (ini.tmbundle)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-INI-Grammar.txt",
    ),
    License(
        name = "Lua TextMate Grammar (lua.tmbundle)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-Lua-Grammar.txt",
    ),
    License(
        name = "Perl TextMate Grammar (perl.tmbundle)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-Perl-Grammar.txt",
    ),
    License(
        name = "JSON with Comments TextMate Grammar (vscode-JSON.tmLanguage)",
        license = "MIT AND TextMate Bundle License",
        textAsset = "licenses/MIT-TMBundle-JSONC-Grammar.txt",
    ),
)

/**
 * Load all dependencies from JSON + curated entries.
 * Gracefully handles missing/malformed JSON (shows curated entries only).
 */
fun loadDependencies(context: Context): List<License> {
    val curated = listOf(
        // The reading font as shipped: a renamed build of Source Serif 4 (LICENSES.md).
        License(name = "Pilcrow Serif (based on Source Serif 4)", license = "OFL-1.1"),
        License(name = "JetBrains Mono", license = "OFL-1.1"),
        License(name = "IBM Plex Mono", license = "OFL-1.1"),
        License(name = "Merriweather", license = "OFL-1.1"),
        License(name = "Atkinson Hyperlegible", license = "OFL-1.1"),
        License(name = "Roboto", license = "OFL-1.1"),
        // M-197: the Greek and Cyrillic letters inside \text{} in formulas. A renamed subset, so its
        // notice carries the original copyright lines and Reserved Font Name.
        License(
            name = "Pilcrow Math Text Greek and Cyrillic (subset of CMU Serif)",
            license = "OFL-1.1",
            textAsset = "licenses/OFL-PilcrowMathText.txt",
        ),
        License(name = "VSCode Markdown TextMate Grammar", license = "MIT"),
        License(name = "Mermaid", license = "MIT", textAsset = MERMAID_LICENSE_ASSET),
        // M-247: the reader's `:shortcode:` names, converted from gemoji's emoji list.
        License(name = "Emoji shortcode names (gemoji)", license = "MIT", textAsset = "licenses/MIT-Gemoji.txt"),
    ) + READER_GRAMMAR_LICENSES

    // Graceful degradation (Safeguard 3): a missing/malformed JSON asset yields the curated
    // entries only — runCatching keeps the broad failure handling without a generic-catch suppression.
    val jsonDeps = runCatching {
        val jsonString = context.assets.open("open_source_licenses.json")
            .bufferedReader()
            .use { it.readText() }
        val jsonArray = JSONArray(jsonString)
        (0 until jsonArray.length()).mapNotNull { index ->
            val obj = jsonArray.optJSONObject(index) ?: return@mapNotNull null
            val name = obj.optString("project", context.getString(R.string.licenses_unknown))
            val version = obj.optString("version", null).takeIf { it?.isNotBlank() == true }
            val licenses = obj.optJSONArray("licenses")
            val license = if (licenses != null && licenses.length() > 0) {
                val licenseObj = licenses.getJSONObject(0)
                licenseObj.optString("license", context.getString(R.string.licenses_unknown))
            } else {
                context.getString(R.string.licenses_unknown)
            }
            License(name = name, version = version, license = EPL_RELICENSED[name] ?: license)
        }
    }.getOrDefault(emptyList())

    // Combine curated + JSON deps, curated first
    return curated + jsonDeps
}

/**
 * The text the detail view shows for [license]: its own notice file if it has one, else the generic
 * text for its licence. A notice file that cannot be read falls back the same way (Safeguard 3).
 */
fun licenseTextFor(context: Context, license: License): String {
    val own = license.textAsset?.let { path ->
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
    }
    return own ?: loadLicenseText(context, license.license)
}

/**
 * Libraries whose POM names a licence other than the one their source files carry (LICENSES.md):
 * language-textmate's POM says LGPL-2.1, its Eclipse TM4E code is EPL-2.0.
 */
private val EPL_RELICENSED = mapOf("language-textmate" to "EPL-2.0")

/** The GPLv3 section 7 additional permission, a copy of the repository's `LICENSE-EXCEPTION`. */
private const val LICENSE_EXCEPTION_ASSET = "licenses/LICENSE-EXCEPTION.txt"

/** The additional-permission text, or empty if the asset cannot be read (Safeguard 3). */
fun loadLicenseException(context: Context): String =
    runCatching { context.assets.open(LICENSE_EXCEPTION_ASSET).bufferedReader().use { it.readText().trim() } }
        .getOrDefault("")

/**
 * Load license text from assets.
 * Gracefully handles missing/malformed files (shows fallback text, Safeguard 3).
 */
fun loadLicenseText(context: Context, licenseName: String): String {
    val fallback = context.getString(R.string.licenses_text_unavailable)
    // LGPL must be matched before GPL (LGPL strings also contain "GPL").
    val fileName = when {
        licenseName.contains("OFL", ignoreCase = true) -> "licenses/OFL-1.1.txt"
        licenseName.contains("EPL", ignoreCase = true) -> "licenses/EPL-2.0.txt"
        licenseName.contains("Apache", ignoreCase = true) -> "licenses/Apache-2.0.txt"
        licenseName.contains("MIT", ignoreCase = true) -> "licenses/MIT.txt"
        licenseName.contains("LGPL", ignoreCase = true) -> "licenses/LGPL-2.1.txt"
        licenseName.contains("GPL", ignoreCase = true) -> "licenses/GPL-2.0-Classpath-Exception.txt"
        else -> return fallback
    }
    // Graceful degradation (Safeguard 3): a missing/unreadable asset falls back, never crashes.
    return runCatching {
        context.assets.open(fileName).bufferedReader().use { it.readText() }
    }.getOrDefault(fallback)
}
