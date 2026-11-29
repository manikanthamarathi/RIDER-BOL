package com.example.voice

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

private const val RECORDER_TAG = "RiderAudioRecorder"

/**
 * Lightweight AAC/M4A voice clip recorder for Gemini multimodal Audio Transcription.
 * Keeps recordings compact (mono, 16kHz, 32kbps, max 30s) so payloads stay well under 20MB.
 */
class RiderAudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(): Result<Unit> {
        if (recorder != null) return Result.success(Unit)
        return try {
            val file = File(context.cacheDir, "rider_voice_note_${System.currentTimeMillis()}.m4a")
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16_000)
                setAudioEncodingBitRate(32_000)
                setMaxDuration(30_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            outputFile = file
            startedAtMs = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(RECORDER_TAG, "Failed to start audio recording", e)
            cleanup()
            Result.failure(e)
        }
    }

    fun stopAndReadBytes(): Result<ByteArray> {
        val currentRecorder = recorder
            ?: return Result.failure(IllegalStateException("Recorder is not active"))
        val file = outputFile
        return try {
            val elapsedMs = System.currentTimeMillis() - startedAtMs
            if (elapsedMs < 350L) {
                cleanup()
                return Result.failure(IllegalStateException("Recording too short — hold and speak for at least 1 second."))
            }
            currentRecorder.stop()
            currentRecorder.release()
            recorder = null

            val bytes = file?.takeIf { it.exists() }?.readBytes()
                ?: return Result.failure(IllegalStateException("Recorded audio file was not created."))
            file.delete()
            outputFile = null

            if (bytes.isEmpty()) {
                Result.failure(IllegalStateException("Recorded audio clip was empty."))
            } else if (bytes.size > 15 * 1024 * 1024) {
                Result.failure(IllegalStateException("Audio clip exceeds size limit."))
            } else {
                Result.success(bytes)
            }
        } catch (e: Exception) {
            Log.e(RECORDER_TAG, "Failed to stop/read audio recording", e)
            cleanup()
            Result.failure(e)
        }
    }

    fun cleanup() {
        try {
            recorder?.reset()
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        try {
            outputFile?.delete()
        } catch (_: Exception) {
        }
        outputFile = null
    }
}
