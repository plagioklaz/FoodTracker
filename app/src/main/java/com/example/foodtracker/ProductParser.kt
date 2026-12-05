package com.example.foodtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
    val nutrients: List<NutrientItem> = emptyList()
)

class ProductParser(private val context: Context) {

    suspend fun parseSharedUrl(sharedText: String): ParsedProductData = withContext(Dispatchers.IO) {
        val urlMatcher = Pattern.compile("(https?://\\S+)").matcher(sharedText)
        val urlStr = if (urlMatcher.find()) urlMatcher.group(1) else null
        val fallbackTitle = sharedText.replace(Regex("https?://\\S+"), "").trim().ifBlank { "Товар по ссылке" }

        if (urlStr == null) {
            return@withContext ParsedProductData(fallbackTitle, 0f, 0f, 0f, 0f, null, null)
        }
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            }
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            val titleMatcher = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.DOTALL).matcher(html)
            val rawTitle = if (titleMatcher.find()) titleMatcher.group(1)?.replace(Regex("<[^>]+>"), "")?.trim() else null
            val name = rawTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle

            val imgMatcher = Pattern.compile("property=\"og:image\"\\s+content=\"([^\"]+)\"").matcher(html)
            val imgUrl = if (imgMatcher.find()) imgMatcher.group(1) else null
            val savedPhoto = imgUrl?.let { downloadImageToStorage(it) }

            val plainText = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")
            val kcal = extractNumberRegex(plainText, "На 100 г.*?Ккал\\s*(\\d+[.,]?\\d*)")
                ?: extractNumberRegex(plainText, "(\\d+[.,]?\\d*)\\s*ккал") ?: 0f
            val protein = extractNumberRegex(plainText, "Белки\\s*(\\d+[.,]?\\d*)") ?: 0f
            val fat = extractNumberRegex(plainText, "Жиры\\s*(\\d+[.,]?\\d*)") ?: 0f
            val carbs = extractNumberRegex(plainText, "Углеводы\\s*(\\d+[.,]?\\d*)") ?: 0f
            val weight = extractWeightFromName(name)

            val parsedNutrients = parseNutrientsFromText(plainText)
            ParsedProductData(name, kcal, protein, fat, carbs, weight, savedPhoto, parsedNutrients)
        } catch (e: Exception) {
            ParsedProductData(fallbackTitle, 0f, 0f, 0f, 0f, extractWeightFromName(fallbackTitle), null)
        }
    }
    private fun parseNutrientsFromText(text: String): List<NutrientItem> {
        val list = mutableListOf<NutrientItem>()
        val patterns = listOf(
            Triple("Соль", "Соль[\\s:]*(\\d+[.,]?\\d*)\\s*(г|мг)?", "г"),
            Triple("Натрий", "Натрий[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Кальций", "Кальций[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Железо", "Железо[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Магний", "Магний[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Калий", "Калий[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Фосфор", "Фосфор[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Витамин C", "Витамин\\s*[CС][\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Витамин D", "Витамин\\s*D[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|МЕ|мг)?", "мкг"),
            Triple("Витамин B1", "Витамин\\s*B1[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Витамин B2", "Витамин\\s*B2[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Витамин B6", "Витамин\\s*B6[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Витамин B12", "Витамин\\s*B12[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|мг)?", "мкг"),
            Triple("Витамин A", "Витамин\\s*[AА][\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|мг)?", "мкг"),
            Triple("Витамин E", "Витамин\\s*[EЕ][\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг")
        )
        for ((title, regex, defaultUnit) in patterns) {
            val m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
            if (m.find()) {
                val valFloat = m.group(1)?.replace(",", ".")?.toFloatOrNull()
                if (valFloat != null && valFloat > 0f) {
                    val unit = m.group(2)?.takeIf { it.isNotBlank() } ?: defaultUnit
                    list.add(NutrientItem(title, valFloat, unit))
                }
            }
        }
        return list
    }

    suspend fun parseStoreScreenshot(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = try { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image).await() } catch (e: Exception) { null }
        val allLines = visionText?.textBlocks?.flatMap { it.lines } ?: emptyList()
        val sortedLines = allLines.sortedBy { it.boundingBox?.top ?: 0 }

        var guessedName = ""
        val priceLine = sortedLines.firstOrNull { (it.text.contains("₽") || it.text.contains("P")) && (it.boundingBox?.top ?: 0) > bitmap.height * 0.42 }
        if (priceLine != null) {
            val priceTop = priceLine.boundingBox?.top ?: 0
            val candidates = sortedLines.filter {
                val top = it.boundingBox?.top ?: 0
                top in (priceTop - (bitmap.height * 0.13).toInt()) until (priceTop + (bitmap.height * 0.11).toInt()) &&
                !it.text.contains("₽") && !it.text.contains("%") && it.text.length > 4
            }
            guessedName = candidates.joinToString(" ") { fixCyrillicGlitches(it.text.trim()) }.trim()
        }
        if (guessedName.isBlank()) guessedName = "Продукт со скриншота"

        val anchor100 = sortedLines.firstOrNull {
            it.text.contains("100") && (it.boundingBox?.top ?: 0) > bitmap.height * 0.5
        }
        var kcal = 0f; var protein = 0f; var fat = 0f; var carbs = 0f
        if (anchor100?.boundingBox != null) {
            val aBox = anchor100.boundingBox!!
            val nearbyElements = allLines.flatMap { it.elements }.filter { el ->
                val b = el.boundingBox ?: return@filter false
                // Берем только элементы НИЖЕ строки "На 100 г", чтобы сама цифра 100 не попала в КБЖУ
                b.top > aBox.bottom - 5 && b.top < (aBox.bottom + (bitmap.height * 0.12).toInt())
            }
            val nums = nearbyElements.mapNotNull { el ->
                val clean = el.text.replace(",", ".").replace(Regex("[^0-9.]"), "")
                val v = clean.toFloatOrNull()
                if (v != null && clean != "100") (el.boundingBox?.left ?: 0) to v else null
            }.sortedBy { it.first }.map { it.second }

            if (nums.size >= 4) {
                kcal = nums[0]; protein = nums[1]; fat = nums[2]; carbs = nums[3]
            }
        }
        val weight = extractWeightFromName(guessedName) ?: extractNumberRegex(visionText?.text ?: "", "(\\d+[.,]?\\d*)\\s*(?:г|гр|r|g|мл)\\b")
        ParsedProductData(guessedName, kcal, protein, fat, carbs, weight, autoCropProductPhoto(bitmap), emptyList())
    }
    private fun fixCyrillicGlitches(s: String): String {
        return s.replace("TBopor", "Творог")
            .replace("TBOpor", "Творог")
            .replace("Eenaa", "Белая")
            .replace("IonaHa", "Поляна")
            .replace("Monoko", "Молоко")
            .replace("Cbp", "Сыр")
            .replace("Keqnp", "Кефир")
            .replace("200r", "200г")
            .replace("100r", "100г")
    }

    private fun autoCropProductPhoto(bitmap: Bitmap): String {
        val topY = (bitmap.height * 0.12).toInt()
        val bottomY = (bitmap.height * 0.50).toInt()
        var minX = bitmap.width; var maxX = 0; var minY = bottomY; var maxY = topY
        for (y in topY until bottomY step 4) {
            for (x in (bitmap.width * 0.08).toInt() until (bitmap.width * 0.92).toInt() step 4) {
                val p = bitmap.getPixel(x, y)
                if (((p shr 16) and 0xff) < 245 || ((p shr 8) and 0xff) < 245 || (p and 0xff) < 245) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX > minX + 50 && maxY > minY + 50) {
            val pad = 20
            val l = (minX - pad).coerceAtLeast(0); val t = (minY - pad).coerceAtLeast(0)
            val r = (maxX + pad).coerceAtMost(bitmap.width); val b = (maxY + pad).coerceAtMost(bitmap.height)
            saveBitmapToInternalStorage(Bitmap.createBitmap(bitmap, l, t, r - l, b - t))
        } else {
            saveBitmapToInternalStorage(Bitmap.createBitmap(bitmap, 0, topY, bitmap.width, bottomY - topY))
        }
    }

    suspend fun parseBarcodePhoto(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.IO) {
        val savedPhoto = saveBitmapToInternalStorage(bitmap)
        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodes = try { BarcodeScanning.getClient().process(image).await() } catch (e: Exception) { emptyList() }
        val code = barcodes.firstOrNull()?.rawValue
        if (code.isNullOrBlank()) return@withContext parseStoreScreenshot(bitmap).copy(photoPath = savedPhoto)

        try {
            val offUrl = "https://" + "world.openfoodfacts.org/api/v0/product/$code.json"
            val conn = (URL(offUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 8000; setRequestProperty("User-Agent", "FoodTrackerApp/1.0")
            }
            if (conn.responseCode == 200) {
                val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                if (root.optInt("status", 0) == 1) {
                    val prod = root.getJSONObject("product")
                    val pName = prod.optString("product_name_ru").ifBlank { prod.optString("product_name", "Товар $code") }
                    val nutr = prod.optJSONObject("nutriments")
                    val kcal = nutr?.optDouble("energy-kcal_100g", 0.0)?.toFloat() ?: 0f
                    val prot = nutr?.optDouble("proteins_100g", 0.0)?.toFloat() ?: 0f
                    val fat = nutr?.optDouble("fat_100g", 0.0)?.toFloat() ?: 0f
                    val carbs = nutr?.optDouble("carbohydrates_100g", 0.0)?.toFloat() ?: 0f
                    val weight = prod.optString("product_quantity").toFloatOrNull()

                    val items = mutableListOf<NutrientItem>()
                    nutr?.optDouble("salt_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Соль", it, "г")) }
                    nutr?.optDouble("calcium_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Кальций", it * 1000f, "мг")) }
                    nutr?.optDouble("iron_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Железо", it * 1000f, "мг")) }
                    nutr?.optDouble("vitamin-c_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Витамин C", it * 1000f, "мг")) }

                    return@withContext ParsedProductData("$pName ($code)", kcal, prot, fat, carbs, weight, savedPhoto, items)
                }
            }
        } catch (_: Exception) {}
        ParsedProductData("Товар (штрихкод $code)", 0f, 0f, 0f, 0f, null, savedPhoto)
    }

    private fun downloadImageToStorage(imageUrl: String): String? {
        return try {
            val conn = (URL(imageUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
            BitmapFactory.decodeStream(conn.inputStream)?.let { saveBitmapToInternalStorage(it) }
        } catch (_: Exception) { null }
    }

    fun saveBitmapToInternalStorage(bitmap: Bitmap): String {
        val file = File(context.filesDir, "prod_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return file.absolutePath
    }

    private fun extractWeightFromName(text: String): Float? = extractNumberRegex(text, "(\\d+[.,]?\\d*)\\s*(?:г|гр|r|g|мл)\\b")
    private fun extractNumberRegex(text: String, regex: String): Float? {
        val m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
        return if (m.find()) m.group(1)?.replace(",", ".")?.toFloatOrNull() else null
    }
}
