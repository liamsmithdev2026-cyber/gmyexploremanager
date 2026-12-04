package com.gmy.exploremanager.feature.music

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 真实离线音频频谱分析引擎（无需录音权限）：
 * 通过 Media3 TeeAudioProcessor 直接旁路采集 ExoPlayer 解码后的实时 PCM 采样帧，
 * 执行 2048 点 Hann 窗 Radix-2 FFT + 46 段对数人耳听感频带映射，驱动与当前音乐节奏、低频鼓点、
 * 人声与高频同步的真实动态频谱。
 */
@UnstableApi
object GmyMusicSpectrumAnalyzer {
    const val BAND_COUNT = 46
    private const val FFT_SIZE = 2048
    private const val HOP_SIZE = 1024
    private const val SNAPSHOT_CAP = 64
    // 补偿 Android DefaultAudioSink 硬件输出缓冲延迟（约 180ms），使画面更贴合耳朵听到的瞬时节拍
    private const val AUDIO_LATENCY_COMPENSATION_NS = 180_000_000L

    private val lock = Any()

    // 当前音频流格式状态（仅在 ExoPlayer 音频线程读写）
    @Volatile
    private var sampleRateHz: Int = 44100
    private var channelCount: Int = 2
    private var pcmEncoding: Int = C.ENCODING_PCM_16BIT

    // 单声道循环采样窗
    private val monoRing = FloatArray(FFT_SIZE)
    private var ringWritePos = 0
    private var totalMonoWritten = 0L
    private var samplesSinceLastFft = 0

    // 时间戳对齐：用于缓冲突发预充后的平滑同步
    private var flushTimeNs = System.nanoTime()
    private var cumulativePcmFramesSinceFlush = 0L

    // 预分配 FFT 工作数组，避免播放过程产生 GC 抖动
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }
    private val fftRe = FloatArray(FFT_SIZE)
    private val fftIm = FloatArray(FFT_SIZE)
    private val magnitudes = FloatArray(FFT_SIZE / 2)
    private val workingBands = FloatArray(BAND_COUNT)

    // 慢衰减自动增益峰值包络，既保证轻柔段落可辨，又在强鼓点时拉出明显动态（纯静音保持归零）
    private var adaptiveSongPeak = 0.20f

    // 预分配频带快照环形队列
    private class Snapshot {
        var playTimeNs: Long = 0L
        val bands = FloatArray(BAND_COUNT)
    }
    private val snapshots = Array(SNAPSHOT_CAP) { Snapshot() }
    private var snapHead = 0
    private var snapCount = 0

    // 频带对数边界缓存
    private var cachedSampleRateForMap = -1
    private val bandCenterFreqs = FloatArray(BAND_COUNT)

    val audioBufferSink: TeeAudioProcessor.AudioBufferSink = object : TeeAudioProcessor.AudioBufferSink {
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            synchronized(lock) {
                this@GmyMusicSpectrumAnalyzer.sampleRateHz = sampleRateHz.coerceAtLeast(8000)
                this@GmyMusicSpectrumAnalyzer.channelCount = channelCount.coerceAtLeast(1)
                this@GmyMusicSpectrumAnalyzer.pcmEncoding = encoding
                monoRing.fill(0f)
                ringWritePos = 0
                totalMonoWritten = 0L
                samplesSinceLastFft = 0
                flushTimeNs = System.nanoTime()
                cumulativePcmFramesSinceFlush = 0L
                snapHead = 0
                snapCount = 0
                adaptiveSongPeak = 0.18f
            }
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            if (!buffer.hasRemaining()) return
            val sr = sampleRateHz.coerceAtLeast(8000)
            val ch = channelCount.coerceAtLeast(1)
            val enc = pcmEncoding
            val dup = buffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)

            val bytesPerSample = when (enc) {
                C.ENCODING_PCM_16BIT -> 2
                C.ENCODING_PCM_FLOAT -> 4
                C.ENCODING_PCM_24BIT -> 3
                C.ENCODING_PCM_32BIT -> 4
                else -> return
            }
            val frameBytes = bytesPerSample * ch
            if (frameBytes <= 0) return
            val frameCount = dup.remaining() / frameBytes
            if (frameCount <= 0) return

            val nowNs = System.nanoTime()
            for (f in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until ch) {
                    val sample = when (enc) {
                        C.ENCODING_PCM_16BIT -> dup.getShort().toFloat() / 32768f
                        C.ENCODING_PCM_FLOAT -> dup.getFloat().coerceIn(-1f, 1f)
                        C.ENCODING_PCM_24BIT -> {
                            val b0 = dup.get().toInt() and 0xFF
                            val b1 = dup.get().toInt() and 0xFF
                            val b2 = dup.get().toInt() // 保留最高位符号
                            ((b2 shl 16) or (b1 shl 8) or b0).toFloat() / 8388608f
                        }
                        C.ENCODING_PCM_32BIT -> dup.getInt().toFloat() / 2147483648f
                        else -> 0f
                    }
                    sum += sample
                }
                val mono = sum / ch.toFloat()
                monoRing[ringWritePos] = mono
                ringWritePos = (ringWritePos + 1) % FFT_SIZE
                totalMonoWritten++
                cumulativePcmFramesSinceFlush++
                samplesSinceLastFft++

                if (samplesSinceLastFft >= HOP_SIZE && totalMonoWritten >= FFT_SIZE / 2) {
                    samplesSinceLastFft = 0
                    val audioElapsedNs = (cumulativePcmFramesSinceFlush * 1_000_000_000L) / sr
                    // 预充阶段用音频时长间距，稳态播放用实际到达时间减硬件输出延迟对齐
                    val emitTimeNs = max(nowNs, flushTimeNs + audioElapsedNs)
                    computeAndPushFftSnapshot(sr, emitTimeNs)
                }
            }
        }
    }

    private fun computeAndPushFftSnapshot(sr: Int, emitTimeNs: Long) {
        // 1. 按时间顺序拷贝最近 FFT_SIZE 个采样并乘以 Hann 窗
        var idx = ringWritePos
        var sumSq = 0f
        for (i in 0 until FFT_SIZE) {
            val s = monoRing[idx]
            sumSq += s * s
            fftRe[i] = s * hannWindow[i]
            fftIm[i] = 0f
            idx++
            if (idx >= FFT_SIZE) idx = 0
        }

        val rms = sqrt(sumSq / FFT_SIZE.toFloat())
        if (rms < 0.0008f) {
            // 真静音 / 歌间空白直接归零，绝不伪造波动
            synchronized(lock) {
                val slot = snapshots[snapHead]
                slot.playTimeNs = emitTimeNs
                slot.bands.fill(0f)
                snapHead = (snapHead + 1) % SNAPSHOT_CAP
                if (snapCount < SNAPSHOT_CAP) snapCount++
            }
            return
        }

        // 2. 原位迭代 Radix-2 Cooley-Tukey FFT
        var j = 0
        for (i in 1 until FFT_SIZE) {
            var bit = FFT_SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = fftRe[i]; fftRe[i] = fftRe[j]; fftRe[j] = tmpR
                val tmpI = fftIm[i]; fftIm[i] = fftIm[j]; fftIm[j] = tmpI
            }
        }
        var len = 2
        while (len <= FFT_SIZE) {
            val half = len shr 1
            val ang = -2.0 * PI / len
            val wLenR = cos(ang).toFloat()
            val wLenI = sin(ang).toFloat()
            var start = 0
            while (start < FFT_SIZE) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until half) {
                    val uR = fftRe[start + k]
                    val uI = fftIm[start + k]
                    val idx2 = start + k + half
                    val vR = fftRe[idx2] * wR - fftIm[idx2] * wI
                    val vI = fftRe[idx2] * wI + fftIm[idx2] * wR
                    fftRe[start + k] = uR + vR
                    fftIm[start + k] = uI + vI
                    fftRe[idx2] = uR - vR
                    fftIm[idx2] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                start += len
            }
            len = len shl 1
        }

        val halfN = FFT_SIZE / 2
        val norm = FFT_SIZE / 4f
        for (k in 0 until halfN) {
            val re = fftRe[k]
            val im = fftIm[k]
            magnitudes[k] = sqrt(re * re + im * im) / norm
        }

        // 3. 对数人耳频带映射 (45Hz ~ 14kHz) + 高频自然响度补偿
        ensureBandFrequencyMap(sr)
        val binHz = sr.toFloat() / FFT_SIZE.toFloat()
        var frameMax = 0f

        for (b in 0 until BAND_COUNT) {
            val centerHz = bandCenterFreqs[b]
            val bwRatio = 0.16f
            val fLow = (centerHz * (1f - bwRatio)).coerceAtLeast(20f)
            val fHigh = (centerHz * (1f + bwRatio)).coerceAtMost(sr * 0.48f)

            val binExact = centerHz / binHz
            val bStart = (fLow / binHz).toInt().coerceIn(1, halfN - 2)
            val bEnd = (fHigh / binHz).toInt().coerceIn(bStart, halfN - 1)

            val rawMag = if (bEnd <= bStart) {
                val lo = binExact.toInt().coerceIn(1, halfN - 2)
                val frac = (binExact - lo).coerceIn(0f, 1f)
                magnitudes[lo] * (1f - frac) + magnitudes[lo + 1] * frac
            } else {
                var sum = 0f
                var peak = 0f
                var cnt = 0
                for (k in bStart..bEnd) {
                    val m = magnitudes[k]
                    sum += m
                    if (m > peak) peak = m
                    cnt++
                }
                // 混合峰值与均值，既保留清晰瞬态打击感又防止单 bin 尖刺过窄
                peak * 0.58f + (sum / cnt.coerceAtLeast(1)) * 0.42f
            }

            // 人耳等响与粉红噪声滚降补偿：自然音乐中高频幅度呈 1/f 下降，适度提升中高频权重让旋律与镲片同样清晰
            val nx = b.toFloat() / (BAND_COUNT - 1).toFloat()
            val tiltGain = 0.85f + 1.45f * nx.pow(0.7f)
            val weighted = rawMag * tiltGain
            workingBands[b] = weighted
            if (weighted > frameMax) frameMax = weighted
        }

        // 五点空间高斯平滑（消除相邻频带锯齿毛刺，呈现丝滑曲线走势）
        adaptiveSongPeak = max(adaptiveSongPeak * 0.994f, frameMax).coerceAtLeast(0.12f)
        val invPeak = 1f / adaptiveSongPeak
        val pass1 = FloatArray(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            val p2 = workingBands[(b - 2).coerceAtLeast(0)]
            val p1 = workingBands[(b - 1).coerceAtLeast(0)]
            val c = workingBands[b]
            val n1 = workingBands[(b + 1).coerceAtMost(BAND_COUNT - 1)]
            val n2 = workingBands[(b + 2).coerceAtMost(BAND_COUNT - 1)]
            pass1[b] = p2 * 0.10f + p1 * 0.22f + c * 0.36f + n1 * 0.22f + n2 * 0.10f
        }

        synchronized(lock) {
            val slot = snapshots[snapHead]
            slot.playTimeNs = emitTimeNs
            for (b in 0 until BAND_COUNT) {
                val p1 = pass1[(b - 1).coerceAtLeast(0)]
                val c = pass1[b]
                val n1 = pass1[(b + 1).coerceAtMost(BAND_COUNT - 1)]
                val smoothed = p1 * 0.22f + c * 0.56f + n1 * 0.22f
                // 对数压缩映射为 [0, 1] 归一化视觉高度
                val normRatio = (smoothed * invPeak).coerceIn(0f, 3.0f)
                val perceptual = (ln(1f + normRatio * 7.5f) / ln(8.5f)).coerceIn(0f, 1f)
                // 左右边缘柔和渐隐包络，视觉自然衔接左右渐淡基线
                val nx = b.toFloat() / (BAND_COUNT - 1).toFloat()
                val edgeEnvelope = 0.36f + 0.64f * sin(nx * PI.toFloat()).coerceIn(0f, 1f).pow(0.55f)
                slot.bands[b] = (perceptual * edgeEnvelope).coerceIn(0f, 1f)
            }
            snapHead = (snapHead + 1) % SNAPSHOT_CAP
            if (snapCount < SNAPSHOT_CAP) snapCount++
        }
    }

    private fun ensureBandFrequencyMap(sr: Int) {
        if (cachedSampleRateForMap == sr) return
        cachedSampleRateForMap = sr
        val minF = 45.0
        val maxF = min(14000.0, sr * 0.45).coerceAtLeast(2000.0)
        val ratio = maxF / minF
        for (i in 0 until BAND_COUNT) {
            bandCenterFreqs[i] = (minF * ratio.pow(i.toDouble() / (BAND_COUNT - 1))).toFloat()
        }
    }

    /**
     * 在 UI 渲染帧调用：根据当前播放状态与时间偏移读取真实 FFT 频谱并应用物理起落阻尼：
     * - 前景柱状波（outFront）：快速响应鼓点、人声、吉他瞬态
     * - 后景虚影波（outBack）：略微滞后的慢衰减包络，构成真实声学残影
     * 返回 true 表示画面仍在动态变化或持续响应中，false 表示已完全回落归零。
     */
    fun sampleSpectrumFrame(
        isPlaying: Boolean,
        dtSec: Float,
        outFront: FloatArray,
        outBack: FloatArray
    ): Boolean {
        val dt = dtSec.coerceIn(0.004f, 0.05f)
        val target = FloatArray(BAND_COUNT)
        var hasLiveAudio = false

        if (isPlaying) {
            val queryTimeNs = System.nanoTime() - AUDIO_LATENCY_COMPENSATION_NS
            synchronized(lock) {
                if (snapCount > 0) {
                    val oldestIdx = (snapHead - snapCount + SNAPSHOT_CAP) % SNAPSHOT_CAP
                    val newestIdx = (snapHead - 1 + SNAPSHOT_CAP) % SNAPSHOT_CAP
                    val newestTime = snapshots[newestIdx].playTimeNs

                    // 若最后一次收到 PCM 超过 500ms 且播放未推进，视为无声输出
                    if (System.nanoTime() - newestTime <= 550_000_000L) {
                        var chosen = snapshots[newestIdx]
                        if (snapshots[oldestIdx].playTimeNs <= queryTimeNs) {
                            // 寻找最接近 queryTimeNs 的不晚于当前时间的快照
                            var bestDist = Long.MAX_VALUE
                            for (k in 0 until snapCount) {
                                val s = snapshots[(oldestIdx + k) % SNAPSHOT_CAP]
                                val d = kotlin.math.abs(queryTimeNs - s.playTimeNs)
                                if (d < bestDist) {
                                    bestDist = d
                                    chosen = s
                                }
                            }
                        } else {
                            // 刚起播或刚 seek 的前 180ms：取最早的快照开始依次推进
                            chosen = snapshots[oldestIdx]
                        }
                        System.arraycopy(chosen.bands, 0, target, 0, BAND_COUNT)
                        hasLiveAudio = true
                    }
                }
            }
        }

        val attackFront = (dt * 14f).coerceIn(0.10f, 0.62f)
        val releaseFront = (dt * 7.2f).coerceIn(0.05f, 0.30f)
        val attackBack = (dt * 7.5f).coerceIn(0.06f, 0.32f)
        val releaseBack = (dt * 3.8f).coerceIn(0.03f, 0.16f)

        var anyEnergy = false
        for (i in 0 until BAND_COUNT) {
            val tgt = if (hasLiveAudio) target[i] else 0f
            val curF = outFront[i]
            val nextF = curF + (tgt - curF) * (if (tgt > curF) attackFront else releaseFront)
            outFront[i] = if (nextF < 0.003f && tgt == 0f) 0f else nextF.coerceIn(0f, 1f)

            val curB = outBack[i]
            val backTarget = outFront[i] * 0.88f
            val nextB = curB + (backTarget - curB) * (if (backTarget > curB) attackBack else releaseBack)
            outBack[i] = if (nextB < 0.003f && tgt == 0f) 0f else nextB.coerceIn(0f, 1f)

            if (outFront[i] > 0.003f || outBack[i] > 0.003f) anyEnergy = true
        }
        // 二次轻量帧间空间微滤波，确保频谱波峰衔接流畅丝滑
        val tmpF = outFront.copyOf()
        val tmpB = outBack.copyOf()
        for (i in 1 until BAND_COUNT - 1) {
            outFront[i] = (tmpF[i - 1] * 0.18f + tmpF[i] * 0.64f + tmpF[i + 1] * 0.18f)
            outBack[i] = (tmpB[i - 1] * 0.22f + tmpB[i] * 0.56f + tmpB[i + 1] * 0.22f)
        }
        return isPlaying || anyEnergy
    }
}
