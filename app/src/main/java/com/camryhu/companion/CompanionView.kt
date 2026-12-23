package com.camryhu.companion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A stand-in 2D car buddy drawn on a Canvas, and an example of [CompanionAnimator].
 * Replace it with your own renderer: implement CompanionAnimator and collect the same flows.
 *
 * Touch: tap = poke, stroke across it = pet, quick back-and-forth = tickle.
 */
class CompanionView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs), CompanionAnimator {

    /** Touch hook: wire this to CompanionViewModel.touch(). */
    var onTouchKind: ((String) -> Unit)? = null

    private var ui = CompanionUi()
    private var mouthTarget = 0f
    private var mouth = 0f
    private var stateSince = SystemClock.uptimeMillis()
    private var lastBeat = 0L
    private var beatN = 0
    private var syllableAt = 0L
    private var nextBlink = 0L
    private var blinkAt = 0L
    private var touchFlash = 0L

    private data class Particle(var x: Float, var y: Float, val vx: Float, val vy: Float, val born: Long, val kind: Int)
    private val particles = ArrayList<Particle>()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 34, 48) }
    private val r = RectF()
    private val path = Path()

    // ------------------------------------------------------------ CompanionAnimator

    override fun onState(ui: CompanionUi) {
        if (ui.state != this.ui.state || ui.clip != this.ui.clip) {
            stateSince = SystemClock.uptimeMillis()
            if (ui.state == CompanionState.HAPPY) repeat(4) { spawn(2) }
        }
        this.ui = ui
        invalidate()
    }

    override fun onMouth(level: Float) { mouthTarget = level }

    override fun onCue(cue: Cue) {
        val now = SystemClock.uptimeMillis()
        when (cue) {
            is Cue.Beat -> { lastBeat = now; beatN = cue.n; if (cue.n % 4 == 0) spawn(3) }
            is Cue.Syllable -> { syllableAt = now; spawn(1) }
            is Cue.Sound -> if (cue.clip == Clip.AWW || cue.clip == Clip.YAY) spawn(2)
            is Cue.Touch -> { touchFlash = now; if (cue.kind != "poke") spawn(2) }
        }
    }

    // ------------------------------------------------------------ drawing

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postInvalidateOnAnimation() }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val t = now / 1000f
        val since = (now - stateSince) / 1000f
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w / 1600f, h / 1100f)      // character scale: ~370 px tall on 1920x720
        val cx = w * 0.5f
        val ground = h * 0.86f
        mouth += (mouthTarget - mouth) * 0.45f

        // background: night-blue to dashboard-black
        p.shader = LinearGradient(0f, 0f, 0f, h, Color.rgb(16, 22, 40), Color.rgb(6, 8, 14), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // ---- body motion per state
        var dx = 0f; var dy = 0f; var rot = 0f; var squash = 1f; var spinX = 1f
        var lHand = floatArrayOf(-150f, 40f); var rHand = floatArrayOf(150f, 40f)
        var lFoot = 0f; var rFoot = 0f
        val beatPhase = ((now - lastBeat) / 1000f * max(1, ui.bpm) / 60f).coerceIn(0f, 1f)
        val breathe = sin(t * 2.2f) * 4f
        when (ui.state) {
            CompanionState.IDLE -> { dy = breathe; rot = sin(t * 0.7f) * 2f }
            CompanionState.ATTENTION -> {
                dy = -abs(sin(since * 5f)) * 40f
                rHand = floatArrayOf(170f + sin(since * 14f) * 30f, -150f)
            }
            CompanionState.TALKING -> {
                dy = breathe; rot = sin(t * 3f) * 3f
                rHand = floatArrayOf(160f, 10f + sin(t * 4f) * 25f)
            }
            CompanionState.REACTING -> when (ui.clip) {
                Clip.GIGGLE -> { rot = sin(since * 30f) * 4f; dy = -abs(sin(since * 12f)) * 10f; lHand = floatArrayOf(-80f, 60f); rHand = floatArrayOf(80f, 60f) }
                Clip.GASP, Clip.WOW, Clip.OH -> { dy = -24f * max(0f, 1 - since * 2); lHand = floatArrayOf(-170f, -60f); rHand = floatArrayOf(170f, -60f) }
                Clip.HMM -> { rot = -6f; rHand = floatArrayOf(60f, 110f) }
                Clip.UFF -> { dy = 14f; squash = 0.96f; lHand = floatArrayOf(-130f, 110f); rHand = floatArrayOf(130f, 110f) }
                Clip.YAWN -> { rot = -4f; lHand = floatArrayOf(-60f, -120f); rHand = floatArrayOf(60f, -120f) }
                Clip.YAY -> { dy = -abs(sin(since * 8f)) * 50f; lHand = floatArrayOf(-150f, -170f); rHand = floatArrayOf(150f, -170f) }
                else -> { dy = breathe }
            }
            CompanionState.SINGING -> {
                rot = sin(t * 2.4f) * 8f; dx = sin(t * 2.4f) * 18f
                val pop = max(0f, 1 - (now - syllableAt) / 250f)
                dy = -pop * 10f
                lHand = floatArrayOf(-170f, -40f + sin(t * 2.4f) * 30f); rHand = floatArrayOf(170f, -40f - sin(t * 2.4f) * 30f)
            }
            CompanionState.DANCING -> {
                val hit = 1 - beatPhase
                when (ui.style) {
                    "robot" -> { rot = if (beatN % 2 == 0) 10f else -10f; lHand = floatArrayOf(-170f, if (beatN % 2 == 0) -120f else 60f); rHand = floatArrayOf(170f, if (beatN % 2 == 0) 60f else -120f) }
                    "wiggle" -> { dx = sin(t * 9f) * 30f; rot = sin(t * 9f) * 10f }
                    "spin" -> { spinX = cos(t * 5f); dy = -hit * 30f }
                    "shuffle" -> { dx = sin(t * 4f) * 60f; lFoot = max(0f, sin(t * 8f)) * 26f; rFoot = max(0f, -sin(t * 8f)) * 26f }
                    else -> { squash = 1 - hit * 0.08f; dy = -hit * 36f; lHand = floatArrayOf(-170f, -140f * hit); rHand = floatArrayOf(170f, -140f * hit) }
                }
                if (ui.style != "shuffle") { lFoot = if (beatN % 2 == 0) hit * 22f else 0f; rFoot = if (beatN % 2 == 1) hit * 22f else 0f }
            }
            CompanionState.THINKING -> { rot = -5f + sin(t) * 2f; dy = breathe; rHand = floatArrayOf(70f, 110f) }
            CompanionState.HAPPY -> { dy = -abs(sin(since * 7f)) * 26f; rot = sin(since * 7f) * 4f }
            CompanionState.SLEEPING -> { rot = -10f; dy = 18f + sin(t * 1.2f) * 5f; squash = 1 + sin(t * 1.2f) * 0.015f; if (now % 2600 < 30) spawn(0) }
        }

        // shadow
        p.color = Color.argb(110, 0, 0, 0)
        val sh = 1 - min(0.5f, -dy / 120f)
        r.set(cx + dx - 170 * s * sh, ground - 14 * s, cx + dx + 170 * s * sh, ground + 14 * s)
        c.drawOval(r, p)
        p.color = Color.argb(60, 90, 200, 255)
        r.inset(-40 * s, -6 * s); c.drawOval(r, p)

        c.save()
        c.translate(cx + dx * s, ground + dy * s)
        c.rotate(rot, 0f, -200 * s)
        c.scale(spinX * s, squash * s)

        // shoes
        p.color = Color.rgb(235, 90, 70)
        r.set(-120f, -38f - lFoot, -20f, 0f - lFoot); c.drawRoundRect(r, 30f, 30f, p)
        r.set(20f, -38f - rFoot, 120f, 0f - rFoot); c.drawRoundRect(r, 30f, 30f, p)

        // body (small, rounded)
        p.color = Color.rgb(222, 228, 240)
        r.set(-95f, -190f, 95f, -50f); c.drawRoundRect(r, 70f, 70f, p)
        p.color = Color.rgb(70, 200, 255)
        c.drawCircle(0f, -125f, 16f + (if (ui.state == CompanionState.DANCING) (1 - beatPhase) * 8f else 0f), p)

        // floating hands
        p.color = Color.rgb(240, 244, 252)
        c.drawCircle(lHand[0], -130f + lHand[1], 34f, p)
        c.drawCircle(rHand[0], -130f + rHand[1], 34f, p)

        // head
        p.color = Color.rgb(245, 247, 252)
        r.set(-200f, -470f, 200f, -180f); c.drawRoundRect(r, 130f, 130f, p)
        // antenna
        stroke.color = Color.rgb(200, 206, 220); stroke.strokeWidth = 10f
        c.drawLine(0f, -470f, 0f, -530f, stroke)
        val glow = if (ui.state == CompanionState.DANCING) 1 - beatPhase else if (ui.generating) (sin(t * 6f) + 1) / 2 else 0.3f
        p.color = Color.argb(255, 255, (140 + 100 * glow).toInt(), 60)
        c.drawCircle(0f, -540f, 18f + 6f * glow, p)
        // visor
        p.color = Color.rgb(18, 24, 44)
        r.set(-165f, -430f, 165f, -220f); c.drawRoundRect(r, 100f, 100f, p)

        drawFace(c, now, t, since)
        c.restore()

        drawParticles(c, now, cx + dx * s, ground + (dy - 560) * s, s)
        drawBubble(c, cx, ground - 600 * s, s, t)

        if (now - touchFlash < 250) { p.color = Color.argb(((250 - (now - touchFlash)) / 4).toInt(), 255, 255, 255); c.drawRect(0f, 0f, w, h, p) }
        postInvalidateOnAnimation()
    }

    private fun drawFace(c: Canvas, now: Long, t: Float, since: Float) {
        val eye = Color.rgb(110, 225, 255)
        p.color = eye
        stroke.color = eye; stroke.strokeWidth = 16f
        if (now > nextBlink) { blinkAt = now; nextBlink = now + 2500 + (now % 3000) }
        val blink = if (now - blinkAt < 140) 0.1f else 1f
        val look = when (ui.state) {
            CompanionState.THINKING -> floatArrayOf(-30f, -30f)
            CompanionState.REACTING -> if (ui.clip == Clip.HMM) floatArrayOf(25f, -30f) else floatArrayOf(0f, 0f)
            else -> floatArrayOf(sin(t * 0.5f) * 14f, 0f)
        }
        val ex = 70f; val ey = -340f + look[1]
        val closed = ui.state == CompanionState.SLEEPING || (ui.state == CompanionState.REACTING && ui.clip == Clip.YAWN)
        val happyEyes = ui.state == CompanionState.HAPPY || ui.state == CompanionState.SINGING ||
            (ui.state == CompanionState.REACTING && (ui.clip == Clip.GIGGLE || ui.clip == Clip.YAY))
        val big = ui.state == CompanionState.REACTING && (ui.clip == Clip.GASP || ui.clip == Clip.WOW || ui.clip == Clip.OH)
        for (side in listOf(-1f, 1f)) {
            val x = side * ex + look[0]
            when {
                closed -> c.drawLine(x - 30f, ey + 10f, x + 30f, ey + 10f, stroke)
                happyEyes -> { path.reset(); path.moveTo(x - 32f, ey + 14f); path.quadTo(x, ey - 30f, x + 32f, ey + 14f); c.drawPath(path, stroke) }
                ui.state == CompanionState.REACTING && ui.clip == Clip.AWW -> drawHeart(c, x, ey, 34f, Color.rgb(255, 110, 150))
                else -> {
                    val sz = if (big) 1.3f else 1f
                    r.set(x - 28f * sz, ey - 40f * sz * blink, x + 28f * sz, ey + 40f * sz * blink)
                    c.drawRoundRect(r, 28f, 28f, p)
                    p.color = Color.WHITE
                    c.drawCircle(x + 8f, ey - 14f * blink, 8f, p)
                    p.color = eye
                }
            }
        }
        // cheeks
        if (happyEyes || ui.state == CompanionState.TALKING) {
            p.color = Color.argb(90, 255, 120, 150)
            c.drawCircle(-125f, -280f, 22f, p); c.drawCircle(125f, -280f, 22f, p)
        }
        // mouth: lip-sync level, or a shape per state
        p.color = eye
        val open = when (ui.state) {
            CompanionState.TALKING, CompanionState.ATTENTION, CompanionState.SINGING -> mouth
            CompanionState.REACTING -> when (ui.clip) { Clip.GASP, Clip.OH, Clip.WOW -> 0.7f; Clip.YAWN -> 1f; Clip.GIGGLE, Clip.YAY -> 0.45f; else -> 0.1f }
            else -> 0f
        }
        if (open > 0.05f) {
            r.set(-30f - open * 10f, -262f - open * 18f, 30f + open * 10f, -258f + open * 26f)
            c.drawRoundRect(r, 30f, 30f, p)
        } else {
            stroke.strokeWidth = 10f
            path.reset()
            val curve = if (ui.mood.label == "bored" || ui.clip == Clip.UFF) -10f else 16f
            path.moveTo(-34f, -262f); path.quadTo(0f, -262f + curve, 34f, -262f); c.drawPath(path, stroke)
        }
    }

    private fun drawHeart(c: Canvas, x: Float, y: Float, size: Float, color: Int) {
        p.color = color
        path.reset()
        path.moveTo(x, y + size * 0.9f)
        path.cubicTo(x - size * 1.4f, y - size * 0.1f, x - size * 0.6f, y - size * 1.1f, x, y - size * 0.35f)
        path.cubicTo(x + size * 0.6f, y - size * 1.1f, x + size * 1.4f, y - size * 0.1f, x, y + size * 0.9f)
        c.drawPath(path, p)
    }

    /** kind: 0 = Z, 1 = note, 2 = heart, 3 = star */
    private fun spawn(kind: Int) {
        if (particles.size > 30) return
        val now = SystemClock.uptimeMillis()
        val a = (now % 628) / 100f
        particles += Particle(0f, 0f, cos(a) * 40f, -90f - (now % 50), now, kind)
    }

    private fun drawParticles(c: Canvas, now: Long, ox: Float, oy: Float, s: Float) {
        text.textSize = 54f * s
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val q = iter.next()
            val age = (now - q.born) / 1000f
            if (age > 2.2f) { iter.remove(); continue }
            val x = ox + (q.vx * age + sin(age * 4f) * 20f) * s
            val y = oy + q.vy * age * s
            val alpha = (255 * (1 - age / 2.2f)).toInt()
            when (q.kind) {
                0 -> { text.color = Color.argb(alpha, 180, 200, 255); c.drawText("z", x + 120 * s, y, text) }
                1 -> { text.color = Color.argb(alpha, 255, 220, 120); c.drawText("♪", x + 160 * s, y, text) }
                2 -> drawHeart(c, x, y, 22f * s, Color.argb(alpha, 255, 110, 150))
                else -> { text.color = Color.argb(alpha, 255, 240, 140); c.drawText("✦", x - 180 * s + age * 90 * s, y, text) }
            }
        }
    }

    private fun drawBubble(c: Canvas, cx: Float, top: Float, s: Float, t: Float) {
        val msg = when {
            ui.state == CompanionState.THINKING || (ui.generating && ui.state == CompanionState.IDLE) ->
                ".".repeat(1 + ((t * 2).toInt() % 3))
            ui.state == CompanionState.TALKING || ui.state == CompanionState.ATTENTION || ui.state == CompanionState.SINGING -> ui.text
            else -> null
        } ?: return
        if (msg.isBlank()) return
        text.textSize = 30f * s
        text.color = Color.rgb(30, 34, 48)
        val maxW = (width * 0.62f).toInt()
        val layout = StaticLayout.Builder.obtain(msg, 0, msg.length, text, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        val bw = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) } + 60 * s
        val bh = layout.height + 40 * s
        val y = max(12f, top - bh)
        p.color = Color.argb(235, 250, 252, 255)
        r.set(cx - bw / 2, y, cx + bw / 2, y + bh); c.drawRoundRect(r, 28 * s, 28 * s, p)
        path.reset(); path.moveTo(cx - 18 * s, y + bh); path.lineTo(cx, y + bh + 26 * s); path.lineTo(cx + 18 * s, y + bh); c.drawPath(path, p)
        c.save(); c.translate(cx - maxW / 2f, y + 20 * s); layout.draw(c); c.restore()
    }

    // ------------------------------------------------------------ touch

    private var downX = 0f; private var downY = 0f; private var travel = 0f; private var turns = 0
    private var lastX = 0f; private var lastDir = 0; private var downAt = 0L

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; lastX = e.x; travel = 0f; turns = 0; lastDir = 0; downAt = e.eventTime }
            MotionEvent.ACTION_MOVE -> {
                travel += hypot(e.x - lastX, 0f)
                val dir = if (e.x > lastX + 4) 1 else if (e.x < lastX - 4) -1 else lastDir
                if (dir != 0 && lastDir != 0 && dir != lastDir) turns++
                lastDir = dir; lastX = e.x
            }
            MotionEvent.ACTION_UP -> {
                val kind = when {
                    turns >= 4 && e.eventTime - downAt < 2500 -> "tickle"
                    travel > 120 -> "pet"
                    else -> "poke"
                }
                onTouchKind?.invoke(kind)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

}
