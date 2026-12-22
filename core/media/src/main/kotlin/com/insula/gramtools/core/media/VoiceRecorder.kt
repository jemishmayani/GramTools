package com.insula.gramtools.core.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Records the phone's microphone into [file] as an M4A (AAC, mono), for a voice over a design.
 * The caller must hold the microphone permission. One recording per instance.
 */
class VoiceRecorder(private val context: Context, val file: File) {
    private var recorder: MediaRecorder? = null

    /** Starts recording; false when the microphone can't be used now (another app has it, or it's blocked). */
    fun start(): Boolean {
        file.parentFile?.mkdirs()
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(48_000)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(file.path)
            r.prepare()
            r.start()
            recorder = r
            true
        } catch (e: Exception) {
            r.release()
            file.delete()
            false
        }
    }

    /** How loud it is now, 0..1 (the loudest since the last time this was asked). */
    fun level(): Float = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0) / 32_767f

    /** Ends the recording: true when the file holds sound, false when it was too short or failed (then it's deleted). */
    fun stop(): Boolean {
        val r = recorder ?: return false
        recorder = null
        // Stopping before any sound was written throws; there's nothing to keep then.
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (!ok) file.delete()
        return ok
    }
}
