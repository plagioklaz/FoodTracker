package com.example.foodtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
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

    private fun ensureTessData(): String {
        val dir = File(context.filesDir, "tesseract")
        val tessSub = File(dir, "tessdata")
        if (!tessSub.exists()) tessSub.mkdirs()
        val trainedFile = File(tessSub, "rus.traineddata")
        if (!trainedFile.exists() || trainedFile.length() < 100000) {
            context.assets.open("tessdata/rus.traineddata").use { input ->
                FileOutputStream(trainedFile).use { output -> input.copyTo(output) }
            }
        }
        return dir.absolutePath
    }

    suspend fun parseSharedUrl(sharedText: String): ParsedProductData = withContext(Dispatchers.IO) {
        val urlMatcher = Pattern.compile("(https?://\\S+)").matcher(sharedText)
        val urlStr = if (urlMatcher.find()) urlMatcher.group(1) else null
        val fallbackTitle = sharedText.replace(Regex("https?://\\S+"), "").trim().ifBlank { "Товар по ссылке" }

        if (urlStr == null) {
            return@withContext ParsedProductData(fallbackTitle, 0f, 0f, 0f, 0f, null, null, guessNutrientsByProductName(fallbackTitle))
        }
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000; readTimeout = 10000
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

            val parsedNutrients = parseNutrientsFromText(plainText).ifEmpty {
                guessNutrientsByProductName(name, plainText)
            }
            ParsedProductData(name, kcal, protein, fat, carbs, weight, savedPhoto, parsedNutrients)
        } catch (e: Exception) {
            ParsedProductData(fallbackTitle, 0f, 0f, 0f, 0f, extractWeightFromName(fallbackTitle), null, guessNutrientsByProductName(fallbackTitle))
        }
    }
    suspend fun parseStoreScreenshot(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.Default) {
        val dataPath = ensureTessData()
        val tess = TessBaseAPI()
        val fullText = try {
            if (tess.init(dataPath, "rus")) {
                tess.setImage(bitmap)
                tess.utF8Text ?: ""
            } else ""
        } catch (_: Exception) {
            ""
        } finally {
            tess.recycle()
        }

        val lines = fullText.lines().map { it.trim() }.filter { it.length > 2 }

        // Ищем строку с ценой (₽) и берем название товара над/под ней
        val priceIdx = lines.indexOfFirst { it.contains("₽") || it.contains("руб", ignoreCase = true) }
        var guessedName = ""
        if (priceIdx != -1) {
            val start = (priceIdx - 3).coerceAtLeast(0)
            val end = (priceIdx + 3).coerceAtMost(lines.size - 1)
            val candidates = (start..end).map { lines[it] }.filter { line ->
                !line.contains("₽") &&
                !line.contains("%") &&
                !line.contains("отзыв", true) &&
                !line.contains("оценок", true) &&
                !line.contains("На 100", true) &&
                line.count { it.isLetter() } >= 5
            }
            guessedName = candidates.maxByOrNull { it.length } ?: ""
        }
        if (guessedName.isBlank()) {
            guessedName = lines.firstOrNull { line ->
                line.count { it.isLetter() } >= 6 &&
                !line.contains("₽") &&
                !line.contains("На 100", true) &&
                !line.contains("Ккал", true)
            } ?: "Продукт со скриншота"
        }

        // Извлекаем 4 числа КБЖУ рядом с "На 100 г" (исключая саму цифру 100)
        var kcal = 0f; var protein = 0f; var fat = 0f; var carbs = 0f
        val idx100 = lines.indexOfFirst { it.contains("100", true) && (it.contains("г", true) || it.contains("На", true)) }
        if (idx100 != -1) {
            val from = (idx100 - 2).coerceAtLeast(0)
            val to = (idx100 + 4).coerceAtMost(lines.size - 1)
            val chunk = (from..to).joinToString(" ") { lines[it] }
                .replace(Regex("На\\s*100\\s*г", RegexOption.IGNORE_CASE), " ")

            val numMatcher = Pattern.compile("\\b(\\d+[.,]?\\d*)\\b").matcher(chunk)
            val nums = mutableListOf<Float>()
            while (numMatcher.find()) {
                val v = numMatcher.group(1)?.replace(",", ".")?.toFloatOrNull()
                if (v != null && v != 100f) nums.add(v)
            }
            if (nums.size >= 4) {
                kcal = nums[0]; protein = nums[1]; fat = nums[2]; carbs = nums[3]
            }
        }

        val weight = extractWeightFromName(guessedName) ?: extractNumberRegex(fullText, "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")
        val croppedPhoto = autoCropProductPhoto(bitmap)
        val autoNutrients = guessNutrientsByProductName(guessedName, fullText)

        ParsedProductData(guessedName, kcal, protein, fat, carbs, weight, croppedPhoto, autoNutrients)
    }
    suspend fun lookupBarcode(code: String): ParsedProductData = withContext(Dispatchers.IO) {
        // 1. Поиск в открытой базе Open Food Facts (мировая + РФ база)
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
                    val imgUrl = prod.optString("image_front_url").ifBlank { prod.optString("image_url", "") }
                    val photoPath = if (imgUrl.isNotBlank()) downloadImageToStorage(imgUrl) else null

                    val items = mutableListOf<NutrientItem>()
                    nutr?.optDouble("salt_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Соль", it, "г")) }
                    nutr?.optDouble("calcium_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Кальций", it * 1000f, "мг")) }
                    nutr?.optDouble("iron_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Железо", it * 1000f, "мг")) }
                    nutr?.optDouble("vitamin-c_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Витамин C", it * 1000f, "мг")) }

                    val finalNutrients = items.ifEmpty { guessNutrientsByProductName(pName) }
                    return@withContext ParsedProductData("$pName ($code)", kcal, prot, fat, carbs, weight, photoPath, finalNutrients)
                }
            }
        } catch (_: Exception) {}

        // 2. Резервный поиск названия товара в открытой базе UPCitemdb
        try {
            val upcUrl = "https://" + "upcitemdb.com"
            val conn = (URL(upcUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 6000; readTimeout = 6000 }
            if (conn.responseCode == 200) {
                val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val arr = root.optJSONArray("items")
                if (arr != null && arr.length() > 0) {
                    val title = arr.getJSONObject(0).optString("title", "").trim()
                    if (title.isNotBlank()) {
                        return@withContext ParsedProductData("$title ($code)", 0f, 0f, 0f, 0f, extractWeightFromName(title), null, guessNutrientsByProductName(title))
                    }
                }
            }
        } catch (_: Exception) {}

        ParsedProductData("Товар (штрихкод $code)", 0f, 0f, 0f, 0f, null, null, emptyList())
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
            Triple("Витамин B12", "Витамин\\s*B12[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|мг)?", "мкг")
        )
        for ((title, regex, defaultUnit) in patterns) {
            val m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
            if (m.find()) {
                val valFloat = m.group(1)?.replace(",", ".")?.toFloatOrNull()
                if (valFloat != null && valFloat > 0f) {
                    list.add(NutrientItem(title, valFloat, m.group(2)?.takeIf { it.isNotBlank() } ?: defaultUnit))
                }
            }
        }
        return list
    }

    fun guessNutrientsByProductName(name: String, extraText: String = ""): List<NutrientItem> {
        val l = (name + " " + extraText).lowercase()
        val result = mutableListOf<NutrientItem>()
        when {
            l.contains("творог") -> result.addAll(listOf(NutrientItem("Кальций", 150f, "мг"), NutrientItem("Фосфор", 215f, "мг"), NutrientItem("Витамин B2", 0.27f, "мг"), NutrientItem("Соль", 0.1f, "г")))
            l.contains("сыр") -> result.addAll(listOf(NutrientItem("Кальций", 750f, "мг"), NutrientItem("Фосфор", 500f, "мг"), NutrientItem("Витамин A", 260f, "мкг"), NutrientItem("Соль", 1.8f, "г")))
            listOf("молок", "кефир", "йогурт", "ряженк", "сметан").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Кальций", 120f, "мг"), NutrientItem("Фосфор", 95f, "мг"), NutrientItem("Витамин B2", 0.15f, "мг"), NutrientItem("Соль", 0.1f, "г")))
            listOf("куриц", "индейк", "грудк", "филе").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Железо", 1.3f, "мг"), NutrientItem("Витамин B3", 8.5f, "мг"), NutrientItem("Витамин B6", 0.5f, "мг"), NutrientItem("Соль", 0.18f, "г")))
            listOf("говядин", "свинин", "мяс", "фарш").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Железо", 2.4f, "мг"), NutrientItem("Цинк", 4.0f, "мг"), NutrientItem("Витамин B12", 2.2f, "мкг"), NutrientItem("Соль", 0.16f, "г")))
            listOf("рыб", "лосос", "семг", "форел", "тунец", "треск", "скумбр", "сельд").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Витамин D", 10f, "мкг"), NutrientItem("Витамин B12", 3.5f, "мкг"), NutrientItem("Фосфор", 240f, "мг"), NutrientItem("Соль", if (l.contains("сол")) 3.5f else 0.2f, "г")))
            listOf("яйц", "яич").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Витамин D", 2.2f, "мкг"), NutrientItem("Витамин B12", 1.1f, "мкг"), NutrientItem("Железо", 1.8f, "мг"), NutrientItem("Соль", 0.35f, "г")))
            listOf("греч", "овсян", "рис", "макарон", "круп", "хлоп").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Магний", 120f, "мг"), NutrientItem("Железо", 3.5f, "мг"), NutrientItem("Витамин B1", 0.3f, "мг")))
            listOf("хлеб", "батон", "булоч").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Соль", 1.1f, "г"), NutrientItem("Магний", 45f, "мг"), NutrientItem("Железо", 2.0f, "мг")))
            listOf("яблок", "банан", "апельсин", "огур", "помидор", "томат", "морков", "капуст", "салат").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Витамин C", 15f, "мг"), NutrientItem("Калий", 220f, "мг"), NutrientItem("Магний", 18f, "мг")))
            listOf("орех", "миндал", "фундук", "грецк", "семеч", "арахис").any { l.contains(it) } -> result.addAll(listOf(NutrientItem("Витамин E", 15f, "мг"), NutrientItem("Магний", 210f, "мг"), NutrientItem("Железо", 3.2f, "мг")))
        }
        return result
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

    private fun extractWeightFromName(text: String): Float? = extractNumberRegex(text, "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")
    private fun extractNumberRegex(text: String, regex: String): Float? {
        val m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE).matcher(text)
        return if (m.find()) m.group(1)?.replace(",", ".")?.toFloatOrNull() else null
    }
}
