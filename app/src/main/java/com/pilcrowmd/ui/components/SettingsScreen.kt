// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 pleree

package com.pilcrowmd.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pilcrowmd.R
import com.pilcrowmd.domain.model.PdfColors
import com.pilcrowmd.domain.model.PdfMargins
import com.pilcrowmd.domain.model.ReadingWidth
import com.pilcrowmd.domain.model.StartTab
import com.pilcrowmd.domain.model.ThemeMode
import com.pilcrowmd.ui.theme.FontSet
import com.pilcrowmd.ui.theme.FontSets
import com.pilcrowmd.ui.theme.PilcrowTypography
import com.pilcrowmd.ui.theme.codeFontFeatures
import com.pilcrowmd.ui.theme.drawsCodeLigatures
import com.pilcrowmd.ui.theme.mdColors
import kotlin.math.roundToInt

/**
 * Full-screen Settings modal, reachable from the Welcome screen.
 *
 * Compact card layout grouped into APPEARANCE / INTEGRATIONS / PRO PLUGINS / ABOUT.
 * All colors come from the token layer (Safeguard 4 — no hardcoded hex).
 */
@Suppress("LongParameterList")
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    fontSetId: String = "source",
    onFontSetSelected: (String) -> Unit = {},
    previewFontScale: Float = 1.0f,
    onPreviewFontScaleChanged: (Float) -> Unit = {},
    /** S8-A159: a tablet with the file panel; false by default, so every existing golden is unchanged. */
    showReadingWidth: Boolean = false,
    readingWidth: ReadingWidth = ReadingWidth.MEDIUM,
    onReadingWidthSelected: (ReadingWidth) -> Unit = {},
    editorFontScale: Float = 1.0f,
    onEditorFontScaleChanged: (Float) -> Unit = {},
    lineNumbersEnabled: Boolean = true,
    onLineNumbersChanged: (Boolean) -> Unit = {},
    openInEditMode: Boolean = false,
    onOpenInEditModeChanged: (Boolean) -> Unit = {},
    wrapCodeLines: Boolean = false,
    onWrapCodeLinesChanged: (Boolean) -> Unit = {},
    /** GitHub #53: the stored choice. The row shows it off, and disabled, for a font set without ligatures. */
    codeLigatures: Boolean = true,
    onCodeLigaturesChanged: (Boolean) -> Unit = {},
    formattingBarEnabled: Boolean = true,
    onFormattingBarChanged: (Boolean) -> Unit = {},
    fullScreenReading: Boolean = false,
    onFullScreenReadingChanged: (Boolean) -> Unit = {},
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeSelected: (ThemeMode) -> Unit = {},
    followSystemTheme: Boolean = false,
    onFollowSystemThemeSelected: () -> Unit = {},
    nightTheme: ThemeMode = ThemeMode.DARK,
    onNightThemeSelected: (ThemeMode) -> Unit = {},
    confirmExit: Boolean = true,
    onConfirmExitChanged: (Boolean) -> Unit = {},
    pdfColors: PdfColors = PdfColors.LIGHT_FOR_PRINTING,
    onPdfColorsSelected: (PdfColors) -> Unit = {},
    pdfMargins: PdfMargins = PdfMargins.NORMAL,
    onPdfMarginsSelected: (PdfMargins) -> Unit = {},
    /** S8-A171: false in a build without the file panel, which has no tabs to start on. */
    showStartTab: Boolean = true,
    startTab: StartTab = StartTab.RECENT,
    onStartTabSelected: (StartTab) -> Unit = {},
    keepCopies: Boolean = true,
    /** S8-A211: there are copies to lose, so switching [keepCopies] off asks first. */
    hasSavedCopies: Boolean = false,
    onKeepCopiesChanged: (Boolean) -> Unit = {},
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    onAppLanguageSelected: (AppLanguage) -> Unit = {},
    appVersion: String = "",
    /** M-176: Google Play installed the app. False by default, so every existing golden is unchanged. */
    showRateCard: Boolean = false,
    onRate: () -> Unit = {},
    onClose: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
    onEmailUs: () -> Unit = {},
    onReportIssue: () -> Unit = {},
) {
    val c = mdColors()
    val screenTitle = stringResource(R.string.settings_title)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.primaryBackground)
            // M-309: TalkBack speaks the pane title when the screen appears.
            .semantics { paneTitle = screenTitle }
            .systemBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // Header — title + subtitle, circular close button.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = screenTitle,
                    style = PilcrowTypography.h3Style,
                    color = c.primaryText,
                )
                Text(
                    text = stringResource(R.string.settings_subtitle),
                    color = c.secondaryText,
                    fontSize = 12.sp,
                )
            }
            ButtonName(stringResource(R.string.settings_close)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(c.secondarySurface)
                        // M-307: without a role TalkBack reads "Close Settings" and nothing to say it acts.
                        .clickable(role = Role.Button) { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.settings_close),
                        tint = c.primaryText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ───────────── APPEARANCE ─────────────
        SectionLabel(stringResource(R.string.settings_section_appearance))

        SettingsCard {
            CardTitle(stringResource(R.string.settings_theme))
            Spacer(Modifier.height(8.dp))
            // S8-A116: Follow system sits above the fixed themes; one radio group for TalkBack.
            Column(modifier = Modifier.selectableGroup()) {
                ThemeOption(
                    icon = Icons.Outlined.BrightnessAuto,
                    label = stringResource(R.string.settings_theme_follow_system),
                    selected = followSystemTheme,
                    onClick = onFollowSystemThemeSelected,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                ThemeOptionGroup(
                    choices = THEME_CHOICES,
                    selected = themeMode.takeUnless { followSystemTheme },
                    onSelected = onThemeSelected,
                )
            }
            if (followSystemTheme) {
                Spacer(Modifier.height(14.dp))
                CardTitle(stringResource(R.string.settings_theme_at_night))
                Spacer(Modifier.height(8.dp))
                ThemeOptionGroup(
                    choices = NIGHT_THEME_CHOICES,
                    selected = nightTheme,
                    onSelected = onNightThemeSelected,
                    modifier = Modifier.selectableGroup(),
                )
            }
        }

        CardGap()
        SettingsCard {
            LanguageRow(appLanguage = appLanguage, onAppLanguageSelected = onAppLanguageSelected)
        }

        CardGap()
        SettingsCard {
            ChoiceRow(
                title = stringResource(R.string.settings_pdf_colors),
                choices = PDF_COLORS_CHOICES,
                selected = pdfColors,
                onSelected = onPdfColorsSelected,
            )
        }

        CardGap()
        SettingsCard {
            ChoiceRow(
                title = stringResource(R.string.settings_pdf_margins),
                choices = PDF_MARGINS_CHOICES,
                selected = pdfMargins,
                onSelected = onPdfMarginsSelected,
            )
        }

        CardGap()
        SettingsCard {
            CardTitle(stringResource(R.string.settings_reading_font))
            Spacer(Modifier.height(8.dp))
            FontPills(selectedId = fontSetId, onSelected = onFontSetSelected)
        }

        CardGap()
        SettingsCard {
            CardTitle(stringResource(R.string.settings_reading_text_size))
            Spacer(Modifier.height(4.dp))
            SizeControl(scale = previewFontScale, onChange = onPreviewFontScaleChanged)
            Spacer(Modifier.height(8.dp))
            // Live one-line sample in the selected reading font, sized to the preview scale.
            FontSizeSample(
                text = "The quick brown fox jumps over the lazy dog.",
                family = FontSets.byId(fontSetId).readingFamily,
                sizeSp = PilcrowTypography.PROSE_BODY_FONT_SIZE_SP * previewFontScale,
            )
        }

        // S8-A159: the tablet reader's text column. Hidden, not greyed, where it would change nothing.
        if (showReadingWidth) {
            CardGap()
            SettingsCard {
                CardTitle(stringResource(R.string.settings_reading_width))
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    READING_WIDTH_CHOICES.forEach { (width, labelRes) ->
                        ChoicePill(
                            label = stringResource(labelRes),
                            selected = width == readingWidth,
                            onClick = { onReadingWidthSelected(width) },
                        )
                    }
                }
            }
        }

        CardGap()
        SettingsCard {
            CardTitle(stringResource(R.string.settings_edit_text_size))
            Spacer(Modifier.height(4.dp))
            SizeControl(scale = editorFontScale, onChange = onEditorFontScaleChanged)
            Spacer(Modifier.height(8.dp))
            // Live one-line sample in the selected mono font, sized to the editor scale.
            val fontSet = FontSets.byId(fontSetId)
            val drawsLigatures = fontSet.drawsCodeLigatures(codeLigatures)
            FontSizeSample(
                text = "val sample = 42  // editor preview",
                family = fontSet.monoFamily,
                sizeSp = PilcrowTypography.CODE_BLOCK_FONT_SIZE_SP * editorFontScale,
                fontFeatures = codeFontFeatures(drawsLigatures),
            )
            Spacer(Modifier.height(8.dp))
            CodeLigaturesRow(
                checked = drawsLigatures,
                available = fontSet.hasLigatures,
                onCheckedChange = onCodeLigaturesChanged,
            )
        }

        CardGap()
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = lineNumbersEnabled, role = Role.Switch, onValueChange = onLineNumbersChanged),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_line_numbers))
                    Text(
                        text = stringResource(R.string.settings_line_numbers_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = lineNumbersEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        // M-90: a setting, not a per-session toggle. That distinction was made in public when the
        // request was accepted, and it is what makes this worth building at all: a toggle would
        // still be a tap on every file, which is the thing being complained about.
        CardGap()
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = openInEditMode, role = Role.Switch, onValueChange = onOpenInEditModeChanged),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_open_in_edit_mode))
                    Text(
                        text = stringResource(R.string.settings_open_in_edit_mode_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = openInEditMode,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        // M-217: the editor's formatting bar, on by default.
        CardGap()
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = formattingBarEnabled,
                        role = Role.Switch,
                        onValueChange = onFormattingBarChanged,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_formatting_bar))
                    Text(
                        text = stringResource(R.string.settings_formatting_bar_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = formattingBarEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        CardGap()
        // M-134: a setting, default OFF, because issue #8 asked for both behaviours — wrapping, and
        // keeping side-scroll. The default was promised in public; it is not a tuning knob.
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = wrapCodeLines, role = Role.Switch, onValueChange = onWrapCodeLinesChanged),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_wrap_code_lines))
                    Text(
                        text = stringResource(R.string.settings_wrap_code_lines_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = wrapCodeLines,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        CardGap()
        // S8-A41: off by default, so reading looks exactly as before until the reader asks.
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = fullScreenReading,
                        role = Role.Switch,
                        onValueChange = onFullScreenReadingChanged,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_full_screen_reading))
                    Text(
                        text = stringResource(R.string.settings_full_screen_reading_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                    Text(
                        text = stringResource(R.string.settings_full_screen_reading_hint),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = fullScreenReading,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // ───────────── GENERAL ─────────────
        SectionLabel(stringResource(R.string.settings_section_general))
        if (showStartTab) {
            SettingsCard {
                ChoiceRow(
                    title = stringResource(R.string.settings_start_tab),
                    choices = START_TAB_CHOICES,
                    selected = startTab,
                    onSelected = onStartTabSelected,
                )
            }
            CardGap()
        }
        SettingsCard { KeepCopiesRow(keepCopies, hasSavedCopies, onKeepCopiesChanged) }
        CardGap()
        // S8-A120 (#20): on by default, so Back at the root behaves as before until the user asks.
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = confirmExit, role = Role.Switch, onValueChange = onConfirmExitChanged),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardTitle(stringResource(R.string.settings_confirm_exit))
                    Text(
                        text = stringResource(R.string.settings_confirm_exit_summary),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = confirmExit,
                    onCheckedChange = null,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = c.primaryText,
                        checkedTrackColor = c.accent,
                        uncheckedThumbColor = c.secondaryText,
                        uncheckedTrackColor = c.secondarySurface,
                    ),
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // ───────────── FEEDBACK ─────────────
        SectionLabel(stringResource(R.string.settings_section_feedback))
        InfoCard(
            leadingIcon = Icons.Outlined.MailOutline,
            title = stringResource(R.string.settings_email_us),
            subtitle = stringResource(R.string.settings_email_us_summary),
            onClick = onEmailUs,
            trailing = {
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = c.secondaryText,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
        CardGap()
        InfoCard(
            leadingIcon = Icons.Outlined.BugReport,
            title = stringResource(R.string.settings_report_issue),
            subtitle = stringResource(R.string.settings_report_issue_summary),
            onClick = onReportIssue,
            trailing = {
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = c.secondaryText,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
        // M-176: Play installs only (the gate is decided on the device, never in the build — the
        // Play, F-Droid and GitHub builds are the same bytes). Opens the store listing; no network.
        if (showRateCard) {
            CardGap()
            InfoCard(
                leadingIcon = Icons.Outlined.StarOutline,
                title = stringResource(R.string.settings_rate),
                subtitle = stringResource(R.string.store_rating_ask),
                onClick = onRate,
                trailing = {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = c.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
        }

        Spacer(Modifier.height(18.dp))

        // ───────────── ABOUT ─────────────
        AboutCard(appVersion = appVersion, onOpenLicenses = onOpenLicenses)

        Spacer(Modifier.height(16.dp))
    }
}

// ── Building blocks ────────────────────────────────────────────────────────

@Composable
private fun SectionLabel(text: String) {
    val c = mdColors()
    Text(
        text = text.uppercase(),
        color = c.secondaryText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier
            .padding(start = 4.dp, bottom = 6.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val c = mdColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.secondarySurface)
            .border(1.dp, c.toolbarBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        content = content,
    )
}

@Composable
private fun CardGap() = Spacer(Modifier.height(8.dp))

@Composable
private fun CardTitle(text: String) {
    val c = mdColors()
    Text(
        text = text,
        color = c.primaryText,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
    )
}

/** The Language card (languages spec D1): the current choice, opening [LanguageDialog] on tap. */
@Composable
private fun LanguageRow(appLanguage: AppLanguage, onAppLanguageSelected: (AppLanguage) -> Unit) {
    val c = mdColors()
    var dialogOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { dialogOpen = true },
        verticalArrangement = Arrangement.Center,
    ) {
        CardTitle(stringResource(R.string.settings_language))
        Text(text = appLanguage.label(), color = c.secondaryText, fontSize = 12.sp)
    }
    if (dialogOpen) {
        LanguageDialog(
            selected = appLanguage,
            onSelected = onAppLanguageSelected,
            onDismiss = { dialogOpen = false },
        )
    }
}

private val PDF_COLORS_CHOICES = listOf(
    PdfColors.LIGHT_FOR_PRINTING to R.string.settings_pdf_colors_light,
    PdfColors.MATCH_APP_THEME to R.string.settings_pdf_colors_theme,
)

private val PDF_MARGINS_CHOICES = listOf(
    PdfMargins.NORMAL to R.string.settings_pdf_margins_normal,
    PdfMargins.NARROW to R.string.settings_pdf_margins_narrow,
)

/** The panel's own tab names, so the setting and the tab it opens always read the same. */
private val START_TAB_CHOICES = listOf(
    StartTab.RECENT to R.string.file_panel_tab_recent,
    StartTab.FAVORITES to R.string.file_panel_tab_favorites,
    StartTab.MY_FOLDERS to R.string.file_panel_tab_folders,
)

/** The content of a card with a few fixed choices: its title, the current one, and [ChoiceDialog] on tap. */
@Composable
private fun <T> ChoiceRow(title: String, choices: List<Pair<T, Int>>, selected: T, onSelected: (T) -> Unit) {
    val c = mdColors()
    var dialogOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { dialogOpen = true },
        verticalArrangement = Arrangement.Center,
    ) {
        CardTitle(title)
        Text(
            text = stringResource(choices.first { it.first == selected }.second),
            color = c.secondaryText,
            fontSize = 12.sp,
        )
    }
    if (dialogOpen) {
        ChoiceDialog(title, choices, selected, onSelected, onDismiss = { dialogOpen = false })
    }
}

private class ThemeChoice(val icon: ImageVector, @StringRes val labelRes: Int, val mode: ThemeMode)

private val THEME_CHOICES = listOf(
    ThemeChoice(Icons.Outlined.DarkMode, R.string.settings_theme_dark, ThemeMode.DARK),
    ThemeChoice(Icons.Outlined.Nightlight, R.string.settings_theme_amoled, ThemeMode.AMOLED),
    ThemeChoice(Icons.Outlined.LightMode, R.string.settings_theme_light, ThemeMode.LIGHT),
)

/** S8-A116: the themes Follow system can use at night. */
private val NIGHT_THEME_CHOICES = THEME_CHOICES.filter { it.mode != ThemeMode.LIGHT }

/**
 * M-92: the theme options sit in one row. When a label would not fit beside its icon in its share of the row
 * (large system font, narrow screen) they stack one per line instead, so no label breaks mid-word.
 *
 * The group does not make a radio group of its own: the caller passes `Modifier.selectableGroup()` in
 * [modifier], or wraps it in a group that holds more options (the Theme card's Follow system), so
 * TalkBack never sees a group nested in a group.
 */
@Composable
private fun ThemeOptionGroup(
    choices: List<ThemeChoice>,
    selected: ThemeMode?,
    onSelected: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = LocalTextStyle.current.merge(TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium))
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val labels = choices.map { stringResource(it.labelRes) }
        val widestLabelPx = labels.maxOf { measurer.measure(it, labelStyle).size.width }
        // Everything ThemeOption puts around the label: icon, icon-to-label gap, side padding, border.
        val chromePx = with(density) { (16 + 8 + 2 * 12 + 2 * 1).dp.toPx() }
        val gapsPx = with(density) { ((choices.size - 1) * 8).dp.toPx() }
        val fitsInRow = widestLabelPx + chromePx <= (constraints.maxWidth - gapsPx) / choices.size
        if (fitsInRow) {
            // The options share the tallest one's height, so a label that wraps does not leave one taller.
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                choices.forEach { choice ->
                    ThemeOption(
                        icon = choice.icon,
                        label = stringResource(choice.labelRes),
                        selected = selected == choice.mode,
                        onClick = { onSelected(choice.mode) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { choice ->
                    ThemeOption(
                        icon = choice.icon,
                        label = stringResource(choice.labelRes),
                        selected = selected == choice.mode,
                        onClick = { onSelected(choice.mode) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** A theme choice card (icon + label, optional "coming soon" subtitle). */
@Suppress("LongParameterList")
@Composable
private fun ThemeOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = mdColors()
    val contentColor = when {
        !enabled -> c.secondaryText.copy(alpha = 0.6f)
        selected -> c.accent
        else -> c.primaryText
    }
    val borderColor = if (selected) c.accent else c.border
    Row(
        modifier = modifier
            // M-92: a minimum, not a fixed height, so a label that wraps at a large font size
            // grows the option instead of being cut off.
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) c.accent.copy(alpha = 0.12f) else c.primaryBackground,
            )
            .border(1.dp, borderColor, RoundedCornerShape(9.dp))
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
        Column {
            Text(text = label, color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(text = subtitle, color = c.secondaryText.copy(alpha = 0.7f), fontSize = 10.sp)
            }
        }
    }
}

/**
 * GitHub #39: four sets as a 2 x 2 grid (Classic | Book / Modern | Roboto), so each pill keeps the width it
 * had in one row of three. S8-A207: one below the other when a name does not fit in half the width (a long
 * name at a large system font), so none breaks inside a word or touches the pill's edge.
 */
@Composable
private fun FontPills(selectedId: String, onSelected: (String) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(PILL_LABEL)
    BoxWithConstraints {
        val widest = FontSets.ALL.maxOf {
            measurer.measure(stringResource(it.displayNameRes), style.copy(fontFamily = it.readingFamily)).size.width
        }
        val (gap, sides) = with(LocalDensity.current) { 8.dp.toPx() to 2 * PILL_SIDE.toPx() }
        val inPairs = widest + sides <= (constraints.maxWidth - gap) / 2
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FontSets.ALL.chunked(if (inPairs) 2 else 1).forEach { sets ->
                // Equal heights in a row, as in the theme pills: each label's font has its own metrics.
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sets.forEach { set ->
                        FontPill(set = set, selected = set.id == selectedId, onClick = { onSelected(set.id) })
                    }
                }
            }
        }
    }
}

/** A selectable font pill; its label is shown in that set's own reading font. */
@Composable
private fun RowScope.FontPill(set: FontSet, selected: Boolean, onClick: () -> Unit) {
    ChoicePill(
        label = stringResource(set.displayNameRes),
        selected = selected,
        onClick = onClick,
        fontFamily = set.readingFamily,
    )
}

/** S8-A159: the Reading width choices, in the order shown. */
private val READING_WIDTH_CHOICES = listOf(
    ReadingWidth.NARROW to R.string.settings_reading_width_narrow,
    ReadingWidth.MEDIUM to R.string.settings_reading_width_medium,
    ReadingWidth.WIDE to R.string.settings_reading_width_wide,
)

/** A selectable pill, one of a row that shares its width; [fontFamily] null is the app's own font. */
@Composable
private fun RowScope.ChoicePill(label: String, selected: Boolean, onClick: () -> Unit, fontFamily: FontFamily? = null) {
    val c = mdColors()
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            // A floor, not a fixed height: at large system font scales the label outgrows 34 dp
            // and a fixed box cut it off at the bottom.
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) c.accent else c.primaryBackground)
            .border(
                1.dp,
                if (selected) c.accent else c.border,
                RoundedCornerShape(9.dp),
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            // Breathing room once the label outgrows the floor; inert at 1.0 (label is centred).
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) c.onAccent else c.primaryText,
            fontFamily = fontFamily,
            fontSize = PILL_LABEL.fontSize,
            fontWeight = PILL_LABEL.fontWeight,
        )
    }
}

private val PILL_LABEL = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)

/** The least room between a font's name and the side of its pill. */
private val PILL_SIDE = 8.dp

private const val SCALE_MIN_PCT = 85
private const val SCALE_MAX_PCT = 160
private const val PERCENT = 100
private const val STEP_PCT = 5

/**
 * Scale (0.85–1.6) as a clean integer percent. `roundToInt` (not `toInt`) — 1.05f is really
 * ~1.0499999, so truncation produced "104"; rounding gives 105.
 */
internal fun scaleToPercent(scale: Float): Int = (scale * PERCENT).roundToInt()

/**
 * Step the scale by [deltaPct] off its nearest 5% stop, clamped to range, in integer-percent
 * space so A−/A+ always land on …95, 100, 105, 110… (no float drift).
 */
internal fun steppedScale(scale: Float, deltaPct: Int): Float {
    val nearestFivePct = (scaleToPercent(scale).toFloat() / STEP_PCT).roundToInt() * STEP_PCT
    return (nearestFivePct + deltaPct).coerceIn(SCALE_MIN_PCT, SCALE_MAX_PCT).toFloat() / PERCENT
}

/** Small-A / slider / big-A with a live % readout. The A glyphs step the value. */
@Composable
private fun SizeControl(scale: Float, onChange: (Float) -> Unit) {
    val c = mdColors()
    val smallerText = stringResource(R.string.settings_smaller_text)
    val largerText = stringResource(R.string.settings_larger_text)
    val percentText = stringResource(R.string.settings_percent, scaleToPercent(scale))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ButtonName(smallerText) {
            Text(
                text = "A",
                color = c.secondaryText,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onChange(steppedScale(scale, -5)) }
                    .clearAndSetSemantics { contentDescription = smallerText }
                    .padding(4.dp),
            )
        }
        Slider(
            value = scale,
            onValueChange = { onChange((it * 100f).roundToInt() / 100f) }, // snap to whole-% steps
            valueRange = 0.85f..1.6f,
            // 75 stops = 1% increments across 85%–160%; 100% lands exactly on the grid.
            steps = 74,
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .padding(horizontal = 4.dp)
                // Speak the percent the readout shows, not the fraction of the 85–160 range.
                .semantics { stateDescription = percentText },
            colors = SliderDefaults.colors(
                thumbColor = c.accent,
                activeTrackColor = c.accent,
                inactiveTrackColor = c.border,
            ),
        )
        ButtonName(largerText) {
            Text(
                text = "A",
                color = c.secondaryText,
                fontSize = 19.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onChange(steppedScale(scale, +5)) }
                    .clearAndSetSemantics { contentDescription = largerText }
                    .padding(4.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(horizontal = 10.dp)
                .width(1.dp)
                .height(18.dp)
                .background(c.border),
        )
        Text(
            text = percentText,
            color = c.accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            // A floor, not a fixed width: at large system font scales "100%" is wider than 40 dp
            // and wrapped into "10" / "0%". The slider (weight 1f) gives way instead.
            modifier = Modifier.widthIn(min = 40.dp),
        )
    }
}

/**
 * GitHub #53: the "Code ligatures" switch, built as the other switch rows are: one toggleable row with
 * `Role.Switch`. A font set without ligatures ([available] false) shows it off and disabled with the reason
 * in place of the summary; the stored choice is not touched, so another font set gives it back.
 */
@Composable
private fun CodeLigaturesRow(checked: Boolean, available: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = mdColors()
    val dim = if (available) 1f else DISABLED_ROW_ALPHA
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = available, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).alpha(dim)) {
            CardTitle(stringResource(R.string.settings_code_ligatures))
            Text(
                text = stringResource(
                    if (available) R.string.settings_code_ligatures_summary else R.string.settings_code_ligatures_none,
                ),
                color = c.secondaryText,
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = available,
            modifier = Modifier.scale(0.8f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.primaryText,
                checkedTrackColor = c.accent,
                uncheckedThumbColor = c.secondaryText,
                uncheckedTrackColor = c.secondarySurface,
                disabledUncheckedThumbColor = c.secondaryText.copy(alpha = DISABLED_ROW_ALPHA),
                disabledUncheckedTrackColor = c.secondarySurface.copy(alpha = DISABLED_ROW_ALPHA),
                disabledUncheckedBorderColor = c.border.copy(alpha = DISABLED_ROW_ALPHA),
            ),
        )
    }
}

private const val DISABLED_ROW_ALPHA = 0.6f

/**
 * S8-A211: the switch for the copies of notes other apps lent once. Off deletes them all, so with copies there
 * ([hasCopies]) it asks first, and the switch stays on until the answer.
 */
@Composable
private fun KeepCopiesRow(checked: Boolean, hasCopies: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = mdColors()
    var asking by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch) { on ->
                if (!on && hasCopies) asking = true else onCheckedChange(on)
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            CardTitle(stringResource(R.string.settings_keep_copies))
            Text(
                text = stringResource(R.string.settings_keep_copies_summary),
                color = c.secondaryText,
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.scale(0.8f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.primaryText,
                checkedTrackColor = c.accent,
                uncheckedThumbColor = c.secondaryText,
                uncheckedTrackColor = c.secondarySurface,
            ),
        )
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = c.secondarySurface,
            titleContentColor = c.primaryText,
            title = { Text(stringResource(R.string.settings_delete_copies_title)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    onCheckedChange(false)
                }) { Text(stringResource(R.string.settings_delete_copies_confirm), color = c.accent) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) {
                    Text(stringResource(R.string.settings_language_cancel), color = c.primaryText)
                }
            },
        )
    }
}

/**
 * A single live preview line under a SizeControl, rendered in [family] at [sizeSp] so the
 * user can judge the chosen size in place while dragging the slider. One line, ellipsized so the
 * card height stays stable at large scales. Color from the token layer (Safeguard 4). [fontFeatures] is the
 * font's feature settings (null leaves the font alone), so the sample shows code ligatures as the editor does.
 */
@Composable
private fun FontSizeSample(text: String, family: FontFamily, sizeSp: Float, fontFeatures: String? = null) {
    Text(
        text = text,
        color = mdColors().primaryText,
        fontFamily = family,
        fontSize = sizeSp.sp,
        // Not a bare TextStyle: that would drop what the theme gives the text, and ON must draw as before.
        style = LocalTextStyle.current.copy(fontFeatureSettings = fontFeatures),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A generic icon + title + subtitle row card with an optional trailing slot. */
@Composable
private fun InfoCard(
    leadingIcon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = mdColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.secondarySurface)
            .border(1.dp, c.toolbarBorder, RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button) { onClick() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = c.accent,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            CardTitle(title)
            Text(text = subtitle, color = c.secondaryText, fontSize = 12.sp)
        }
        if (trailing != null) trailing()
    }
}

/** About row that expands to show version + OSS/font credits. Expanded by default. */
@Composable
private fun AboutCard(appVersion: String, onOpenLicenses: () -> Unit = {}) {
    val c = mdColors()
    var expanded by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.secondarySurface)
            .border(1.dp, c.toolbarBorder, RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(20.dp),
            )
            // The version sits under the title, not beside it: with the release month it no longer
            // fitted beside it at the phone's width, and the title wrapped (M-174).
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_about_title),
                    color = c.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (appVersion.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_about_version, appVersion),
                        color = c.secondaryText,
                        fontSize = 12.sp,
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = c.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_about_description),
                color = c.secondaryText,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_built_with),
                color = c.primaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(3.dp))
            listOf(
                R.string.settings_credit_markwon,
                R.string.settings_credit_prism4j,
                R.string.settings_credit_sora,
                R.string.settings_credit_jlatexmath,
                R.string.settings_credit_fonts,
            ).forEach { creditRes ->
                Text(
                    text = stringResource(R.string.settings_credit_bullet, stringResource(creditRes)),
                    color = c.secondaryText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { onOpenLicenses() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_open_source_licenses),
                    color = c.primaryText,
                    fontSize = 12.sp,
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = c.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
