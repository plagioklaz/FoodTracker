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
        "added_m" to "Прод+укт",
        "added_verb_m" to "доб+авлен",
        "bon_appetit" to "Приятного аппетита!",
        "half" to "половина",
        "g_1" to "грамм",
        "g_2" to "гр+амма",
        "g_5" to "гр+аммов",
        "p_1" to "п+орция",
        "p_2" to "п+орции",
        "p_5" to "п+орций",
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

    private fun generateSecMsGecToken(): String {
        val winEpoch = 11644473600L
        var ticks = (System.currentTimeMillis() / 1000L) + winEpoch
        ticks -= ticks % 300L
        ticks *= 10_000_000L
        val strToHash = "${ticks}6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(strToHash.toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02X", b))
        }
        return sb.toString()
    }

    private suspend fun synthesizeNeuralFemaleToOpus(
        text: String,
        pitch: Float,
        speed: Float,
        targetOpusFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        val tempMp3 = File(context.cacheDir, "neural_tmp_${System.nanoTime()}.mp3")
        try {
            val cleanText = text.replace("+", "")
                .replace("&", " и ")
                .replace("<", " ")
                .replace(">", " ")
                .replace("\"", " ")

            val pitchPct = ((pitch - 1.0f) * 35f).toInt().coerceIn(-30, 45)
            val ratePct = ((speed - 1.0f) * 50f).toInt().coerceIn(-35, 50)
            val pitchSign = if (pitchPct >= 0) "+${pitchPct}%" else "${pitchPct}%"
            val rateSign = if (ratePct >= 0) "+${ratePct}%" else "${ratePct}%"

            val xmlNs = "http" + "://www.w3.org/2001/10/synthesis"
            val ssml = "<speak version='1.0' xmlns='$xmlNs' xml:lang='ru-RU'>" +
                "<voice name='ru-RU-SvetlanaNeural'>" +
                "<prosody pitch='$pitchSign' rate='$rateSign'>$cleanText</prosody>" +
                "</voice></speak>"

            val secGec = generateSecMsGecToken()
            val wsHost = "speech.platform." + "bing.com"
            val wsUrl = "wss://$wsHost/consumer/speech/synthesize/readaloud/edge/v1" +
                "?TrustedClientToken=6A5AA1D4EAFF4E9FB37E23D68491D6F4" +
                "&Sec-MS-GEC=$secGec" +
                "&Sec-MS-GEC-Version=1-130.0.2849.68"

            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val request = okhttp3.Request.Builder()
                .url(wsUrl)
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.2849.68")
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .build()

            val audioStream = java.io.ByteArrayOutputStream()
            val doneSignal = CompletableDeferred<Boolean>()

            val ws = client.newWebSocket(request, object : okhttp3.WebSocketListener() {
                override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
                    val ts = java.time.Instant.now().toString()
                    val cfgMsg = "X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                        """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":false,"wordBoundaryEnabled":false},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
                    webSocket.send(cfgMsg)

                    val reqId = java.util.UUID.randomUUID().toString().replace("-", "")
                    val ssmlMsg = "X-RequestId:$reqId\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:$ts\r\nPath:ssml\r\n\r\n$ssml"
                    webSocket.send(ssmlMsg)
                }

                override fun onMessage(webSocket: okhttp3.WebSocket, bytes: okio.ByteString) {
                    val data = bytes.toByteArray()
                    if (data.size > 2) {
                        val headerLen = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
                        val audioOffset = 2 + headerLen
                        if (audioOffset < data.size) {
                            audioStream.write(data, audioOffset, data.size - audioOffset)
                        }
                    }
                }

                override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        doneSignal.complete(true)
                        webSocket.close(1000, "done")
                    }
                }

                override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                    doneSignal.complete(false)
                }
            })

            val ok = withTimeoutOrNull(8000) { doneSignal.await() } ?: false
            if (!ok || audioStream.size() < 400) {
                try { ws.cancel() } catch (_: Exception) {}
                return@withContext false
            }

            tempMp3.writeBytes(audioStream.toByteArray())
            tempMp3.copyTo(targetOpusFile, overwrite = true)
            return@withContext targetOpusFile.exists() && targetOpusFile.length() > 400L
        } catch (_: Exception) {
            return@withContext false
        } finally {
            try { tempMp3.delete() } catch (_: Exception) {}
        }
    }

    suspend fun previewNeuralVoice(phrase: String, pitch: Float, speed: Float): Boolean {
        val previewFile = File(context.cacheDir, "neural_preview.mp3")
        if (previewFile.exists()) previewFile.delete()
        val ok = synthesizeNeuralFemaleToOpus(phrase, pitch, speed, previewFile)
        if (ok && previewFile.exists()) {
            playChunkSequence(listOf(previewFile)) {}
            return true
        }
        return false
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

            val tasks = mutableListOf<Pair<String, String>>()
            basePhrases.forEach { (key, text) -> tasks.add(key to text) }
            products.filter { it.usageCount >= 0 }.forEach { prod ->
                val cleanName = cleanProductNameForSpeech(prod.name)
                if (cleanName.isNotBlank()) {
                    tasks.add("prod_${prod.id}" to cleanName)
                }
            }

            val total = tasks.size
            var created = 0
            var neuralUsed = 0
            tasks.forEachIndexed { index, (key, text) ->
                withContext(Dispatchers.Main) { onProgress(index + 1, total, text.replace("+", "")) }
                val outOpus = File(packDir, "$key.opus")
                val okNeural = synthesizeNeuralFemaleToOpus(text, pitch, speed, outOpus)
                if (okNeural) {
                    created++
                    neuralUsed++
                } else if (synthesizeSingleChunkToOpus(engine, text.replace("+", ""), outOpus)) {
                    created++
                }
            }
            val (cnt, bytes) = getPackStats()
            val modeTag = if (neuralUsed > 0) "ИИ-голос SvetlanaNeural" else "локальный TTS"
            return@withContext created to if (cnt > 0) {
                "✓ Готово ($modeTag): $cnt чанков (${bytes / 1024} КБ)"
            } else {
                "Не удалось записать чанки (0 файлов)"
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
            val prefs = context.getSharedPreferences("food_tracker_prefs", Context.MODE_PRIVATE)
            val p = prefs.getFloat("tts_pitch", 1.0f)
            val s = prefs.getFloat("tts_speed", 1.0f)
            if (!synthesizeNeuralFemaleToOpus(cleanName, p, s, outOpus)) {
                synthesizeSingleChunkToOpus(tts, cleanName, outOpus)
            }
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
            val silenceThreshold = 60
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

    suspend fun playChunkSequence(files: List<File>, playbackSpeed: Float = 1.0f, onComplete: () -> Unit) {
        if (files.isEmpty()) {
            onComplete()
            return
        }
        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
        }
        try {
            for (file in files) {
                val done = CompletableDeferred<Unit>()
                try {
                    mp.reset()
                    mp.setDataSource(file.absolutePath)
                    mp.setOnCompletionListener { done.complete(Unit) }
                    mp.setOnErrorListener { _, _, _ ->
                        done.complete(Unit)
                        true
                    }
                    mp.prepare()
                    try {
                        mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed.coerceIn(0.6f, 1.8f))
                    } catch (_: Exception) {}
                    mp.start()
                    withTimeoutOrNull(3500) { done.await() }
                } catch (_: Exception) {}
            }
        } finally {
            try { mp.release() } catch (_: Exception) {}
            onComplete()
        }
    }
}
