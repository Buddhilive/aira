package com.buddhilive.aira.audio

import com.buddhilive.aira.model.AudioInputDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineEvent
import javax.sound.sampled.Mixer
import javax.sound.sampled.TargetDataLine
import kotlin.math.sqrt

object AmbientAudioManager {
    private const val SAMPLE_RATE = 16000f
    private const val SAMPLE_BITS = 16
    private const val CHANNELS = 1
    private const val BYTES_PER_SAMPLE = SAMPLE_BITS / 8
    private const val BYTES_PER_SECOND = (SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE).toInt()

    private val recordFormat = AudioFormat(
        SAMPLE_RATE,
        SAMPLE_BITS,
        CHANNELS,
        true,
        false,
    )

    private val lock = Any()
    private var activeLine: TargetDataLine? = null
    private var captureThread: Thread? = null
    private var activePcmFile: File? = null
    private var activeWavFile: File? = null

    @Volatile
    private var isRecording: Boolean = false

    @Volatile
    private var isPaused: Boolean = false

    @Volatile
    private var currentAmplitude: Float = 0f

    private var recordedBytes: Long = 0L
    private var activeClip: Clip? = null

    private fun airaSubdir(name: String): File {
        val home = System.getProperty("user.home") ?: "."
        return File(File(home, ".aira"), name).apply { if (!exists()) mkdirs() }
    }

    private fun tempDir(): File = airaSubdir("ambient_tmp")
    private fun storageDir(): File = airaSubdir("ambient_audio")

    fun listInputDevices(): List<AudioInputDevice> {
        val info = DataLine.Info(TargetDataLine::class.java, recordFormat)
        val devices = mutableListOf<AudioInputDevice>()
        val mixers = AudioSystem.getMixerInfo()
        mixers.forEachIndexed { idx, mixerInfo ->
            val supported = runCatching {
                val mixer = AudioSystem.getMixer(mixerInfo)
                mixer.isLineSupported(info)
            }.getOrDefault(false)
            if (supported) {
                devices += AudioInputDevice(
                    id = "${idx}::${mixerInfo.name}",
                    name = mixerInfo.name.ifBlank { "Microphone ${idx + 1}" },
                )
            }
        }
        if (devices.isEmpty() && AudioSystem.isLineSupported(info)) {
            devices += AudioInputDevice(id = "default", name = "System Default Microphone")
        }
        return devices
    }

    private fun openTargetDataLine(deviceId: String?): TargetDataLine {
        val info = DataLine.Info(TargetDataLine::class.java, recordFormat)
        if (!deviceId.isNullOrBlank() && deviceId != "default") {
            val targetName = deviceId.substringAfter("::", deviceId)
            val matching = AudioSystem.getMixerInfo().firstOrNull { it.name == targetName }
            if (matching != null) {
                val mixer: Mixer = AudioSystem.getMixer(matching)
                if (mixer.isLineSupported(info)) {
                    return (mixer.getLine(info) as TargetDataLine).apply { open(recordFormat) }
                }
            }
        }
        return (AudioSystem.getLine(info) as TargetDataLine).apply { open(recordFormat) }
    }

    fun startRecording(deviceId: String?): Result<String> = synchronized(lock) {
        runCatching {
            stopInternalLocked(discard = true)
            stopPlayback()

            val sessionId = UUID.randomUUID().toString()
            val pcmFile = File(tempDir(), "rec_$sessionId.pcm")
            val wavFile = File(tempDir(), "rec_$sessionId.wav")

            val line = openTargetDataLine(deviceId)
            line.start()

            activeLine = line
            activePcmFile = pcmFile
            activeWavFile = wavFile
            isRecording = true
            isPaused = false
            recordedBytes = 0L
            currentAmplitude = 0f

            val thread = Thread {
                val buffer = ByteArray(3200) // ~100ms at 16kHz 16-bit mono
                FileOutputStream(pcmFile).use { fos ->
                    while (isRecording) {
                        val read = runCatching { line.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                        if (read > 0) {
                            if (!isPaused) {
                                fos.write(buffer, 0, read)
                                synchronized(lock) { recordedBytes += read }
                                currentAmplitude = computeRmsAmplitude(buffer, read)
                            } else {
                                currentAmplitude = 0f
                            }
                        } else if (read < 0) {
                            break
                        }
                    }
                    runCatching { fos.flush() }
                }
            }.apply {
                isDaemon = true
                name = "aira-ambient-recorder"
                start()
            }
            captureThread = thread
            wavFile.absolutePath
        }
    }

    fun pauseRecording() {
        isPaused = true
        currentAmplitude = 0f
    }

    fun resumeRecording() {
        isPaused = false
    }

    fun getAmplitude(): Float = if (isRecording && !isPaused) currentAmplitude else 0f

    fun stopRecording(): Pair<String, Double>? = synchronized(lock) {
        stopInternalLocked(discard = false)
    }

    fun discardRecording() = synchronized(lock) {
        stopInternalLocked(discard = true)
    }

    private fun stopInternalLocked(discard: Boolean): Pair<String, Double>? {
        if (!isRecording && activeLine == null) return null
        isRecording = false
        isPaused = false
        currentAmplitude = 0f

        val line = activeLine
        val thread = captureThread
        val pcmFile = activePcmFile
        val wavFile = activeWavFile

        activeLine = null
        captureThread = null
        activePcmFile = null
        activeWavFile = null

        runCatching { line?.stop() }
        runCatching { line?.flush() }
        runCatching { line?.close() }
        runCatching { thread?.join(1500) }

        if (discard || pcmFile == null || wavFile == null || !pcmFile.exists() || pcmFile.length() == 0L) {
            runCatching { pcmFile?.delete() }
            runCatching { wavFile?.delete() }
            return null
        }

        val durationSeconds = pcmFile.length().toDouble() / BYTES_PER_SECOND.toDouble()
        val finalized = runCatching {
            val frames = pcmFile.length() / (CHANNELS * BYTES_PER_SAMPLE)
            pcmFile.inputStream().use { input ->
                AudioInputStream(input, recordFormat, frames).use { ais ->
                    AudioSystem.write(ais, AudioFileFormat.Type.WAVE, wavFile)
                }
            }
            wavFile.exists() && wavFile.length() > 44L
        }.getOrDefault(false)

        runCatching { pcmFile.delete() }
        if (!finalized) {
            runCatching { wavFile.delete() }
            return null
        }
        return wavFile.absolutePath to durationSeconds
    }

    suspend fun splitWavIntoChunks(wavPath: String, maxChunkSeconds: Double): List<String> =
        withContext(Dispatchers.IO) {
            val src = File(wavPath)
            if (!src.exists() || !src.isFile) return@withContext emptyList()

            val ais = AudioSystem.getAudioInputStream(src)
            ais.use { input ->
                val format = input.format
                val pcmBytes = input.readAllBytes()
                val frameSize = format.frameSize.coerceAtLeast(2)
                val bytesPerSec = (format.frameRate * frameSize).toInt().coerceAtLeast(BYTES_PER_SECOND)
                val totalDuration = pcmBytes.size.toDouble() / bytesPerSec.toDouble()

                if (totalDuration <= maxChunkSeconds) {
                    return@withContext listOf(src.absolutePath)
                }

                val maxChunkBytes = alignToFrame((maxChunkSeconds * bytesPerSec).toInt(), frameSize)
                val searchWindowBytes = alignToFrame((5.0 * bytesPerSec).toInt(), frameSize)
                val probeFrameBytes = alignToFrame((0.2 * bytesPerSec).toInt(), frameSize).coerceAtLeast(frameSize)
                val minChunkBytes = alignToFrame((5.0 * bytesPerSec).toInt(), frameSize)

                val chunkPaths = mutableListOf<String>()
                val batchId = UUID.randomUUID().toString().take(8)
                var offset = 0
                var chunkIndex = 0

                while (offset < pcmBytes.size) {
                    val remaining = pcmBytes.size - offset
                    if (remaining <= maxChunkBytes) {
                        val slice = pcmBytes.copyOfRange(offset, pcmBytes.size)
                        val chunkFile = writeChunkWav(batchId, chunkIndex++, slice, format)
                        chunkPaths += chunkFile.absolutePath
                        break
                    }

                    val idealEnd = offset + maxChunkBytes
                    val windowStart = (idealEnd - searchWindowBytes).coerceAtLeast(offset + minChunkBytes)
                    val bestSplit = findQuietestOffset(
                        pcm = pcmBytes,
                        windowStart = windowStart,
                        windowEnd = idealEnd,
                        probeSize = probeFrameBytes,
                        frameSize = frameSize,
                        isBigEndian = format.isBigEndian,
                    )
                    val splitEnd = alignToFrame(bestSplit, frameSize).coerceIn(offset + frameSize, pcmBytes.size)
                    val slice = pcmBytes.copyOfRange(offset, splitEnd)
                    val chunkFile = writeChunkWav(batchId, chunkIndex++, slice, format)
                    chunkPaths += chunkFile.absolutePath
                    offset = splitEnd
                }
                chunkPaths
            }
        }

    private fun writeChunkWav(batchId: String, index: Int, pcmSlice: ByteArray, format: AudioFormat): File {
        val file = File(tempDir(), "chunk_${batchId}_${index}.wav")
        val frameCount = pcmSlice.size.toLong() / format.frameSize.coerceAtLeast(1)
        ByteArrayInputStream(pcmSlice).use { bais ->
            AudioInputStream(bais, format, frameCount).use { ais ->
                AudioSystem.write(ais, AudioFileFormat.Type.WAVE, file)
            }
        }
        return file
    }

    private fun alignToFrame(bytes: Int, frameSize: Int): Int {
        if (frameSize <= 1) return bytes
        return (bytes / frameSize) * frameSize
    }

    private fun findQuietestOffset(
        pcm: ByteArray,
        windowStart: Int,
        windowEnd: Int,
        probeSize: Int,
        frameSize: Int,
        isBigEndian: Boolean,
    ): Int {
        if (windowEnd - windowStart <= probeSize) return windowEnd
        var bestPos = windowEnd
        var bestEnergy = Double.MAX_VALUE
        var pos = windowStart
        val step = (probeSize / 2).coerceAtLeast(frameSize)
        while (pos + probeSize <= windowEnd) {
            val energy = computeWindowRms(pcm, pos, probeSize, isBigEndian)
            if (energy < bestEnergy) {
                bestEnergy = energy
                bestPos = pos + probeSize / 2
            }
            pos += step
        }
        return bestPos
    }

    private fun computeWindowRms(pcm: ByteArray, offset: Int, length: Int, isBigEndian: Boolean): Double {
        if (length < 2) return 0.0
        val order = if (isBigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val buf = ByteBuffer.wrap(pcm, offset, length).order(order)
        var sumSq = 0.0
        val sampleCount = length / 2
        for (i in 0 until sampleCount) {
            val s = buf.short.toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / sampleCount.coerceAtLeast(1))
    }

    private fun computeRmsAmplitude(buffer: ByteArray, bytesRead: Int): Float {
        if (bytesRead < 2) return 0f
        val rms = computeWindowRms(buffer, 0, bytesRead - (bytesRead % 2), isBigEndian = false)
        // Map typical speech RMS (0..~12000) smoothly to 0f..1f
        return (rms / 8500.0).toFloat().coerceIn(0f, 1f)
    }

    fun copyToStorage(noteId: String, tempWavPath: String): String? {
        val src = File(tempWavPath)
        if (!src.exists() || !src.isFile) return null
        val dest = File(storageDir(), "note_${noteId}.wav")
        return runCatching {
            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            dest.absolutePath
        }.getOrNull()
    }

    fun deleteFile(path: String) {
        if (path.isBlank()) return
        runCatching { File(path).delete() }
    }

    fun cleanupTempFiles(paths: List<String>) {
        paths.forEach { path ->
            val file = File(path)
            if (file.exists() && file.parentFile?.absolutePath == tempDir().absolutePath) {
                runCatching { file.delete() }
            }
        }
    }

    fun exists(path: String): Boolean {
        if (path.isBlank()) return false
        val f = File(path)
        return f.exists() && f.isFile
    }

    fun playAudio(path: String, onFinished: () -> Unit): Result<Unit> = runCatching {
        stopPlayback()
        val file = File(path)
        if (!file.exists() || !file.isFile) {
            throw IllegalStateException("Audio file not found.")
        }
        val ais = AudioSystem.getAudioInputStream(file)
        val clip = AudioSystem.getClip()
        clip.open(ais)
        clip.addLineListener { event ->
            if (event.type == LineEvent.Type.STOP) {
                runCatching { clip.close() }
                runCatching { ais.close() }
                synchronized(lock) {
                    if (activeClip === clip) activeClip = null
                }
                onFinished()
            }
        }
        synchronized(lock) { activeClip = clip }
        clip.start()
    }

    fun stopPlayback() {
        val clip = synchronized(lock) {
            activeClip.also { activeClip = null }
        }
        runCatching {
            clip?.stop()
            clip?.close()
        }
    }
}
