package com.theveloper.pixelplay.presentation.components.newlook.soft

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.theveloper.pixelplay.presentation.components.newlook.ScrollWish
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SoftMathTest {

    private val around = List(720) { (it * PI / 360).toFloat() }

    @Test
    fun `all shapes look equally large and fit into the room that is painted`() {
        for ((i, shape) in SoftShapes.all.withIndex()) {
            val radii = around.map(shape::radius)
            assertWithMessage("shape $i on average").that(radii.average()).isWithin(0.06).of(1.0)
            assertWithMessage("shape $i at most").that(radii.max()).isLessThan(1.45f)
            assertWithMessage("shape $i at least").that(radii.min()).isGreaterThan(0.5f)
        }
    }

    @Test
    fun `a shape becomes the next one without a jump, and always turns the same way`() {
        var before = SoftShapes.at(0f)
        var time = 0f
        while (time < SoftShapes.EVERY * 9) {
            time += 1 / 120f
            val now = SoftShapes.at(time)
            assertWithMessage("turn at $time").that(now.turn).isAtLeast(before.turn - 0.001f)
            val most = around.maxOf { abs(now.radius(it) - before.radius(it)) }
            // The points of the star sweep the furthest: it turns while it becomes something round.
            assertWithMessage("step at $time").that(most).isLessThan(0.16f)
            before = now
        }
    }

    @Test
    fun `no letter ever jumps or lands`() {
        for (middle in listOf(40f, 120f, 200f, 300f)) {
            val step = 1 / 120f
            var time = 0f
            var last: CloudMath.Pose? = null
            var lastSpeed = Float.NaN
            while (time < CloudMath.ENDS) {
                time += step
                val now = CloudMath.letter(time, middle, FROM, TO) ?: continue
                last?.let { before ->
                    val speed = hypot(now.x - before.x, now.y - before.y) / step
                    // dp a second: a letter that stops dead would lose far more from one frame to the next.
                    if (!lastSpeed.isNaN()) assertWithMessage("letter at $middle, $time s").that(abs(speed - lastSpeed)).isLessThan(9f)
                    lastSpeed = speed
                }
                last = now
            }
            val rest = checkNotNull(last)
            assertThat(hypot(rest.x, rest.y)).isLessThan(0.35f)
            assertThat(rest.alpha).isGreaterThan(0.999f)
            assertThat(rest.blur).isLessThan(0.1f)
        }
    }

    @Test
    fun `letters come with the light, one after the other`() {
        val first = generateSequence(0f) { it + 0.01f }.first { CloudMath.letter(it, 60f, FROM, TO) != null }
        val last = generateSequence(0f) { it + 0.01f }.first { CloudMath.letter(it, 300f, FROM, TO) != null }
        assertThat(first).isLessThan(last)
        assertThat(CloudMath.head(first, FROM, TO)).isWithin(12f).of(64f)
        assertThat(CloudMath.cloud(CloudMath.ENDS)).isEqualTo(0f)
    }

    @Test
    fun `words come in letters, joined ones whole`() {
        assertThat(CloudMath.pieces("Ready to sing").map { "Ready to sing".substring(it) }.joinToString("")).isEqualTo("Readytosing")
        assertThat(CloudMath.pieces("Ready to sing")).hasSize(11)
        assertThat(CloudMath.pieces("جاهز للغناء")).hasSize(2)
        assertThat(CloudMath.pieces("노래할 준비 완료")).hasSize(7)
    }

    @Test
    fun `a jolt is over soon and leaves nothing behind`() {
        assertThat(JoltMath.loose(0f)).isEqualTo(0f)
        assertThat(JoltMath.push(0f)).isEqualTo(0f)
        assertThat((0..62).maxOf { JoltMath.loose(it / 100f) }).isGreaterThan(0.95f)
        assertThat(abs(JoltMath.push(JoltMath.LASTS))).isLessThan(0.02f)
        assertThat(JoltMath.loose(JoltMath.LASTS)).isLessThan(0.02f)
    }

    @Test
    fun `the bars make room on the way down and come back on the way up`() {
        val wish = ScrollWish(down = 28f, up = 32f)
        assertThat(wish.after(-20f, 0f)).isNull()
        assertThat(wish.after(-10f, 0f)).isTrue()
        // A small move the other way is no wish to go back.
        assertThat(wish.after(12f, 0f)).isNull()
        assertThat(wish.after(-5f, 0f)).isNull()
        assertThat(wish.after(20f, 0f)).isNull()
        assertThat(wish.after(20f, 0f)).isFalse()
    }

    @Test
    fun `at the top of the list the bars come back at once`() {
        val wish = ScrollWish(down = 28f, up = 32f)
        assertThat(wish.after(-40f, 0f)).isTrue()
        assertThat(wish.after(3f, 9f)).isFalse()
        assertThat(wish.after(-20f, 0f)).isNull()
    }

    private companion object {
        const val FROM = -24f
        const val TO = 544f
    }
}
