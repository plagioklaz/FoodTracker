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
    val extraNutrients: String = ""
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

            val compMatcher = Pattern.compile("Состав\\s+([А-Яа-яЁё0-9,.;:\\s()%-]{5,200})").matcher(plainText)
            val comp = if (compMatcher.find()) "Состав: ${compMatcher.group(1)?.trim()}\n" else ""
            val extra = comp + getMicronutrientsHint(name)

            ParsedProductData(name, kcal, protein, fat, carbs, weight, savedPhoto, extra)
        } catch (e: Exception) {
            ParsedProductData(fallbackTitle, 0f, 0f, 0f, 0f, extractWeightFromName(fallbackTitle), null)
        }
    }

    private fun downloadImageToStorage(imageUrl: String): String? {
        return try {
            val conn = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
            }
            val bmp = BitmapFactory.decodeStream(conn.inputStream) ?: return null
            saveBitmapToInternalStorage(bmp)
        } catch (e: Exception) {
            null
        }
    }
    suspend fun parseStoreScreenshot(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val visionText = try {
            recognizer.process(image).await()
        } catch (e: Exception) {
            null
        }

        val allLines = visionText?.textBlocks?.flatMap { it.lines } ?: emptyList()
        val sortedLines = allLines.sortedBy { it.boundingBox?.top ?: 0 }

        var guessedName = ""
        val priceLine = sortedLines.firstOrNull { it.text.contains("₽") && (it.boundingBox?.top ?: 0) > bitmap.height * 0.4 }
        if (priceLine != null) {
            val priceTop = priceLine.boundingBox?.top ?: 0
            val candidates = sortedLines.filter {
                val top = it.boundingBox?.top ?: 0
                top in (priceTop - (bitmap.height * 0.14).toInt()) until (priceTop + (bitmap.height * 0.12).toInt()) &&
                !it.text.contains("₽") && !it.text.contains("%") && it.text.length > 4
            }
            guessedName = candidates.joinToString(" ") { it.text.trim() }.trim()
        }
        if (guessedName.isBlank()) {
            guessedName = sortedLines.firstOrNull {
                val top = it.boundingBox?.top ?: 0
                top in (bitmap.height * 0.45).toInt()..(bitmap.height * 0.72).toInt() && it.text.length > 6 && !it.text.contains("₽")
            }?.text?.trim() ?: "Продукт со скриншота"
        }

        val anchor100 = sortedLines.firstOrNull {
            it.text.contains("100") && (it.text.contains("г", true) || it.text.contains("r", true) || it.text.contains("g", true))
        }
        var kcal = 0f; var protein = 0f; var fat = 0f; var carbs = 0f
        if (anchor100?.boundingBox != null) {
            val aBox = anchor100.boundingBox!!
            val nearbyElements = allLines.flatMap { it.elements }.filter { el ->
                val b = el.boundingBox ?: return@filter false
                b.top in (aBox.top - 40)..(aBox.bottom + (bitmap.height * 0.12).toInt())
            }
            val nums = nearbyElements.mapNotNull { el ->
                val v = el.text.replace(",", ".").replace(Regex("[^0-9.]"), "").toFloatOrNull()
                if (v != null && el.text != "100") (el.boundingBox?.left ?: 0) to v else null
            }.sortedBy { it.first }.map { it.second }

            if (nums.size >= 4) {
                kcal = nums[0]; protein = nums[1]; fat = nums[2]; carbs = nums[3]
            }
        }
        val weight = extractWeightFromName(guessedName) ?: extractNumberRegex(visionText?.text ?: "", "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")
        val croppedPhoto = autoCropProductPhoto(bitmap)

        ParsedProductData(
            name = guessedName,
            kcal = kcal,
            protein = protein,
            fat = fat,
            carbs = carbs,
            weightGrams = weight,
            photoPath = croppedPhoto,
            extraNutrients = getMicronutrientsHint(guessedName)
        )
    }

    private fun autoCropProductPhoto(bitmap: Bitmap): String {
        val topY = (bitmap.height * 0.12).toInt()
        val bottomY = (bitmap.height * 0.50).toInt()
        var minX = bitmap.width
        var maxX = 0
        var minY = bottomY
        var maxY = topY

        for (y in topY until bottomY step 4) {
            for (x in (bitmap.width * 0.08).toInt() until (bitmap.width * 0.92).toInt() step 4) {
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 0xff
                val g = (p shr 8) and 0xff
                val b = p and 0xff
                if (r < 245 || g < 245 || b < 245) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX > minX + 50 && maxY > minY + 50) {
            val pad = 20
            val l = (minX - pad).coerceAtLeast(0)
            val t = (minY - pad).coerceAtLeast(0)
            val r = (maxX + pad).coerceAtMost(bitmap.width)
            val b = (maxY + pad).coerceAtMost(bitmap.height)
            saveBitmapToInternalStorage(Bitmap.createBitmap(bitmap, l, t, r - l, b - t))
        } else {
            val h = bottomY - topY
            saveBitmapToInternalStorage(Bitmap.createBitmap(bitmap, 0, topY, bitmap.width, h))
        }
    }
    suspend fun parseBarcodePhoto(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.IO) {
        val savedPhoto = saveBitmapToInternalStorage(bitmap)
        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodes = try { BarcodeScanning.getClient().process(image).await() } catch (e: Exception) { emptyList() }
        val code = barcodes.firstOrNull()?.rawValue

        if (code.isNullOrBlank()) {
            return@withContext parseStoreScreenshot(bitmap).copy(photoPath = savedPhoto)
        }

        try {
            val offUrl = "https://" + "world.openfoodfacts.org/api/v0/product/$code.json"
            val conn = (URL(offUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 8000
                setRequestProperty("User-Agent", "FoodTrackerApp/1.0")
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
                    val salt = nutr?.optDouble("salt_100g", -1.0)?.toFloat() ?: -1f
                    val weight = prod.optString("product_quantity").toFloatOrNull()
                    val extra = (if (salt >= 0f) "Соль: %.2f г/100г\n".format(salt) else "") + getMicronutrientsHint(pName)
                    return@withContext ParsedProductData("$pName ($code)", kcal, prot, fat, carbs, weight, savedPhoto, extra)
                }
            }
        } catch (_: Exception) {}

        ParsedProductData("Товар (штрихкод $code)", 0f, 0f, 0f, 0f, null, savedPhoto)
    }

    fun getMicronutrientsHint(name: String): String {
        val l = name.lowercase()
        return when {
            listOf("молок", "творог", "сыр", "кефир", "йогурт", "сметан").any { l.contains(it) } ->
                "Кальций (Ca): 120–800 мг, Фосфор: 100–500 мг, Витамины: B2, B12, A, D. Соль: ~0.1г (в сырах ~1.8г)."
            listOf("куриц", "индейк", "говядин", "свинин", "мяс", "филе", "грудк").any { l.contains(it) } ->
                "Железо (Fe): 1.2–2.6 мг, Цинк: 2–4 мг, Витамины: B3, B6, B12. Соль (натуральная): ~0.15г."
            listOf("рыб", "лосос", "семг", "форел", "тунец", "треск", "скумбр", "сельд").any { l.contains(it) } ->
                "Омега-3, Йод, Селен, Витамины: D, B12, B6. Соль: ~0.2г (в соленой 3–5г)."
            listOf("греч", "овсян", "рис", "макарон", "хлеб", "круп", "хлоп").any { l.contains(it) } ->
                "Магний: 50–200 мг, Железо: 2–6 мг, Витамины: B1, B2, B6, E, Клетчатка: 3–10г."
            else -> "Уточните содержание соли и витаминов на этикетке при необходимости."
        }
    }

    fun saveBitmapToInternalStorage(bitmap: Bitmap): String {
        val file = File(context.filesDir, "prod_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return file.absolutePath
    }

    private fun extractWeightFromName(text: String): Float? = extractNumberRegex(text, "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")

    private fun extractNumberRegex(text: String, regex: String): Float? {
        val m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
        return if (m.find()) m.group(1)?.replace(",", ".")?.toFloatOrNull() else null
    }
}
