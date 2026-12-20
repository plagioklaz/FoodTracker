package com.example.foodtracker

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

class OpusVoicePackManager(private val context: Context) {

    val packDir: File = File(context.filesDir, "voice_opus_pack").apply { mkdirs() }

    private val basePhrases: Map<String, String> = linkedMapOf(
        "added_m" to "Продукт",
        "added_verb_m" to "добавлен",
        "bon_appetit" to "Приятного аппетита!",
        "half" to "половина",
        "g_1" to "грамм",
        "g_2" to "грамма",
        "g_5" to "граммов",
        "p_1" to "порция",
        "p_2" to "порции",
        "p_5" to "порций",
        "d_1" to "капля",
        "d_2" to "капли",
        "d_5" to "капель",
        "s_1" to "штука",
        "s_2" to "штуки",
        "s_5" to "штук",
        "n_1" to "один",
        "n_1_f" to "одна",
        "n_2" to "два",
        "n_2_f" to "две",
        "n_3" to "три",
        "n_4" to "четыре",
        "n_5" to "пять",
        "n_6" to "шесть",
        "n_7" to "семь",
        "n_8" to "восемь",
        "n_9" to "девять",
        "n_10" to "десять",
        "n_11" to "одиннадцать",
        "n_12" to "двенадцать",
        "n_13" to "тринадцать",
        "n_14" to "четырнадцать",
        "n_15" to "пятнадцать",
        "n_16" to "шестнадцать",
        "n_17" to "семнадцать",
        "n_18" to "восемнадцать",
        "n_19" to "девятнадцать",
        "n_20" to "двадцать",
        "n_30" to "тридцать",
        "n_40" to "сорок",
        "n_50" to "пятьдесят",
        "n_60" to "шестьдесят",
        "n_70" to "семьдесят",
        "n_80" to "восемьдесят",
        "n_90" to "девяносто",
        "n_100" to "сто",
        "n_200" to "двести",
        "n_300" to "триста",
        "n_400" to "четыреста",
        "n_500" to "пятьсот",
        "n_600" to "шестьсот",
        "n_700" to "семьсот",
        "n_800" to "восемьсот",
        "n_900" to "девятьсот",
        "n_1000" to "тысяча",
        "n_2000" to "две тысячи",
        "n_3000" to "три тысячи"
    )

    fun hasPackInstalled(): Boolean {
        return File(packDir, "added_m.opus").exists() && File(packDir, "bon_appetit.opus").exists()
    }

    fun getPackStats(): Pair<Int, Long> {
        val files = packDir.listFiles { f -> f.extension == "opus" } ?: emptyArray()
        val totalBytes = files.sumOf { it.length() }
        return files.size to totalBytes
    }

    fun cleanProductNameForSpeech(rawName: String): String {
        return rawName
            .replace("1WIN Super Omega-3", "Супер Омега три", ignoreCase = true)
            .replace("D3", "Д три", ignoreCase = true)
            .replace("B12", "Б двенадцать", ignoreCase = true)
            .replace("B9", "Б девять", ignoreCase = true)
            .replace("B6", "Б шесть", ignoreCase = true)
            .replace("B3", "Б три", ignoreCase = true)
            .replace("B2", "Б два", ignoreCase = true)
            .replace("B1", "Б один", ignoreCase = true)
            .replace(Regex("""\b\d+(?:[.,]\d+)?\s*(?:г|гр|кг|мл|л|%)\b""", RegexOption.IGNORE_CASE), " ")
            .replace("(", " ").replace(")", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    suspend fun generateFullPackWithEngine(
        enginePackage: String,
        pitch: Float,
        speed: Float,
        products: List<Product>,
        onProgress: (Int, Int, String) -> Unit
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val initDeferred = CompletableDeferred<Int>()
        var localTts: TextToSpeech? = null
        withContext(Dispatchers.Main) {
            val listener = TextToSpeech.OnInitListener { status ->
                initDeferred.complete(status)
            }
            localTts = TextToSpeech(context, listener)
        }

        val initStatus = withTimeoutOrNull(8000) { initDeferred.await() } ?: TextToSpeech.ERROR
        val engine = localTts
        if (initStatus != TextToSpeech.SUCCESS || engine == null) {
            try { engine?.shutdown() } catch (_: Exception) {}
            return@withContext 0 to "Ошибка запуска выбранного движка TTS (код $initStatus)"
        }

        try {
            engine.language = Locale("ru", "RU")
            engine.setPitch(pitch)
            engine.setSpeechRate(speed)

            val created = generateFullPack(engine, products, onProgress)
            val (cnt, bytes) = getPackStats()
            return@withContext created to if (cnt > 0) {
                "✓ Готово: $cnt чанков (${bytes / 1024} КБ)"
            } else {
                "Движок не поддержал запись файлов (0 чанков)"
            }
        } finally {
            try { engine.shutdown() } catch (_: Exception) {}
        }
    }

    suspend fun generateFullPack(
        tts: TextToSpeech,
        products: List<Product>,
        onProgress: (Int, Int, String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val tasks = mutableListOf<Pair<String, String>>()
        basePhrases.forEach { (key, text) -> tasks.add(key to text) }
        products.filter { it.usageCount >= 0 }.forEach { prod ->
            val cleanName = cleanProductNameForSpeech(prod.name)
            if (cleanName.isNotBlank()) {
                tasks.add("prod_${prod.id}" to cleanName)
            }
        }

        val total = tasks.size
        var generated = 0
        tasks.forEachIndexed { index, (key, text) ->
            kotlinx.coroutines.withContext(Dispatchers.Main) { onProgress(index + 1, total, text) }
            val outOpus = File(packDir, "$key.opus")
            if (synthesizeSingleChunkToOpus(tts, text, outOpus)) {
                generated++
            }
        }
        generated
    }

    fun deleteProductChunk(productId: Int) {
        try {
            val f = File(packDir, "prod_$productId.opus")
            if (f.exists()) f.delete()
        } catch (_: Exception) {}
    }

    suspend fun ensureProductChunk(tts: TextToSpeech, product: Product, forceOverwrite: Boolean = false) = withContext(Dispatchers.IO) {
        if (!hasPackInstalled() || product.usageCount < 0) return@withContext
        val outOpus = File(packDir, "prod_${product.id}.opus")
        if (!forceOverwrite && outOpus.exists() && outOpus.length() > 150L) return@withContext
        if (forceOverwrite && outOpus.exists()) {
            try { outOpus.delete() } catch (_: Exception) {}
        }
        val cleanName = cleanProductNameForSpeech(product.name)
        if (cleanName.isNotBlank()) {
            synthesizeSingleChunkToOpus(tts, cleanName, outOpus)
        }
    }

    private suspend fun synthesizeSingleChunkToOpus(
        tts: TextToSpeech,
        text: String,
        targetOpusFile: File
    ): Boolean {
        val tempWav = File(context.cacheDir, "tts_tmp_${System.nanoTime()}.wav")
        try {
            val doneSignal = CompletableDeferred<Boolean>()
            val uttId = "pack_${System.nanoTime()}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uttId) doneSignal.complete(true)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uttId) doneSignal.complete(false)
                }
            })

            val params = Bundle()
            val res = tts.synthesizeToFile(text, params, tempWav, uttId)
            if (res != TextToSpeech.SUCCESS) return false

            val ok = withTimeoutOrNull(6000) { doneSignal.await() } ?: false
            if (!ok || !tempWav.exists() || tempWav.length() < 100L) return false

            // Кодируем WAV в компактный OGG/Opus (24 кбит/с) с обрезкой тишины по краям
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && encodeWavToOggOpus(tempWav, targetOpusFile)) {
                true
            } else {
                // Фоллбэк для старых версий Android: сохраняем обрезанный WAV под тем же именем
                tempWav.copyTo(targetOpusFile, overwrite = true)
                true
            }
        } catch (_: Exception) {
            return false
        } finally {
            try { tempWav.delete() } catch (_: Exception) {}
        }
    }

    private fun encodeWavToOggOpus(wavFile: File, opusFile: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(wavFile.absolutePath)
            if (extractor.trackCount == 0) return false
            val inFormat = extractor.getTrackFormat(0)
            val sampleRate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            extractor.selectTrack(0)

            // Читаем весь PCM из WAV и обрезаем тишину в начале и в конце для бесшовной склейки чанков
            val pcmChunks = mutableListOf<ByteArray>()
            val readBuf = ByteBuffer.allocate(32768)
            while (true) {
                val sz = extractor.readSampleData(readBuf, 0)
                if (sz < 0) break
                val arr = ByteArray(sz)
                readBuf.position(0)
                readBuf.get(arr)
                pcmChunks.add(arr)
                readBuf.clear()
                extractor.advance()
            }
            val totalLen = pcmChunks.sumOf { it.size }
            if (totalLen < 64) return false
            val fullPcm = ByteArray(totalLen)
            var offset = 0
            for (c in pcmChunks) {
                System.arraycopy(c, 0, fullPcm, offset, c.size)
                offset += c.size
            }

            // Поиск границ звука (порог амплитуды 350 из 32767)
            val silenceThreshold = 350
            var startByte = 0
            while (startByte + 1 < fullPcm.size) {
                val sample = ((fullPcm[startByte + 1].toInt() shl 8) or (fullPcm[startByte].toInt() and 0xFF)).toShort()
                if (kotlin.math.abs(sample.toInt()) > silenceThreshold) break
                startByte += 2
            }
            var endByte = fullPcm.size - 2
            while (endByte > startByte) {
                val sample = ((fullPcm[endByte + 1].toInt() shl 8) or (fullPcm[endByte].toInt() and 0xFF)).toShort()
                if (kotlin.math.abs(sample.toInt()) > silenceThreshold) break
                endByte -= 2
            }
            // Оставляем крошечный мягкий хвост 25 мс, чтобы слова не звучали обрубленно
            val padBytes = ((sampleRate * channelCount * 2) * 0.025).toInt() and 0x7FFFFFFE
            startByte = (startByte - padBytes).coerceAtLeast(0)
            endByte = (endByte + padBytes + 2).coerceAtMost(fullPcm.size)
            if (endByte - startByte < 64) {
                startByte = 0
                endByte = fullPcm.size
            }

            val outFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 24000)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            codec.configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            if (opusFile.exists()) opusFile.delete()
            muxer = MediaMuxer(opusFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)

            var trackIndex = -1
            var muxerStarted = false
            var inputPos = startByte
            var sawInputEOS = false
            var sawOutputEOS = false
            val bufInfo = MediaCodec.BufferInfo()
            val bytesPerSec = sampleRate * channelCount * 2L

            while (!sawOutputEOS) {
                if (!sawInputEOS) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val remaining = endByte - inputPos
                        if (remaining <= 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEOS = true
                        } else {
                            val toWrite = minOf(remaining, inBuf.capacity())
                            inBuf.put(fullPcm, inputPos, toWrite)
                            val ptsUs = ((inputPos - startByte) * 1_000_000L) / bytesPerSec
                            codec.queueInputBuffer(inIdx, 0, toWrite, ptsUs, 0)
                            inputPos += toWrite
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufInfo, 5000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)!!
                    if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufInfo.size = 0
                    }
                    if (bufInfo.size > 0 && muxerStarted) {
                        outBuf.position(bufInfo.offset)
                        outBuf.limit(bufInfo.offset + bufInfo.size)
                        muxer.writeSampleData(trackIndex, outBuf, bufInfo)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEOS = true
                    }
                }
            }
            if (muxerStarted) muxer.stop()
            return opusFile.exists() && opusFile.length() > 50L
        } catch (_: Exception) {
            return false
        } finally {
            try { codec?.stop(); codec?.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    fun buildChunkSequenceForEvent(
        productId: Int?,
        amount: Float?,
        unitType: String?, // "g", "p", "d", "s", or null for special phrase
        specialKey: String? = null
    ): List<File>? {
        if (!hasPackInstalled()) return null
        if (specialKey != null) {
            val f = File(packDir, "$specialKey.opus")
            return if (f.exists()) listOf(f) else null
        }
        if (productId == null || amount == null || unitType == null) return null

        val prodFile = File(packDir, "prod_$productId.opus")
        if (!prodFile.exists()) return null

        val keys = mutableListOf("added_m", "prod_$productId", "added_verb_m")
        val isFeminineUnit = unitType == "p" || unitType == "d" || unitType == "s"

        val intVal = amount.toInt()
        if (amount == 0.5f) {
            keys.add("half")
            keys.add("${unitType}_2")
            val files = keys.map { File(packDir, "$it.opus") }
            return if (files.all { it.exists() }) files else null
        }

        if (amount % 1f != 0f || intVal !in 1..3999) {
            return null // Для нестандартных дробных чисел отдаём на живой TTS
        }

        // Разбиваем число 1..3999 на тысячи, сотни, десятки и единицы
        val thousands = intVal / 1000
        val rem1000 = intVal % 1000
        val hundreds = rem1000 / 100
        val rem100 = rem1000 % 100

        if (thousands in 1..3) keys.add("n_${thousands * 1000}")
        if (hundreds in 1..9) keys.add("n_${hundreds * 100}")

        if (rem100 in 1..19) {
            val suffix = if (isFeminineUnit && (rem100 == 1 || rem100 == 2)) "_f" else ""
            keys.add("n_${rem100}$suffix")
        } else if (rem100 >= 20) {
            val tens = (rem100 / 10) * 10
            val ones = rem100 % 10
            keys.add("n_$tens")
            if (ones > 0) {
                val suffix = if (isFeminineUnit && (ones == 1 || ones == 2)) "_f" else ""
                keys.add("n_${ones}$suffix")
            }
        }

        val mod100 = intVal % 100
        val mod10 = intVal % 10
        val unitForm = when {
            mod100 in 11..14 -> "${unitType}_5"
            mod10 == 1 -> "${unitType}_1"
            mod10 in 2..4 -> "${unitType}_2"
            else -> "${unitType}_5"
        }
        keys.add(unitForm)

        val files = keys.map { File(packDir, "$it.opus") }
        return if (files.all { it.exists() }) files else null
    }

    suspend fun playChunkSequence(files: List<File>, onComplete: () -> Unit) {
        if (files.isEmpty()) {
            onComplete()
            return
        }
        for (file in files) {
            val done = CompletableDeferred<Unit>()
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                mp.setDataSource(file.absolutePath)
                mp.setOnPreparedListener { it.start() }
                mp.setOnCompletionListener {
                    try { it.release() } catch (_: Exception) {}
                    done.complete(Unit)
                }
                mp.setOnErrorListener { _, _, _ ->
                    try { mp.release() } catch (_: Exception) {}
                    done.complete(Unit)
                    true
                }
                mp.prepareAsync()
                withTimeoutOrNull(4000) { done.await() }
            } catch (_: Exception) {
                try { mp.release() } catch (_: Exception) {}
            }
        }
        onComplete()
    }
}
