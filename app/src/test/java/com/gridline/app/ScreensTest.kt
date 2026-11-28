package com.gridline.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.gridline.app.course.Progress
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/** Screenshots of the main screens for eyeballing layout. Skipped unless -Dgridline.render=<dir>. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    private fun shot(a: Activity, name: String) {
        val dir = File(System.getProperty("gridline.render")!!, "screens").apply { mkdirs() }
        val root: View = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun idle(ms: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun screens() {
        assumeTrue(!System.getProperty("gridline.render").isNullOrEmpty())
        // Pretend the first two lessons are done so the path shows all three node states.
        val p = Progress(RuntimeEnvironment.getApplication())
        p.complete("u1l1", 3, 15)
        p.complete("u1l2", 2, 12)

        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle(500)
        shot(main, "home")

        for (lesson in listOf("u1l1", "u2l1", "u5l2")) {
            val l = Robolectric.buildActivity(LessonActivity::class.java, LessonActivity.intent(RuntimeEnvironment.getApplication(), lesson)).setup().get()
            idle(1600)
            shot(l, "lesson_$lesson")
        }
    }
}
