package com.ede.astrodroid.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ede.astrodroid.horizon.HorizonPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HorizonCameraOverlayViewTest {
    @Test
    fun proofModeShowsPanoramaBelowTheHorizonAndLeavesSkyClear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val panorama = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val view = HorizonCameraOverlayView(context).apply {
            layout(0, 0, 360, 480)
            setProofMode(true)
            setPanorama(panorama)
            setReferenceHorizon(listOf(HorizonPoint(0f, 0f), HorizonPoint(180f, 0f)))
            setCurrentPointing(90f, 0f, 60f, 60f)
        }
        val rendered = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(rendered))

        assertEquals("Sky above the profile remains unobstructed", Color.TRANSPARENT, rendered.getPixel(180, 210))
        val terrain = rendered.getPixel(180, 270)
        assertTrue("Panorama terrain is visibly blended below the profile", Color.alpha(terrain) > 0 && Color.red(terrain) > 150)
        rendered.recycle()
        view.setPanorama(null)
    }

    @Test
    fun proofPanoramaFollowsCameraBearing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val panorama = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
        val columns = IntArray(360 * 180) { index -> if (index % 360 < 180) Color.RED else Color.GREEN }
        panorama.setPixels(columns, 0, 360, 0, 0, 360, 180)
        val view = HorizonCameraOverlayView(context).apply {
            layout(0, 0, 360, 480)
            setProofMode(true)
            setPanorama(panorama)
            setReferenceHorizon(listOf(HorizonPoint(0f, 0f), HorizonPoint(180f, 0f)))
        }
        val rendered = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
        view.setCurrentPointing(90f, 0f, 60f, 60f)
        view.draw(Canvas(rendered))
        val eastColor = rendered.getPixel(180, 270)
        view.setCurrentPointing(270f, 0f, 60f, 60f)
        view.draw(Canvas(rendered))
        val westColor = rendered.getPixel(180, 270)

        assertTrue("The viewfinder panorama should move with camera bearing", Color.red(eastColor) > Color.green(eastColor) && Color.green(westColor) > Color.red(westColor))
        rendered.recycle()
        view.setPanorama(null)
    }
}
