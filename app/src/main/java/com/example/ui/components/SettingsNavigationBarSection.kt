package com.example.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.NavBarStyle
import com.example.ui.components.glass.LiquidDroidGlassPreviewCard
import com.example.ui.components.glass.LiquidDroidNavPreferences
import com.example.ui.theme.LocalAccentColor
import kotlin.math.roundToInt

/**
 * Settings section inside Display > Appearance for switching between the existing
 * Mochy Frosted navigation bar and the LiquidDroid glass navigation bar, plus
 * live Diffusion (0%-100%), Refraction, and Keep tabs expanded controls.
 */
@Composable
fun SettingsNavigationBarSection(
    navBarStyle: String,
    onNavBarStyleChange: (String) -> Unit,
    settingsColors: SettingsColors,
    onPreferenceChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val accent = LocalAccentColor.current

    remember(context) {
        LiquidDroidNavPreferences.hydrate(context)
        true
    }
    val diffusion by LiquidDroidNavPreferences.diffusion.collectAsStateWithLifecycle()
    val refractionEnabled by LiquidDroidNavPreferences.refractionEnabled.collectAsStateWithLifecycle()
    val keepTabsExpanded by LiquidDroidNavPreferences.keepTabsExpanded.collectAsStateWithLifecycle()

    val styleOptions = remember { listOf(NavBarStyle.MOCHY_FROSTED, NavBarStyle.LIQUID_DROID) }
    val activeStyle = NavBarStyle.fromId(navBarStyle)
    val selectedIndex = styleOptions.indexOf(activeStyle).coerceAtLeast(0)
    val isLiquidDroid = activeStyle == NavBarStyle.LIQUID_DROID

    val mochyLabel = stringResource(id = R.string.nav_bar_style_mochy_title)
    val liquidLabel = stringResource(id = R.string.nav_bar_style_liquid_droid_title)
    val styleLabels = remember(mochyLabel, liquidLabel) { listOf(mochyLabel, liquidLabel) }

    var draftDiffusion by remember(diffusion) { mutableFloatStateOf(diffusion) }
    val isDefaultDiffusion = kotlin.math.abs(draftDiffusion - LiquidDroidNavPreferences.DEFAULT_DIFFUSION) < 0.005f
    val supportsAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    Column(modifier = modifier.fillMaxWidth()) {
        SettingsSectionHeader(text = stringResource(id = R.string.nav_bar_style_section))

        SlidingCapsuleTextBar(
            labels = styleLabels,
            selectedIndex = selectedIndex,
            onSelectIndex = { idx ->
                val chosen = styleOptions.getOrNull(idx) ?: return@SlidingCapsuleTextBar
                if (chosen != activeStyle) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onNavBarStyleChange(chosen.id)
                    onPreferenceChanged()
                }
            },
            colors = settingsColors,
            testTagPrefix = "nav_bar_style_option",
        )

        SettingsExpandableVisibility(
            visible = isLiquidDroid,
            label = "liquid_droid_settings_expand",
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GroupedCard(colors = settingsColors) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LiquidDroidGlassPreviewCard(
                            diffusion = draftDiffusion,
                            refractionEnabled = refractionEnabled && supportsAgsl,
                            modifier = Modifier.testTag("liquid_droid_diffusion_preview"),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 32.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(id = R.string.nav_bar_diffusion_title),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = settingsColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AnimatedVisibility(
                                    visible = !isDefaultDiffusion,
                                    enter = AppMotion.DefaultFadeIn + expandHorizontally(
                                        animationSpec = AppMotion.DefaultIntSizeSpec,
                                        expandFrom = Alignment.End,
                                    ),
                                    exit = AppMotion.DefaultFadeOut + shrinkHorizontally(
                                        animationSpec = AppMotion.DefaultIntSizeSpec,
                                        shrinkTowards = Alignment.End,
                                    ),
                                    label = "liquid_diffusion_default_btn",
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                draftDiffusion = LiquidDroidNavPreferences.DEFAULT_DIFFUSION
                                                LiquidDroidNavPreferences.setDiffusion(
                                                    context,
                                                    LiquidDroidNavPreferences.DEFAULT_DIFFUSION,
                                                )
                                                onPreferenceChanged()
                                            }
                                            .testTag("liquid_diffusion_reset_button"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(settingsColors.buttonContainer)
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = stringResource(id = R.string.nav_bar_diffusion_default),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.5.sp,
                                                ),
                                                color = settingsColors.textPrimary,
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = if (settingsColors.isLight) 0.12f else 0.18f))
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${(draftDiffusion * 100f).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                        ),
                                        color = accent,
                                        modifier = Modifier.testTag("liquid_diffusion_value"),
                                    )
                                }
                            }
                        }

                        SmoothFluidSlider(
                            value = draftDiffusion,
                            onValueChange = { raw ->
                                draftDiffusion = LiquidDroidNavPreferences.normalizeDiffusion(raw)
                            },
                            onValueChangeFinished = {
                                LiquidDroidNavPreferences.setDiffusion(context, draftDiffusion)
                                onPreferenceChanged()
                            },
                            valueRange = 0f..1f,
                            activeColor = accent,
                            inactiveTrackColor = settingsColors.divider.copy(alpha = 0.25f),
                            trackHeight = 6.dp,
                            thumbDiameter = 16.dp,
                            expandedThumbDiameter = 20.dp,
                            testTag = "liquid_diffusion_slider",
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DiffusionStopLabel(
                                text = stringResource(id = R.string.nav_bar_diffusion_clear),
                                isActive = draftDiffusion < 0.15f,
                                settingsColors = settingsColors,
                                accent = accent,
                                testTag = "liquid_diffusion_clear_stop",
                            ) {
                                draftDiffusion = 0f
                                LiquidDroidNavPreferences.setDiffusion(context, 0f)
                                onPreferenceChanged()
                            }
                            DiffusionStopLabel(
                                text = stringResource(id = R.string.nav_bar_diffusion_default),
                                isActive = isDefaultDiffusion,
                                settingsColors = settingsColors,
                                accent = accent,
                                testTag = "liquid_diffusion_default_stop",
                            ) {
                                draftDiffusion = LiquidDroidNavPreferences.DEFAULT_DIFFUSION
                                LiquidDroidNavPreferences.setDiffusion(context, LiquidDroidNavPreferences.DEFAULT_DIFFUSION)
                                onPreferenceChanged()
                            }
                            DiffusionStopLabel(
                                text = stringResource(id = R.string.nav_bar_diffusion_tinted),
                                isActive = draftDiffusion > 0.85f,
                                settingsColors = settingsColors,
                                accent = accent,
                                testTag = "liquid_diffusion_tinted_stop",
                            ) {
                                draftDiffusion = 1f
                                LiquidDroidNavPreferences.setDiffusion(context, 1f)
                                onPreferenceChanged()
                            }
                        }

                        Text(
                            text = stringResource(id = R.string.nav_bar_diffusion_hint),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            ),
                            color = settingsColors.textSecondary,
                        )
                    }

                    SettingsDivider(colors = settingsColors)

                    SettingsRow(
                        title = stringResource(id = R.string.nav_bar_refraction_title),
                        subtitle = stringResource(
                            id = if (supportsAgsl) {
                                R.string.nav_bar_refraction_subtitle
                            } else {
                                R.string.nav_bar_refraction_unsupported
                            }
                        ),
                        trailing = {
                            AppSwitch(
                                checked = refractionEnabled && supportsAgsl,
                                onCheckedChange = { next ->
                                    if (supportsAgsl) {
                                        LiquidDroidNavPreferences.setRefractionEnabled(context, next)
                                        onPreferenceChanged()
                                    }
                                },
                                enabled = supportsAgsl,
                                modifier = Modifier.testTag("liquid_refraction_switch"),
                            )
                        },
                        onClick = {
                            if (supportsAgsl) {
                                LiquidDroidNavPreferences.setRefractionEnabled(context, !refractionEnabled)
                                onPreferenceChanged()
                            }
                        },
                        modifier = Modifier.testTag("settings_liquid_refraction_row"),
                    )

                    SettingsDivider(colors = settingsColors)

                    SettingsRow(
                        title = stringResource(id = R.string.nav_bar_keep_expanded_title),
                        subtitle = stringResource(id = R.string.nav_bar_keep_expanded_subtitle),
                        trailing = {
                            AppSwitch(
                                checked = keepTabsExpanded,
                                onCheckedChange = { next ->
                                    LiquidDroidNavPreferences.setKeepTabsExpanded(context, next)
                                    onPreferenceChanged()
                                },
                                modifier = Modifier.testTag("liquid_keep_expanded_switch"),
                            )
                        },
                        onClick = {
                            LiquidDroidNavPreferences.setKeepTabsExpanded(context, !keepTabsExpanded)
                            onPreferenceChanged()
                        },
                        modifier = Modifier.testTag("settings_liquid_keep_expanded_row"),
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun DiffusionStopLabel(
    text: String,
    isActive: Boolean,
    settingsColors: SettingsColors,
    accent: androidx.compose.ui.graphics.Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isActive) accent else settingsColors.textSecondary,
        )
    }
}
