package com.ede.astrodroid.horizon

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HorizonPanoramaStitcherTest {
    @Test
    fun stitchesAllFramesAndReportsProgress() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "stitch-test-${System.currentTimeMillis()}").apply { mkdirs() }
        val frames = (0 until 14).map { index ->
            val file = File(directory, "frame-$index.jpg")
            val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(index * 16, 96, 180))
            }
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bitmap.recycle()
            HorizonPanoramaStitcher.Frame(file, index * (360f / 14f), 5f, 65f)
        }
        val output = File(directory, "panorama.jpg")
        val progress = mutableListOf<Pair<Int, Int>>()
        val stages = mutableListOf<String>()

        val result = HorizonPanoramaStitcher.stitch(
            frames,
            output,
            width = 1024,
            height = 512,
            onStage = { stage -> stages += stage },
            onProgress = { completed, total -> progress += completed to total }
        )

        assertTrue(output.exists() && output.length() > 0)
        assertEquals(1024, result.bitmap.width)
        assertEquals(512, result.bitmap.height)
        assertEquals((0..frames.size).map { it to frames.size }, progress)
        assertEquals(listOf("Connecting photo coverage gaps…", "Saving the stitched panorama…"), stages)
        val horizonRow = ((HorizonPanoramaStitcher.MAX_ALTITUDE - 5f) /
            (HorizonPanoramaStitcher.MAX_ALTITUDE - HorizonPanoramaStitcher.MIN_ALTITUDE) * (result.bitmap.height - 1)).toInt()
        val uncovered = (0 until result.bitmap.width).count { Color.red(result.bitmap.getPixel(it, horizonRow)) == 0 &&
            Color.green(result.bitmap.getPixel(it, horizonRow)) == 0 && Color.blue(result.bitmap.getPixel(it, horizonRow)) == 0 }
        assertTrue("The overlapping full sweep should have no blank horizon scanline", uncovered == 0)
        result.bitmap.recycle()
        directory.deleteRecursively()
    }
}
