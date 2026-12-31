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
import kotlin.math.roundToInt

data class ParsedProductData(
    val name: String,
    val kcal: Float,
    val protein: Float,
    val fat: Float,
    val carbs: Float,
    val fiber: Float = 0f,
    val weightGrams: Float? = null,
    val photoPath: String? = null,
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
            return@withContext ParsedProductData(
                name = fallbackTitle,
                kcal = 0f, protein = 0f, fat = 0f, carbs = 0f,
                fiber = calculateRecipeFiber(fallbackTitle),
                nutrients = calculateRecipeNutrients(fallbackTitle)
            )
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

            val compMatcher = Pattern.compile("Состав\\s*:?\\s*([А-Яа-яЁё0-9,.;:\\s()%-]{8,450})").matcher(plainText)
            val compositionText = if (compMatcher.find()) compMatcher.group(1) ?: "" else ""

            val fiber = extractNumberRegex(plainText, "(?:Пищевые волокна|Клетчатка)\\s*(\\d+[.,]?\\d*)")
                ?: calculateRecipeFiber(name, compositionText)
            val parsedNutrients = parseNutrientsFromText(plainText).ifEmpty {
                calculateRecipeNutrients(name, compositionText)
            }
            ParsedProductData(
                name = name, kcal = kcal, protein = protein, fat = fat, carbs = carbs,
                fiber = fiber, weightGrams = weight, photoPath = savedPhoto, nutrients = parsedNutrients
            )
        } catch (e: Exception) {
            ParsedProductData(
                name = fallbackTitle, kcal = 0f, protein = 0f, fat = 0f, carbs = 0f,
                fiber = calculateRecipeFiber(fallbackTitle),
                weightGrams = extractWeightFromName(fallbackTitle),
                nutrients = calculateRecipeNutrients(fallbackTitle)
            )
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
        } catch (_: Exception) { "" } finally { tess.recycle() }

        val lines = fullText.lines().map { it.trim() }.filter { it.length > 2 }
        val priceIdx = lines.indexOfFirst { it.contains("₽") || it.contains("руб", ignoreCase = true) }
        var guessedName = ""
        if (priceIdx != -1) {
            val start = (priceIdx - 3).coerceAtLeast(0)
            val end = (priceIdx + 3).coerceAtMost(lines.size - 1)
            val candidates = (start..end).map { lines[it] }.filter { line ->
                !line.contains("₽") && !line.contains("%") && !line.contains("отзыв", true) &&
                !line.contains("оценок", true) && !line.contains("На 100", true) && line.count { it.isLetter() } >= 5
            }
            guessedName = candidates.maxByOrNull { it.length } ?: ""
        }
        if (guessedName.isBlank()) {
            guessedName = lines.firstOrNull { line ->
                line.count { it.isLetter() } >= 6 && !line.contains("₽") && !line.contains("На 100", true) && !line.contains("Ккал", true)
            } ?: "Продукт со скриншота"
        }

        var kcal = 0f; var protein = 0f; var fat = 0f; var carbs = 0f
        val idx100 = lines.indexOfFirst { it.contains("100", true) && (it.contains("г", true) || it.contains("На", true)) }
        if (idx100 != -1) {
            val from = (idx100 - 2).coerceAtLeast(0)
            val to = (idx100 + 4).coerceAtMost(lines.size - 1)
            val chunk = (from..to).joinToString(" ") { lines[it] }.replace(Regex("На\\s*100\\s*г", RegexOption.IGNORE_CASE), " ")
            val numMatcher = Pattern.compile("\\b(\\d+[.,]?\\d*)\\b").matcher(chunk)
            val nums = mutableListOf<Float>()
            while (numMatcher.find()) {
                val v = numMatcher.group(1)?.replace(",", ".")?.toFloatOrNull()
                if (v != null && v != 100f) nums.add(v)
            }
            if (nums.size >= 4) { kcal = nums[0]; protein = nums[1]; fat = nums[2]; carbs = nums[3] }
        }

        val weight = extractWeightFromName(guessedName) ?: extractNumberRegex(fullText, "(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")
        val croppedPhoto = autoCropProductPhoto(bitmap)
        ParsedProductData(
            name = guessedName, kcal = kcal, protein = protein, fat = fat, carbs = carbs,
            fiber = calculateRecipeFiber(guessedName),
            weightGrams = weight, photoPath = croppedPhoto,
            nutrients = calculateRecipeNutrients(guessedName)
        )
    }

    // Распознавание сплошного текста Состава, КБЖУ и названия с обрезанного фото этикетки (Tesseract OCR)
    suspend fun parsePackageLabelPhoto(bitmap: Bitmap): ParsedProductData = withContext(Dispatchers.Default) {
        val dataPath = ensureTessData()
        val tess = TessBaseAPI()
        val fullText = try {
            if (tess.init(dataPath, "rus")) {
                tess.setImage(bitmap)
                tess.utF8Text ?: ""
            } else ""
        } catch (_: Exception) { "" } finally { tess.recycle() }

        val lines = fullText.lines().map { it.trim() }.filter { it.length > 2 }

        // Пытаемся найти название продукта на этикетке (строка с кавычками или крупный заголовок перед Пищевой ценностью)
        val foodKeywords = listOf("филе", "грудк", "мясо", "фарш", "творог", "сыр", "молок", "кефир", "хлеб", "батон", "печенье", "крупа", "макарон", "рыб", "колбас", "сосиск", "йогурт", "масло")
        val stopWords = listOf("адрес", "производств", "изготовител", "условия", "хранен", "пищевая", "энергетическая", "состав", "годен", "дата", "масса", "россия", "республика", "шоссе", "улица")
        val guessedTitle = lines.firstOrNull { line ->
            val l = line.lowercase()
            stopWords.none { matchesIngredientKey(l, it) } &&
            (line.contains("«") || line.contains("\"") || foodKeywords.any { matchesIngredientKey(l, it) }) &&
            line.count { it.isLetter() } >= 5
        } ?: ""

        // Склеиваем переносы строк и убираем длинные цифровые коды (штрихкоды, ТУ, ГОСТ), чтобы не путать их с КБЖУ
        val cleanText = fullText
            .replace(Regex("-\\s*\\n\\s*"), "")
            .replace("\n", " ")
            .replace(Regex("\\b\\d{5,}\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val kcal = extractNumberRegex(cleanText, "(?:энергетическая ценность|калорийность|ккал)[\\s:.,—–-]*(\\d+[.,]?\\d*)")
            ?: extractNumberRegex(cleanText, "(\\d+[.,]?\\d*)\\s*(?:ккал|kcal)") ?: 0f
        val protein = extractNumberRegex(cleanText, "бел[о]?к[иаов]*[\\s:.,—–-]*(\\d+[.,]?\\d*)\\s*(?:г|гр|g)?") ?: 0f
        val fat = extractNumberRegex(cleanText, "жир[ыаов]*[\\s:.,—–-]*(\\d+[.,]?\\d*)\\s*(?:г|гр|g)?") ?: 0f
        val carbs = extractNumberRegex(cleanText, "углевод[ыаов]*[\\s:.,—–-]*(\\d+[.,]?\\d*)\\s*(?:г|гр|g)?") ?: 0f

        // Вес: поддерживаем и граммы ("200 г"), и килограммы ("0,891 кг" -> 891 г)
        val weightKg = extractNumberRegex(cleanText, "(?:масса нетто|масса|вес)[\\s:.,—–-]*(\\d+[.,]\\d+)\\s*кг\\b")
        val weightGrams = if (weightKg != null && weightKg > 0f) {
            (weightKg * 1000f).roundToInt().toFloat()
        } else {
            extractNumberRegex(cleanText, "(?:масса нетто|масса|вес|объем|объём)[\\s:.,—–-]*(\\d+[.,]?\\d*)\\s*(?:г|гр|мл)\\b")
        }

        val compMatcher = Pattern.compile(
            "состав[\\s:.,—–-]+(.+?)(?=(?:пищевая ценность|энергетическая ценность|условия хранения|срок годности|изготовитель|дата|$))",
            Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        ).matcher(cleanText)
        val compositionText = if (compMatcher.find()) compMatcher.group(1)?.take(500)?.trim() ?: "" else ""

        val fiber = extractNumberRegex(cleanText, "(?:пищевые волокна|клетчатка)[\\s:.,—–-]*(\\d+[.,]?\\d*)\\s*(?:г|гр|g)?")
            ?: calculateRecipeFiber(guessedTitle, compositionText)

        val parsedNutrients = parseNutrientsFromText(cleanText).ifEmpty {
            calculateRecipeNutrients(guessedTitle, compositionText)
        }

        ParsedProductData(
            name = guessedTitle,
            kcal = kcal,
            protein = protein,
            fat = fat,
            carbs = carbs,
            fiber = fiber,
            weightGrams = weightGrams,
            photoPath = null,
            nutrients = parsedNutrients
        )
    }

    suspend fun lookupBarcode(code: String): ParsedProductData = withContext(Dispatchers.IO) {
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
                    val ingred = prod.optString("ingredients_text_ru").ifBlank { prod.optString("ingredients_text", "") }
                    val fiber = nutr?.optDouble("fiber_100g", -1.0)?.toFloat()?.takeIf { it >= 0f }
                        ?: calculateRecipeFiber(pName, ingred)

                    val items = mutableListOf<NutrientItem>()
                    nutr?.optDouble("salt_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("NaCl", it, "г")) }
                    nutr?.optDouble("calcium_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Ca", it * 1000f, "мг")) }
                    nutr?.optDouble("iron_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("Fe", it * 1000f, "мг")) }
                    nutr?.optDouble("vitamin-c_100g", -1.0)?.toFloat()?.takeIf { it > 0f }?.let { items.add(NutrientItem("C", it * 1000f, "мг")) }

                    val finalNutrients = items.ifEmpty { calculateRecipeNutrients(pName, ingred) }
                    return@withContext ParsedProductData(
                        name = "$pName ($code)", kcal = kcal, protein = prot, fat = fat, carbs = carbs,
                        fiber = fiber, weightGrams = weight, photoPath = photoPath, nutrients = finalNutrients
                    )
                }
            }
        } catch (_: Exception) {}
        ParsedProductData(name = "Товар (штрихкод $code)", kcal = 0f, protein = 0f, fat = 0f, carbs = 0f)
    }
    private data class RawProfile(
        val fiber: Float = 0f, val salt: Float = 0f, val ca: Float = 0f, val fe: Float = 0f, val mg: Float = 0f,
        val k: Float = 0f, val p: Float = 0f, val zn: Float = 0f, val vitC: Float = 0f, val vitA: Float = 0f, val vitD: Float = 0f,
        val vitB1: Float = 0f, val vitB2: Float = 0f, val vitB3: Float = 0f, val vitB6: Float = 0f, val vitB9: Float = 0f, val vitB12: Float = 0f, val vitE: Float = 0f,
        val iodine: Float = 0f, val omega3: Float = 0f, val omega6: Float = 0f, val omega9: Float = 0f
    )

    private val rawIngredientsDb: List<Pair<List<String>, RawProfile>> = listOf(
        listOf("йодирован") to RawProfile(salt = 98f, iodine = 4000f),
        listOf("соль", "поваренн") to RawProfile(salt = 98f),
        listOf("мука овсян", "овсян", "геркулес") to RawProfile(vitB3 = 1.1f, vitB9 = 32f, fiber = 10.0f, salt = 0.01f, ca = 52f, fe = 3.6f, mg = 129f, k = 362f, p = 361f, vitB1 = 0.49f, vitB2 = 0.11f, vitE = 1.5f),
        listOf("цельнозерн", "отруб", "зернов") to RawProfile(fiber = 12.5f, salt = 0.01f, ca = 38f, fe = 3.6f, mg = 115f, k = 360f, p = 320f, vitB1 = 0.45f, vitB2 = 0.15f, vitB6 = 0.34f, vitE = 1.2f),
        listOf("мука пшенич", "мука в/с", "мука высшего", "макарон", "спагетти", "лапша") to RawProfile(vitB3 = 1.7f, vitB9 = 20f, fiber = 3.5f, salt = 0.01f, ca = 18f, fe = 1.2f, mg = 16f, k = 122f, p = 86f, vitB1 = 0.17f, vitB2 = 0.04f, vitE = 0.5f),
        listOf("мука ржан", "ржан") to RawProfile(fiber = 8.0f, salt = 0.01f, ca = 34f, fe = 2.7f, mg = 60f, k = 270f, p = 180f, vitB1 = 0.25f, vitB2 = 0.10f, vitB6 = 0.26f),
        listOf("греч") to RawProfile(vitB3 = 4.2f, vitB9 = 32f, fiber = 11.3f, salt = 0.01f, ca = 20f, fe = 6.7f, mg = 200f, k = 380f, p = 298f, vitB1 = 0.43f, vitB2 = 0.20f, vitB6 = 0.4f),
        listOf("пшен") to RawProfile(vitB3 = 4.7f, vitB9 = 40f, fiber = 3.6f, salt = 0.01f, ca = 27f, fe = 2.7f, mg = 83f, k = 211f, p = 233f, vitB1 = 0.42f, vitB2 = 0.04f, vitB6 = 0.52f),
        listOf("рис") to RawProfile(fiber = 1.4f, salt = 0.01f, ca = 10f, fe = 1.0f, mg = 35f, k = 100f, p = 115f, vitB1 = 0.08f),
        listOf("перлов", "ячмен", "ячнев") to RawProfile(fiber = 8.1f, salt = 0.01f, ca = 38f, fe = 1.8f, mg = 40f, k = 172f, p = 323f, vitB1 = 0.12f, vitB2 = 0.06f),
        listOf("булгур", "кус-кус", "кускус", "манк", "манн") to RawProfile(fiber = 4.5f, salt = 0.01f, ca = 25f, fe = 1.8f, mg = 45f, k = 210f, p = 150f, vitB1 = 0.20f, vitB2 = 0.05f),
        listOf("горошек консерв", "зеленый горошек", "горошек зелен", "горошек в банке") to RawProfile(salt = 0.75f, ca = 20f, fe = 1.1f, mg = 22f, k = 150f, p = 68f, zn = 0.7f, vitC = 9.5f, vitA = 38f, vitB1 = 0.12f, vitB2 = 0.07f, vitB3 = 0.9f, vitB6 = 0.06f, vitB9 = 44f),
        listOf("кукуруза консерв", "кукуруза сладкая", "кукуруза в банке", "кукуруз") to RawProfile(salt = 0.65f, ca = 4f, fe = 0.5f, mg = 20f, k = 195f, p = 69f, zn = 0.45f, vitC = 4.0f, vitA = 12f, vitB1 = 0.04f, vitB2 = 0.06f, vitB3 = 1.2f, vitB6 = 0.09f, vitB9 = 38f),
        listOf("картофель варен", "картошка варен", "отварной картоф", "картофель отварн") to RawProfile(salt = 0.40f, ca = 8f, fe = 0.31f, mg = 20f, k = 328f, p = 40f, zn = 0.27f, vitC = 7.4f, vitB1 = 0.07f, vitB2 = 0.02f, vitB3 = 1.3f, vitB6 = 0.27f, vitB9 = 9f),
        listOf("морковь варен", "морковка варен", "отварная морков", "морковь отварн") to RawProfile(salt = 0.35f, ca = 30f, fe = 0.34f, mg = 10f, k = 235f, p = 30f, zn = 0.20f, vitC = 3.6f, vitA = 852f, vitB1 = 0.04f, vitB2 = 0.04f, vitB3 = 0.6f, vitB6 = 0.15f, vitB9 = 14f),
        listOf("свекла варен", "свёкла варен", "отварная свекл", "свекла отварн") to RawProfile(salt = 0.35f, ca = 16f, fe = 0.79f, mg = 23f, k = 305f, p = 38f, zn = 0.35f, vitC = 3.6f, vitB1 = 0.03f, vitB2 = 0.04f, vitB3 = 0.3f, vitB6 = 0.07f, vitB9 = 80f),
        listOf("яйцо варен", "яйца варен", "вкрутую", "всмятку") to RawProfile(salt = 0.31f, ca = 50f, fe = 1.19f, mg = 10f, k = 126f, p = 172f, zn = 1.05f, vitA = 149f, vitD = 2.2f, vitE = 1.03f, vitB1 = 0.07f, vitB2 = 0.51f, vitB3 = 0.1f, vitB6 = 0.12f, vitB9 = 44f, vitB12 = 1.11f),
        listOf("куриная грудка варен", "грудка варен", "курица варен", "отварная куриц", "филе варен") to RawProfile(salt = 0.45f, ca = 15f, fe = 1.04f, mg = 29f, k = 256f, p = 228f, zn = 1.0f, vitB1 = 0.06f, vitB2 = 0.11f, vitB3 = 11.5f, vitB6 = 0.52f, vitB9 = 4f, vitB12 = 0.34f),
        listOf("горох", "чечевиц", "фасол", "нут") to RawProfile(vitB3 = 2.6f, vitB9 = 181f, fiber = 11.5f, salt = 0.02f, ca = 85f, fe = 6.5f, mg = 105f, k = 870f, p = 330f, vitB1 = 0.70f, vitB2 = 0.18f, vitB6 = 0.45f),
        listOf("мандарин", "апельсин", "грейпфрут", "помело", "лимон", "лайм") to RawProfile(fiber = 1.9f, salt = 0.01f, ca = 35f, fe = 0.2f, mg = 12f, k = 166f, p = 20f, vitC = 38f, vitB1 = 0.06f, vitB6 = 0.06f),
        listOf("яблок") to RawProfile(fiber = 2.4f, salt = 0.01f, ca = 16f, fe = 2.2f, mg = 9f, k = 278f, p = 11f, vitC = 10f),
        listOf("банан") to RawProfile(fiber = 2.6f, salt = 0.01f, ca = 8f, fe = 0.6f, mg = 42f, k = 348f, p = 28f, vitC = 10f, vitB6 = 0.38f),
        listOf("груш") to RawProfile(fiber = 3.1f, salt = 0.01f, ca = 19f, fe = 2.3f, mg = 12f, k = 155f, p = 16f, vitC = 5f),
        listOf("виноград") to RawProfile(fiber = 1.6f, salt = 0.01f, ca = 30f, fe = 0.6f, mg = 17f, k = 255f, p = 22f, vitC = 6f, vitB6 = 0.09f),
        listOf("киви") to RawProfile(fiber = 3.0f, salt = 0.01f, ca = 40f, fe = 0.8f, mg = 25f, k = 300f, p = 34f, vitC = 92f, vitE = 1.5f),
        listOf("клубник", "малин", "черник", "смородин", "вишн", "черешн", "клюкв", "брусник", "ягод") to RawProfile(fiber = 3.5f, salt = 0.01f, ca = 30f, fe = 1.0f, mg = 18f, k = 170f, p = 25f, vitC = 45f),
        listOf("изюм") to RawProfile(fiber = 3.7f, salt = 0.03f, ca = 62f, fe = 2.6f, mg = 42f, k = 749f, p = 101f, vitB1 = 0.11f, vitB2 = 0.12f, vitB6 = 0.17f),
        listOf("кураг", "урюк", "абрикос") to RawProfile(fiber = 7.3f, salt = 0.02f, ca = 55f, fe = 3.2f, mg = 48f, k = 1160f, p = 108f, vitC = 4f, vitE = 4.3f),
        listOf("чернослив", "слив") to RawProfile(fiber = 7.1f, salt = 0.01f, ca = 43f, fe = 1.5f, mg = 41f, k = 732f, p = 69f, vitB6 = 0.20f, vitE = 0.8f),
        listOf("финик", "инжир") to RawProfile(fiber = 7.5f, salt = 0.01f, ca = 64f, fe = 1.5f, mg = 54f, k = 696f, p = 62f, vitB6 = 0.25f),
        listOf("оливк", "маслин") to RawProfile(fiber = 3.2f, salt = 2.1f, ca = 88f, fe = 3.3f, mg = 4f, k = 8f, p = 3f, vitE = 1.65f, omega9 = 11.0f),
        listOf("картоф") to RawProfile(fiber = 1.8f, salt = 0.02f, ca = 10f, fe = 0.9f, mg = 23f, k = 568f, p = 58f, vitC = 14f, vitB6 = 0.3f),
        listOf("брокколи") to RawProfile(fiber = 2.6f, salt = 0.08f, ca = 47f, fe = 0.7f, mg = 21f, k = 316f, p = 66f, vitC = 89f, vitB1 = 0.07f, vitB2 = 0.12f, vitB6 = 0.18f, vitE = 0.8f),
        listOf("цветн") to RawProfile(fiber = 2.1f, salt = 0.07f, ca = 22f, fe = 0.4f, mg = 15f, k = 299f, p = 44f, vitC = 48f, vitB6 = 0.18f),
        listOf("пекинск") to RawProfile(fiber = 1.2f, salt = 0.02f, ca = 77f, fe = 0.3f, mg = 13f, k = 238f, p = 29f, vitC = 27f),
        listOf("морская капуста", "ламинар", "нори", "чука") to RawProfile(fiber = 2.0f, salt = 1.2f, ca = 170f, fe = 2.8f, mg = 170f, k = 970f, iodine = 300f),
        listOf("капуст") to RawProfile(vitB3 = 0.4f, vitB9 = 43f, fiber = 2.0f, salt = 0.03f, ca = 48f, fe = 0.6f, mg = 16f, k = 185f, p = 31f, vitC = 35f),
        listOf("шпинат") to RawProfile(fiber = 2.2f, salt = 0.20f, ca = 99f, fe = 2.7f, mg = 79f, k = 558f, p = 49f, vitC = 28f, vitB2 = 0.19f, vitB6 = 0.20f, vitE = 2.0f),
        listOf("руккол", "укроп", "петруш", "кинз", "зелень") to RawProfile(fiber = 2.1f, salt = 0.07f, ca = 160f, fe = 1.5f, mg = 47f, k = 369f, p = 52f, vitC = 15f, vitB2 = 0.09f),
        listOf("фриллис", "фрилис", "батавия", "латук") to RawProfile(fiber = 1.5f, salt = 0.07f, ca = 36f, fe = 0.9f, mg = 13f, k = 200f, p = 29f, vitC = 9.2f, vitB1 = 0.07f, vitB2 = 0.08f, vitB6 = 0.09f, vitE = 0.22f),
        listOf("айсберг", "салат") to RawProfile(vitB3 = 0.4f, vitB9 = 65f, fiber = 1.2f, salt = 0.03f, ca = 18f, fe = 0.4f, mg = 7f, k = 141f, p = 20f, vitC = 2.8f, vitB1 = 0.04f, vitB2 = 0.03f, vitB6 = 0.04f, vitE = 0.18f),
        listOf("морков") to RawProfile(fiber = 2.8f, salt = 0.08f, ca = 27f, fe = 0.7f, mg = 38f, k = 200f, p = 55f, vitC = 5f),
        listOf("свекл", "свёкл") to RawProfile(fiber = 2.5f, salt = 0.12f, ca = 37f, fe = 1.4f, mg = 22f, k = 288f, p = 43f, vitC = 10f),
        listOf("редька зелен", "зеленая редьк", "маргеланск", "редьк", "дайкон") to RawProfile(vitB3 = 0.4f, vitB9 = 28f, salt = 0.05f, ca = 35f, fe = 1.2f, mg = 22f, k = 350f, p = 26f, vitC = 29f, vitB1 = 0.03f, vitB2 = 0.03f, vitB6 = 0.06f, omega3 = 0.03f),
        listOf("майонез") to RawProfile(salt = 1.5f, ca = 18f, fe = 0.4f, mg = 4f, k = 35f, p = 45f, vitE = 8.0f, vitA = 30f, omega6 = 30.0f),
        listOf("томат", "помидор") to RawProfile(vitB3 = 0.6f, vitB9 = 15f, fiber = 1.4f, salt = 0.01f, ca = 14f, fe = 0.9f, mg = 20f, k = 290f, p = 26f, vitC = 20f),
        listOf("огур") to RawProfile(fiber = 0.8f, salt = 0.01f, ca = 23f, fe = 0.6f, mg = 14f, k = 141f, p = 42f, vitC = 8f),
        listOf("перец", "паприк") to RawProfile(fiber = 1.7f, salt = 0.01f, ca = 12f, fe = 0.6f, mg = 12f, k = 190f, p = 24f, vitC = 120f, vitB6 = 0.25f),
        listOf("лук", "чеснок") to RawProfile(fiber = 1.7f, salt = 0.01f, ca = 31f, fe = 0.8f, mg = 14f, k = 175f, p = 58f, vitC = 10f),
        listOf("кабач", "баклажан", "тыкв") to RawProfile(fiber = 1.5f, salt = 0.01f, ca = 20f, fe = 0.5f, mg = 15f, k = 230f, p = 25f, vitC = 12f),
        listOf("авокадо") to RawProfile(fiber = 6.7f, salt = 0.02f, ca = 12f, fe = 0.6f, mg = 29f, k = 485f, p = 52f, vitC = 10f, vitE = 2.1f, vitB6 = 0.26f, omega9 = 9.8f),
        listOf("лисичк") to RawProfile(fiber = 1.8f, salt = 0.02f, ca = 10f, fe = 1.2f, mg = 14f, k = 450f, p = 115f, vitD = 5.3f, vitB2 = 0.35f),
        listOf("гриб", "шампиньон", "вешенк", "белые") to RawProfile(vitB3 = 3.6f, vitB9 = 25f, fiber = 1.5f, salt = 0.02f, ca = 8f, fe = 1.0f, mg = 12f, k = 350f, p = 110f, vitB2 = 0.40f, vitD = 0.5f),
        listOf("творог") to RawProfile(vitB3 = 0.4f, vitB9 = 35f, salt = 0.10f, ca = 150f, fe = 0.4f, mg = 23f, k = 112f, p = 215f, vitB2 = 0.27f, vitB12 = 1.0f, iodine = 12f),
        listOf("сыр") to RawProfile(salt = 1.8f, ca = 780f, fe = 0.7f, mg = 35f, k = 100f, p = 500f, vitD = 0.6f, vitB2 = 0.35f, vitB12 = 1.5f, iodine = 28f, omega3 = 0.25f),
        listOf("молок", "сливки", "кефир", "йогурт", "ряженк", "сметан") to RawProfile(salt = 0.12f, ca = 120f, fe = 0.1f, mg = 14f, k = 146f, p = 92f, vitB2 = 0.15f, vitB12 = 0.4f, iodine = 16f),
        listOf("яйц", "меланж", "яичн") to RawProfile(vitB3 = 0.2f, vitB9 = 47f, salt = 0.35f, ca = 55f, fe = 2.5f, mg = 12f, k = 140f, p = 192f, vitD = 2.2f, vitB2 = 0.44f, vitB12 = 1.1f, iodine = 24f, omega3 = 0.15f),
        listOf("куриные сердеч", "сердечки курин", "сердце курин", "куриное сердц", "сердца курин", "сердечки цыпл", "сердце цыпл", "сердце индейк", "сердечки индейк") to RawProfile(vitB3 = 6.8f, vitB9 = 72f, salt = 0.21f, ca = 12f, fe = 5.9f, mg = 20f, k = 176f, p = 178f, zn = 3.0f, vitB1 = 0.15f, vitB2 = 0.74f, vitB6 = 0.36f, vitB12 = 7.3f, omega3 = 0.10f),
        listOf("куриная грудк", "грудка курин", "филе грудк", "филе курин", "грудка цыпл", "филе цыпл") to RawProfile(vitB3 = 13.7f, vitB9 = 8f, salt = 0.16f, ca = 11f, fe = 0.8f, mg = 29f, k = 334f, p = 213f, vitB1 = 0.07f, vitB2 = 0.11f, vitB6 = 0.80f, vitB12 = 0.34f, omega3 = 0.04f),
        listOf("индейк", "филе индейк", "грудка индейк") to RawProfile(vitB3 = 11.8f, vitB9 = 9f, salt = 0.17f, ca = 14f, fe = 1.3f, mg = 28f, k = 290f, p = 215f, vitB1 = 0.06f, vitB2 = 0.14f, vitB6 = 0.54f, vitB12 = 0.40f, omega3 = 0.05f),
        listOf("куриц", "цыпл", "бедро курин", "голень курин", "окороч", "крыл") to RawProfile(vitB3 = 8.5f, vitB9 = 10f, salt = 0.19f, ca = 12f, fe = 1.4f, mg = 23f, k = 240f, p = 180f, vitB1 = 0.08f, vitB2 = 0.22f, vitB6 = 0.38f, vitB12 = 0.45f, omega3 = 0.06f),
        listOf("свинин", "свин", "корейк", "карбонад", "шея свин", "вырезка свин", "эскалоп") to RawProfile(vitB3 = 6.2f, vitB9 = 6f, salt = 0.16f, ca = 10f, fe = 1.3f, mg = 26f, k = 370f, p = 220f, vitB1 = 0.85f, vitB2 = 0.25f, vitB6 = 0.46f, vitB12 = 0.70f, omega3 = 0.05f),
        listOf("говядин", "говяж", "телятин", "баранин", "вырезка говяж", "гуляш") to RawProfile(vitB3 = 5.4f, vitB9 = 9f, salt = 0.17f, ca = 12f, fe = 2.8f, mg = 22f, k = 315f, p = 195f, vitB1 = 0.07f, vitB2 = 0.18f, vitB6 = 0.38f, vitB12 = 2.60f, omega3 = 0.06f),
        listOf("фарш", "мяс", "котлет", "пельмен", "колбас", "сосиск", "ветчин", "бекон") to RawProfile(salt = 1.40f, ca = 15f, fe = 1.9f, mg = 21f, k = 270f, p = 185f, vitB1 = 0.25f, vitB2 = 0.18f, vitB6 = 0.32f, vitB12 = 1.30f, omega3 = 0.05f),
        listOf("печень трески") to RawProfile(salt = 0.80f, ca = 12f, fe = 1.9f, mg = 15f, k = 110f, p = 180f, vitD = 100f, vitB12 = 15f, vitE = 8.8f, iodine = 370f, omega3 = 16.5f),
        listOf("печень курин", "печень кур", "печень цыпл", "печенка курин", "печень бройлер", "печень индейк", "печень птиц") to RawProfile(vitB3 = 11.2f, vitB9 = 580f, salt = 0.19f, ca = 8f, fe = 9.0f, mg = 20f, k = 230f, p = 295f, vitC = 18f, vitA = 3300f, vitE = 0.7f, vitB1 = 0.31f, vitB2 = 1.78f, vitB6 = 0.85f, vitB12 = 16.6f, vitD = 0.5f, iodine = 9f, omega3 = 0.18f),
        listOf("свиная печен", "печень свин", "печенка свин") to RawProfile(vitB3 = 15.3f, vitB9 = 212f, salt = 0.28f, ca = 9f, fe = 20.2f, mg = 21f, k = 270f, p = 362f, vitC = 21f, vitA = 12000f, vitE = 0.5f, vitB1 = 0.30f, vitB2 = 2.18f, vitB6 = 0.57f, vitB12 = 26.0f, vitD = 0.8f, iodine = 10f, omega3 = 0.12f),
        listOf("говяжья печен", "печень говяж", "телячья печен", "печень теляч", "печен", "субпродукт") to RawProfile(vitB3 = 13.2f, vitB9 = 240f, salt = 0.25f, ca = 9f, fe = 6.9f, mg = 18f, k = 277f, p = 314f, vitC = 33f, vitA = 8200f, vitE = 1.0f, vitB1 = 0.30f, vitB2 = 2.19f, vitB6 = 0.70f, vitB12 = 60.0f, vitD = 1.2f, iodine = 11f, omega3 = 0.15f),
        listOf("лосос", "семг", "форел", "скумбр", "сельд", "сардин", "горбуш", "кет", "нерк") to RawProfile(salt = 0.20f, ca = 25f, fe = 0.8f, mg = 30f, k = 360f, p = 240f, vitD = 14.5f, vitB6 = 0.55f, vitB12 = 4.2f, iodine = 60f, omega3 = 2.1f),
        listOf("треск", "минтай", "хек", "пикш", "наваг", "камбал", "палтус", "тунец", "рыб") to RawProfile(salt = 0.20f, ca = 25f, fe = 0.7f, mg = 28f, k = 320f, p = 210f, vitD = 2.5f, vitB6 = 0.35f, vitB12 = 2.2f, iodine = 135f, omega3 = 0.45f),
        listOf("креветк", "кальмар", "мидии", "гребешок", "краб", "морепродукт") to RawProfile(salt = 0.40f, ca = 65f, fe = 1.8f, mg = 45f, k = 260f, p = 220f, vitD = 1.2f, vitB12 = 2.5f, iodine = 110f, omega3 = 0.40f),
        listOf("сахар", "патока", "сироп", "глюкоз", "фруктоз") to RawProfile(),
        listOf("мед", "мёд") to RawProfile(salt = 0.01f, ca = 6f, fe = 0.4f, mg = 2f, k = 52f, vitB2 = 0.04f, vitB6 = 0.02f),
        listOf("масло сливоч", "сливочн") to RawProfile(salt = 0.15f, ca = 24f, p = 30f, vitD = 1.3f, vitE = 1.0f, iodine = 10f, omega3 = 0.35f),
        listOf("льнян", "рыжиков", "рапсов") to RawProfile(vitE = 18f, omega3 = 22.0f),
        listOf("оливковое масло") to RawProfile(vitE = 14f, omega3 = 0.76f, omega9 = 71.0f),
        listOf("масло растит", "подсолнеч", "маргарин") to RawProfile(vitE = 42f, omega3 = 0.10f, omega9 = 28.0f),
        listOf("какао", "шоколад") to RawProfile(fiber = 7.0f, salt = 0.05f, ca = 80f, fe = 11.0f, mg = 230f, k = 650f, p = 350f, vitB2 = 0.15f),
        listOf("грецк") to RawProfile(fiber = 6.7f, salt = 0.01f, ca = 98f, fe = 2.9f, mg = 158f, k = 441f, p = 346f, vitE = 2.6f, vitB1 = 0.34f, vitB6 = 0.54f, omega3 = 9.0f),
        listOf("чиа", "семена льна", "льнян") to RawProfile(fiber = 27.0f, salt = 0.02f, ca = 255f, fe = 5.7f, mg = 390f, k = 810f, p = 640f, vitE = 0.5f, vitB1 = 1.6f, omega3 = 22.0f, omega9 = 18.0f),
        listOf("кедров") to RawProfile(fiber = 3.7f, salt = 0.01f, ca = 16f, fe = 5.5f, mg = 250f, k = 597f, p = 575f, vitE = 9.3f, vitB1 = 0.36f, iodine = 6f, omega3 = 0.7f, omega9 = 18.8f),
        listOf("орех", "миндал", "фундук", "арахис", "семеч", "кешью", "фисташ") to RawProfile(vitB3 = 3.6f, vitB9 = 44f, fiber = 8.5f, salt = 0.01f, ca = 110f, fe = 3.5f, mg = 210f, k = 620f, p = 450f, vitE = 15f, vitB1 = 0.45f, iodine = 6f, omega3 = 0.12f, omega9 = 32.0f),
        listOf("вода", "бульон") to RawProfile()
    )

    private fun getClassicRecipeWeights(productName: String): List<Pair<String, Float>>? {
        val l = productName.lowercase()
        return when {
            l.contains("печенье") && l.contains("овсян") ->
                listOf("мука пшенич" to 0.32f, "мука овсян" to 0.26f, "сахар" to 0.22f, "масло растит" to 0.14f, "соль" to 0.006f)
            l.contains("печенье") || l.contains("пряник") || l.contains("вафл") || l.contains("крекер") ->
                listOf("мука пшенич" to 0.55f, "сахар" to 0.22f, "масло растит" to 0.15f, "яйц" to 0.04f, "соль" to 0.006f)
            (l.contains("хлеб") && (l.contains("черн") || l.contains("чёрн") || l.contains("ржан") || l.contains("бородин") || l.contains("дарниц") || l.contains("столичн"))) ->
                listOf("мука ржан" to 0.45f, "мука пшенич" to 0.18f, "вода" to 0.34f, "соль" to 0.012f)
            (l.contains("хлеб") && (l.contains("зерн") || l.contains("отруб") || l.contains("цельноз") || l.contains("мультиз"))) ->
                listOf("цельнозерн" to 0.55f, "мука пшенич" to 0.10f, "вода" to 0.32f, "масло растит" to 0.02f, "соль" to 0.011f)
            l.contains("лаваш") || l.contains("тортиль") || l.contains("пита") ->
                listOf("мука пшенич" to 0.68f, "вода" to 0.30f, "соль" to 0.010f)
            l.contains("круассан") || l.contains("слойк") || l.contains("булоч") || l.contains("сдоб") || l.contains("бриош") ->
                listOf("мука пшенич" to 0.52f, "масло сливоч" to 0.18f, "молок" to 0.12f, "сахар" to 0.10f, "яйц" to 0.06f, "соль" to 0.009f)
            l.contains("хлеб") || l.contains("батон") || l.contains("чиабатт") || l.contains("багет") ->
                listOf("мука пшенич" to 0.62f, "вода" to 0.32f, "масло растит" to 0.025f, "сахар" to 0.02f, "соль" to 0.011f)
            l.contains("сырник") || (l.contains("запеканк") && l.contains("творож")) ->
                listOf("творог" to 0.74f, "мука пшенич" to 0.10f, "яйц" to 0.08f, "сахар" to 0.07f, "соль" to 0.003f)
            l.contains("пельмен") || l.contains("мант") || l.contains("хинкал") ->
                listOf("говядин" to 0.48f, "мука пшенич" to 0.34f, "лук" to 0.08f, "яйц" to 0.03f, "соль" to 0.012f)
            l.contains("котлет") || l.contains("тефтел") || l.contains("биточк") ->
                listOf("говядин" to 0.65f, "хлеб" to 0.14f, "лук" to 0.12f, "яйц" to 0.05f, "соль" to 0.011f)
            l.contains("колбас") || l.contains("сосиск") || l.contains("сардельк") ->
                listOf("говядин" to 0.65f, "масло сливоч" to 0.12f, "молок" to 0.05f, "яйц" to 0.03f, "соль" to 0.020f)
            l.contains("борщ") || l.contains("щи") || l.contains("суп") ->
                listOf("вода" to 0.58f, "говядин" to 0.12f, "картоф" to 0.12f, "капуст" to 0.10f, "морков" to 0.05f, "соль" to 0.008f)
            l.contains("шоколад") ->
                listOf("какао" to 0.45f, "сахар" to 0.35f, "молок" to 0.15f, "соль" to 0.001f)
            else -> null
        }
    }

    private fun matchesIngredientKey(lowerText: String, key: String): Boolean {
        val normText = lowerText.replace('ё', 'е')
        val normKey = key.replace('ё', 'е')
        val parts = normKey.trim().split(" ").filter { it.isNotBlank() }
        return if (parts.size <= 1) {
            when (normKey) {
                "соль" -> Regex("""(^|[^a-zа-яё])соль([^a-zа-яё]|$)""").containsMatchIn(normText)
                "салат" -> normText.contains("салат") &&
                    listOf("шуб", "оливье", "цезар", "мимоз", "крабов", "винегрет", "греческ", "столичн", "сельд", "селед").none { normText.contains(it) }
                else -> normText.contains(normKey)
            }
        } else {
            parts.all { normText.contains(it) }
        }
    }

    private fun resolveWeightedIngredients(name: String, compositionText: String = ""): List<Pair<RawProfile, Float>> {
        val weightedIngredients = mutableListOf<Pair<RawProfile, Float>>()

        if (compositionText.isNotBlank()) {
            val tokens = compositionText.split(",", ";", "(", ")").map { it.trim().lowercase() }.filter { it.length >= 3 }.take(10)
            val matched = tokens.mapNotNull { token ->
                val prof = rawIngredientsDb.firstOrNull { (keys, _) -> keys.any { k -> token.contains(k) } }?.second
                if (prof != null) token to prof else null
            }
            if (matched.size >= 2) {
                val rawWeights = matched.mapIndexed { idx, (tok, _) -> if (tok.contains("соль")) 0.008f else 1.0f / (idx + 1.2f) }
                val nonSaltSum = rawWeights.filterIndexed { i, _ -> !matched[i].first.contains("соль") }.sum()
                val saltTotal = rawWeights.filterIndexed { i, _ -> matched[i].first.contains("соль") }.sum()
                val scaleFactor = if (nonSaltSum > 0f) (1.0f - saltTotal) / nonSaltSum else 1.0f
                matched.forEachIndexed { idx, (tok, prof) ->
                    weightedIngredients.add(prof to (if (tok.contains("соль")) rawWeights[idx] else rawWeights[idx] * scaleFactor))
                }
            }
        }

        if (weightedIngredients.isEmpty()) {
            val lower = name.lowercase()
            rawIngredientsDb.firstOrNull { (keys, _) -> keys.any { k -> matchesIngredientKey(lower, k) } }?.second?.let {
                weightedIngredients.add(it to 1.0f)
            }
        }

        if (weightedIngredients.isEmpty()) {
            getClassicRecipeWeights(name)?.forEach { (ingKey, share) ->
                val prof = rawIngredientsDb.firstOrNull { (keys, _) -> keys.any { k -> matchesIngredientKey(ingKey, k) || matchesIngredientKey(k, ingKey) } }?.second
                if (prof != null) weightedIngredients.add(prof to share)
            }
        }
        return weightedIngredients
    }

    fun calculateRecipeFiber(name: String, compositionText: String = ""): Float {
        val weighted = resolveWeightedIngredients(name, compositionText)
        if (weighted.isEmpty()) return 0f
        val sum = weighted.sumOf { (prof, w) -> (prof.fiber * w).toDouble() }.toFloat()
        return (sum * 10f).roundToInt() / 10f
    }

    suspend fun parseOzonOrWbSharedText(sharedText: String): ParsedProductData? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val urlRegex = Regex("""https?://[^\s"'<>]+""")
        val urlMatch = urlRegex.find(sharedText) ?: return@withContext null
        val rawUrl = urlMatch.value.trimEnd('.', ',', ')', ']')
        val lowerUrl = rawUrl.lowercase()
        val isOzon = lowerUrl.contains("ozon.ru")
        val isWb = lowerUrl.contains("wildberries.ru") || lowerUrl.contains("wb.ru")
        if (!isOzon && !isWb) return@withContext null

        val textOutsideUrl = sharedText.replace(rawUrl, " ")
            .replace("Посмотри, что я нашёл на Ozon!", " ")
            .replace("Посмотри, какой товар я нашел на Ozon!", " ")
            .replace("Смотри, что есть на Ozon", " ")
            .replace("Купить на Ozon", " ")
            .replace("Wildberries", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        var title = textOutsideUrl
        var kcal = 0f; var prot = 0f; var fat = 0f; var carbs = 0f; var fiber = 0f
        var weightGrams: Float? = null
        var photoUrl: String? = null
        var compText = ""

        try {
            var currentUrl = rawUrl
            var htmlBody = ""
            for (hop in 0..4) {
                val conn = (java.net.URL(currentUrl).openConnection() as java.net.HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                    setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: break
                    currentUrl = if (loc.startsWith("http")) loc else java.net.URL(java.net.URL(currentUrl), loc).toString()
                } else {
                    if (code == 200) {
                        htmlBody = conn.inputStream.bufferedReader().use { it.readText() }
                    }
                    break
                }
            }

            if (isWb) {
                val nmId = Regex("""(?:catalog/|nm=)(\d{6,12})""").find(currentUrl)?.groupValues?.get(1)
                if (nmId != null) {
                    val wbApiUrl = "https://wb.ru"
                    val wbConn = (java.net.URL(wbApiUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 6000
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                    if (wbConn.responseCode == 200) {
                        val wbJson = org.json.JSONObject(wbConn.inputStream.bufferedReader().use { it.readText() })
                        val prodObj = wbJson.optJSONObject("data")?.optJSONArray("products")?.optJSONObject(0)
                        if (prodObj != null) {
                            val brand = prodObj.optString("brand").trim()
                            val pName = prodObj.optString("name").trim()
                            if (pName.isNotBlank()) {
                                title = if (brand.isNotBlank() && !pName.contains(brand, ignoreCase = true)) "$pName $brand" else pName
                            }
                        }
                    }
                    val idLong = nmId.toLongOrNull() ?: 0L
                    val vol = idLong / 100000L
                    val part = idLong / 1000L
                    val basketHost = when {
                        vol <= 143 -> "basket-01.wbbasket.ru"
                        vol <= 287 -> "basket-02.wbbasket.ru"
                        vol <= 431 -> "basket-03.wbbasket.ru"
                        vol <= 719 -> "basket-04.wbbasket.ru"
                        vol <= 1007 -> "basket-05.wbbasket.ru"
                        vol <= 1061 -> "basket-06.wbbasket.ru"
                        vol <= 1115 -> "basket-07.wbbasket.ru"
                        vol <= 1169 -> "basket-08.wbbasket.ru"
                        vol <= 1313 -> "basket-09.wbbasket.ru"
                        vol <= 1601 -> "basket-10.wbbasket.ru"
                        vol <= 1655 -> "basket-11.wbbasket.ru"
                        vol <= 1919 -> "basket-12.wbbasket.ru"
                        vol <= 2045 -> "basket-13.wbbasket.ru"
                        vol <= 2189 -> "basket-14.wbbasket.ru"
                        vol <= 2405 -> "basket-15.wbbasket.ru"
                        vol <= 2621 -> "basket-16.wbbasket.ru"
                        else -> "basket-17.wbbasket.ru"
                    }
                    photoUrl = "https://$basketHost/vol$vol/part$part/$nmId/images/big/1.webp"
                    val cardJsonUrl = "https://$basketHost/vol$vol/part$part/$nmId/info/ru/card.json"
                    try {
                        val cConn = (java.net.URL(cardJsonUrl).openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 5000
                        }
                        if (cConn.responseCode == 200) {
                            val cText = cConn.inputStream.bufferedReader().use { it.readText() }
                            val cObj = org.json.JSONObject(cText)
                            if (title.isBlank()) title = cObj.optString("imt_name")
                            compText = cObj.optString("description") + " " + cText
                        }
                    } catch (_: Exception) {}
                }
            }

            if (htmlBody.isNotBlank()) {
                val ogTitle = Regex("""property=["']og:title["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(htmlBody)?.groupValues?.get(1)
                    ?: Regex("""content=["']([^"']+)["']\s+property=["']og:title["']""", RegexOption.IGNORE_CASE).find(htmlBody)?.groupValues?.get(1)
                if (!ogTitle.isNullOrBlank()) {
                    title = ogTitle.replace("купить на OZON по низкой цене", "", ignoreCase = true)
                        .replace(Regex("""\(\d+\)\s*$"""), "")
                        .trim()
                }
                val ogImg = Regex("""property=["']og:image["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(htmlBody)?.groupValues?.get(1)
                    ?: Regex("""content=["']([^"']+)["']\s+property=["']og:image["']""", RegexOption.IGNORE_CASE).find(htmlBody)?.groupValues?.get(1)
                if (!ogImg.isNullOrBlank()) photoUrl = ogImg

                val plainText = htmlBody.replace(Regex("""<[^>]+>"""), " ").replace(Regex("""\s+"""), " ")
                compText = plainText
            }

            val sourceBlob = "$title $compText"
            Regex("""(\d+(?:[.,]\d+)?)\s*белки""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { prot = it }
            Regex("""(\d+(?:[.,]\d+)?)\s*жиры""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { fat = it }
            Regex("""(\d+(?:[.,]\d+)?)\s*углеводы""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { carbs = it }
            Regex("""(\d+(?:[.,]\d+)?)\s*ккал""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { kcal = it }

            if (prot == 0f) Regex("""белки[^\d]{0,15}(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { prot = it }
            if (fat == 0f) Regex("""жиры[^\d]{0,15}(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { fat = it }
            if (carbs == 0f) Regex("""углеводы[^\d]{0,15}(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { carbs = it }
            if (kcal == 0f) Regex("""(?:энергетическая ценность|калорийность)[^\d]{0,25}(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(sourceBlob)?.groupValues?.get(1)?.replace(",", ".")?.toFloatOrNull()?.let { kcal = it }

            val wMatch = Regex("""(\d+(?:[.,]\d+)?)\s*(?:г|гр)\b""", RegexOption.IGNORE_CASE).find(title)
            if (wMatch != null) {
                weightGrams = wMatch.groupValues[1].replace(",", ".").toFloatOrNull()
            }
        } catch (_: Exception) {}

        var savedPhotoPath: String? = null
        if (!photoUrl.isNullOrBlank()) {
            try {
                val imgConn = (java.net.URL(photoUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                if (imgConn.responseCode == 200) {
                    val bmp = android.graphics.BitmapFactory.decodeStream(imgConn.inputStream)
                    if (bmp != null) savedPhotoPath = saveBitmapToInternalStorage(bmp)
                }
            } catch (_: Exception) {}
        }

        val finalTitle = title.ifBlank { if (isOzon) "Товар из Ozon" else "Товар из Wildberries" }
        val guessedNutr = calculateRecipeNutrients(finalTitle, compText)
        val guessedFiber = calculateRecipeFiber(finalTitle, compText)

        if (kcal == 0f && finalTitle != "Товар из Ozon" && finalTitle != "Товар из Wildberries") {
            val onlineFallback = lookupProductOnlineByName(finalTitle)
            if (onlineFallback != null) {
                kcal = onlineFallback.kcal
                prot = onlineFallback.protein
                fat = onlineFallback.fat
                carbs = onlineFallback.carbs
                if (fiber == 0f) fiber = onlineFallback.fiber
            }
        }

        ParsedProductData(
            name = finalTitle,
            kcal = kcal,
            protein = prot,
            fat = fat,
            carbs = carbs,
            fiber = if (fiber > 0f) fiber else guessedFiber,
            weightGrams = weightGrams,
            photoPath = savedPhotoPath,
            nutrients = guessedNutr
        )
    }

    suspend fun lookupProductOnlineByName(productName: String): ParsedProductData? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val query = productName.trim()
        if (query.length < 2) return@withContext null
        try {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val urlStr = "https://openfoodfacts.org"
            val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "FoodTrackerAndroid/1.0")
            }
            if (conn.responseCode != 200) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = org.json.JSONObject(body)
            val prods = json.optJSONArray("products") ?: return@withContext null

            for (i in 0 until prods.length()) {
                val p = prods.optJSONObject(i) ?: continue
                val nutr = p.optJSONObject("nutriments") ?: continue
                val kcal = nutr.optDouble("energy-kcal_100g", -1.0).toFloat()
                if (kcal <= 0f) continue

                val prot = nutr.optDouble("proteins_100g", 0.0).toFloat().coerceAtLeast(0f)
                val fat = nutr.optDouble("fat_100g", 0.0).toFloat().coerceAtLeast(0f)
                val carbs = nutr.optDouble("carbohydrates_100g", 0.0).toFloat().coerceAtLeast(0f)
                val fiber = nutr.optDouble("fiber_100g", 0.0).toFloat().coerceAtLeast(0f)

                val items = mutableListOf<NutrientItem>()
                fun addNutr(jsonKey: String, sym: String, unit: String, mult: Float = 1f) {
                    val v = nutr.optDouble(jsonKey, -1.0).toFloat()
                    if (v > 0f) {
                        val scaled = (kotlin.math.round(v * mult * 100f) / 100f)
                        if (scaled > 0f) items.add(NutrientItem(sym, scaled, unit))
                    }
                }
                addNutr("salt_100g", "NaCl", "г")
                addNutr("sodium_100g", "Na", "мг", 1000f)
                addNutr("calcium_100g", "Ca", "мг", 1000f)
                addNutr("iron_100g", "Fe", "мг", 1000f)
                addNutr("magnesium_100g", "Mg", "мг", 1000f)
                addNutr("potassium_100g", "K", "мг", 1000f)
                addNutr("phosphorus_100g", "P", "мг", 1000f)
                addNutr("zinc_100g", "Zn", "мг", 1000f)
                addNutr("vitamin-c_100g", "C", "мг", 1000f)
                addNutr("vitamin-a_100g", "A", "мкг", 1_000_000f)
                addNutr("vitamin-d_100g", "D", "мкг", 1_000_000f)
                addNutr("vitamin-e_100g", "E", "мг", 1000f)
                addNutr("vitamin-b1_100g", "B1", "мг", 1000f)
                addNutr("vitamin-b2_100g", "B2", "мг", 1000f)
                addNutr("vitamin-b6_100g", "B6", "мг", 1000f)
                addNutr("vitamin-b12_100g", "B12", "мкг", 1_000_000f)
                addNutr("omega-3-fat_100g", "Омега3", "г")

                // Если в онлайн-карточке только КБЖУ без микронутриентов, дополняем их из нашего локального профиля по названию
                if (items.isEmpty()) {
                    items.addAll(calculateRecipeNutrients(query))
                }
                val finalFiber = if (fiber > 0f) fiber else calculateRecipeFiber(query)

                return@withContext ParsedProductData(
                    name = p.optString("product_name_ru").ifBlank { p.optString("product_name").ifBlank { query } },
                    kcal = kcal,
                    protein = prot,
                    fat = fat,
                    carbs = carbs,
                    fiber = finalFiber,
                    nutrients = items
                )
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun calculateRecipeNutrients(name: String, compositionText: String = ""): List<NutrientItem> {
        val weightedIngredients = resolveWeightedIngredients(name, compositionText)
        if (weightedIngredients.isEmpty()) return emptyList()

        var salt = 0f; var ca = 0f; var fe = 0f; var mg = 0f; var k = 0f; var p = 0f; var zn = 0f
        var vitC = 0f; var vitA = 0f; var vitD = 0f; var vitB1 = 0f; var vitB2 = 0f; var vitB3 = 0f; var vitB6 = 0f; var vitB9 = 0f; var vitB12 = 0f; var vitE = 0f
        var iodine = 0f; var omega3 = 0f; var omega6 = 0f; var omega9 = 0f

        for ((prof, w) in weightedIngredients) {
            salt += prof.salt * w; ca += prof.ca * w; fe += prof.fe * w; mg += prof.mg * w
            k += prof.k * w; p += prof.p * w; zn += prof.zn * w; vitC += prof.vitC * w; vitA += prof.vitA * w; vitD += prof.vitD * w
            vitB1 += prof.vitB1 * w; vitB2 += prof.vitB2 * w; vitB3 += prof.vitB3 * w; vitB6 += prof.vitB6 * w; vitB9 += prof.vitB9 * w
            vitB12 += prof.vitB12 * w; vitE += prof.vitE * w
            iodine += prof.iodine * w; omega3 += prof.omega3 * w; omega6 += prof.omega6 * w; omega9 += prof.omega9 * w
        }

        fun r1(v: Float) = (v * 10f).roundToInt() / 10f
        fun r2(v: Float) = (v * 100f).roundToInt() / 100f

        val out = mutableListOf<NutrientItem>()
        if (r2(salt) >= 0.05f) out.add(NutrientItem("NaCl", r2(salt), "г"))
        if (r1(ca) >= 15f) out.add(NutrientItem("Ca", r1(ca), "мг"))
        if (r1(fe) >= 0.5f) out.add(NutrientItem("Fe", r1(fe), "мг"))
        if (r1(mg) >= 15f) out.add(NutrientItem("Mg", r1(mg), "мг"))
        if (r1(k) >= 100f) out.add(NutrientItem("K", r1(k), "мг"))
        if (r1(p) >= 50f) out.add(NutrientItem("P", r1(p), "мг"))
        if (r1(zn) >= 0.5f) out.add(NutrientItem("Zn", r1(zn), "мг"))
        if (r1(vitC) >= 3f) out.add(NutrientItem("C", r1(vitC), "мг"))
        if (r1(vitD) >= 0.5f) out.add(NutrientItem("D", r1(vitD), "мкг"))
        if (r2(vitB1) >= 0.05f) out.add(NutrientItem("B1", r2(vitB1), "мг"))
        if (r2(vitB2) >= 0.05f) out.add(NutrientItem("B2", r2(vitB2), "мг"))
        if (r1(vitB3) >= 0.3f) out.add(NutrientItem("B3", r1(vitB3), "мг"))
        if (r2(vitB6) >= 0.05f) out.add(NutrientItem("B6", r2(vitB6), "мг"))
        if (r1(vitB9) >= 5f) out.add(NutrientItem("B9", r1(vitB9), "мкг"))
        if (r1(vitB12) >= 0.2f) out.add(NutrientItem("B12", r1(vitB12), "мкг"))
        if (r1(vitE) >= 0.5f) out.add(NutrientItem("E", r1(vitE), "мг"))
        if (r1(iodine) >= 3f) out.add(NutrientItem("I", r1(iodine), "мкг"))
        if (r2(omega3) >= 0.05f) out.add(NutrientItem("Омега3", r2(omega3), "г"))
        if (r1(omega6) >= 0.5f) out.add(NutrientItem("Омега6", r1(omega6), "г"))
        if (r1(omega9) >= 0.5f) out.add(NutrientItem("Омега9", r1(omega9), "г"))
        return out
    }

    private fun parseNutrientsFromText(text: String): List<NutrientItem> {
        val list = mutableListOf<NutrientItem>()
        val patterns = listOf(
            Triple("NaCl", "Соль[\\s:]*(\\d+[.,]?\\d*)\\s*(г|мг)?", "г"),
            Triple("Na", "Натрий[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("I", "Йод[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|мг)?", "мкг"),
            Triple("Омега3", "Омега[\\s-]*3[\\s:]*(\\d+[.,]?\\d*)\\s*(г|мг)?", "г"),
            Triple("Омега9", "Омега[\\s-]*9[\\s:]*(\\d+[.,]?\\d*)\\s*(г|мг)?", "г"),
            Triple("Ca", "Кальций[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("Fe", "Железо[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("Mg", "Магний[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("K", "Калий[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("P", "Фосфор[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|г)?", "мг"),
            Triple("C", "Витамин\\s*[CС][\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("D", "Витамин\\s*D[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|МЕ|мг)?", "мкг"),
            Triple("B1", "Витамин\\s*B1[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("B2", "Витамин\\s*B2[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("B6", "Витамин\\s*B6[\\s:]*(\\d+[.,]?\\d*)\\s*(мг|мкг)?", "мг"),
            Triple("B12", "Витамин\\s*B12[\\s:]*(\\d+[.,]?\\d*)\\s*(мкг|мг)?", "мкг")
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
