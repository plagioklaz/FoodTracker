package com.example.foodtracker

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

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

    /**
     * Прямой REST-запрос к Gemini API (поддерживает и ключи AQ... от Vertex AI, и AIza... от AI Studio)
     */
    private suspend fun callGeminiApi(prompt: String, bitmap: Bitmap?, apiKey: String): String? = withContext(Dispatchers.IO) {
        lastError = null
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            lastError = "API-ключ не задан в настройках"
            return@withContext null
        }

        try {
            val proto = "https://"
            val host = if (cleanKey.startsWith("AQ.")) {
                "googleapis.com"
            } else {
                "googleapis.com"
            }
            val endpoint = proto + host + cleanKey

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
                connectTimeout = 20000
                readTimeout = 30000
            }

            conn.outputStream.use { os ->
                os.write(bodyJson.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (responseCode !in 200..299) {
                lastError = "Ошибка сервера ($responseCode): $responseText"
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
            lastError = "Сбой сети/разбора: ${e.localizedMessage}"
            null
        }
    }

    suspend fun parseStoreScreenshot(bitmap: Bitmap, apiKey: String): ParsedProductData? {
        val prompt = """
            Ты парсер карточек товаров из российских онлайн-магазинов (Магнит, Пятёрочка).
            Проанализируй этот скриншот и верни ТОЛЬКО валидный JSON без markdown-обертки со следующими полями:
            {
              "name": "полное название продукта",
              "kcal": число (ккал на 100г),
              "protein": число (белки на 100г),
              "fat": число (жиры на 100г),
              "carbs": число (углеводы на 100г),
              "weightGrams": число или null (вес упаковки в граммах, если указан),
              "box_2d": [ymin, xmin, ymax, xmax] (координаты от 0 до 1000 самой фотографии товара на скриншоте)
            }
        """.trimIndent()

        val rawText = callGeminiApi(prompt, bitmap, apiKey) ?: return null
        return parseAiJsonResponse(rawText, bitmap)
    }

    suspend fun parseBarcodeOrPackagePhoto(bitmap: Bitmap, apiKey: String): ParsedProductData? {
        val prompt = """
            На этом фото изображен продукт питания и/или его штрихкод (EAN-13 / EAN-8 / UPC) и этикетка.
            1. Считай цифры штрихкода, если он виден, и определи точный товар (бренд, название, вкус).
            2. Если видна таблица пищевой ценности — возьми КБЖУ с неё; иначе определи точные средние значения КБЖУ на 100 г для этого товара.
            3. Определи вес упаковки в граммах, если указан.
            4. Укажи краткую сводку по соли, витаминам и минералам на 100г в поле extraNutrients.
            5. Укажи координаты упаковки/товара в box_2d [ymin, xmin, ymax, xmax] от 0 до 1000.

            Верни ТОЛЬКО валидный JSON без markdown-обертки:
            {
              "name": "точное название продукта (и штрихкод в скобках, если считан)",
              "kcal": число,
              "protein": число,
              "fat": число,
              "carbs": число,
              "weightGrams": число или null,
              "extraNutrients": "соль, витамины, минералы кратко",
              "box_2d": [ymin, xmin, ymax, xmax] или null
            }
        """.trimIndent()

        val rawText = callGeminiApi(prompt, bitmap, apiKey) ?: return null
        return parseAiJsonResponse(rawText, bitmap)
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
            lastError = "Ошибка чтения ответа ИИ: ${e.localizedMessage}"
            null
        }
    }

    suspend fun fetchMicronutrients(productName: String, apiKey: String): String {
        val prompt = """
            Напиши краткую, структурированную сводку о содержании соли (натрия), основных витаминов и минералов на 100 грамм продукта: "$productName".
            Формат: списком, максимально лаконично (до 5-6 строк), без лишних вступлений.
        """.trimIndent()

        return callGeminiApi(prompt, null, apiKey)?.trim() ?: (lastError ?: "Неизвестная ошибка")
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
