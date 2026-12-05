package com.example.foodtracker

import android.content.Context
import android.graphics.Bitmap
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ParsedProductData(
    val name: String,
    val kcal: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val weightGrams: Float?,
    val photoPath: String?
)

class AiService(private val context: Context) {

    // Вставьте свой бесплатный API-ключ из Google AI Studio (google.com)
    private fun getModel(apiKey: String) = GenerativeModel(
        modelName = "gemini-2.5-flash",
        apiKey = apiKey
    )

    /**
     * Парсинг скриншота из приложений Магнит / Пятёрочка + вырезание фото товара
     */
    suspend fun parseStoreScreenshot(bitmap: Bitmap, apiKey: String): ParsedProductData? {
        if (apiKey.isBlank()) return null
        return try {
            val prompt = """
                Ты парсер карточек товаров из российских онлайн-магазинов (Магнит, Пятёрочка).
                Проанализируй этот скриншот и верни ТОЛЬКО валидный JSON без markdown-обертки со следующими полями:
                {
                  "name": "полное название продукта",
                  "kcal": число (ккал на 100г),
                  "protein": число (белки на 100г),
                  "fat": число (жиры на 100г),
                  "carbs": число (углеводы на 100г),
                  "weightGrams": число или null (вес упаковки в граммах, если указан в названии/описании),
                  "box_2d": [ymin, xmin, ymax, xmax] (нормализованные от 0 до 1000 координаты самой фотографии товара на скриншоте)
                }
            """.trimIndent()

            val response = getModel(apiKey).generateContent(
                content {
                    image(bitmap)
                    text(prompt)
                }
            )

            val rawJson = response.text?.replace("```json", "")?.replace("```", "")?.trim() ?: return null
            val json = JSONObject(rawJson)

            var savedPhotoPath: String? = null
            if (json.has("box_2d") && !json.isNull("box_2d")) {
                val box = json.getJSONArray("box_2d")
                if (box.length() == 4) {
                    savedPhotoPath = cropAndSaveImage(
                        bitmap,
                        box.getInt(0), box.getInt(1), box.getInt(2), box.getInt(3)
                    )
                }
            }

            ParsedProductData(
                name = json.optString("name", "Неизвестный продукт"),
                kcal = json.optDouble("kcal", 0.0).toFloat(),
                protein = json.optDouble("protein", 0.0).toFloat(),
                fat = json.optDouble("fat", 0.0).toFloat(),
                carbs = json.optDouble("carbs", 0.0).toFloat(),
                weightGrams = if (json.isNull("weightGrams")) null else json.optDouble("weightGrams").toFloat(),
                photoPath = savedPhotoPath
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Обогащение карточки продукта данными о соли, витаминах и минералах
     */
    suspend fun fetchMicronutrients(productName: String, apiKey: String): String {
        if (apiKey.isBlank()) return "Укажите API-ключ в настройках для работы ИИ."
        return try {
            val prompt = """
                Напиши краткую, структурированную сводку о содержании соли (натрия), основных витаминов и минералов на 100 грамм продукта: "$productName".
                Формат: списком, максимально лаконично (до 5-6 строк), без лишних вступлений.
            """.trimIndent()

            val response = getModel(apiKey).generateContent(prompt)
            response.text?.trim() ?: "Данные не найдены"
        } catch (e: Exception) {
            "Ошибка запроса к ИИ: ${e.localizedMessage}"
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
