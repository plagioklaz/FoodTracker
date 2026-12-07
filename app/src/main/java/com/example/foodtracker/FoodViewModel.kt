package com.example.foodtracker

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.InputStreamReader
import java.util.Calendar

data class NutrientNorm(
    val name: String,
    val dailyNorm: Float,
    val unit: String
)

data class DailyNutrientTotal(
    val name: String,
    val totalAmount: Float,
    val dailyNorm: Float?,
    val unit: String
)

data class DailySummary(
    val totalKcal: Float = 0f,
    val totalProtein: Float = 0f,
    val totalFat: Float = 0f,
    val totalCarbs: Float = 0f,
    val totalFiber: Float = 0f,
    val nutrients: List<DailyNutrientTotal> = emptyList()
)

class FoodViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).foodDao()
    val parser = ProductParser(application)
    private val prefs = application.getSharedPreferences("food_tracker_prefs", Context.MODE_PRIVATE)

    private val defaultNorms = listOf(
        NutrientNorm("Клетчатка", 30.0f, "г"),
        NutrientNorm("NaCl", 5.0f, "г"),
        NutrientNorm("I", 150f, "мкг"),
        NutrientNorm("Омега3", 1.0f, "г"),
        NutrientNorm("Омега9", 20.0f, "г"),
        NutrientNorm("Na", 2000f, "мг"),
        NutrientNorm("Ca", 1000f, "мг"),
        NutrientNorm("Fe", 14f, "мг"),
        NutrientNorm("Mg", 400f, "мг"),
        NutrientNorm("K", 3500f, "мг"),
        NutrientNorm("P", 800f, "мг"),
        NutrientNorm("C", 90f, "мг"),
        NutrientNorm("D", 15f, "мкг"),
        NutrientNorm("B1", 1.5f, "мг"),
        NutrientNorm("B2", 1.8f, "мг"),
        NutrientNorm("B6", 2.0f, "мг"),
        NutrientNorm("B12", 3.0f, "мкг"),
        NutrientNorm("A", 900f, "мкг"),
        NutrientNorm("E", 15f, "мг")
    )

    private fun unitToGramsFactor(unit: String): Double {
        return when (unit.trim().lowercase()) {
            "г", "g", "гр" -> 1.0
            "мг", "mg" -> 0.001
            "мкг", "mcg", "ug" -> 0.000001
            else -> 1.0
        }
    }

    private fun fromGramsToUnit(grams: Double, targetUnit: String): Float {
        val factor = unitToGramsFactor(targetUnit)
        return if (factor > 0.0) (grams / factor).toFloat() else grams.toFloat()
    }

    private fun getNutrientCategoryRank(symbol: String): Int {
        val s = symbol.trim()
        val minerals = setOf("Ca", "Cu", "Fe", "I", "K", "Mg", "Mn", "Na", "P", "Se", "Zn")
        val vitamins = setOf("A", "B1", "B2", "B3", "B5", "B6", "B7", "B9", "B12", "C", "D", "E", "K1", "PP")
        return when {
            s.equals("Клетчатка", ignoreCase = true) -> 0
            s in minerals -> 1
            s in vitamins -> 2
            else -> 3
        }
    }

    private fun toShortSymbol(raw: String): String {
        val l = raw.trim().lowercase()
        return when {
            l == "кальций" -> "Ca"
            l == "железо" -> "Fe"
            l == "магний" -> "Mg"
            l == "калий" -> "K"
            l == "фосфор" -> "P"
            l == "натрий" -> "Na"
            l == "соль" -> "NaCl"
            l == "йод" -> "I"
            l.startsWith("омега") -> "Омега3"
            l.startsWith("витамин ") -> raw.trim().substring(8).trim()
            else -> raw.trim()
        }
    }

    private val _nutrientNorms = MutableStateFlow(loadNutrientNorms())
    val nutrientNorms: StateFlow<List<NutrientNorm>> = _nutrientNorms.asStateFlow()

    private fun loadNutrientNorms(): List<NutrientNorm> {
        val raw = prefs.getString("nutrient_norms_json", null) ?: return defaultNorms
        return try {
            val arr = JSONArray(raw)
            val loaded = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                NutrientNorm(o.getString("name"), o.getDouble("norm").toFloat(), o.optString("unit", "мг"))
            }.toMutableList()
            for (idx in loaded.indices) {
                if (loaded[idx].name.equals("Соль", ignoreCase = true)) {
                    loaded[idx] = loaded[idx].copy(name = "NaCl")
                }
            }
            if (loaded.none { it.name.equals("I", ignoreCase = true) }) loaded.add(NutrientNorm("I", 150f, "мкг"))
            if (loaded.none { it.name.equals("Омега3", ignoreCase = true) }) loaded.add(NutrientNorm("Омега3", 1.0f, "г"))
            if (loaded.none { it.name.equals("Омега9", ignoreCase = true) }) loaded.add(NutrientNorm("Омега9", 20.0f, "г"))
            loaded
        } catch (_: Exception) {
            defaultNorms
        }
    }

    private val _useBioavailability = MutableStateFlow(prefs.getBoolean("use_bioavailability", false))
    val useBioavailability: StateFlow<Boolean> = _useBioavailability.asStateFlow()

    fun setUseBioavailability(enabled: Boolean) {
        prefs.edit().putBoolean("use_bioavailability", enabled).apply()
        _useBioavailability.value = enabled
    }

    private fun getBioavailabilityFactor(product: Product, nutrientSymbol: String): Double {
        if (product.isPieces) return 1.0
        val l = product.name.lowercase()
        val isAnimalOrFish = listOf(
            "мяс", "говядин", "свинин", "баранин", "телятин", "фарш", "печен",
            "куриц", "индейк", "грудк", "филе", "утк", "колбас", "сосиск",
            "рыб", "лосос", "семг", "форел", "скумбр", "сельд", "треск", "минтай", "хек", "тунец", "креветк", "кальмар", "морепродукт",
            "яйц", "творог", "сыр", "молок", "кефир", "йогурт", "сметан", "сливк", "масло сливоч"
        ).any { l.contains(it) }

        return when (nutrientSymbol) {
            "Fe" -> if (isAnimalOrFish) 1.0 else 0.25
            "Омега3" -> {
                val isMarine = listOf("рыб", "лосос", "семг", "форел", "скумбр", "сельд", "треск", "минтай", "хек", "тунец", "креветк", "кальмар", "морепродукт", "омега").any { l.contains(it) }
                if (isMarine) 1.0 else 0.15
            }
            "Ca" -> {
                val isHighBioCa = isAnimalOrFish || listOf("брокколи", "пекинск", "капуст").any { l.contains(it) }
                if (isHighBioCa) 1.0 else 0.30
            }
            else -> 1.0
        }
    }

    fun saveNutrientNorms(list: List<NutrientNorm>) {
        val valid = list.filter { it.name.isNotBlank() && it.dailyNorm > 0f }
        val arr = JSONArray()
        valid.forEach { n ->
            arr.put(JSONObject().apply {
                put("name", n.name.trim())
                put("norm", n.dailyNorm.toDouble())
                put("unit", n.unit.trim().ifBlank { "мг" })
            })
        }
        prefs.edit().putString("nutrient_norms_json", arr.toString()).apply()
        _nutrientNorms.value = valid
    }

    private val _selectedDateMillis = MutableStateFlow(System.currentTimeMillis())
    val selectedDateMillis: StateFlow<Long> = _selectedDateMillis.asStateFlow()

    fun selectDate(millis: Long) { _selectedDateMillis.value = millis }
    fun shiftDateByDays(days: Int) {
        val cal = Calendar.getInstance().apply { timeInMillis = _selectedDateMillis.value; add(Calendar.DAY_OF_MONTH, days) }
        _selectedDateMillis.value = cal.timeInMillis
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    fun updateSearchQuery(q: String) { _searchQuery.value = q }

    private val _incomingParsedProduct = MutableStateFlow<ParsedProductData?>(null)
    val incomingParsedProduct: StateFlow<ParsedProductData?> = _incomingParsedProduct.asStateFlow()
    private val _isParsingIncoming = MutableStateFlow(false)
    val isParsingIncoming: StateFlow<Boolean> = _isParsingIncoming.asStateFlow()
    fun clearIncomingProduct() { _incomingParsedProduct.value = null }

    fun handleSharedText(text: String) {
        viewModelScope.launch {
            _isParsingIncoming.value = true
            _incomingParsedProduct.value = parser.parseSharedUrl(text)
            _isParsingIncoming.value = false
        }
    }

    fun handleSharedImage(bitmap: Bitmap) {
        viewModelScope.launch {
            _isParsingIncoming.value = true
            _incomingParsedProduct.value = parser.parseStoreScreenshot(bitmap)
            _isParsingIncoming.value = false
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val products: StateFlow<List<Product>> = _searchQuery
        .flatMapLatest { query -> dao.getProductsSorted(query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedDayDiary: StateFlow<List<DiaryItemWithProduct>> = _selectedDateMillis
        .flatMapLatest { dateMillis ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = dateMillis
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            cal.add(Calendar.DAY_OF_MONTH, 1)
            dao.getDiaryForDay(start, cal.timeInMillis - 1)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailySummary: StateFlow<DailySummary> = combine(selectedDayDiary, _nutrientNorms, _useBioavailability) { list, norms, useBio ->
        var kcal = 0f; var p = 0f; var f = 0f; var c = 0f
        val nutrientMap = linkedMapOf<Pair<String, String>, Float>()

        var totalFiber = 0f
        // Ключ: короткий символ нутриента -> (сумма в граммах, первая встреченная единица измерения)
        val nutrientGramsMap = linkedMapOf<String, Pair<Double, String>>()

        list.forEach { item ->
            val r = item.entry.gramsConsumed / 100f
            kcal += item.product.kcalPer100 * r
            p += item.product.proteinPer100 * r
            f += item.product.fatPer100 * r
            c += item.product.carbsPer100 * r
            totalFiber += item.product.fiberPer100 * r

            item.product.getNutrientsList().forEach { n ->
                val sym = toShortSymbol(n.name)
                if (!sym.equals("Клетчатка", ignoreCase = true)) {
                    val u = n.unit.trim().ifBlank { "мг" }
                    val bioFactor = if (useBio) getBioavailabilityFactor(item.product, sym) else 1.0
                    val addedGrams = (n.amountPer100 * r).toDouble() * unitToGramsFactor(u) * bioFactor
                    val prev = nutrientGramsMap[sym]
                    if (prev == null) {
                        nutrientGramsMap[sym] = addedGrams to u
                    } else {
                        nutrientGramsMap[sym] = (prev.first + addedGrams) to prev.second
                    }
                }
            }
        }

        val totals = nutrientGramsMap.map { (sym, pair) ->
            val (totalGrams, fallbackUnit) = pair
            val matchedNormObj = norms.firstOrNull { toShortSymbol(it.name).equals(sym, ignoreCase = true) }
            val targetUnit = matchedNormObj?.unit?.trim()?.ifBlank { fallbackUnit } ?: fallbackUnit
            val convertedTotal = fromGramsToUnit(totalGrams, targetUnit)
            DailyNutrientTotal(sym, convertedTotal, matchedNormObj?.dailyNorm, targetUnit)
        }.sortedWith(compareBy({ getNutrientCategoryRank(it.name) }, { it.name.lowercase() }))

        DailySummary(kcal, p, f, c, totalFiber, totals)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailySummary())

    fun addFoodToDiary(product: Product, grams: Float) {
        viewModelScope.launch {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                timeInMillis = _selectedDateMillis.value
                set(Calendar.HOUR_OF_DAY, now.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, now.get(Calendar.MINUTE))
            }
            dao.insertDiaryEntry(DiaryEntry(productId = product.id, gramsConsumed = grams, timestamp = target.timeInMillis))
            dao.incrementUsage(product.id)
        }
    }

    fun updateDiaryEntryGrams(entry: DiaryEntry, newGrams: Float) { viewModelScope.launch { dao.updateDiaryEntry(entry.copy(gramsConsumed = newGrams)) } }
    fun removeDiaryEntry(entry: DiaryEntry) { viewModelScope.launch { dao.deleteDiaryEntry(entry) } }
    fun saveProduct(product: Product) {
        viewModelScope.launch { if (product.id == 0) dao.insertProduct(product) else dao.updateProduct(product) }
    }
    fun deleteProduct(product: Product) { viewModelScope.launch { dao.deleteProduct(product) } }

    // Полный экспорт базы продуктов + всех фотографий в единый ZIP-архив для переноса на другой телефон
    fun exportFullBackupZip(uri: Uri, onComplete: (Boolean, Int) -> Unit) {
        viewModelScope.launch {
            var count = 0
            try {
                val app = getApplication<Application>()
                val allProducts = dao.getAllProductsSync()
                app.contentResolver.openOutputStream(uri)?.use { rawOut ->
                    ZipOutputStream(BufferedOutputStream(rawOut)).use { zipOut ->
                        val productsArray = JSONArray()
                        for (p in allProducts) {
                            var photoEntryName = ""
                            if (!p.photoPath.isNullOrBlank()) {
                                val photoFile = File(p.photoPath)
                                if (photoFile.exists() && photoFile.isFile) {
                                    photoEntryName = "photos/${photoFile.name}"
                                    zipOut.putNextEntry(ZipEntry(photoEntryName))
                                    FileInputStream(photoFile).use { it.copyTo(zipOut) }
                                    zipOut.closeEntry()
                                }
                            }
                            productsArray.put(JSONObject().apply {
                                put("name", p.name)
                                put("kcal", p.kcalPer100.toDouble())
                                put("protein", p.proteinPer100.toDouble())
                                put("fat", p.fatPer100.toDouble())
                                put("carbs", p.carbsPer100.toDouble())
                                put("fiber", p.fiberPer100.toDouble())
                                if (p.portionWeightGrams != null) put("portion", p.portionWeightGrams.toDouble())
                                put("photoEntry", photoEntryName)
                                put("nutrients", p.extraNutrients)
                                put("recipe", p.recipeJson)
                                put("isPieces", p.isPieces)
                                put("usage", p.usageCount)
                                put("createdAt", p.createdAt)
                            })
                            count++
                        }
                        val rootJson = JSONObject().apply {
                            put("version", 1)
                            put("products", productsArray)
                        }
                        zipOut.putNextEntry(ZipEntry("database.json"))
                        zipOut.write(rootJson.toString(2).toByteArray(Charsets.UTF_8))
                        zipOut.closeEntry()
                    }
                }
                onComplete(true, count)
            } catch (e: Exception) {
                e.printStackTrace()
                onComplete(false, 0)
            }
        }
    }

    // Полный импорт базы продуктов + фотографий из ZIP-архива (или из CSV)
    fun importFullBackupZip(uri: Uri, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            var count = 0
            try {
                val app = getApplication<Application>()
                val tempDir = File(app.cacheDir, "restore_${UUID.randomUUID()}").apply { mkdirs() }
                var dbJsonFile: File? = null

                app.contentResolver.openInputStream(uri)?.use { rawIn ->
                    ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                        var entry = zipIn.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                val outFile = File(tempDir, entry.name)
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { zipIn.copyTo(it) }
                                if (entry.name == "database.json") dbJsonFile = outFile
                            }
                            zipIn.closeEntry()
                            entry = zipIn.nextEntry
                        }
                    }
                }

                if (dbJsonFile != null && dbJsonFile!!.exists()) {
                    val root = JSONObject(dbJsonFile!!.readText(Charsets.UTF_8))
                    val arr = root.getJSONArray("products")
                    val existing = dao.getAllProductsSync()

                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val pName = o.getString("name")
                        var restoredPhotoPath: String? = null
                        val photoEntry = o.optString("photoEntry", "")
                        if (photoEntry.isNotBlank()) {
                            val extractedPhoto = File(tempDir, photoEntry)
                            if (extractedPhoto.exists()) {
                                val destPhoto = File(app.filesDir, "prod_${UUID.randomUUID()}.jpg")
                                extractedPhoto.copyTo(destPhoto, overwrite = true)
                                restoredPhotoPath = destPhoto.absolutePath
                            }
                        }

                        val matchId = existing.firstOrNull { it.name.equals(pName, ignoreCase = true) }?.id ?: 0
                        dao.insertProduct(
                            Product(
                                id = matchId,
                                name = pName,
                                kcalPer100 = o.optDouble("kcal", 0.0).toFloat(),
                                proteinPer100 = o.optDouble("protein", 0.0).toFloat(),
                                fatPer100 = o.optDouble("fat", 0.0).toFloat(),
                                carbsPer100 = o.optDouble("carbs", 0.0).toFloat(),
                                fiberPer100 = o.optDouble("fiber", 0.0).toFloat(),
                                portionWeightGrams = if (o.has("portion") && !o.isNull("portion")) o.getDouble("portion").toFloat() else null,
                                photoPath = restoredPhotoPath,
                                extraNutrients = o.optString("nutrients", ""),
                                recipeJson = o.optString("recipe", ""),
                                isPieces = o.optBoolean("isPieces", false),
                                usageCount = o.optInt("usage", 0),
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        count++
                    }
                    tempDir.deleteRecursively()
                    onComplete(count)
                    return@launch
                }
                tempDir.deleteRecursively()
            } catch (_: Exception) {}

            // Если передан старый CSV-файл — импортируем его как резервный вариант
            importFromCsvUri(uri, onComplete)
        }
    }

    fun exportToCsvUri(uri: Uri, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                val sb = StringBuilder("ID;Название;Ккал_100г;Белки_100г;Жиры_100г;Углеводы_100г;Вес_порции_г;Нутриенты_JSON;Клетчатка_100г\n")
                for (p in dao.getAllProductsSync()) {
                    sb.append("${p.id};${p.name.replace(";", ",")};${p.kcalPer100};${p.proteinPer100};${p.fatPer100};${p.carbsPer100};${p.portionWeightGrams ?: ""};${p.extraNutrients.replace(";", ",")};${p.fiberPer100}\n")
                }
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) }
                onComplete(true)
            } catch (_: Exception) { onComplete(false) }
        }
    }

    fun importFromCsvUri(uri: Uri, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            var count = 0
            try {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                    reader.readLine()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val parts = line!!.split(";")
                        if (parts.size >= 6) {
                            dao.insertProduct(Product(
                                id = parts[0].toIntOrNull() ?: 0, name = parts[1],
                                kcalPer100 = parts[2].replace(",", ".").toFloatOrNull() ?: 0f,
                                proteinPer100 = parts[3].replace(",", ".").toFloatOrNull() ?: 0f,
                                fatPer100 = parts[4].replace(",", ".").toFloatOrNull() ?: 0f,
                                carbsPer100 = parts[5].replace(",", ".").toFloatOrNull() ?: 0f,
                                portionWeightGrams = parts.getOrNull(6)?.replace(",", ".")?.toFloatOrNull(),
                                extraNutrients = parts.getOrNull(7) ?: "",
                                fiberPer100 = parts.getOrNull(8)?.replace(",", ".")?.toFloatOrNull() ?: 0f
                            ))
                            count++
                        }
                    }
                }
            } catch (_: Exception) {}
            onComplete(count)
        }
    }
}
