package com.example.data.audio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

enum class LiveTurnPhase {
    IDLE,
    RECEIVING_AUDIO,
    GENERATION_COMPLETE_DRAINING,
    TURN_COMPLETE_DRAINING,
    INTERRUPTED
}

data class AudioEnqueueResult(
    val isFirstChunkOfTurn: Boolean,
    val turnEpoch: Long,
    val receivedChunksInTurn: Int,
    val queueSize: Int
)

private data class QueuedPcmChunk(
    val epoch: Long,
    val bytes: ByteArray
)

/**
 * Decouples incoming Gemini Live WebSocket audio chunks from blocking `AudioTrack.write()` calls
 * and manages exact turn-completion & barge-in semantics.
 *
 * Phase 3.6 fixes:
 * - Tracks `isWritingChunk` so `onTurnComplete()` NEVER declares playback finished while the final
 *   PCM chunk is still actively playing inside `AudioTrack.write()`.
 * - Supports configurable post-drain acoustic tail guard (`tailDrainDelayMs`) so hardware speaker
 *   buffers finish ringing out before Half-Duplex mode re-opens microphone transmission.
 * - Exposes `audioQueueId`, `receivedChunksInTurn`, `playedChunksInTurn`, `isPlaybackActive`, and
 *   `onPlaybackException` for millisecond diagnostic logging.
 */
class LiveTurnCoordinator(
    private val tailDrainDelayMs: Long = 0L
) {

    private val lock = Any()
    private val queue = ArrayDeque<QueuedPcmChunk>()
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    private var turnEpoch: Long = 0L
    private var currentPhase: LiveTurnPhase = LiveTurnPhase.IDLE
    private var isWritingChunk: Boolean = false
    private var receivedChunksCounter: Int = 0
    private var playedChunksCounter: Int = 0
    private var currentQueueId: String = "q0"
    private var playbackJob: Job? = null

    val phase: LiveTurnPhase
        get() = synchronized(lock) { currentPhase }

    val activeTurnEpoch: Long
        get() = synchronized(lock) { turnEpoch }

    val pendingChunkCount: Int
        get() = synchronized(lock) { queue.size }

    val receivedChunksInTurn: Int
        get() = synchronized(lock) { receivedChunksCounter }

    val playedChunksInTurn: Int
        get() = synchronized(lock) { playedChunksCounter }

    val audioQueueId: String
        get() = synchronized(lock) { currentQueueId }

    /**
     * True whenever audio is queued, actively writing to AudioTrack, or awaiting turn drain.
     * Used by Half-Duplex No-Barge-In mode to guarantee mic stays gated until speaker truly finishes.
     */
    val isPlaybackActive: Boolean
        get() = synchronized(lock) {
            isWritingChunk ||
                queue.isNotEmpty() ||
                currentPhase == LiveTurnPhase.RECEIVING_AUDIO ||
                currentPhase == LiveTurnPhase.GENERATION_COMPLETE_DRAINING ||
                currentPhase == LiveTurnPhase.TURN_COMPLETE_DRAINING
        }

    fun startPlaybackLoop(
        scope: CoroutineScope,
        writePcm: suspend (ByteArray) -> Unit,
        onChunkPlaying: (ByteArray) -> Unit = {},
        onTurnPlaybackCompleted: () -> Unit = {},
        onPlaybackException: (Throwable) -> Unit = {}
    ) {
        stop()
        synchronized(lock) {
            queue.clear()
            currentPhase = LiveTurnPhase.IDLE
            isWritingChunk = false
            receivedChunksCounter = 0
            playedChunksCounter = 0
            currentQueueId = "q${queueIdSequence.incrementAndGet()}"
        }
        playbackJob = scope.launch {
            try {
                while (isActive) {
                    val nextChunk = pollNextValidChunkAndMarkWriting()
                    if (nextChunk != null) {
                        var writeFailed = false
                        try {
                            onChunkPlaying(nextChunk.bytes)
                            writePcm(nextChunk.bytes)
                        } catch (ce: CancellationException) {
                            synchronized(lock) { isWritingChunk = false }
                            throw ce
                        } catch (t: Throwable) {
                            writeFailed = true
                            synchronized(lock) { isWritingChunk = false }
                            onPlaybackException(t)
                        }
                        if (!writeFailed) {
                            finishChunkWriteAndMaybeComplete(nextChunk.epoch, onTurnPlaybackCompleted)
                        }
                    } else {
                        checkIdleTurnComplete(onTurnPlaybackCompleted)
                        wakeSignal.receive()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onPlaybackException(t)
            } finally {
                synchronized(lock) { isWritingChunk = false }
            }
        }
    }

    fun onAudioChunkReceived(pcmBytes: ByteArray): AudioEnqueueResult {
        if (pcmBytes.isEmpty()) {
            return synchronized(lock) {
                AudioEnqueueResult(
                    isFirstChunkOfTurn = false,
                    turnEpoch = turnEpoch,
                    receivedChunksInTurn = receivedChunksCounter,
                    queueSize = queue.size
                )
            }
        }
        val result: AudioEnqueueResult
        synchronized(lock) {
            val startingNewTurn =
                currentPhase == LiveTurnPhase.IDLE || currentPhase == LiveTurnPhase.INTERRUPTED
            if (startingNewTurn) {
                turnEpoch++
                receivedChunksCounter = 0
                playedChunksCounter = 0
            }
            currentPhase = LiveTurnPhase.RECEIVING_AUDIO
            receivedChunksCounter++
            queue.addLast(QueuedPcmChunk(epoch = turnEpoch, bytes = pcmBytes))
            result = AudioEnqueueResult(
                isFirstChunkOfTurn = startingNewTurn,
                turnEpoch = turnEpoch,
                receivedChunksInTurn = receivedChunksCounter,
                queueSize = queue.size
            )
        }
        wakeSignal.trySend(Unit)
        return result
    }

    /**
     * Model finished generating tokens/audio on the server, but chunks may still be in-flight
     * or buffered locally. Keep playback alive until `turnComplete` + full queue drain.
     */
    fun onGenerationComplete() {
        synchronized(lock) {
            if (currentPhase == LiveTurnPhase.RECEIVING_AUDIO) {
                currentPhase = LiveTurnPhase.GENERATION_COMPLETE_DRAINING
            }
        }
        wakeSignal.trySend(Unit)
    }

    /**
     * Server signaled `turnComplete`. Returns true ONLY if playback queue is already completely
     * empty AND no chunk is currently blocking inside `AudioTrack.write()`.
     */
    fun onTurnComplete(): Boolean {
        val drainedNow: Boolean
        synchronized(lock) {
            if (currentPhase == LiveTurnPhase.INTERRUPTED) {
                currentPhase = LiveTurnPhase.IDLE
                drainedNow = true
            } else if (queue.isEmpty() && !isWritingChunk) {
                currentPhase = LiveTurnPhase.IDLE
                drainedNow = true
            } else {
                currentPhase = LiveTurnPhase.TURN_COMPLETE_DRAINING
                drainedNow = false
            }
        }
        wakeSignal.trySend(Unit)
        return drainedNow
    }

    /**
     * Immediate barge-in interruption (from server `interrupted=true` or manual Interrupt button).
     * Drops only queued audio for the interrupted turn; never clears conversation history or closes session.
     * Returns the number of queued PCM chunks dropped.
     */
    fun onInterrupted(flushHardware: () -> Unit = {}): Int {
        val droppedCount: Int
        synchronized(lock) {
            turnEpoch++
            droppedCount = queue.size
            queue.clear()
            currentPhase = LiveTurnPhase.INTERRUPTED
        }
        flushHardware()
        wakeSignal.trySend(Unit)
        return droppedCount
    }

    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        synchronized(lock) {
            turnEpoch++
            queue.clear()
            isWritingChunk = false
            currentPhase = LiveTurnPhase.IDLE
        }
    }

    private fun pollNextValidChunkAndMarkWriting(): QueuedPcmChunk? = synchronized(lock) {
        while (queue.isNotEmpty()) {
            val head = queue.removeFirst()
            if (head.epoch == turnEpoch) {
                isWritingChunk = true
                return@synchronized head
            }
        }
        isWritingChunk = false
        null
    }

    private suspend fun finishChunkWriteAndMaybeComplete(
        playedEpoch: Long,
        onTurnPlaybackCompleted: () -> Unit
    ) {
        val shouldDrainNotify = synchronized(lock) {
            isWritingChunk = false
            if (playedEpoch == turnEpoch) {
                playedChunksCounter++
            }
            playedEpoch == turnEpoch &&
                currentPhase == LiveTurnPhase.TURN_COMPLETE_DRAINING &&
                queue.isEmpty()
        }
        if (shouldDrainNotify) {
            if (tailDrainDelayMs > 0L) {
                delay(tailDrainDelayMs)
            }
            val stillComplete = synchronized(lock) {
                if (playedEpoch == turnEpoch &&
                    currentPhase == LiveTurnPhase.TURN_COMPLETE_DRAINING &&
                    queue.isEmpty() &&
                    !isWritingChunk
                ) {
                    currentPhase = LiveTurnPhase.IDLE
                    true
                } else {
                    false
                }
            }
            if (stillComplete) {
                onTurnPlaybackCompleted()
            }
        }
    }

    private suspend fun checkIdleTurnComplete(onTurnPlaybackCompleted: () -> Unit) {
        val epochSnapshot = synchronized(lock) {
            if (currentPhase == LiveTurnPhase.TURN_COMPLETE_DRAINING && queue.isEmpty() && !isWritingChunk) {
                turnEpoch
            } else {
                -1L
            }
        }
        if (epochSnapshot < 0L) return
        if (tailDrainDelayMs > 0L) {
            delay(tailDrainDelayMs)
        }
        val completed = synchronized(lock) {
            if (turnEpoch == epochSnapshot &&
                currentPhase == LiveTurnPhase.TURN_COMPLETE_DRAINING &&
                queue.isEmpty() &&
                !isWritingChunk
            ) {
                currentPhase = LiveTurnPhase.IDLE
                true
            } else {
                false
            }
        }
        if (completed) {
            onTurnPlaybackCompleted()
        }
    }

    companion object {
        private val queueIdSequence = AtomicLong(0L)
    }
}
