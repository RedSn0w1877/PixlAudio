package com.theveloper.pixelplay.presentation.lyrics

import android.graphics.LinearGradient
import android.graphics.Matrix
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLine
import com.theveloper.pixelplay.presentation.lyrics.model.VoiceRole
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Horizontal placement of the lyric lines (the "lyrics alignment" preference). */
enum class KaraokeAlignment { START, CENTER, END }

/**
 * Everything a line needs to measure and draw, shared by every row of one [KaraokeLyricsView].
 * Rebuilt only when a preference, the font size or the density changes; nodes compare it by
 * identity and re-measure when it is replaced.
 *
 * All lengths are px.
 */
@Stable
internal class LyricsRenderStyle(
    val textMeasurer: TextMeasurer,
    val main: TextStyle,
    val background: TextStyle,
    val translation: TextStyle,
    val romanization: TextStyle,
    /** Main line font size (1 em). */
    val emPx: Float,
    val density: Float,
    val padVerticalPx: Float,
    val padStartPx: Float,
    val padEndPx: Float,
    val extraGapPx: Float,
    val alignment: KaraokeAlignment,
    val hasDuet: Boolean,
    /**
     * Inactive line alpha at construction: 0.20, 0.50 over bright art, 0.55 under increased
     * contrast (§1.2). Draw-only, so it lives in snapshot state read in draw: the bright-art flag
     * flipping on a track change redraws the rows instead of replacing this style (which would
     * re-measure every line).
     */
    inactiveAlpha: Float,
    /** Increased contrast: no word gradient; unsung words 0.6, sung 1.0. */
    val highContrast: Boolean,
    /** No lift and no emphasis (activeness still fades). */
    val reducedMotion: Boolean,
    val showTranslation: Boolean,
    val showRomanization: Boolean,
) {
    val bgEmPx: Float = emPx * BACKGROUND_EM

    internal val inactiveAlphaState = androidx.compose.runtime.mutableFloatStateOf(inactiveAlpha)

    /** Snapshot read: call in draw only. */
    val inactiveAlpha: Float get() = inactiveAlphaState.floatValue

    /** Every glow there is, by strength in steps of 1/255. Made once, so a glowing frame allocates nothing. */
    private val glowShadows = LyricsBlurMath.sigmaDpToRadiusPx(EmphasisMath.GLOW_SIGMA_DP, density).let { radius ->
        Array(GLOW_STEPS + 1) { Shadow(Color.White.copy(alpha = it / GLOW_STEPS.toFloat()), Offset.Zero, radius) }
    }

    /** The shadow that draws a glow of [strength] (0..1), or `null` when there is nothing to see. */
    fun glowShadow(strength: Float): Shadow? {
        val step = (strength * GLOW_STEPS).roundToInt().coerceAtMost(GLOW_STEPS)
        return if (step > 0) glowShadows[step] else null
    }

    /** Left margin of [line] (see [LyricLineAlignment]). */
    fun startPadding(line: PreparedLine, widthPx: Int): Float =
        LyricLineAlignment.startPadding(hasDuet, alignment, line.duetEnd, widthPx, padStartPx, padEndPx)

    /** Right margin of [line] (see [LyricLineAlignment]). */
    fun endPadding(line: PreparedLine, widthPx: Int): Float =
        LyricLineAlignment.endPadding(hasDuet, alignment, line.duetEnd, widthPx, padStartPx, padEndPx)

    /** The side of [line] and of its translation / romanization rows (physical, see [LyricLineAlignment.textAlign]). */
    fun textAlign(line: PreparedLine): TextAlign =
        LyricLineAlignment.textAlign(hasDuet, alignment, line.duetEnd, isRtlText(line.text))

    /** Scale pivot X (0 = left edge, 1 = right edge): the edge the line is aligned to. */
    fun pivotX(line: PreparedLine): Float =
        LyricLineAlignment.pivotX(hasDuet, alignment, line.duetEnd, isRtlText(line.text))

    companion object {
        const val BACKGROUND_EM = 0.65f
        const val TRANSLATION_EM = 0.54f
        const val ROMANIZATION_EM = 0.64f
        const val LINE_HEIGHT_EM = 1.2059f
        const val PRESS_RADIUS_EM = 0.25f
        const val PRESS_INSET_H_EM = 0.3f
        const val PRESS_INSET_V_EM = 0.15f
        const val HIGH_CONTRAST_UNSUNG = 0.6f
        private const val GLOW_STEPS = 255

        /**
         * Scripts whose letters change shape with their neighbours (Arabic, Syriac, N'Ko,
         * Mongolian) or build clusters across syllables (Indic, Myanmar, Khmer, Tibetan). Cutting
         * such a word into separately measured pieces would break its shaping, so these lines
         * draw each piece as a clipped window onto the whole shaped line instead, and skip the
         * per-letter emphasis.
         */
        fun needsShapedPieces(text: String): Boolean {
            for (ch in text) {
                val c = ch.code
                if (c < 0x0590) continue
                if (c in 0x0600..0x08FF || c in 0x0900..0x0DFF || c in 0x0F00..0x0FFF ||
                    c in 0x1000..0x109F || c in 0x1780..0x18AF || c in 0xA8E0..0xA8FF ||
                    c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF
                ) return true
            }
            return false
        }

        /** First strong directional character decides the line's direction. */
        fun isRtlText(text: String): Boolean {
            for (ch in text) {
                when (Character.getDirectionality(ch)) {
                    Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                    Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                    Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                }
            }
            return false
        }
    }
}

/**
 * One lyric line as a single `Modifier.Node` (spec §5.2): measures its text once per width /
 * style, draws it, and exposes its semantics. Put it on an empty layout (a `Spacer`).
 *
 * Draw-phase reads: [LyricRowMotion.hot], [LyricRowMotion.activeness], the press state, and
 * [LyricsClock.nowMs] **only while the line is hot** — so only the one or two hot lines redraw
 * per frame. Position, scale, blur and presence are applied by the parent's layer block.
 */
internal data class LyricLineElement(
    val line: PreparedLine,
    val motion: LyricRowMotion,
    val clock: LyricsClock,
    val style: LyricsRenderStyle,
    val pressed: State<Boolean>,
    val clickLabel: String,
    val onClick: () -> Unit,
) : ModifierNodeElement<LyricLineNode>() {
    override fun create() = LyricLineNode(line, motion, clock, style, pressed, clickLabel, onClick)

    override fun update(node: LyricLineNode) {
        node.update(line, motion, clock, style, pressed, clickLabel, onClick)
    }
}

internal class LyricLineNode(
    private var line: PreparedLine,
    private var motion: LyricRowMotion,
    private var clock: LyricsClock,
    private var style: LyricsRenderStyle,
    private var pressed: State<Boolean>,
    private var clickLabel: String,
    private var onClick: () -> Unit,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode, SemanticsModifierNode {

    override val shouldAutoInvalidate: Boolean get() = false

    // ---- measure cache ----------------------------------------------------------------------
    private var measuredWidth = -1
    private var measuredHeight = 0
    private var layout: TextLayoutResult? = null
    private var romanLayout: TextLayoutResult? = null
    private var transLayout: TextLayoutResult? = null
    private var pieceStyle: TextStyle? = null
    private var textLeft = 0f
    private var textTop = 0f
    private var romanTop = 0f
    private var transTop = 0f
    private var hlLeft = 0f
    private var hlTop = 0f
    private var hlRight = 0f
    private var hlBottom = 0f

    /**
     * Word-sweep pieces (§5.2). Built off the hot frame: when the engine flags the row as about
     * to turn hot ([LyricRowMotion.prefetch]) a posted task builds them, so measuring the pieces
     * never lands on the line-change frame. Built inline only as a fallback (e.g. right after a
     * seek straight into the line).
     */
    private var segments: LineSegments? = null
    private var segmentsBuildPending = false
    /** Bumped on every re-measure, so a posted build for stale text is dropped. */
    private var measureGeneration = 0

    // ---- sweep brush cache --------------------------------------------------------------------
    private var sweepBrush: SweepBrush? = null
    private var sweepKey = Long.MIN_VALUE

    fun update(
        line: PreparedLine,
        motion: LyricRowMotion,
        clock: LyricsClock,
        style: LyricsRenderStyle,
        pressed: State<Boolean>,
        clickLabel: String,
        onClick: () -> Unit,
    ) {
        val old = this.line
        // Only what [measureText] reads. A timing-only change (the sync editor's Earlier/Later
        // nudge rebuilds every line with shifted times) keeps the text layouts and just rebuilds
        // the word pieces, which carry the times.
        val remeasure = style !== this.style || line.text != old.text || line.role != old.role || line.duetEnd != old.duetEnd ||
            line.romanization != old.romanization || line.translation != old.translation
        val retimed = !remeasure && line != old
        val redraw = remeasure || retimed || motion !== this.motion || clock !== this.clock || pressed !== this.pressed
        val semantics = line.text != old.text || clickLabel != this.clickLabel || onClick !== this.onClick
        this.line = line
        this.motion = motion
        this.clock = clock
        this.style = style
        this.pressed = pressed
        this.clickLabel = clickLabel
        this.onClick = onClick
        if (remeasure) {
            measuredWidth = -1
            measureGeneration++
            segments = null
            sweepBrush = null
            sweepKey = Long.MIN_VALUE
            invalidateMeasurement()
        } else if (retimed) {
            // Same text and style: layouts, heights and highlight extents stand. The pieces
            // (and the sweep brush keyed on them) are rebuilt with the new times, and a posted
            // build for the old times is dropped.
            measureGeneration++
            segments = null
            sweepBrush = null
            sweepKey = Long.MIN_VALUE
        }
        if (redraw) invalidateDraw()
        if (semantics) invalidateSemantics()
    }

    // =========================================================================================
    // Measure
    // =========================================================================================

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        if (width != measuredWidth || layout == null) measureText(width)
        val h = measuredHeight
        val placeable = measurable.measure(Constraints.fixed(width, h))
        return layout(width, h) { placeable.place(0, 0) }
    }

    private fun measureText(width: Int) {
        val s = style
        val isBg = line.role == VoiceRole.BACKGROUND
        val align = s.textAlign(line)
        val padStart = s.startPadding(line, width)
        val padEnd = s.endPadding(line, width)
        val contentWidth = (width - padStart - padEnd).roundToInt().coerceAtLeast(1)
        // Exactly the content width: TextMeasurer shrinks a paragraph to its own width when the
        // minimum width is looser, which would leave every short right- or centre-aligned line
        // (a duet singer's, a background vocal under one) sitting at the left of the content box.
        val textConstraints = Constraints.fixedWidth(contentWidth)
        val base = if (isBg) s.background else s.main
        val mainStyle = base.copy(textAlign = align)
        pieceStyle = base.copy(textAlign = TextAlign.Start)

        val main = s.textMeasurer.measure(line.text, mainStyle, constraints = textConstraints)
        val roman = line.romanization?.takeIf { s.showRomanization && it.isNotBlank() }?.let {
            s.textMeasurer.measure(it, s.romanization.copy(textAlign = align), constraints = textConstraints)
        }
        val trans = line.translation?.takeIf { s.showTranslation && it.isNotBlank() }?.let {
            s.textMeasurer.measure(it, s.translation.copy(textAlign = align), constraints = textConstraints)
        }

        val padV = if (isBg) s.padVerticalPx * 0.5f else s.padVerticalPx
        textLeft = padStart
        textTop = padV
        var y = padV + main.size.height
        if (roman != null) {
            y += s.extraGapPx
            romanTop = y
            y += roman.size.height
        }
        if (trans != null) {
            y += s.extraGapPx
            transTop = y
            y += trans.size.height
        }
        val textBottom = y
        y += padV

        // Press highlight: the ink extent of every text block, inflated a little.
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        fun extent(l: TextLayoutResult) {
            for (i in 0 until l.lineCount) {
                minX = min(minX, l.getLineLeft(i))
                maxX = max(maxX, l.getLineRight(i))
            }
        }
        extent(main)
        roman?.let(::extent)
        trans?.let(::extent)
        if (minX > maxX) {
            minX = 0f
            maxX = 0f
        }
        val insetH = s.emPx * LyricsRenderStyle.PRESS_INSET_H_EM
        val insetV = s.emPx * LyricsRenderStyle.PRESS_INSET_V_EM
        hlLeft = (textLeft + minX - insetH).coerceAtLeast(0f)
        hlRight = (textLeft + maxX + insetH).coerceAtMost(width.toFloat())
        hlTop = (textTop - insetV).coerceAtLeast(0f)
        hlBottom = (textBottom + insetV).coerceAtMost(y)

        layout = main
        romanLayout = roman
        transLayout = trans
        measuredWidth = width
        measuredHeight = y.roundToInt()
        segments = null
        measureGeneration++
    }

    /** Builds the word pieces in a posted task (outside any draw pass), once. */
    private fun requestSegments() {
        if (segmentsBuildPending || !isAttached) return
        segmentsBuildPending = true
        val generation = measureGeneration
        coroutineScope.launch {
            segmentsBuildPending = false
            val main = layout
            if (segments == null && main != null && generation == measureGeneration) {
                segments = buildSegments(main)
            }
        }
    }

    // =========================================================================================
    // Draw
    // =========================================================================================

    override fun ContentDrawScope.draw() {
        val main = layout ?: return
        val s = style
        val m = motion

        if (pressed.value) {
            val r = s.emPx * LyricsRenderStyle.PRESS_RADIUS_EM
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(hlLeft, hlTop),
                size = Size(hlRight - hlLeft, hlBottom - hlTop),
                cornerRadius = CornerRadius(r, r),
                alpha = KaraokeAlpha.PRESS_HIGHLIGHT,
            )
        }

        val a = m.activeness
        val hot = m.hot
        val isBg = line.role == VoiceRole.BACKGROUND
        val inactive = s.inactiveAlpha
        val unsung: Float
        val sung: Float
        when {
            isBg -> {
                unsung = KaraokeAlpha.BACKGROUND_UNSUNG
                sung = KaraokeAlpha.lerp(KaraokeAlpha.BACKGROUND_UNSUNG, KaraokeAlpha.BACKGROUND_SUNG, a)
            }
            s.highContrast -> {
                unsung = KaraokeAlpha.lerp(inactive, LyricsRenderStyle.HIGH_CONTRAST_UNSUNG, a)
                sung = KaraokeAlpha.sung(a, inactive)
            }
            else -> {
                unsung = KaraokeAlpha.unsung(a, inactive)
                sung = KaraokeAlpha.sung(a, inactive)
            }
        }

        val animateWords = line.hasWordTiming && (hot || a > ACTIVENESS_EPS)
        if (!animateWords && line.hasWordTiming && segments == null && m.prefetch) requestSegments()
        if (animateWords) {
            val segs = segments ?: buildSegments(main).also { segments = it }
            // Hot: subscribe to the clock. Fading out: sample it without subscribing — the
            // activeness tween already invalidates this draw every frame until it settles.
            val t = if (hot) clock.nowMs else clock.currentMs
            drawSegments(segs, t, a, sung, unsung, isBg)
        } else {
            drawText(
                main,
                color = Color.White,
                topLeft = Offset(textLeft, textTop),
                alpha = if (line.hasWordTiming) unsung else sung,
            )
        }

        romanLayout?.let {
            drawText(it, color = Color.White, topLeft = Offset(textLeft, romanTop), alpha = unsung)
        }
        transLayout?.let {
            val active = max(KaraokeAlpha.TRANSLATION_ACTIVE, inactive + 0.15f)
            val inact = min(inactive, KaraokeAlpha.TRANSLATION_ACTIVE)
            drawText(it, color = Color.White, topLeft = Offset(textLeft, transTop), alpha = KaraokeAlpha.lerp(inact, active, a))
        }
    }

    private fun DrawScope.drawSegments(segs: LineSegments, nowMs: Long, a: Float, sung: Float, unsung: Float, isBg: Boolean) {
        val s = style
        val em = if (isBg) s.bgEmPx else s.emPx
        val motionOn = !s.reducedMotion
        val clip = segs.clipped
        // Light, lift and glow run a little ahead of the sound; the lines themselves change on time.
        val t = nowMs + LineLight.HEAD_START_MS
        val light = segs.light
        light.update(t)
        // Unsung against sung brightness: the dark end of the soft edge, and of the glow of letters not reached yet.
        val dark = if (sung > 0f) (unsung / sung).coerceIn(0f, 1f) else 1f
        val glowScale = if (isBg) a * sung else a
        for (i in 0 until segs.count) {
            val piece = segs.layouts[i]
            val x = segs.left[i]
            val y = segs.top[i]
            if (!segs.timed[i]) {
                if (clip) {
                    drawClippedPiece(segs, i, 0f, piece, LineLight.DARK, null, unsung, unsung)
                } else {
                    drawText(piece, color = Color.White, topLeft = Offset(x, y), alpha = unsung)
                }
                continue
            }
            val run = segs.run[i]
            val phase = when {
                !s.highContrast -> light.phase(run, x, segs.right[i])
                t >= segs.start[i] -> LineLight.LIT
                else -> LineLight.DARK
            }
            val halo = segs.halo[i]
            // A shaped line is cut into boxes, and a glow would end at their edges: it has none, as before.
            val glow = if (motionOn && !clip) segs.glowAt(i, t) * glowScale * (if (phase == LineLight.DARK) dark else 1f) else 0f
            val shadow = if (glow > 0f) s.glowShadow(glow) else null
            if (halo && shadow == null) continue

            var brush: SweepBrush? = null
            if (phase == LineLight.EDGE) {
                brush = sweepBrush(light.edgePx, dark, segs.rtl[i])
                // The brush counts from where the text is drawn: a clipped piece draws the whole line, from the line's own left.
                brush.moveTo(light.edgeLeftPx(run) - if (clip) textLeft else x)
            }
            val lift = if (motionOn) {
                EmphasisMath.liftEm(t, segs.liftStart[i], segs.liftDuration[i], isBg) * em * a
            } else 0f

            if (clip) {
                drawClippedPiece(segs, i, lift, piece, phase, brush, sung, unsung)
            } else if (motionOn && segs.emphasis[i]) {
                val du = segs.wordDurationEff[i]
                val n = segs.graphemeCount[i]
                val gi = segs.graphemeIndex[i]
                val charStart = EmphasisMath.graphemeStartMs(segs.wordStart[i], du, n, gi)
                val e = EmphasisMath.envelope(EmphasisMath.graphemeProgress(t, charStart, du))
                val amount = segs.amount[i]
                // The halo goes where its middle letter goes but keeps its size: the blurred letters stay cached.
                val sc = if (halo) 1f else EmphasisMath.scale(e, amount)
                // Letters spread out from the word's visual middle: mirror the index for RTL.
                val visualIndex = if (segs.rtl[i]) n - 1 - gi else gi
                val dx = EmphasisMath.offsetXEm(e, amount, n, visualIndex) * em
                val dy = EmphasisMath.offsetYEm(e, amount) * em
                val hop = EmphasisMath.hopEm(t, charStart, du) * em * a
                val w = piece.size.width
                val h = piece.size.height
                withTransform({
                    translate(x + dx, y - lift + dy - hop)
                    scale(sc, sc, Offset(w / 2f, h / 2f))
                }) {
                    if (halo) {
                        drawPiece(piece, phase, brush, HALO_INK, HALO_INK, shadow)
                    } else {
                        drawPiece(piece, phase, brush, sung, unsung, null)
                    }
                }
            } else {
                withTransform({ translate(x, y - lift) }) {
                    drawPiece(piece, phase, brush, sung, unsung, shadow)
                }
            }
        }
    }

    /** A piece of a shaped line: the whole line, clipped to the piece's box and lifted with it. */
    private fun DrawScope.drawClippedPiece(
        segs: LineSegments,
        i: Int,
        lift: Float,
        main: TextLayoutResult,
        phase: Int,
        brush: SweepBrush?,
        sung: Float,
        unsung: Float,
    ) {
        withTransform({
            translate(0f, -lift)
            clipRect(segs.left[i], segs.top[i], segs.right[i], segs.clipBottom[i])
        }) {
            val origin = Offset(textLeft, textTop)
            if (phase == LineLight.EDGE && brush != null) {
                drawText(main, brush = brush, topLeft = origin, alpha = sung)
            } else {
                drawText(main, color = Color.White, topLeft = origin, alpha = if (phase == LineLight.LIT) sung else unsung)
            }
        }
    }

    private fun DrawScope.drawPiece(
        piece: TextLayoutResult,
        phase: Int,
        brush: SweepBrush?,
        sung: Float,
        unsung: Float,
        shadow: Shadow?,
    ) {
        if (phase == LineLight.EDGE && brush != null) {
            drawText(piece, brush = brush, alpha = sung, shadow = shadow)
        } else {
            drawText(piece, color = Color.White, alpha = if (phase == LineLight.LIT) sung else unsung, shadow = shadow)
        }
    }

    /**
     * The cached soft-edge brush: one `LinearGradient(0 → fade, [sung, unsung])` whose local
     * matrix is the only thing that changes per frame. Its colours are relative (1 and
     * `unsung/sung`, with the draw alpha = `sung`), so it is rebuilt only when that ratio moves
     * by a 1/64 step — i.e. during the activeness tween, not during a sweep.
     */
    private fun sweepBrush(fade: Float, ratio: Float, rtl: Boolean): SweepBrush {
        val q = (ratio * 64f).roundToInt()
        val key = (q.toLong() shl 33) or ((if (rtl) 1L else 0L) shl 32) or (fade.toRawBits().toLong() and 0xffffffffL)
        val cached = sweepBrush
        if (cached != null && sweepKey == key) return cached
        val sungArgb = Color.White.toArgb()
        val unsungArgb = Color.White.copy(alpha = q / 64f).toArgb()
        val colors = if (rtl) intArrayOf(unsungArgb, sungArgb) else intArrayOf(sungArgb, unsungArgb)
        val shader = LinearGradient(0f, 0f, fade.coerceAtLeast(1f), 0f, colors, null, android.graphics.Shader.TileMode.CLAMP)
        return SweepBrush(shader).also {
            sweepBrush = it
            sweepKey = key
        }
    }

    // =========================================================================================
    // Word pieces
    // =========================================================================================

    private fun buildSegments(main: TextLayoutResult): LineSegments {
        val s = style
        val text = line.text
        val syllables = line.syllables.orEmpty()
        val pStyle = pieceStyle ?: s.main
        val isBg = line.role == VoiceRole.BACKGROUND
        val em = if (isBg) s.bgEmPx else s.emPx
        val lineHeight = em * LyricsRenderStyle.LINE_HEIGHT_EM
        val out = ArrayList<Piece>(syllables.size + 4)
        val covered = BooleanArray(text.length)
        val shaped = LyricsRenderStyle.needsShapedPieces(text)

        fun lineOf(offset: Int) = main.getLineForOffset(offset.coerceIn(0, (text.length - 1).coerceAtLeast(0)))

        /** Box of `[a, b)` that sits on one visual line, as (left, right) in text coordinates. */
        fun boxLeft(a: Int, b: Int): Float {
            val r1 = main.getBoundingBox(a)
            val r2 = main.getBoundingBox((b - 1).coerceAtLeast(a))
            return min(r1.left, r2.left)
        }

        fun boxRight(a: Int, b: Int): Float {
            val r1 = main.getBoundingBox(a)
            val r2 = main.getBoundingBox((b - 1).coerceAtLeast(a))
            return max(r1.right, r2.right)
        }

        fun rtlAt(a: Int) = main.getBidiRunDirection(a) == ResolvedTextDirection.Rtl

        /** Splits `[a, b)` into runs that each stay on one visual line. */
        fun runs(a: Int, b: Int, onRun: (Int, Int, Int) -> Unit) {
            var runStart = a
            var runLine = lineOf(a)
            for (c in a + 1 until b) {
                val l = lineOf(c)
                if (l != runLine) {
                    onRun(runStart, c, runLine)
                    runStart = c
                    runLine = l
                }
            }
            if (b > runStart) onRun(runStart, b, runLine)
        }

        // What the light runs over: every syllable, cut where the line wraps, each cut with its share of the time.
        val parts = ArrayList<Part>(syllables.size + 2)
        val firstPart = IntArray(syllables.size + 1)
        var from = 0
        while (from < syllables.size) {
            var to = from
            while (to + 1 < syllables.size && syllables[to + 1].wordIndex == syllables[from].wordIndex) to++
            val wordLetters = LineLight.letterCount(
                text, syllables[from].charStart.coerceIn(0, text.length), syllables[to].charEnd.coerceIn(0, text.length),
            )
            for (q in from..to) {
                firstPart[q] = parts.size
                val syl = syllables[q]
                val cs = syl.charStart.coerceIn(0, text.length)
                val ce = syl.charEnd.coerceIn(cs, text.length)
                if (ce <= cs) continue
                val letters = LineLight.letterCount(text, cs, ce)
                var total = 0f
                runs(cs, ce) { a, b, _ -> total += boxRight(a, b) - boxLeft(a, b) }
                val duration = (syl.endMs - syl.startMs).coerceAtLeast(1L)
                var acc = syl.startMs.toFloat()
                runs(cs, ce) { a, b, l ->
                    val left = boxLeft(a, b)
                    val right = boxRight(a, b)
                    val share = if (total > 0f) (right - left) / total else 1f
                    val start = acc.toLong()
                    acc += duration * share
                    parts += Part(
                        a = a, b = b,
                        span = LightSpan(
                            row = l, startMs = start, endMs = acc.toLong().coerceAtLeast(start + 1L),
                            left = textLeft + left, right = textLeft + right, rtl = rtlAt(a),
                            letters = letters, wordLetters = wordLetters, endsWord = q == to,
                        ),
                    )
                }
                for (c in cs until ce) covered[c] = true
            }
            from = to + 1
        }
        firstPart[syllables.size] = parts.size
        val light = LineLight.build(parts.map { it.span }, EmphasisMath.fadeWidthPx(lineHeight))

        var k = 0
        while (k < syllables.size) {
            val syl = syllables[k]
            if (syl.emphasis && !shaped) {
                var j = k
                while (j + 1 < syllables.size && syllables[j + 1].wordIndex == syl.wordIndex) j++
                val ws = syl.charStart.coerceIn(0, text.length)
                val we = syllables[j].charEnd.coerceIn(ws, text.length)
                var wordEnd = syl.endMs
                for (q in k..j) wordEnd = max(wordEnd, syllables[q].endMs)
                val wordStart = syl.startMs
                val durationMs = wordEnd - wordStart
                val isLast = syl.wordIndex == line.lastWordIndex
                val duEff = EmphasisMath.effectiveDurationMs(durationMs, isLast)
                val amount = EmphasisMath.amount(durationMs, isLast)
                val held = EmphasisMath.heldGlow(durationMs)
                val bounds = EmphasisMath.graphemeBoundaries(text.substring(ws, we))
                var n = 0
                for (g in 0 until bounds.size - 1) {
                    if (text.substring(ws + bounds[g], ws + bounds[g + 1]).isNotBlank()) n++
                }
                val wordParts = firstPart[k] until firstPart[j + 1]
                if (wordParts.isEmpty()) {
                    k = j + 1
                    continue
                }
                // Signs between the syllables of the word (a hyphen) are drawn with its letters.
                for (c in ws until we) covered[c] = true
                val letters = ArrayList<Piece>(n)
                var gi = 0
                for (g in 0 until bounds.size - 1) {
                    val ga = ws + bounds[g]
                    val gb = ws + bounds[g + 1]
                    if (text.substring(ga, gb).isBlank()) continue
                    // The part of the word this letter stands in, for its light and its lift.
                    var part = wordParts.first
                    for (p in wordParts) if (ga >= parts[p].a && ga < parts[p].b) part = p
                    val owner = syllables[ownerOf(firstPart, part, k, j)]
                    letters += Piece(
                        a = ga, b = gb, line = lineOf(ga), timed = true, part = part,
                        left = textLeft + boxLeft(ga, gb), right = textLeft + boxRight(ga, gb), rtl = parts[part].span.rtl,
                        start = parts[part].span.startMs,
                        liftStart = owner.startMs, liftDuration = owner.endMs - owner.startMs,
                        emphasis = true, graphemeIndex = gi, graphemeCount = n.coerceAtLeast(1),
                        wordStart = wordStart, wordDuration = durationMs, wordDurationEff = duEff, amount = amount,
                    )
                    gi++
                }
                // The word glows as one piece, under its letters: one halo for each timed part.
                for (p in wordParts) {
                    val pump = syllables[ownerOf(firstPart, p, k, j)].pump
                    if (held <= 0f && pump <= 0f) continue
                    val own = letters.filter { it.part == p }
                    val middle = own.getOrNull(own.size / 2) ?: continue
                    out += middle.halo(parts[p], held, pump)
                }
                out += letters
                k = j + 1
                continue
            }

            for (p in firstPart[k] until firstPart[k + 1]) {
                val part = parts[p]
                out += Piece(
                    a = part.a, b = part.b, line = part.span.row, timed = true, part = p,
                    left = part.span.left, right = part.span.right, rtl = part.span.rtl,
                    start = part.span.startMs, liftStart = syl.startMs, liftDuration = syl.endMs - syl.startMs,
                    pump = syl.pump,
                )
            }
            k++
        }

        // Text no syllable covers (punctuation, untimed tails): drawn in the unsung colour.
        var c = 0
        while (c < text.length) {
            if (covered[c] || text[c].isWhitespace()) {
                c++
                continue
            }
            var e = c + 1
            while (e < text.length && !covered[e] && !text[e].isWhitespace()) e++
            runs(c, e) { a, b, l ->
                out += Piece(
                    a = a, b = b, line = l, timed = false, part = -1,
                    left = textLeft + boxLeft(a, b), right = textLeft + boxRight(a, b), rtl = rtlAt(a),
                    start = Long.MAX_VALUE, liftStart = 0L, liftDuration = 0L,
                )
            }
            c = e
        }

        return LineSegments.from(
            out, light, text, main, pStyle, s.textMeasurer, textTop, clipped = shaped,
        )
    }

    /** The syllable (of `from..to`) that part [part] was cut from. */
    private fun ownerOf(firstPart: IntArray, part: Int, from: Int, to: Int): Int {
        for (q in from..to) if (part < firstPart[q + 1]) return q
        return to
    }

    // =========================================================================================
    // Semantics
    // =========================================================================================

    override fun SemanticsPropertyReceiver.applySemantics() {
        text = AnnotatedString(line.text)
        onClick(label = clickLabel) {
            onClick()
            true
        }
    }

    private companion object {
        const val ACTIVENESS_EPS = 0.002f

        /** A halo's own letters: as good as invisible, but not nothing, or the glow around them is skipped too. */
        const val HALO_INK = 1f / 255f
    }
}

/** Soft-edge gradient; the shader instance never changes, only its local matrix. */
private class SweepBrush(private val shader: LinearGradient) : ShaderBrush() {
    private val matrix = Matrix()

    fun moveTo(x: Float) {
        matrix.setTranslate(x, 0f)
        shader.setLocalMatrix(matrix)
    }

    override fun createShader(size: Size): Shader = shader
}

/** The characters `[a, b)` of one syllable on one visible row, with the light that runs over them. */
private class Part(val a: Int, val b: Int, val span: LightSpan)

/** Build-time description of one drawn piece of a word-synced line. Coordinates are node-local px. */
private class Piece(
    val a: Int,
    val b: Int,
    val line: Int,
    val timed: Boolean,
    /** Index of the [Part] whose light falls on it. */
    val part: Int,
    val left: Float,
    val right: Float,
    val rtl: Boolean,
    val start: Long,
    val liftStart: Long,
    val liftDuration: Long,
    val emphasis: Boolean = false,
    val graphemeIndex: Int = 0,
    val graphemeCount: Int = 1,
    val wordStart: Long = 0L,
    val wordDuration: Long = 0L,
    val wordDurationEff: Float = 1f,
    val amount: Float = 0f,
    val held: Float = 0f,
    val pump: Float = 0f,
    val halo: Boolean = false,
) {
    /** The glow around [whole], the part of the word this letter is the middle of. */
    fun halo(whole: Part, held: Float, pump: Float) = Piece(
        a = whole.a, b = whole.b, line = line, timed = true, part = part,
        left = whole.span.left, right = whole.span.right, rtl = rtl,
        start = start, liftStart = liftStart, liftDuration = liftDuration,
        emphasis = true, graphemeIndex = graphemeIndex, graphemeCount = graphemeCount,
        wordStart = wordStart, wordDuration = wordDuration, wordDurationEff = wordDurationEff, amount = amount,
        held = held, pump = pump, halo = true,
    )
}

/**
 * The per-piece draw data of a hot word-synced line, in primitive arrays so the per-frame draw
 * allocates nothing. Coordinates are node-local px.
 */
private class LineSegments(
    val count: Int,
    val light: LineLight,
    val layouts: Array<TextLayoutResult>,
    val left: FloatArray,
    val right: FloatArray,
    val top: FloatArray,
    val clipBottom: FloatArray,
    val timed: BooleanArray,
    /** The run of [light] each piece is lit by. */
    val run: IntArray,
    val rtl: BooleanArray,
    /** Start of the syllable: all that increased contrast needs, it has no soft edge. */
    val start: LongArray,
    val liftStart: LongArray,
    val liftDuration: LongArray,
    val emphasis: BooleanArray,
    val graphemeIndex: IntArray,
    val graphemeCount: IntArray,
    val wordStart: LongArray,
    val wordDuration: LongArray,
    val wordDurationEff: FloatArray,
    val amount: FloatArray,
    /** Glow of the whole held word, and of this syllable alone. */
    val held: FloatArray,
    val pump: FloatArray,
    /** Draws nothing but the glow of a held word, under its letters. */
    val halo: BooleanArray,
    /** Shaped-script line: [layouts] all hold the full line, drawn clipped to each piece. */
    val clipped: Boolean,
) {
    /** Glow of piece [i] at [t]: the stronger of the two counts, never the sum. */
    fun glowAt(i: Int, t: Long): Float {
        val held = held[i]
        val pump = pump[i]
        if (held <= 0f && pump <= 0f) return 0f
        val word = if (held > 0f) {
            held * EmphasisMath.glowLevel((t - wordStart[i]).toFloat(), wordDuration[i].toFloat(), EmphasisMath.HELD_GLOW_PERIOD_MS)
        } else 0f
        val piece = if (pump > 0f) {
            pump * EmphasisMath.glowLevel((t - liftStart[i]).toFloat(), liftDuration[i].toFloat(), EmphasisMath.PUMP_PERIOD_MS)
        } else 0f
        return max(word, piece)
    }

    companion object {
        fun from(
            pieces: List<Piece>,
            light: LineLight,
            text: String,
            main: TextLayoutResult,
            pieceStyle: TextStyle,
            measurer: TextMeasurer,
            originY: Float,
            clipped: Boolean,
        ): LineSegments {
            val n = pieces.size
            val layouts = Array(n) { i ->
                val p = pieces[i]
                if (clipped) main else measurer.measure(text.substring(p.a, p.b), pieceStyle, softWrap = false, maxLines = 1)
            }
            return LineSegments(
                count = n,
                light = light,
                layouts = layouts,
                left = FloatArray(n) { pieces[it].left },
                right = FloatArray(n) { pieces[it].right },
                top = FloatArray(n) { originY + main.getLineTop(pieces[it].line) },
                clipBottom = FloatArray(n) { originY + main.getLineBottom(pieces[it].line) },
                timed = BooleanArray(n) { pieces[it].timed },
                run = IntArray(n) { if (pieces[it].timed) light.runOf[pieces[it].part] else 0 },
                rtl = BooleanArray(n) { pieces[it].rtl },
                start = LongArray(n) { pieces[it].start },
                liftStart = LongArray(n) { pieces[it].liftStart },
                liftDuration = LongArray(n) { pieces[it].liftDuration },
                emphasis = BooleanArray(n) { pieces[it].emphasis },
                graphemeIndex = IntArray(n) { pieces[it].graphemeIndex },
                graphemeCount = IntArray(n) { pieces[it].graphemeCount },
                wordStart = LongArray(n) { pieces[it].wordStart },
                wordDuration = LongArray(n) { pieces[it].wordDuration },
                wordDurationEff = FloatArray(n) { pieces[it].wordDurationEff },
                amount = FloatArray(n) { pieces[it].amount },
                held = FloatArray(n) { pieces[it].held },
                pump = FloatArray(n) { pieces[it].pump },
                halo = BooleanArray(n) { pieces[it].halo },
                clipped = clipped,
            )
        }
    }
}
