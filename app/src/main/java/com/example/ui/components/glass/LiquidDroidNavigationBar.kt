package com.example.ui.components.glass

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.glass.LiquidDroidGlassShader.drawGlassCapsuleSurface
import com.example.ui.components.glass.LiquidDroidGlassShader.drawMovingGlassLens
import com.example.ui.screens.LocalHazeState
import com.example.ui.theme.LocalFloridColors
import com.example.ui.theme.icons.appIcon
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlin.math.abs
import kotlin.math.roundToInt

private val LiquidBarHeight = 58.dp
private val LiquidBarPaddingH = 6.dp
private val LiquidCollapsedSize = 54.dp
private val LiquidCapsuleShape = RoundedCornerShape(29.dp)
private val LiquidShadowColor = Color.Black.copy(alpha = 0.16f)

/**
 * Floating LiquidDroid glass navigation bar ported from NiladriHazra/LiquidDroid:
 * - Supports all 5 app tabs (Home, Directory, Onlyhaven, Kanime, Settings) with dynamic cell width.
 * - Uses exact `dynamics.rs` underdamped spring physics (`0.20s` held / `0.40s` release / `0.85` damping),
 *   19ms leading sample tracking, area-preserving squash & stretch (`1 + 0.15*tanh(|v|/1100)`),
 *   and `220ms` minimum lift duration on fast taps.
 * - Uses `lens.wgsl` AGSL optical glass sheen/refraction shader over live Haze backdrop blur
 *   controlled by `diffusion` (0f Clear -> 0.5f Default -> 1f Tinted).
 * - Supports scroll-driven minimization (`36dp` down collapses / `20dp` up expands, `0.34s` spring)
 *   into a single `54dp` circular glass button on the leading edge (left in LTR) showing the active tab icon.
 */
@Composable
fun LiquidDroidNavigationBar(
    items: List<LiquidGlassNavItem> = LiquidGlassNavItem.defaultNavItems,
    selectedId: String,
    onItemSelected: (LiquidGlassNavItem) -> Unit,
    minimizationState: LiquidDroidMinimizationState,
    diffusion: Float,
    refractionEnabled: Boolean,
    keepTabsExpanded: Boolean,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = LocalHazeState.current,
    onItemReselected: ((LiquidGlassNavItem) -> Unit)? = null,
) {
    val florid = LocalFloridColors.current
    val isDark = florid.isDark
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val normalizedDiffusion = LiquidDroidNavPreferences.normalizeDiffusion(diffusion)

    val selectedIndex = remember(selectedId, items) {
        items.indexOfFirst { it.id.equals(selectedId, ignoreCase = true) }.coerceAtLeast(0)
    }
    val selectedItem = items.getOrNull(selectedIndex) ?: items.firstOrNull()

    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentItems by rememberUpdatedState(items)
    val currentOnSelected by rememberUpdatedState(onItemSelected)
    val currentOnReselected by rememberUpdatedState(onItemReselected)

    // Exact LiquidDroid Tab lens state.
    val lens = remember { LiquidTabLens(selectedIndex * LiquidTabLens.CELL_UNITS) }
    var pose by remember { mutableStateOf(lens.pose()) }
    var previewIndex by remember { mutableIntStateOf(selectedIndex) }
    var isDragging by remember { mutableStateOf(false) }
    var isHeld by remember { mutableStateOf(false) }
    var contactPos by remember { mutableStateOf(Offset.Zero) }
    var contactStrength by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var lensTickToken by remember { mutableIntStateOf(0) }

    // Drive spring when selectedId changes externally.
    LaunchedEffect(selectedIndex) {
        if (!isDragging) {
            previewIndex = selectedIndex
            lens.target(selectedIndex * LiquidTabLens.CELL_UNITS, isHeld = false)
            lensTickToken++
        }
    }

    // Drive contact glow decay smoothly.
    val animatedContactStrength by animateFloatAsState(
        targetValue = if (isHeld || isDragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "liquid_contact_glow",
    )
    contactStrength = animatedContactStrength

    // Frame-rate independent physics ticker (stops completely when idle).
    LaunchedEffect(lensTickToken, isHeld, isDragging) {
        var lastNanos = 0L
        while (lens.active) {
            val now = withFrameNanos { it }
            val dt = if (lastNanos == 0L) 0.0 else ((now - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05)
            lastNanos = now
            pose = lens.advance(dt, reduced = false)
        }
        pose = lens.pose(reduced = false)
    }

    // Keep tabs expanded if user enabled the setting.
    LaunchedEffect(keepTabsExpanded) {
        if (keepTabsExpanded) {
            minimizationState.expand()
        }
    }

    // Minimization spring ticker (`response = 0.34s`, `damping = 0.8`).
    val isMinActive = minimizationState.isAnimating || minimizationState.compact
    LaunchedEffect(minimizationState.compact, isMinActive) {
        var lastNanos = 0L
        while (minimizationState.isAnimating) {
            val now = withFrameNanos { it }
            val dt = if (lastNanos == 0L) 0.0 else ((now - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05)
            lastNanos = now
            minimizationState.advance(dt, reduced = false)
        }
    }

    val capsuleShader = remember { LiquidDroidGlassShader.createCapsuleShader() }
    val lensShader = remember { LiquidDroidGlassShader.createLensShader() }
    val blurDp = remember(normalizedDiffusion) {
        LiquidDroidGlassShader.backdropBlurDp(normalizedDiffusion).dp
    }
    val hazeStyle = remember(isDark, normalizedDiffusion, colorScheme.surfaceContainer, blurDp) {
        val tintAlpha = if (normalizedDiffusion < 0.5f) {
            (if (isDark) 0.06f else 0.04f) + normalizedDiffusion * (if (isDark) 0.36f else 0.30f)
        } else {
            (if (isDark) 0.24f else 0.19f) + (normalizedDiffusion - 0.5f) * (if (isDark) 0.52f else 0.44f)
        }
        val baseTint = if (isDark) Color(0xFF101218) else Color.White
        HazeStyle(
            backgroundColor = baseTint,
            blurRadius = blurDp,
            tint = HazeTint(color = baseTint.copy(alpha = tintAlpha.coerceIn(0f, 0.72f))),
            noiseFactor = 0.015f,
        )
    }

    val p = minimizationState.progress.coerceIn(0f, 1f)
    val barInteractive = p <= 0.29f
    val buttonInteractive = p >= 0.45f
    val barAlpha = (1f - p / 0.65f).coerceIn(0f, 1f)
    val buttonAlpha = ((p - 0.30f) / 0.45f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .height(LiquidBarHeight),
        ) {
            // ── Full 5-Tab Liquid Glass Bar ──────────────────────────────────────────
            if (p < 0.65f) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = barAlpha
                                translationY = with(density) { (8.dp * p).toPx() }
                            }
                            .drawBehind {
                                drawLiquidDropShadow(
                                    cornerRadiusPx = size.height / 2f,
                                    alphaScale = barAlpha,
                                    isDark = isDark,
                                )
                            }
                            .clip(LiquidCapsuleShape)
                            .onSizeChanged { barWidthPx = it.width.toFloat() }
                            .then(
                                if (hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Modifier.hazeChild(
                                        state = hazeState,
                                        shape = LiquidCapsuleShape,
                                        style = hazeStyle,
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .drawWithContent {
                                drawGlassCapsuleSurface(
                                    shader = capsuleShader,
                                    isDark = isDark,
                                    diffusion = normalizedDiffusion,
                                    refractionEnabled = refractionEnabled,
                                    contactPos = contactPos,
                                    contactStrength = contactStrength,
                                    tintColor = colorScheme.surfaceContainerHigh,
                                )
                                drawContent()
                            }
                            .then(
                                if (barInteractive && items.isNotEmpty()) {
                                    Modifier.pointerInput(items.size) {
                                        val count = items.size
                                        val padPx = with(density) { LiquidBarPaddingH.toPx() }
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val cellPx = ((barWidthPx - padPx * 2f).coerceAtLeast(1f)) / count
                                            val startLocal = ((down.position.x - padPx) / cellPx - 0.5f)
                                                .coerceIn(0f, (count - 1).toFloat())
                                            val startIdx = startLocal.roundToInt().coerceIn(0, count - 1)
                                            contactPos = down.position
                                            isHeld = true
                                            isDragging = false
                                            previewIndex = startIdx
                                            lens.target(startIdx * LiquidTabLens.CELL_UNITS, isHeld = true)
                                            lensTickToken++

                                            var totalDragX = 0f
                                            var cancelled = false
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!change.pressed) {
                                                    cancelled = change.isConsumed
                                                    break
                                                }
                                                totalDragX += abs(change.position.x - change.previousPosition.x)
                                                contactPos = change.position
                                                if (totalDragX > viewConfiguration.touchSlop * 0.6f) {
                                                    isDragging = true
                                                    change.consume()
                                                }
                                                val cursor = ((change.position.x - padPx) / cellPx - 0.5f)
                                                    .coerceIn(0f, (count - 1).toFloat())
                                                val idx = cursor.roundToInt().coerceIn(0, count - 1)
                                                if (isDragging) {
                                                    if (idx != previewIndex) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        previewIndex = idx
                                                    }
                                                    lens.target(cursor * LiquidTabLens.CELL_UNITS, isHeld = true)
                                                    lensTickToken++
                                                } else if (idx != previewIndex) {
                                                    previewIndex = idx
                                                    lens.target(idx * LiquidTabLens.CELL_UNITS, isHeld = true)
                                                    lensTickToken++
                                                }
                                            }

                                            isHeld = false
                                            val targetIdx = if (cancelled) currentSelectedIndex else previewIndex
                                            val wasDragging = isDragging
                                            isDragging = false
                                            lens.target(targetIdx * LiquidTabLens.CELL_UNITS, isHeld = false)
                                            lensTickToken++

                                            if (!cancelled) {
                                                if (!wasDragging || targetIdx != currentSelectedIndex) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                val item = currentItems.getOrNull(targetIdx)
                                                if (item != null) {
                                                    if (targetIdx == currentSelectedIndex) {
                                                        currentOnReselected?.invoke(item)
                                                    } else {
                                                        currentOnSelected(item)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .selectableGroup()
                            .testTag("liquid_droid_nav_bar"),
                    ) {
                        val innerWidthDp = (maxWidth - LiquidBarPaddingH * 2).coerceAtLeast(1.dp)
                        val tabCount = items.size.coerceAtLeast(1)
                        val cellWidthDp = innerWidthDp / tabCount
                        val labelFontSize = if (cellWidthDp < 74.dp) 10.sp else 11.sp
                        val labelTracking = if (cellWidthDp < 68.dp) (-0.25).sp else (-0.1).sp

                        // Moving optical glass lens (`navigation.rs` lines 161-177).
                        val logical = (pose.center + 0.1f * (pose.sample - pose.center)) / LiquidTabLens.CELL_UNITS
                        val clampedLogical = logical.coerceIn(-0.08f, (tabCount - 1) + 0.08f)
                        val (lensWDp, lensHDp) = lens.tabExtentDp(
                            cellWidthDp = cellWidthDp.value,
                            baseHeightDp = 46f,
                            liftAmount = pose.lift,
                        )
                        val lensLeftDp = LiquidBarPaddingH.value +
                            cellWidthDp.value * clampedLogical +
                            (cellWidthDp.value - lensWDp) * 0.5f
                        val lensTopDp = (LiquidBarHeight.value - lensHDp) * 0.5f

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (lensLeftDp * density.density).roundToInt(),
                                        y = (lensTopDp * density.density).roundToInt(),
                                    )
                                }
                                .size(width = lensWDp.dp, height = lensHDp.dp)
                                .graphicsLayer {
                                    scaleX = pose.scaleX
                                    scaleY = pose.scaleY
                                }
                                .drawBehind {
                                    drawMovingGlassLens(
                                        shader = lensShader,
                                        isDark = isDark,
                                        lift = pose.lift,
                                        refractionEnabled = refractionEnabled,
                                    )
                                },
                        )

                        // All 5 tabs row (uniform dynamic spacing, crisp single-line labels).
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = LiquidBarPaddingH),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEachIndexed { index, item ->
                                val isSelected = index == selectedIndex
                                val isHighlighted = index == previewIndex
                                val titleText = if (item.titleRes != 0) stringResource(id = item.titleRes) else item.title
                                val tint = if (isHighlighted) {
                                    colorScheme.primary
                                } else {
                                    if (isDark) Color.White.copy(alpha = 0.82f) else Color.Black.copy(alpha = 0.78f)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .semantics {
                                            role = Role.Tab
                                            selected = isSelected
                                            contentDescription = titleText
                                        }
                                        .testTag("liquid_droid_nav_item_${item.id}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                                        modifier = Modifier.padding(horizontal = 2.dp),
                                    ) {
                                        val iconRole = item.iconRole
                                        val brandRes = item.brandIconRes
                                        if (brandRes != null) {
                                            Icon(
                                                painter = painterResource(id = brandRes),
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        } else if (iconRole != null) {
                                            Icon(
                                                imageVector = appIcon(iconRole, isActive = isHighlighted),
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        Text(
                                            text = titleText,
                                            fontSize = labelFontSize,
                                            lineHeight = 12.sp,
                                            letterSpacing = labelTracking,
                                            fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Medium,
                                            color = tint,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Collapsed Single Circular Button on Leading Edge (Left in LTR) ──────
            if (p > 0.30f && selectedItem != null) {
                val expandCd = if (selectedItem.titleRes != 0) {
                    stringResource(id = selectedItem.titleRes)
                } else {
                    selectedItem.title
                }
                val buttonAlignment = if (layoutDirection == LayoutDirection.Rtl) {
                    Alignment.CenterEnd
                } else {
                    Alignment.CenterStart
                }
                Box(
                    modifier = Modifier
                        .align(buttonAlignment)
                        .size(LiquidCollapsedSize)
                        .graphicsLayer {
                            alpha = buttonAlpha
                            val scale = 0.84f + 0.16f * buttonAlpha
                            scaleX = scale
                            scaleY = scale
                        }
                        .drawBehind {
                            drawLiquidDropShadow(
                                cornerRadiusPx = size.height / 2f,
                                alphaScale = buttonAlpha,
                                isDark = isDark,
                            )
                        }
                        .clip(CircleShape)
                        .then(
                            if (hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                Modifier.hazeChild(
                                    state = hazeState,
                                    shape = CircleShape,
                                    style = hazeStyle,
                                )
                            } else {
                                Modifier
                            }
                        )
                        .drawWithContent {
                            drawGlassCapsuleSurface(
                                shader = capsuleShader,
                                isDark = isDark,
                                diffusion = normalizedDiffusion,
                                refractionEnabled = refractionEnabled,
                                contactPos = Offset(size.width / 2f, size.height / 2f),
                                contactStrength = 0f,
                                tintColor = colorScheme.surfaceContainerHigh,
                            )
                            drawContent()
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "Expand navigation, $expandCd"
                        }
                        .testTag("liquid_droid_expand_button")
                        .then(
                            if (buttonInteractive) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    minimizationState.expand()
                                }
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val iconRole = selectedItem.iconRole
                    val brandRes = selectedItem.brandIconRes
                    if (brandRes != null) {
                        Icon(
                            painter = painterResource(id = brandRes),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    } else if (iconRole != null) {
                        Icon(
                            imageVector = appIcon(iconRole, isActive = true),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLiquidDropShadow(
    cornerRadiusPx: Float,
    alphaScale: Float,
    isDark: Boolean,
) {
    if (alphaScale <= 0.01f || size.width <= 0f || size.height <= 0f) return
    val baseAlpha = if (isDark) 0.34f else 0.14f
    val shadowColor = LiquidShadowColor.copy(alpha = baseAlpha * alphaScale).toArgb()
    val blurPx = 14.dp.toPx()
    if (blurPx <= 0f) return
    val dyPx = 5.dp.toPx()
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = shadowColor
            maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawRoundRect(
            0f,
            dyPx,
            size.width,
            size.height + dyPx,
            cornerRadiusPx,
            cornerRadiusPx,
            paint,
        )
    }
}

/**
 * Interactive mini preview card rendered inside Settings > Display > Appearance
 * so users see `Diffusion` (0%–100%) and `Refraction` changes live before releasing the slider.
 */
@Composable
fun LiquidDroidGlassPreviewCard(
    diffusion: Float,
    refractionEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalFloridColors.current.isDark
    val colorScheme = MaterialTheme.colorScheme
    val normalized = LiquidDroidNavPreferences.normalizeDiffusion(diffusion)
    val previewHaze = remember { HazeState() }
    val capsuleShader = remember { LiquidDroidGlassShader.createCapsuleShader() }
    val blurDp = remember(normalized) { LiquidDroidGlassShader.backdropBlurDp(normalized).dp }
    val hazeStyle = remember(isDark, normalized, blurDp) {
        val tintAlpha = if (normalized < 0.5f) {
            (if (isDark) 0.06f else 0.04f) + normalized * (if (isDark) 0.36f else 0.30f)
        } else {
            (if (isDark) 0.24f else 0.19f) + (normalized - 0.5f) * (if (isDark) 0.52f else 0.44f)
        }
        val baseTint = if (isDark) Color(0xFF101218) else Color.White
        HazeStyle(
            backgroundColor = baseTint,
            blurRadius = blurDp,
            tint = HazeTint(color = baseTint.copy(alpha = tintAlpha.coerceIn(0f, 0.72f))),
            noiseFactor = 0.015f,
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // Colorful backdrop pattern inside preview so blur & refraction are unmistakable.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = previewHaze)
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        colors = listOf(
                            colorScheme.primary.copy(alpha = 0.85f),
                            colorScheme.tertiary.copy(alpha = 0.72f),
                            colorScheme.surfaceContainerHighest,
                        )
                    )
                )
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.55f))
                )
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colorScheme.primary.copy(alpha = 0.75f))
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                )
            }
        }
        // Floating preview pill using the exact same shader + blur formula.
        Box(
            modifier = Modifier
                .width(176.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(23.dp))
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.hazeChild(
                            state = previewHaze,
                            shape = RoundedCornerShape(23.dp),
                            style = hazeStyle,
                        )
                    } else {
                        Modifier
                    }
                )
                .drawWithContent {
                    drawGlassCapsuleSurface(
                        shader = capsuleShader,
                        isDark = isDark,
                        diffusion = normalized,
                        refractionEnabled = refractionEnabled,
                        contactPos = Offset(size.width * 0.35f, size.height * 0.5f),
                        contactStrength = 0.35f,
                        tintColor = colorScheme.surfaceContainerHigh,
                    )
                    drawContent()
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "${(normalized * 100f).roundToInt()}%  ${if (normalized < 0.25f) "Clear" else if (normalized > 0.75f) "Tinted" else "Default"}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                ),
                color = if (isDark) Color.White else Color.Black,
            )
        }
    }
}
