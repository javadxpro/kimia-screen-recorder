package com.kimia.recorder

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.core.model.CaptureSizing
import com.kimia.recorder.core.model.ResolutionPreset
import com.kimia.recorder.core.settings.RecorderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test (run via connectedAndroidTest / CI emulator job).
 * Host-side equivalents live in recorder-core/src/test.
 */
@RunWith(AndroidJUnit4::class)
class CaptureSizingInstrumentedTest {

    @Test
    fun captureSizeIsEvenAndBounded() {
        val (w, h) = CaptureSizing.computeCaptureSize(2400, 1080, 1280, 720)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(w <= 1280)
        assertTrue(h <= 720)
    }

    @Test
    fun settingsRoundTripSurvivesProcessStorage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = RecorderSettings.load(context)
        val modified = original.copy(
            fps = 30,
            audioMode = AudioMode.INTERNAL,
            resolutionPreset = ResolutionPreset.P1080,
            adaptiveEnabled = false,
        )
        RecorderSettings.save(context, modified)
        val reloaded = RecorderSettings.load(context)
        assertEquals(30, reloaded.fps)
        assertEquals(AudioMode.INTERNAL, reloaded.audioMode)
        assertEquals(ResolutionPreset.P1080, reloaded.resolutionPreset)
        assertEquals(false, reloaded.adaptiveEnabled)
        // Restore defaults so other tests / manual runs see clean state.
        RecorderSettings.save(context, original)
    }
}
