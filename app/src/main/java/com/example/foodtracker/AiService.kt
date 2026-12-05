package com.example.foodtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.regex.Pattern

data class ParsedProductData(
    val name: String,
    val kcal: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val weightGrams: Float?,
    val photoPath: String?,
    val extraNutrients: String = ""
)

class AiService(private val context: Context) {

    var lastError: String? = null

    private fun buildGeminiUrl(cleanKey: String): String {
        val p = "https://"
        return if (cleanKey.startsWith("AQ.")) {
            p + "aiplatform." + "googleapis.com" + cleanKey
        } else {
            p + "generativelanguage." + "googleapis.com" + cleanKey
        }
    }

    private suspend fun callGeminiApi(prompt: String, bitmap: Bitmap?, apiKey: String): String? = withContext(Dispatchers.IO) {
        lastError = null
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return@withContext null

        try {
            val endpoint = buildGeminiUrl(cleanKey)
            val partsArray = JSONArray()
            if (bitmap != null) {
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                val base64Image = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                partsArray.put(JSONObject().apply {
                    put("inlineData", JSONObject().apply {
                        put("mimeType", "image/jpeg")
                        put("data", base64Image)
                    })
                })
            }
            partsArray.put(JSONObject().apply {
                put("text", prompt)
            })

            val bodyJson = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", partsArray)
                }))
            }

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
                connectTimeout = 15000
                readTimeout = 25000
            }

            conn.outputStream.use { os ->
                os.write(bodyJson.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (responseCode !in 200..299) {
                lastError = "ИИ ($responseCode): переключено на офлайн-режим"
                return@withContext null
            }

            val jsonResponse = JSONObject(responseText)
            jsonResponse
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        } catch (e: Exception) {
            lastError = "Нет связи с ИИ, выполнен офлайн-разбор"
            null
        }
    }

    /**
     * Парсинг скриншота Магнит / Пятёрочка (Сначала пробует ИИ, если ключа нет или нет сети -> Офлайн ML Kit OCR)
     */
    suspend fun parseStoreScreenshot(bitmap: Bitmap, apiKey: String): ParsedProductData? {
        if (apiKey.isNotBlank()) {
            val prompt = """
                Ты парсер карточек товаров из российских онлайн-магазинов (Магнит, Пятёрочка).
                Проанализируй этот скриншот и верни ТОЛЬКО валидный JSON без markdown-обертки:
                {
                  "name": "полное название продукта",
                  "kcal": число (ккал на 100г),
                  "protein": число (белки на 100г),
                  "fat": число (жиры на 100г),
                  "carbs": число (углеводы на 100г),
                  "weightGrams": число или null,
                  "box_2d": [ymin, xmin, ymax, xmax] (координаты от 0 до 1000 фото товара)
                }
            """.trimIndent()
            val aiRaw = callGeminiApi(prompt, bitmap, apiKey)
            if (aiRaw != null) {
                parseAiJsonResponse(aiRaw, bitmap)?.let { return it }
            }
        }
        // ОФЛАЙН-ФОЛЛБЭК: ML Kit OCR + регулярные выражения
        return parseScreenshotOffline(bitmap)
    }

    private suspend fun parseScreenshotOffline(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = try {
            recognizer.process(image).await()
        } catch (e: Exception) {
            null
        }

        val fullText = visionText?.text ?: ""
        val lines = fullText.lines().map { it.trim() }.filter { it.length > 2 }

        // Извлекаем цифры КБЖУ из текста скриншота
        val kcal = extractNumberRegex(fullText, "(\\d+[.,]?\\d*)\\s*(?:ккал|kcal)") ?: 0f
        val protein = extractNumberRegex(fullText, "(?:белки|protein)[\\s:]*(\\d+[.,]?\\d*)") ?: 0f
        val fat = extractNumberRegex(fullText, "(?:жиры|fat)[\\s:]*(\\d+[.,]?\\d*)") ?: 0f
        val carbs = extractNumberRegex(fullText, "(?:углеводы|carbs)[\\s:]*(\\d+[.,]?\\d*)") ?: 0f
        val weight = extractNumberRegex(fullText, "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")

        // Берем первую осмысленную длинную строку как название товара
        val guessedName = lines.firstOrNull { line ->
            line.length in 5..80 && !line.contains("ккал", true) && !line.contains("₽") && !line.matches(Regex("^[0-9.:\\s%]+$"))
        } ?: "Товар со скриншота (офлайн)"

        // Обрезаем верхнюю центральную часть скриншота (где в Магните и Пятёрочке обычно находится фото товара)
        val photoPath = cropAndSaveImage(bitmap, 120, 150, 480, 850) ?: saveBitmapToInternalStorage(bitmap)

        ParsedProductData(
            name = guessedName,
            kcal = kcal,
            protein = protein,
            fat = fat,
            carbs = carbs,
            weightGrams = weight,
            photoPath = photoPath
        )
    }

    private fun extractNumberRegex(text: String, regex: String): Float? {
        val matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
        return if (matcher.find()) {
            matcher.group(1)?.replace(",", ".")?.toFloatOrNull()
        } else null
    }

    /**
     * Сканирование штрихкода / упаковки (Сначала ИИ, если выключен -> Офлайн ML Kit Barcode + Open Food Facts)
     */
    suspend fun parseBarcodeOrPackagePhoto(bitmap: Bitmap, apiKey: String): ParsedProductData? {
        if (apiKey.isNotBlank()) {
            val prompt = """
                На этом фото изображен продукт питания и/или его штрихкод (EAN-13 / EAN-8 / UPC) и этикетка.
                1. Считай цифры штрихкода и определи точный товар.
                2. Укажи КБЖУ на 100 г и вес упаковки в граммах.
                3. Укажи краткую сводку по соли, витаминам и минералам в extraNutrients.
                4. Укажи координаты упаковки/товара в box_2d [ymin, xmin, ymax, xmax] от 0 до 1000.
                Верни ТОЛЬКО валидный JSON:
                {
                  "name": "название продукта",
                  "kcal": число,
                  "protein": число,
                  "fat": число,
                  "carbs": число,
                  "weightGrams": число или null,
                  "extraNutrients": "соль, витамины, минералы",
                  "box_2d": [ymin, xmin, ymax, xmax] или null
                }
            """.trimIndent()
            val aiRaw = callGeminiApi(prompt, bitmap, apiKey)
            if (aiRaw != null) {
                parseAiJsonResponse(aiRaw, bitmap)?.let { return it }
            }
        }

        // ОФЛАЙН-ФОЛЛБЭК: Локальный сканер штрихкода ML Kit + бесплатная база Open Food Facts
        return scanBarcodeOfflineAndLookup(bitmap)
    }

    private suspend fun scanBarcodeOfflineAndLookup(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.IO) {
        val savedPhoto = saveBitmapToInternalStorage(bitmap)
        val image = InputImage.fromBitmap(bitmap, 0)
        val scanner = BarcodeScanning.getClient()
        val barcodes = try {
            scanner.process(image).await()
        } catch (e: Exception) {
            emptyList()
        }

        val code = barcodes.firstOrNull()?.rawValue
        if (code.isNullOrBlank()) {
            // Если штрихкод не попал в кадр, пробуем считать цифры КБЖУ прямо с этикетки через офлайн OCR
            val ocrData = parseScreenshotOffline(bitmap)
            return@withContext ocrData.copy(
                name = if (ocrData.name.startsWith("Товар")) "Продукт по фото (офлайн)" else ocrData.name,
                photoPath = savedPhoto
            )
        }

        // Пробуем найти штрихкод в бесплатной открытой базе Open Food Facts (не требует API-ключей)
        try {
            val offUrl = "https://" + "world.openfoodfacts.org/api/v0/product/$code.json"
            val conn = (URL(offUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "FoodTrackerAndroidApp/1.0")
            }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                if (root.optInt("status", 0) == 1) {
                    val prod = root.getJSONObject("product")
                    val pName = prod.optString("product_name_ru").ifBlank {
                        prod.optString("product_name", "Товар $code")
                    }
                    val nutr = prod.optJSONObject("nutriments")
                    val kcal = nutr?.optDouble("energy-kcal_100g", 0.0)?.toFloat() ?: 0f
                    val prot = nutr?.optDouble("proteins_100g", 0.0)?.toFloat() ?: 0f
                    val fat = nutr?.optDouble("fat_100g", 0.0)?.toFloat() ?: 0f
                    val carbs = nutr?.optDouble("carbohydrates_100g", 0.0)?.toFloat() ?: 0f
                    val salt = nutr?.optDouble("salt_100g", -1.0)?.toFloat() ?: -1f
                    val weight = prod.optString("product_quantity").toFloatOrNull()

                    val extra = if (salt >= 0f) String.format("Соль: %.2f г на 100г (из базы Open Food Facts)", salt) else ""

                    return@withContext ParsedProductData(
                        name = "$pName ($code)",
                        kcal = kcal,
                        protein = prot,
                        fat = fat,
                        carbs = carbs,
                        weightGrams = weight,
                        photoPath = savedPhoto,
                        extraNutrients = extra
                    )
                }
            }
        } catch (_: Exception) {
            // Полный офлайн (нет интернета) — просто возвращаем считанный штрихкод
        }

        ParsedProductData(
            name = "Товар (штрихкод $code)",
            kcal = 0f,
            protein = 0f,
            fat = 0f,
            carbs = 0f,
            weightGrams = null,
            photoPath = savedPhoto
        )
    }

    private fun parseAiJsonResponse(rawText: String, sourceBitmap: Bitmap): ParsedProductData? {
        return try {
            val cleanJson = rawText.replace("```json", "").replace("```", "").trim()
            val json = JSONObject(cleanJson)

            var savedPhotoPath: String? = null
            if (json.has("box_2d") && !json.isNull("box_2d")) {
                val box = json.getJSONArray("box_2d")
                if (box.length() == 4) {
                    savedPhotoPath = cropAndSaveImage(
                        sourceBitmap,
                        box.getInt(0), box.getInt(1), box.getInt(2), box.getInt(3)
                    )
                }
            }
            if (savedPhotoPath == null) {
                savedPhotoPath = saveBitmapToInternalStorage(sourceBitmap)
            }

            ParsedProductData(
                name = json.optString("name", "Неизвестный продукт"),
                kcal = json.optDouble("kcal", 0.0).toFloat(),
                protein = json.optDouble("protein", 0.0).toFloat(),
                fat = json.optDouble("fat", 0.0).toFloat(),
                carbs = json.optDouble("carbs", 0.0).toFloat(),
                weightGrams = if (json.isNull("weightGrams")) null else json.optDouble("weightGrams").toFloat(),
                photoPath = savedPhotoPath,
                extraNutrients = json.optString("extraNutrients", "")
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Поиск микронутриентов (через ИИ при наличии ключа, иначе — встроенный офлайн-справочник по категориям)
     */
    suspend fun fetchMicronutrients(productName: String, apiKey: String): String {
        if (apiKey.isNotBlank()) {
            val prompt = """
                Напиши краткую, структурированную сводку о содержании соли (натрия), основных витаминов и минералов на 100 грамм продукта: "$productName".
                Формат: списком, максимально лаконично (до 5-6 строк), без лишних вступлений.
            """.trimIndent()
            val aiResp = callGeminiApi(prompt, null, apiKey)?.trim()
            if (!aiResp.isNullOrBlank()) return aiResp
        }
        return getOfflineMicronutrientsHint(productName)
    }

    private fun getOfflineMicronutrientsHint(name: String): String {
        val lower = name.lowercase()
        return when {
            listOf("молок", "творог", "сыр", "кефир", "йогурт", "сметан").any { lower.contains(it) } ->
                "• Кальций (Ca): 120–800 мг\n• Фосфор (P): 100–500 мг\n• Витамины: B2, B12, A, D\n• Соль: ~0.1г (в сырах 1.5–2.5г)"
            listOf("куриц", "индейк", "говядин", "свинин", "мяс", "филе", "грудк").any { lower.contains(it) } ->
                "• Железо (Fe): 1.2–2.6 мг, Цинк (Zn): 2–4 мг\n• Витамины группы B: B3 (PP), B6, B12\n• Калий и фосфор: ~200–300 мг\n• Соль (натуральная): ~0.15г (без учета посола)"
            listOf("рыб", "лосос", "семг", "форел", "тунец", "треск", "скумбр", "сельд").any { lower.contains(it) } ->
                "• Омега-3 жирные кислоты, Йод, Селен\n• Витамины: D, B12, B6, PP\n• Фосфор и магний: ~250 мг\n• Соль: ~0.2г (в соленой рыбе 3–5г)"
            listOf("греч", "овсян", "рис", "макарон", "хлеб", "круп", "хлоп").any { lower.contains(it) } ->
                "• Магний (Mg): 50–200 мг, Железо: 2–6 мг\n• Витамины группы B: B1, B2, B6, E\n• Клетчатка: 3–10 г\n• Соль: ~0.01г в крупах (в хлебе ~1.1г)"
            listOf("яблок", "банан", "огур", "помидор", "томат", "морков", "капуст", "салат", "ягод").any { lower.contains(it) } ->
                "• Витамин C, Бета-каротин (провитамин A), Фолиевая кислота (B9)\n• Калий (K): 150–350 мг\n• Пищевые волокна (клетчатка): 1.5–3 г\n• Соль: < 0.02 г"
            listOf("орех", "миндал", "фундук", "грецк", "семеч", "арахис").any { lower.contains(it) } ->
                "• Витамин E (токоферол): 10–25 мг\n• Магний, Цинк, Марганец, Медь\n• Витамины: B1, B6, PP\n• Соль: ~0.01г (если не соленые)"
            else ->
                "• Офлайн-справка: точный состав соли и витаминов зависит от рецептуры.\n• Для автоматического анализа по названию укажите Gemini API Key в настройках."
        }
    }

    private fun cropAndSaveImage(source: Bitmap, ymin: Int, xmin: Int, ymax: Int, xmax: Int): String? {
        return try {
            val left = (xmin / 1000f * source.width).toInt().coerceIn(0, source.width - 1)
            val top = (ymin / 1000f * source.height).toInt().coerceIn(0, source.height - 1)
            val right = (xmax / 1000f * source.width).toInt().coerceIn(left + 1, source.width)
            val bottom = (ymax / 1000f * source.height).toInt().coerceIn(top + 1, source.height)

            val cropped = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            saveBitmapToInternalStorage(cropped)
        } catch (e: Exception) {
            null
        }
    }

    fun saveBitmapToInternalStorage(bitmap: Bitmap): String {
        val file = File(context.filesDir, "prod_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        return file.absolutePath
    }
}
