package com.example.foodtracker

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar

data class DailySummary(
    val totalKcal: Float = 0f,
    val totalProtein: Float = 0f,
    val totalFat: Float = 0f,
    val totalCarbs: Float = 0f
)

class FoodViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).foodDao()
    val aiService = AiService(application)
    private val prefs = application.getSharedPreferences("food_tracker_prefs", Context.MODE_PRIVATE)

    private val _apiKey = MutableStateFlow(prefs.getString("gemini_api_key", "") ?: "")
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    fun saveApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
        _apiKey.value = key.trim()
    }

    // Выбранная дата (в миллисекундах, по умолчанию — сегодня)
    private val _selectedDateMillis = MutableStateFlow(System.currentTimeMillis())
    val selectedDateMillis: StateFlow<Long> = _selectedDateMillis.asStateFlow()

    fun selectDate(millis: Long) {
        _selectedDateMillis.value = millis
    }

    fun shiftDateByDays(days: Int) {
        val cal = Calendar.getInstance().apply {
            timeInMillis = _selectedDateMillis.value
            add(Calendar.DAY_OF_MONTH, days)
        }
        _selectedDateMillis.value = cal.timeInMillis
    }

    // Поисковый запрос
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    // Отсортированный список продуктов из базы (по частоте использования -> по времени добавления)
    @OptIn(ExperimentalCoroutinesApi::class)
    val products: StateFlow<List<Product>> = _searchQuery
        .flatMapLatest { query -> dao.getProductsSorted(query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Записи за ВЫБРАННЫЙ день
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedDayDiary: StateFlow<List<DiaryItemWithProduct>> = _selectedDateMillis
        .flatMapLatest { dateMillis ->
            val (start, end) = getDayBounds(dateMillis)
            dao.getDiaryForDay(start, end)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun getDayBounds(timeMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 1)
        val end = cal.timeInMillis - 1
        return start to end
    }

    // Сводка КБЖУ за выбранный день
    val dailySummary: StateFlow<DailySummary> = selectedDayDiary.map { list ->
        var kcal = 0f
        var p = 0f
        var f = 0f
        var c = 0f
        list.forEach { item ->
            val ratio = item.entry.gramsConsumed / 100f
            kcal += item.product.kcalPer100 * ratio
            p += item.product.proteinPer100 * ratio
            f += item.product.fatPer100 * ratio
            c += item.product.carbsPer100 * ratio
        }
        DailySummary(kcal, p, f, c)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailySummary())

    // Добавление съеденного продукта в выбранный в календаре день
    fun addFoodToDiary(product: Product, grams: Float) {
        viewModelScope.launch {
            val targetTimestamp = mergeSelectedDateWithCurrentTime(_selectedDateMillis.value)
            dao.insertDiaryEntry(
                DiaryEntry(
                    productId = product.id,
                    gramsConsumed = grams,
                    timestamp = targetTimestamp
                )
            )
            dao.incrementUsage(product.id)
        }
    }

    private fun mergeSelectedDateWithCurrentTime(selectedMillis: Long): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            timeInMillis = selectedMillis
            set(Calendar.HOUR_OF_DAY, now.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, now.get(Calendar.MINUTE))
            set(Calendar.SECOND, now.get(Calendar.SECOND))
        }
        return target.timeInMillis
    }

    fun removeDiaryEntry(entry: DiaryEntry) {
        viewModelScope.launch {
            dao.deleteDiaryEntry(entry)
        }
    }

    // Действия с базой продуктов
    fun saveProduct(product: Product) {
        viewModelScope.launch {
            if (product.id == 0) {
                dao.insertProduct(product)
            } else {
                dao.updateProduct(product)
            }
        }
    }

    fun deleteProduct(product: Product) {
        viewModelScope.launch {
            dao.deleteProduct(product)
        }
    }

    // Экспорт в CSV (для открытия и правки в Google Таблицах)
    fun exportToCsvUri(uri: Uri, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                val allProducts = dao.getAllProductsSync()
                val sb = StringBuilder()
                sb.append("ID;Название;Ккал_100г;Белки_100г;Жиры_100г;Углеводы_100г;Вес_порции_г;Микронутриенты\n")
                for (p in allProducts) {
                    val cleanName = p.name.replace(";", ",")
                    val cleanExtra = p.extraNutrients.replace(";", ",").replace("\n", " | ")
                    sb.append("${p.id};$cleanName;${p.kcalPer100};${p.proteinPer100};${p.fatPer100};${p.carbsPer100};${p.portionWeightGrams ?: ""};$cleanExtra\n")
                }
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(sb.toString().toByteArray(Charsets.UTF_8))
                }
                onComplete(true)
            } catch (e: Exception) {
                onComplete(false)
            }
        }
    }

    // Импорт из CSV (после правки в Google Таблицах)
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
                            val id = parts[0].toIntOrNull() ?: 0
                            val prod = Product(
                                id = id,
                                name = parts[1],
                                kcalPer100 = parts[2].replace(",", ".").toFloatOrNull() ?: 0f,
                                proteinPer100 = parts[3].replace(",", ".").toFloatOrNull() ?: 0f,
                                fatPer100 = parts[4].replace(",", ".").toFloatOrNull() ?: 0f,
                                carbsPer100 = parts[5].replace(",", ".").toFloatOrNull() ?: 0f,
                                portionWeightGrams = parts.getOrNull(6)?.replace(",", ".")?.toFloatOrNull(),
                                extraNutrients = parts.getOrNull(7) ?: ""
                            )
                            dao.insertProduct(prod)
                            count++
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            onComplete(count)
        }
    }
}
