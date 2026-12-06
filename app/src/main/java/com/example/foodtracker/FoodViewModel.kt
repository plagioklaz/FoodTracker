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
import java.io.BufferedReader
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
    val nutrients: List<DailyNutrientTotal> = emptyList()
)

class FoodViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).foodDao()
    val parser = ProductParser(application)
    private val prefs = application.getSharedPreferences("food_tracker_prefs", Context.MODE_PRIVATE)

    private val defaultNorms = listOf(
        NutrientNorm("Соль", 5.0f, "г"),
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

    private fun toShortSymbol(raw: String): String {
        val l = raw.trim().lowercase()
        return when {
            l == "кальций" -> "Ca"
            l == "железо" -> "Fe"
            l == "магний" -> "Mg"
            l == "калий" -> "K"
            l == "фосфор" -> "P"
            l == "натрий" -> "Na"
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
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                NutrientNorm(o.getString("name"), o.getDouble("norm").toFloat(), o.optString("unit", "мг"))
            }
        } catch (_: Exception) {
            defaultNorms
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

    val dailySummary: StateFlow<DailySummary> = combine(selectedDayDiary, _nutrientNorms) { list, norms ->
        var kcal = 0f; var p = 0f; var f = 0f; var c = 0f
        val nutrientMap = linkedMapOf<Pair<String, String>, Float>()

        list.forEach { item ->
            val r = item.entry.gramsConsumed / 100f
            kcal += item.product.kcalPer100 * r
            p += item.product.proteinPer100 * r
            f += item.product.fatPer100 * r
            c += item.product.carbsPer100 * r

            item.product.getNutrientsList().forEach { n ->
                val key = toShortSymbol(n.name) to n.unit.trim()
                nutrientMap[key] = (nutrientMap[key] ?: 0f) + (n.amountPer100 * r)
            }
        }

        val totals = nutrientMap.map { (k, totalVal) ->
            val matchedNorm = norms.firstOrNull { toShortSymbol(it.name).equals(k.first, ignoreCase = true) }?.dailyNorm
            DailyNutrientTotal(k.first, totalVal, matchedNorm, k.second)
        }
        DailySummary(kcal, p, f, c, totals)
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

    fun exportToCsvUri(uri: Uri, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                val sb = StringBuilder("ID;Название;Ккал_100г;Белки_100г;Жиры_100г;Углеводы_100г;Вес_порции_г;Нутриенты_JSON\n")
                for (p in dao.getAllProductsSync()) {
                    sb.append("${p.id};${p.name.replace(";", ",")};${p.kcalPer100};${p.proteinPer100};${p.fatPer100};${p.carbsPer100};${p.portionWeightGrams ?: ""};${p.extraNutrients.replace(";", ",")}\n")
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
                                extraNutrients = parts.getOrNull(7) ?: ""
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
