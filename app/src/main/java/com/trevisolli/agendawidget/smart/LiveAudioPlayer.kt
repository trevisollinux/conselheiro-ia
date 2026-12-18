package com.trevisolli.agendawidget.smart

import android.media.AudioTrack
import android.os.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class LiveAudioPlayer {
    private data class Chunk(val epoch: Int, val pcm: ByteArray)
    // Limite por bytes (~3 MB ≈ 60s de PCM 24kHz) em vez de 96 chunks fixos, pois o Gemini Live transmite bem mais rápido que 1x.
    private val queue = Channel<Chunk>(Channel.UNLIMITED)
    private val queuedBytes = AtomicInteger()
    private val generation = AtomicInteger()
    private val playingUntil = AtomicLong()

    fun isPlaying(): Boolean = playingUntil.get() > SystemClock.elapsedRealtime()

    fun enqueue(bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size % 2 != 0 || bytes.size > 192_000) throw IOException("Trecho do Gemini Live inválido")
        val nextBytes = queuedBytes.addAndGet(bytes.size)
        if (nextBytes > MAX_QUEUED_BYTES) {
            queuedBytes.addAndGet(-bytes.size)
            throw IOException("O áudio chegou antes que o aparelho pudesse tocar")
        }
        val epoch = generation.get()
        playingUntil.updateAndGet { maxOf(it, SystemClock.elapsedRealtime()) + (bytes.size / 48L).coerceAtLeast(1) }
        if (!queue.trySend(Chunk(epoch, bytes)).isSuccess) {
            queuedBytes.addAndGet(-bytes.size)
            throw IOException("O áudio chegou antes que o aparelho pudesse tocar")
        }
    }

    fun interrupt() {
        generation.incrementAndGet()
        playingUntil.set(0)
        while (true) {
            val dropped = queue.tryReceive().getOrNull() ?: break
            queuedBytes.addAndGet(-dropped.pcm.size)
        }
    }

    fun close() = queue.close()

    suspend fun run(allowed: () -> Boolean, onFirstAudio: () -> Unit) {
        val track = GeminiSpeechStream.newPcmTrack()
        val context = currentCoroutineContext()
        var playedEpoch = -1
        var started = false
        try {
            while (true) {
                context.ensureActive()
                if (!allowed()) return
                val liveEpoch = generation.get()
                if (playedEpoch != liveEpoch) {
                    if (playedEpoch >= 0) {
                        track.pause()
                        track.flush()
                    }
                    playedEpoch = liveEpoch
                    started = false
                }
                val chunk = queue.tryReceive().getOrNull()
                if (chunk == null) {
                    delay(15)
                    continue
                }
                queuedBytes.addAndGet(-chunk.pcm.size)
                if (chunk.epoch != playedEpoch) continue
                if (!started) track.play()
                var offset = 0
                while (offset < chunk.pcm.size && chunk.epoch == generation.get() && allowed()) {
                    context.ensureActive()
                    val count = track.write(chunk.pcm, offset, minOf(chunk.pcm.size - offset, 2_400), AudioTrack.WRITE_BLOCKING)
                    if (count <= 0) throw IOException("Não consegui tocar a resposta do Gemini Live")
                    if (!started) {
                        started = true
                        onFirstAudio()
                    }
                    offset += count
                }
            }
        } finally {
            track.release()
        }
    }

    private companion object {
        const val MAX_QUEUED_BYTES = 3 * 1024 * 1024
    }
}
