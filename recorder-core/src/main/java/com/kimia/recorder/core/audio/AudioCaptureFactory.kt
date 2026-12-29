package com.kimia.recorder.core.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.MediaRecorder
import android.os.Build

/**
 * Creates [AudioRecord] instances for the two capture sources.
 *
 * Microphone: plain MediaRecorder.AudioSource.MIC at 44.1 kHz mono. We
 * deliberately do not request VOICE_COMMUNICATION (which enables AEC/NS DSP
 * paths): predictable raw capture is cheaper and behaves the same in games.
 *
 * Internal audio: AudioPlaybackCapture (API 29+). Android restrictions are
 * respected by the platform, not worked around:
 *  - the source app can opt out with android:allowAudioPlaybackCapture="false"
 *    (its audio simply will not appear);
 *  - capture is only possible with the user's MediaProjection consent;
 *  - some usages (e.g. voice-call streams) are excluded by matching only
 *    MEDIA/GAME/UNKNOWN usages below.
 * Any failure returns null and the caller degrades gracefully (mic-only, or
 * video-only) and tells the user.
 */
object AudioCaptureFactory {

    const val SAMPLE_RATE_HZ = 44_100
    const val CHANNELS = 1
    const val AAC_BITRATE_BPS = 128_000

    fun createMicrophone(): AudioRecord? {
        return try {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) return null
            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 2,
            )
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            // SecurityException when RECORD_AUDIO is not granted, plus OEM
            // IllegalArgument/State errors. Caller degrades to no-mic.
            null
        }
    }

    fun createInternalAudio(projection: MediaProjection): AudioRecord? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = pcmFormat()
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) return null
            // Playback capture has NO AudioRecord constructor taking an
            // AudioPlaybackCaptureConfiguration (constructors are
            // (AudioAttributes, AudioFormat, bufferSize, sessionId) and the
            // 5-arg (source, rate, channel, encoding, buffer)); the config is
            // attached via AudioRecord.Builder.setAudioPlaybackCaptureConfig.
            val record = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuffer * 2)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            // Includes SecurityException (projection/token problems) and
            // IllegalArgumentException/IllegalStateException on strict OEM
            // builds. The caller logs and falls back.
            null
        }
    }

    private fun pcmFormat(): AudioFormat = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE_HZ)
        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
        .build()
}
