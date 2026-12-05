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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar

data class DailyGoals(
    val kcal: Float = 2200f,
    val protein: Float = 150f,
    val fat: Float = 70f,
    val carbs: Float = 220f
)

data class DailyNutrientTotal(
    val name: String,
    val totalAmount: Float,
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

    private val _dailyGoals = MutableStateFlow(
        DailyGoals(
            kcal = prefs.getFloat("goal_kcal", 2200f),
            protein = prefs.getFloat("goal_p", 150f),
            fat = prefs.getFloat("goal_f", 70f),
            carbs = prefs.getFloat("goal_c", 220f)
        )
    )
    val dailyGoals: StateFlow<DailyGoals> = _dailyGoals.asStateFlow()

    fun saveDailyGoals(goals: DailyGoals) {
        prefs.edit()
            .putFloat("goal_kcal", goals.kcal)
            .putFloat("goal_p", goals.protein)
            .putFloat("goal_f", goals.fat)
            .putFloat("goal_c", goals.carbs)
            .apply()
        _dailyGoals.value = goals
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

    val dailySummary: StateFlow<DailySummary> = selectedDayDiary.map { list ->
        var kcal = 0f; var p = 0f; var f = 0f; var c = 0f
        val nutrientMap = linkedMapOf<Pair<String, String>, Float>()

        list.forEach { item ->
            val r = item.entry.gramsConsumed / 100f
            kcal += item.product.kcalPer100 * r
            p += item.product.proteinPer100 * r
            f += item.product.fatPer100 * r
            c += item.product.carbsPer100 * r

            item.product.getNutrientsList().forEach { n ->
                val key = n.name.trim() to n.unit.trim()
                nutrientMap[key] = (nutrientMap[key] ?: 0f) + (n.amountPer100 * r)
            }
        }
        val totals = nutrientMap.map { (k, v) -> DailyNutrientTotal(k.first, v, k.second) }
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
