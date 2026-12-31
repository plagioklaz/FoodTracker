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
import java.io.InputStreamReader
import java.util.Calendar
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SupplementChemForm(
    val id: String,
    val title: String,
    val elementalShare: Double,
    val absorptionRate: Double,
    val targetSymbol: String = "Mg"
)

val SUPPLEMENT_CHEM_FORMS = listOf(
    SupplementChemForm("elemental_direct", "Указан чистый элемент (обычная еда / чистый мг)", 1.0, 1.0, "ALL"),
    SupplementChemForm("mg_bisglycinate", "Mg Бисглицинат / Глицинат (14% Mg, усв. ~80%)", 0.14, 0.80, "Mg"),
    SupplementChemForm("mg_l_threonate", "Mg L-треонат (8% Mg, усв. ~75%)", 0.08, 0.75, "Mg"),
    SupplementChemForm("mg_taurate", "Mg Таурат (9% Mg, усв. ~60%)", 0.09, 0.60, "Mg"),
    SupplementChemForm("mg_malate", "Mg Малат (15% Mg, усв. ~40%)", 0.15, 0.40, "Mg"),
    SupplementChemForm("mg_citrate", "Mg Цитрат (16% Mg, усв. ~35%)", 0.16, 0.35, "Mg"),
    SupplementChemForm("mg_lactate", "Mg Лактат / Хлорид (12% Mg, усв. ~35%)", 0.12, 0.35, "Mg"),
    SupplementChemForm("mg_aspartate_l", "Mg L-аспарагинат (10% Mg, усв. ~45%)", 0.10, 0.45, "Mg"),
    SupplementChemForm("mg_aspartate_dl", "Mg DL-аспарагинат рацемат (10% Mg, L-хиральность ×0.5)", 0.10, 0.225, "Mg"),
    SupplementChemForm("mg_oxide", "Mg Оксид (60% Mg, усв. ~4%)", 0.60, 0.04, "Mg"),
    SupplementChemForm("mg_sulfate", "Mg Сульфат (10% Mg, усв. ~5%)", 0.10, 0.05, "Mg"),
    SupplementChemForm("omega3_tg", "Омега-3 Триглицериды / TG (усв. ~90%)", 1.0, 0.90, "Омега3"),
    SupplementChemForm("omega3_ee", "Омега-3 Этиловый эфир / EE (усв. ~60%)", 1.0, 0.60, "Омега3"),
    SupplementChemForm("vit_d3", "Витамин D3 Холекальциферол (усв. ~85%)", 1.0, 0.85, "D"),
    SupplementChemForm("ca_citrate", "Ca Цитрат (21% Ca, усв. ~35%)", 0.21, 0.35, "Ca"),
    SupplementChemForm("ca_carbonate", "Ca Карбонат (40% Ca, усв. ~22%)", 0.40, 0.22, "Ca"),
    SupplementChemForm("fe_bisglycinate", "Fe Бисглицинат хелат (усв. ~35%)", 1.0, 0.35, "Fe"),
    SupplementChemForm("fe_sulfate", "Fe Сульфат / Фумарат (усв. ~15%)", 1.0, 0.15, "Fe"),
    SupplementChemForm("vit_e_d", "Витамин E d-альфа натуральный (L/d-хиральность 100%)", 1.0, 1.0, "E"),
    SupplementChemForm("vit_e_dl", "Витамин E dl-альфа синтетический рацемат (усв. 50%)", 1.0, 0.50, "E")
)

data class UserProfile(
    val isMale: Boolean = true,
    val birthDateMillis: Long = Calendar.getInstance().apply { add(Calendar.YEAR, -35) }.timeInMillis,
    val heightCm: Float = 178f,
    val weightKg: Float = 80f,
    val bodyFatPercent: Float? = null,
    val activityLevel: Int = 1 // 0 = Низкий, 1 = Умеренный, 2 = Высокий, 3 = Очень высокий
) {
    val age: Int
        get() {
            val dob = Calendar.getInstance().apply { timeInMillis = birthDateMillis }
            val now = Calendar.getInstance()
            var years = now.get(Calendar.YEAR) - dob.get(Calendar.YEAR)
            if (now.get(Calendar.MONTH) < dob.get(Calendar.MONTH) ||
                (now.get(Calendar.MONTH) == dob.get(Calendar.MONTH) && now.get(Calendar.DAY_OF_MONTH) < dob.get(Calendar.DAY_OF_MONTH))
            ) {
                years--
            }
            return years.coerceIn(14, 110)
        }
}

data class ProfileMetrics(
    val usedBodyFatPct: Float,
    val isBodyFatEstimated: Boolean,
    val lbmKg: Float,
    val bmrKcal: Int,
    val tdeeKcal: Int
)

data class NutrientNorm(
    val name: String,
    val dailyNorm: Float,
    val unit: String,
    val enabled: Boolean = true
)

data class NutrientSourceEntry(
    val productName: String,
    val absorbedAmount: Float,
    val rawAmount: Float
)

data class DailyNutrientTotal(
    val name: String,
    val totalAmount: Float,
    val rawTotalAmount: Float,
    val dailyNorm: Float?,
    val unit: String,
    val topSources: List<NutrientSourceEntry> = emptyList()
)

data class MacroSourceEntry(
    val productName: String,
    val amountGrams: Float
)

data class DailySummary(
    val totalKcal: Float = 0f,
    val totalProtein: Float = 0f,
    val totalFat: Float = 0f,
    val totalCarbs: Float = 0f,
    val totalFiber: Float = 0f,
    val animalProtein: Float = 0f,
    val plantProtein: Float = 0f,
    val bioProtein: Float = 0f,
    val animalFat: Float = 0f,
    val plantOrMarineFat: Float = 0f,
    val complexCarbs: Float = 0f,
    val glucoseCarbs: Float = 0f,
    val fructoseCarbs: Float = 0f,
    val topProteinSources: List<MacroSourceEntry> = emptyList(),
    val topFatSources: List<MacroSourceEntry> = emptyList(),
    val topCarbSources: List<MacroSourceEntry> = emptyList(),
    val nutrients: List<DailyNutrientTotal> = emptyList()
)

data class VoiceSpeechRequest(
    val id: Long = System.currentTimeMillis(),
    val fallbackText: String,
    val productId: Int? = null,
    val amount: Float? = null,
    val unitType: String? = null, // "g", "p", "d", "s"
    val specialKey: String? = null // "bon_appetit"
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

    private fun unitToGramsFactor(unit: String): Double = when (unit.trim().lowercase()) {
        "г", "g", "гр" -> 1.0
        "мг", "mg" -> 0.001
        "мкг", "mcg", "ug" -> 0.000001
        else -> 1.0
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

    fun normalizeNutrientSymbol(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        // Убираем слово "Витамин " в начале
        if (s.lowercase().startsWith("витамин ")) {
            s = s.substring(8).trim()
        }
        val l = s.lowercase().replace("-", "").replace(" ", "")
        when {
            l == "кальций" || l == "ca" -> return "Ca"
            l == "железо" || l == "fe" -> return "Fe"
            l == "магний" || l == "mg" -> return "Mg"
            l == "калий" || l == "k" || l == "к" -> return "K"
            l == "фосфор" || l == "p" || l == "р" -> return "P"
            l == "натрий" || l == "na" -> return "Na"
            l == "цинк" || l == "zn" -> return "Zn"
            l == "соль" || l == "nacl" -> return "NaCl"
            l == "йод" || l == "i" || l == "й" -> return "I"
            l.startsWith("омега") || l.startsWith("omega") -> return when {
                l.contains("6") -> "Омега6"
                l.contains("9") -> "Омега9"
                else -> "Омега3"
            }
        }
        // Заменяем русские буквы-двойники на латинские (Е->E, С->C, В->B, А->A и т.д.)
        val homoglyphs = mapOf(
            'А' to 'A', 'а' to 'A',
            'В' to 'B', 'в' to 'B',
            'С' to 'C', 'с' to 'C',
            'Е' to 'E', 'е' to 'E',
            'К' to 'K', 'к' to 'K',
            'М' to 'M', 'м' to 'M',
            'Н' to 'H', 'н' to 'H',
            'О' to 'O', 'о' to 'O',
            'Р' to 'P', 'р' to 'P',
            'Т' to 'T', 'т' to 'T',
            'Х' to 'X', 'х' to 'X'
        )
        val mapped = s.map { homoglyphs[it] ?: it }.joinToString("")
        return when (mapped.uppercase()) {
            "A", "B1", "B2", "B3", "B5", "B6", "B7", "B9", "B12", "C", "D", "D3", "E", "PP" -> {
                if (mapped.equals("D3", ignoreCase = true)) "D" else mapped.uppercase()
            }
            "CA" -> "Ca"
            "FE" -> "Fe"
            "MG" -> "Mg"
            "NA" -> "Na"
            "ZN" -> "Zn"
            "NACL" -> "NaCl"
            else -> mapped
        }
    }

    private fun toShortSymbol(raw: String): String = normalizeNutrientSymbol(raw)

    private val _nutrientNorms = MutableStateFlow(loadNutrientNorms())
    val nutrientNorms: StateFlow<List<NutrientNorm>> = _nutrientNorms.asStateFlow()

    private fun loadNutrientNorms(): List<NutrientNorm> {
        val raw = prefs.getString("nutrient_norms_json", null) ?: return defaultNorms
        return try {
            val arr = JSONArray(raw)
            val loaded = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                NutrientNorm(o.getString("name"), o.getDouble("norm").toFloat(), o.optString("unit", "мг"), o.optBoolean("enabled", true))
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

    private val _userProfile = MutableStateFlow(loadUserProfile())
    val userProfile: StateFlow<UserProfile> = _userProfile.asStateFlow()

    private fun loadUserProfile(): UserProfile {
        val bfVal = prefs.getFloat("profile_bf", -1f)
        val savedDob = prefs.getLong("profile_birth_date", Long.MIN_VALUE)
        val dobMillis = if (savedDob != Long.MIN_VALUE) {
            savedDob
        } else {
            val legacyAge = prefs.getInt("profile_age", 35).coerceIn(14, 110)
            Calendar.getInstance().apply { add(Calendar.YEAR, -legacyAge) }.timeInMillis
        }
        return UserProfile(
            isMale = prefs.getBoolean("profile_is_male", true),
            birthDateMillis = dobMillis,
            heightCm = prefs.getFloat("profile_height", 178f),
            weightKg = prefs.getFloat("profile_weight", 80f),
            bodyFatPercent = if (bfVal >= 0f) bfVal else null,
            activityLevel = prefs.getInt("profile_activity", 1).coerceIn(0, 3)
        )
    }

    fun saveUserProfile(profile: UserProfile) {
        prefs.edit()
            .putBoolean("profile_is_male", profile.isMale)
            .putLong("profile_birth_date", profile.birthDateMillis)
            .putFloat("profile_height", profile.heightCm.coerceIn(100f, 240f))
            .putFloat("profile_weight", profile.weightKg.coerceIn(30f, 300f))
            .putFloat("profile_bf", profile.bodyFatPercent?.coerceIn(3f, 65f) ?: -1f)
            .putInt("profile_activity", profile.activityLevel.coerceIn(0, 3))
            .apply()
        _userProfile.value = profile
    }

    fun computeProfileMetrics(profile: UserProfile): ProfileMetrics {
        val hMeters = (profile.heightCm / 100f).coerceAtLeast(1.0f)
        val bmi = profile.weightKg / (hMeters * hMeters)
        val isEst = profile.bodyFatPercent == null
        // Если % жира не введён вручную, оцениваем по формуле Deurenberg (ИМТ + возраст + пол)
        val bf = (profile.bodyFatPercent ?: (1.20f * bmi + 0.23f * profile.age - 10.8f * (if (profile.isMale) 1f else 0f) - 5.4f))
            .coerceIn(5f, 60f)
        val lbm = (profile.weightKg * (1f - bf / 100f)).coerceAtLeast(25f)
        // Формула Кэтча — МакАрдла по тощей массе тела
        val bmr = (370f + 21.6f * lbm).toInt()
        val mult = when (profile.activityLevel) {
            0 -> 1.20f
            1 -> 1.375f
            2 -> 1.55f
            else -> 1.725f
        }
        val tdee = (bmr * mult).toInt()
        return ProfileMetrics(
            usedBodyFatPct = kotlin.math.round(bf * 10f) / 10f,
            isBodyFatEstimated = isEst,
            lbmKg = kotlin.math.round(lbm * 10f) / 10f,
            bmrKcal = bmr,
            tdeeKcal = tdee
        )
    }

    fun calculatePersonalizedNorms(profile: UserProfile, currentNorms: List<NutrientNorm>): List<NutrientNorm> {
        val metrics = computeProfileMetrics(profile)
        val lbm = metrics.lbmKg
        val actBoost = when (profile.activityLevel) {
            0 -> 0.00f
            1 -> 0.08f
            2 -> 0.16f
            else -> 0.24f
        }
        fun rInt(v: Float): Float = kotlin.math.round(v).coerceAtLeast(1f)
        fun r1(v: Float): Float = (kotlin.math.round(v * 10f) / 10f).coerceAtLeast(0.1f)

        val calculatedMap = linkedMapOf(
            "Клетчатка" to (rInt(metrics.tdeeKcal / 1000f * 14f) to "г"),
            "Ca" to ((if (profile.age >= 51) 1200f else 1000f) to "мг"),
            "Fe" to ((if (profile.isMale) rInt(10f * (1f + actBoost * 0.5f)) else if (profile.age < 51) 18f else 10f) to "мг"),
            "Mg" to (rInt(lbm * (if (profile.isMale) 6.0f else 5.8f) * (1f + actBoost)) to "мг"),
            "K" to (rInt(lbm * 54f * (1f + actBoost * 0.6f)) to "мг"),
            "P" to (rInt(lbm * 12.3f) to "мг"),
            "Zn" to (rInt((if (profile.isMale) 12f else 9f) * (1f + actBoost * 0.6f)) to "мг"),
            "I" to (150f to "мкг"),
            "NaCl" to (r1(5.0f + if (profile.activityLevel >= 2) 1.0f else 0f) to "г"),
            "Na" to (rInt(2000f + if (profile.activityLevel >= 2) 400f else 0f) to "мг"),
            "D" to ((if (profile.age >= 65) 20f else 15f) to "мкг"),
            "C" to (rInt((if (profile.isMale) 95f else 80f) * (1f + actBoost * 0.8f)) to "мг"),
            "A" to ((if (profile.isMale) 900f else 700f) to "мкг"),
            "E" to (15f to "мг"),
            "B1" to (r1(1.5f * (1f + actBoost)) to "мг"),
            "B2" to (r1(1.8f * (1f + actBoost)) to "мг"),
            "B3" to (rInt((if (profile.isMale) 18f else 15f) * (1f + actBoost)) to "мг"),
            "B6" to (r1(2.0f * (1f + actBoost)) to "мг"),
            "B9" to (400f to "мкг"),
            "B12" to (3.0f to "мкг"),
            "Омега3" to (r1(1.2f * (1f + actBoost * 0.5f)) to "г")
        )

        val result = mutableListOf<NutrientNorm>()
        val handledSymbols = mutableSetOf<String>()

        for (existing in currentNorms) {
            val sym = toShortSymbol(existing.name)
            val calc = calculatedMap[sym]
            if (calc != null) {
                result.add(existing.copy(dailyNorm = calc.first, unit = calc.second))
                handledSymbols.add(sym)
            } else {
                result.add(existing)
            }
        }
        for ((sym, pair) in calculatedMap) {
            if (sym !in handledSymbols) {
                result.add(NutrientNorm(name = sym, dailyNorm = pair.first, unit = pair.second, enabled = true))
            }
        }
        return result
    }

    fun saveNutrientNorms(list: List<NutrientNorm>) {
        val valid = list.filter { it.name.isNotBlank() && it.dailyNorm > 0f }
        val arr = JSONArray()
        valid.forEach { n ->
            arr.put(JSONObject().apply {
                put("name", n.name.trim())
                put("norm", n.dailyNorm.toDouble())
                put("unit", n.unit.trim().ifBlank { "мг" })
                put("enabled", n.enabled)
            })
        }
        prefs.edit().putString("nutrient_norms_json", arr.toString()).apply()
        _nutrientNorms.value = valid
    }

    // 0 = Съедено / норма, 1 = Усвоено / норма, 2 = Усвоено / съедено / норма
    private val _nutrientDisplayMode = MutableStateFlow(
        prefs.getInt("nutrient_display_mode", if (prefs.getBoolean("use_bioavailability", false)) 1 else 0)
    )
    val nutrientDisplayMode: StateFlow<Int> = _nutrientDisplayMode.asStateFlow()

    fun setNutrientDisplayMode(mode: Int) {
        val safeMode = mode.coerceIn(0, 2)
        prefs.edit().putInt("nutrient_display_mode", safeMode).apply()
        _nutrientDisplayMode.value = safeMode
    }

    private val _showNutrientProgressFill = MutableStateFlow(prefs.getBoolean("show_nutrient_progress_fill", true))
    val showNutrientProgressFill: StateFlow<Boolean> = _showNutrientProgressFill.asStateFlow()

    fun setShowNutrientProgressFill(enabled: Boolean) {
        prefs.edit().putBoolean("show_nutrient_progress_fill", enabled).apply()
        _showNutrientProgressFill.value = enabled
    }
    private fun detectChemForm(product: Product): SupplementChemForm? {
        if (product.recipeJson.contains("chemFormId")) {
            try {
                val id = JSONObject(product.recipeJson).optString("chemFormId", "")
                SUPPLEMENT_CHEM_FORMS.firstOrNull { it.id == id }?.let { return it }
            } catch (_: Exception) {}
        }
        val l = product.name.lowercase()
        return when {
            l.contains("бисглицинат") || l.contains("глицинат") || l.contains("bisglycinate") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_bisglycinate" }
            l.contains("треонат") || l.contains("threonate") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_l_threonate" }
            l.contains("таурат") || l.contains("taurate") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_taurate" }
            l.contains("малат") || l.contains("malate") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_malate" }
            l.contains("цитрат") || l.contains("citrate") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_citrate" }
            l.contains("лактат") || l.contains("хлорид магн") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_lactate" }
            l.contains("dl-аспар") || l.contains("dl-aspar") || l.contains("аспаркам") || l.contains("панангин") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_aspartate_dl" }
            l.contains("аспар") || l.contains("aspar") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_aspartate_l" }
            l.contains("оксид магн") || l.contains("oxide") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_oxide" }
            l.contains("сульфат магн") || l.contains("магнез") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "mg_sulfate" }
            l.contains("dl-альфа") || l.contains("dl-alpha") || l.contains("dl-токоферол") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "vit_e_dl" }
            l.contains("этилов") || l.contains("ethyl") || l.contains("ee") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "omega3_ee" }
            l.contains("омега") || l.contains("omega") || l.contains("fish oil") || l.contains("рыбий жир") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "omega3_tg" }
            l.contains("цитрат кальц") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "ca_citrate" }
            l.contains("карбонат кальц") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "ca_carbonate" }
            l.contains("бисглицинат железа") || l.contains("хелат железа") ->
                SUPPLEMENT_CHEM_FORMS.first { it.id == "fe_bisglycinate" }
            else -> null
        }
    }

    private fun classifyProductMacros(product: Product): Triple<Double, Double, Pair<Double, Double>> {
        // Возвращает:
        // first = доля животного белка (0.0..1.0)
        // second = доля животного жира (0.0..1.0)
        // third = Pair(доля_фруктозы_в_углеводах, доля_глюкозы_лактозы_в_углеводах) — остаток = сложные углеводы
        val l = product.name.lowercase()
        val isFish = listOf("рыб", "лосос", "семг", "форел", "скумбр", "сельд", "треск", "минтай", "хек", "тунец", "креветк", "кальмар", "морепродукт", "икр", "омега").any { l.contains(it) }
        val isAnimal = isFish || listOf(
            "мяс", "говядин", "свинин", "баранин", "телятин", "фарш", "печен",
            "куриц", "индейк", "грудк", "филе", "утк", "колбас", "сосиск",
            "яйц", "творог", "сыр", "молок", "кефир", "йогурт", "сметан", "сливк", "масло сливоч", "сырник"
        ).any { l.contains(it) }

        val animalProtShare = if (isAnimal) 1.0 else 0.0
        // Рыбий жир относим к ненасыщенным/морским (полезным наравне с растительными), сухопутные животные — к животным жирам
        val animalFatShare = if (isAnimal && !isFish) 1.0 else 0.0

        val isFruitOrHoney = listOf(
            "яблок", "банан", "груш", "мандарин", "апельсин", "виноград", "киви",
            "клубник", "малин", "черник", "смородин", "вишн", "черешн", "ягод",
            "изюм", "кураг", "чернослив", "финик", "инжир", "мёд", "мед ", "сок", "персик", "абрикос", "слив", "арбуз", "дын"
        ).any { l.contains(it) }

        val isSweetOrSugar = listOf(
            "сахар", "конфет", "шоколад", "печенье", "торт", "пирож", "варен", "джем",
            "зефир", "мармелад", "морожен", "сгущен", "батончик", "выпечк", "булк", "пряник", "вафл", "халв", "пастил"
        ).any { l.contains(it) }

        val isDairy = listOf("молок", "кефир", "йогурт", "творог", "сметан", "ряженк", "сливк").any { l.contains(it) }

        val sugarSplit = when {
            l.contains("мёд") || l.contains("мед ") -> 0.52 to 0.45 // ~52% фруктоза, ~45% глюкоза
            isFruitOrHoney -> 0.55 to 0.30 // Во фруктах/ягодах ~55% углеводов — фруктоза, ~30% глюкоза, ~15% крахмал
            isSweetOrSugar -> 0.40 to 0.40 // Обычный сахар (сахароза) = 50% фруктоза + 50% глюкоза (~80% сахаров в изделии)
            isDairy -> 0.0 to 0.95 // Молочный сахар (лактоза -> глюкоза/галактоза, без фруктозы)
            else -> 0.03 to 0.07 // Крупы, макароны, хлеб, картофель, овощи: ~90% сложные углеводы (крахмал)
        }
        return Triple(animalProtShare, animalFatShare, sugarSplit)
    }

    private fun getEffectiveNormFactor(nutrientSymbol: String): Float {
        // Коэффициент перевода официальной валовой нормы ("съедено") в реальную физиологическую потребность ("усвоено")
        return when (nutrientSymbol) {
            "Fe" -> 0.11f      // 14 мг валовых -> ~1.5 мг чистого усвоенного железа
            "Ca" -> 0.35f      // 1000 мг -> ~350 мг усвоенного кальция
            "Mg" -> 0.40f      // 400 мг -> ~160 мг усвоенного магния
            "Zn" -> 0.30f      // 12 мг -> ~3.6 мг усвоенного цинка
            "B12" -> 0.50f     // 3 мкг -> ~1.5 мкг усвоенного B12
            "P" -> 0.65f       // 800 мг -> ~520 мг усвоенного фосфора
            "A" -> 0.75f
            "D", "E", "C" -> 0.80f
            "B1", "B2", "B3", "B6" -> 0.75f
            "B9" -> 0.65f
            "K", "I", "Омега3" -> 0.90f
            "Na", "NaCl", "Омега6", "Омега6", "Омега9" -> 0.95f
            else -> 0.80f
        }
    }

    private fun getTrueAbsorptionFactor(
        product: Product,
        nutrientSymbol: String,
        hasVitCSynergy: Boolean,
        hasFatSynergy: Boolean
    ): Double {
        val l = product.name.lowercase()
        val chiralityFactor = if (Regex("\\bdl[-\\s]").containsMatchIn(l)) 0.5 else 1.0

        val chemForm = detectChemForm(product)
        if (chemForm != null && (chemForm.targetSymbol == nutrientSymbol || chemForm.targetSymbol == "ALL")) {
            val baseFactor = if (chemForm.id == "elemental_direct") 1.0 else (chemForm.elementalShare * chemForm.absorptionRate)
            return baseFactor * chiralityFactor
        }

        val isMeatOrLiver = listOf(
            "мяс", "говядин", "свинин", "баранин", "телятин", "фарш", "печен",
            "куриц", "индейк", "грудк", "филе", "утк", "колбас", "сосиск"
        ).any { l.contains(it) }

        val isFishOrSeafood = listOf(
            "рыб", "лосос", "семг", "форел", "скумбр", "сельд", "треск", "минтай",
            "хек", "тунец", "креветк", "кальмар", "морепродукт", "икр"
        ).any { l.contains(it) }

        val isDairyOrEgg = listOf(
            "яйц", "творог", "сыр", "молок", "кефир", "йогурт", "сметан", "сливк", "масло сливоч"
        ).any { l.contains(it) }

        val isCruciferous = listOf("брокколи", "пекинск", "капуст", "руккол").any { l.contains(it) }
        val isHighOxalateOrPhytate = listOf(
            "шпинат", "щавел", "орех", "миндал", "фундук", "грецк", "арахис",
            "семеч", "греч", "овсян", "геркулес", "отруб", "хлеб"
        ).any { l.contains(it) }

        val baseAbsorption = when (nutrientSymbol) {
            "Fe" -> when {
                false -> 0.25
                isMeatOrLiver || isFishOrSeafood -> 0.25
                else -> if (hasVitCSynergy) 0.09 else 0.05
            }
            "Ca" -> when {
                false -> 0.35
                isCruciferous -> 0.50
                isDairyOrEgg || isFishOrSeafood -> 0.32
                l.contains("шпинат") || l.contains("щавел") -> 0.05
                isHighOxalateOrPhytate -> 0.15
                else -> 0.25
            }
            "Mg" -> when {
                false -> 0.40
                isHighOxalateOrPhytate -> 0.25
                else -> 0.38
            }
            "Zn" -> if (isMeatOrLiver || isFishOrSeafood || isDairyOrEgg) 0.35 else 0.15
            "Омега3" -> if (isFishOrSeafood) 0.90 else 0.10
            "Омега6", "Омега9" -> 0.95
            "A" -> {
                val rawA = if (isMeatOrLiver || isDairyOrEgg || isFishOrSeafood) 0.80 else 0.20
                if (hasFatSynergy) (rawA * 1.25).coerceAtMost(0.95) else rawA
            }
            "D", "E" -> if (hasFatSynergy) 0.90 else 0.70
            "C" -> 0.80
            "B1", "B2", "B6" -> 0.75
            "B12" -> 0.50
            "I" -> 0.90
            "K" -> 0.85
            "P" -> if (isHighOxalateOrPhytate) 0.40 else 0.70
            "Na", "NaCl" -> 0.95
            else -> 0.80
        }

        return baseAbsorption * chiralityFactor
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
            val ozonOrWb = parser.parseOzonOrWbSharedText(text)
            val parsed = ozonOrWb ?: parser.parseSharedUrl(text)
            _isParsingIncoming.value = false
            _incomingParsedProduct.value = parsed
        }
    }

    fun refreshAllProductsNutrients(onProgress: (Int, Int) -> Unit, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            val allProds = products.value
                .filter { it.usageCount >= 0 && !it.isPieces }
                .sortedBy { if (it.getRecipeData().second.isNotEmpty()) 1 else 0 }
                .toMutableList()
            val total = allProds.size
            var updatedCount = 0

            allProds.forEachIndexed { idx, prod ->
                onProgress(idx + 1, total)
                val (savedFinalW, recipeIngs) = prod.getRecipeData()
                if (recipeIngs.isNotEmpty()) {
                    val rawW = recipeIngs.sumOf { it.weightGrams.toDouble() }.toFloat()
                    val finalW = savedFinalW?.takeIf { it > 0f } ?: rawW
                    if (finalW > 0f) {
                        var sumFiber = 0f
                        val nutrGrams = linkedMapOf<String, Pair<Double, String>>()
                        for (ing in recipeIngs) {
                            val base = allProds.firstOrNull { it.id == ing.productId }
                                ?: allProds.firstOrNull { it.name.equals(ing.productName, ignoreCase = true) }
                            if (base != null && ing.weightGrams > 0f) {
                                val r = ing.weightGrams / 100f
                                val baseFiber = if (base.fiberPer100 > 0f) base.fiberPer100 else parser.calculateRecipeFiber(base.name)
                                sumFiber += baseFiber * r
                                val baseNutrs = base.getNutrientsList().ifEmpty { parser.calculateRecipeNutrients(base.name) }
                                baseNutrs.forEach { n ->
                                    val sym = normalizeNutrientSymbol(n.name)
                                    val u = n.unit.trim().ifBlank { "мг" }
                                    val gVal = (n.amountPer100 * r).toDouble() * unitToGramsFactor(u)
                                    val prev = nutrGrams[sym]
                                    if (prev == null) nutrGrams[sym] = gVal to u
                                    else nutrGrams[sym] = (prev.first + gVal) to prev.second
                                }
                            }
                        }
                        val factor = 100f / finalW
                        val rebuiltNutrients = nutrGrams.mapNotNull { (sym, pair) ->
                            val (gTotal, unit) = pair
                            val uFactor = unitToGramsFactor(unit)
                            val per100 = if (uFactor > 0.0) ((gTotal / uFactor) * factor).toFloat() else 0f
                            if (per100 >= 0.01f) NutrientItem(sym, (kotlin.math.round(per100 * 100f) / 100f), unit) else null
                        }
                        val rebuiltFiber = kotlin.math.round(sumFiber * factor * 10f) / 10f
                        val updatedProd = prod.copy(
                            fiberPer100 = rebuiltFiber,
                            extraNutrients = Product.nutrientsToJson(rebuiltNutrients)
                        )
                        allProds[idx] = updatedProd
                        dao.updateProduct(updatedProd)
                        updatedCount++
                    }
                    return@forEachIndexed
                }
                val existingList = prod.getNutrientsList().toMutableList()
                val existingNames = existingList.map { normalizeNutrientSymbol(it.name).lowercase() }.toMutableSet()

                val guessedLocal = parser.calculateRecipeNutrients(prod.name)
                val guessedFiber = parser.calculateRecipeFiber(prod.name)

                var changed = false

                for (locItem in guessedLocal) {
                    val normSym = normalizeNutrientSymbol(locItem.name)
                    val existingIdx = existingList.indexOfFirst { normalizeNutrientSymbol(it.name).equals(normSym, ignoreCase = true) }
                    if (existingIdx != -1) {
                        val oldItem = existingList[existingIdx]
                        if (kotlin.math.abs(oldItem.amountPer100 - locItem.amountPer100) > 0.01f || oldItem.unit != locItem.unit) {
                            existingList[existingIdx] = locItem.copy(name = normSym)
                            changed = true
                        }
                    } else {
                        existingList.add(locItem.copy(name = normSym))
                        existingNames.add(normSym.lowercase())
                        changed = true
                    }
                }

                if (guessedLocal.size < 4) {
                    val online = parser.lookupProductOnlineByName(prod.name)
                    if (online != null) {
                        for (onlItem in online.nutrients) {
                            val normSym = normalizeNutrientSymbol(onlItem.name)
                            if (normSym.lowercase() !in existingNames) {
                                existingList.add(onlItem.copy(name = normSym))
                                existingNames.add(normSym.lowercase())
                                changed = true
                            }
                        }
                    }
                }

                val newFiber = if (prod.fiberPer100 <= 0f && guessedFiber > 0f) {
                    changed = true
                    guessedFiber
                } else {
                    prod.fiberPer100
                }

                if (changed) {
                    dao.updateProduct(
                        prod.copy(
                            fiberPer100 = newFiber,
                            extraNutrients = Product.nutrientsToJson(existingList)
                        )
                    )
                    updatedCount++
                }
            }
            onComplete(updatedCount)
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

    val dailySummary: StateFlow<DailySummary> = combine(selectedDayDiary, _nutrientNorms, _nutrientDisplayMode) { list, norms, displayMode ->
        val useBio = displayMode == 1 || displayMode == 2
        var kcal = 0f; var p = 0f; var f = 0f; var c = 0f; var totalFiber = 0f
        var animalP = 0f; var plantP = 0f; var bioP = 0f
        var animalF = 0f; var plantF = 0f
        var complexC = 0f; var glucoseC = 0f; var fructoseC = 0f
        val protSources = linkedMapOf<Int, Pair<String, Float>>()
        val fatSources = linkedMapOf<Int, Pair<String, Float>>()
        val carbSources = linkedMapOf<Int, Pair<String, Float>>()

        var dayVitCMg = 0.0
        list.forEach { item ->
            val r = item.entry.gramsConsumed / 100f
            item.product.getNutrientsList().forEach { n ->
                if (toShortSymbol(n.name) == "C") {
                    dayVitCMg += (n.amountPer100 * r).toDouble() * unitToGramsFactor(n.unit) * 1000.0
                }
            }
        }
        val dayFatTotal = list.sumOf { (it.product.fatPer100 * (it.entry.gramsConsumed / 100f)).toDouble() }
        val hasVitCSynergy = dayVitCMg >= 20.0
        val hasFatSynergy = dayFatTotal >= 10.0

        val nutrientGramsMap = linkedMapOf<String, Triple<Double, Double, String>>()
        // Карта источников: sym -> (productId -> Triple(productName, absorbedGrams, rawGrams))
        val sourceGramsMap = linkedMapOf<String, LinkedHashMap<Int, Triple<String, Double, Double>>>()

        list.forEach { item ->
            val r = item.entry.gramsConsumed / 100f
            val itemP = item.product.proteinPer100 * r
            val itemF = item.product.fatPer100 * r
            val itemC = item.product.carbsPer100 * r
            kcal += item.product.kcalPer100 * r
            p += itemP
            f += itemF
            c += itemC
            totalFiber += item.product.fiberPer100 * r

            val (aProtShare, aFatShare, sugarSplit) = classifyProductMacros(item.product)
            val aP = (itemP * aProtShare).toFloat()
            val pP = (itemP * (1.0 - aProtShare)).toFloat()
            animalP += aP
            plantP += pP
            // Коэффициент DIAAS: животные белки ~95%, растительные ~65%
            bioP += (aP * 0.95f) + (pP * 0.65f)

            animalF += (itemF * aFatShare).toFloat()
            plantF += (itemF * (1.0 - aFatShare)).toFloat()

            val fruc = (itemC * sugarSplit.first).toFloat()
            val gluc = (itemC * sugarSplit.second).toFloat()
            val comp = (itemC - fruc - gluc).coerceAtLeast(0f)
            fructoseC += fruc
            glucoseC += gluc
            complexC += comp

            if (itemP > 0.05f) {
                val prev = protSources[item.product.id]
                protSources[item.product.id] = item.product.name to ((prev?.second ?: 0f) + itemP)
            }
            if (itemF > 0.05f) {
                val prev = fatSources[item.product.id]
                fatSources[item.product.id] = item.product.name to ((prev?.second ?: 0f) + itemF)
            }
            if (itemC > 0.05f) {
                val prev = carbSources[item.product.id]
                carbSources[item.product.id] = item.product.name to ((prev?.second ?: 0f) + itemC)
            }

            item.product.getNutrientsList().forEach { n ->
                val sym = toShortSymbol(n.name)
                if (!sym.equals("Клетчатка", ignoreCase = true)) {
                    val u = n.unit.trim().ifBlank { "мг" }
                    val rawGrams = (n.amountPer100 * r).toDouble() * unitToGramsFactor(u)
                    val bioFactor = if (useBio) getTrueAbsorptionFactor(item.product, sym, hasVitCSynergy, hasFatSynergy) else 1.0
                    val absorbedGrams = rawGrams * bioFactor

                    val prev = nutrientGramsMap[sym]
                    if (prev == null) {
                        nutrientGramsMap[sym] = Triple(absorbedGrams, rawGrams, u)
                    } else {
                        nutrientGramsMap[sym] = Triple(prev.first + absorbedGrams, prev.second + rawGrams, prev.third)
                    }

                    if (rawGrams > 0.0) {
                        val prodSources = sourceGramsMap.getOrPut(sym) { linkedMapOf() }
                        val prevSrc = prodSources[item.product.id]
                        if (prevSrc == null) {
                            prodSources[item.product.id] = Triple(item.product.name, absorbedGrams, rawGrams)
                        } else {
                            prodSources[item.product.id] = Triple(prevSrc.first, prevSrc.second + absorbedGrams, prevSrc.third + rawGrams)
                        }
                    }
                }
            }
        }

        val totals = nutrientGramsMap.mapNotNull { (sym, triple) ->
            val (absorbedGrams, rawGrams, fallbackUnit) = triple
            val matchedNormObj = norms.firstOrNull { toShortSymbol(it.name).equals(sym, ignoreCase = true) }
            if (matchedNormObj != null && !matchedNormObj.enabled) return@mapNotNull null
            val targetUnit = matchedNormObj?.unit?.trim()?.ifBlank { fallbackUnit } ?: fallbackUnit
            val convertedAbsorbed = fromGramsToUnit(absorbedGrams, targetUnit)
            val convertedRaw = fromGramsToUnit(rawGrams, targetUnit)
            val baseDailyNorm = matchedNormObj?.dailyNorm ?: when (sym) {
                "B3" -> 18f
                "B9" -> 400f
                else -> null
            }
            val effectiveDailyNorm = baseDailyNorm?.let { rawNorm ->
                if (useBio) rawNorm * getEffectiveNormFactor(sym) else rawNorm
            }

            val top3 = sourceGramsMap[sym]?.values
                ?.map { (pName, absG, rawG) ->
                    NutrientSourceEntry(
                        productName = pName,
                        absorbedAmount = fromGramsToUnit(absG, targetUnit),
                        rawAmount = fromGramsToUnit(rawG, targetUnit)
                    )
                }
                ?.filter { it.rawAmount >= 0.05f || it.absorbedAmount >= 0.05f }
                ?.sortedByDescending { if (useBio) it.absorbedAmount else it.rawAmount }
                ?.take(5) ?: emptyList()

            DailyNutrientTotal(sym, convertedAbsorbed, convertedRaw, effectiveDailyNorm, targetUnit, top3)
        }.sortedWith(compareBy({ getNutrientCategoryRank(it.name) }, { it.name.lowercase() }))

        val topP = protSources.values.sortedByDescending { it.second }.take(3).map { MacroSourceEntry(it.first, it.second) }
        val topF = fatSources.values.sortedByDescending { it.second }.take(3).map { MacroSourceEntry(it.first, it.second) }
        val topC = carbSources.values.sortedByDescending { it.second }.take(3).map { MacroSourceEntry(it.first, it.second) }
        DailySummary(
            totalKcal = kcal,
            totalProtein = p,
            totalFat = f,
            totalCarbs = c,
            totalFiber = totalFiber,
            animalProtein = animalP,
            plantProtein = plantP,
            bioProtein = bioP,
            animalFat = animalF,
            plantOrMarineFat = plantF,
            complexCarbs = complexC,
            glucoseCarbs = glucoseC,
            fructoseCarbs = fructoseC,
            topProteinSources = topP,
            topFatSources = topF,
            topCarbSources = topC,
            nutrients = totals
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailySummary())

    fun addQuickCalories(kcalAmount: Float, label: String = "") {
        if (kcalAmount <= 0f) return
        viewModelScope.launch {
            val cleanTitle = label.trim().ifBlank { "Быстрые калории" }
            // Ищем или создаём продукт с указанным названием и 100 ккал/100г, либо используем отдельную запись
            val existing = dao.getAllProductsSync().firstOrNull {
                it.name.equals(cleanTitle, ignoreCase = true) && it.kcalPer100 == 100f && it.proteinPer100 == 0f && it.fatPer100 == 0f && it.carbsPer100 == 0f
            }
            val prodId = existing?.id ?: dao.insertProduct(
                Product(
                    name = cleanTitle,
                    kcalPer100 = 100f,
                    proteinPer100 = 0f,
                    fatPer100 = 0f,
                    carbsPer100 = 0f,
                    usageCount = -1 // не поднимаем в топ частых продуктов
                )
            ).toInt()

            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                timeInMillis = _selectedDateMillis.value
                set(Calendar.HOUR_OF_DAY, now.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, now.get(Calendar.MINUTE))
                set(Calendar.SECOND, now.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, now.get(Calendar.MILLISECOND))
            }
            // При 100 ккал на 100 г количество "граммов" численно равно введённым ккал
            dao.insertDiaryEntry(DiaryEntry(productId = prodId, gramsConsumed = kcalAmount, timestamp = target.timeInMillis))
        }
    }

    private val _voiceInputAutoStart = MutableStateFlow(prefs.getBoolean("voice_input_auto_start", false))
    val voiceInputAutoStart: StateFlow<Boolean> = _voiceInputAutoStart.asStateFlow()

    private val _voiceFeedbackTtsEnabled = MutableStateFlow(prefs.getBoolean("voice_feedback_tts", true))
    val voiceFeedbackTtsEnabled: StateFlow<Boolean> = _voiceFeedbackTtsEnabled.asStateFlow()

    private val _ttsEnginePackage = MutableStateFlow(prefs.getString("tts_engine_pkg", "") ?: "")
    val ttsEnginePackage: StateFlow<String> = _ttsEnginePackage.asStateFlow()

    private val _ttsPitch = MutableStateFlow(prefs.getFloat("tts_pitch", 1.0f))
    val ttsPitch: StateFlow<Float> = _ttsPitch.asStateFlow()

    private val _ttsSpeed = MutableStateFlow(prefs.getFloat("tts_speed", 1.0f))
    val ttsSpeed: StateFlow<Float> = _ttsSpeed.asStateFlow()

    private val _opusStatusMessage = MutableStateFlow<String?>(null)
    val opusStatusMessage: StateFlow<String?> = _opusStatusMessage.asStateFlow()

    private val _isGeneratingOpus = MutableStateFlow(false)
    val isGeneratingOpus: StateFlow<Boolean> = _isGeneratingOpus.asStateFlow()

    fun setOpusGenerationState(generating: Boolean, status: String?) {
        _isGeneratingOpus.value = generating
        _opusStatusMessage.value = status
    }

    fun setTtsEnginePackage(pkg: String) {
        prefs.edit().putString("tts_engine_pkg", pkg).apply()
        _ttsEnginePackage.value = pkg
    }

    fun setTtsPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.2f)
        prefs.edit().putFloat("tts_pitch", clamped).apply()
        _ttsPitch.value = clamped
    }

    fun setTtsSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.6f, 1.6f)
        prefs.edit().putFloat("tts_speed", clamped).apply()
        _ttsSpeed.value = clamped
    }

    private val _isVoiceListening = MutableStateFlow(prefs.getBoolean("voice_input_auto_start", false))
    val isVoiceListening: StateFlow<Boolean> = _isVoiceListening.asStateFlow()

    private val _lastVoiceFeedback = MutableStateFlow<String?>(null)
    val lastVoiceFeedback: StateFlow<String?> = _lastVoiceFeedback.asStateFlow()

    private val _lastVoiceSuccess = MutableStateFlow(false)
    val lastVoiceSuccess: StateFlow<Boolean> = _lastVoiceSuccess.asStateFlow()

    private val _voiceSpeakEvent = MutableStateFlow<VoiceSpeechRequest?>(null)
    val voiceSpeakEvent: StateFlow<VoiceSpeechRequest?> = _voiceSpeakEvent.asStateFlow()

    fun setVoiceInputAutoStart(enabled: Boolean) {
        prefs.edit().putBoolean("voice_input_auto_start", enabled).apply()
        _voiceInputAutoStart.value = enabled
        _isVoiceListening.value = enabled
    }

    fun appendVoiceSourceTag(tag: String) {
        val cur = _lastVoiceFeedback.value ?: return
        if (!cur.endsWith("]")) {
            _lastVoiceFeedback.value = "$cur [$tag]"
        }
    }

    fun speakTestPhrase(phrase: String) {
        _voiceSpeakEvent.value = VoiceSpeechRequest(fallbackText = phrase)
    }

    fun setVoiceFeedbackTtsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("voice_feedback_tts", enabled).apply()
        _voiceFeedbackTtsEnabled.value = enabled
    }

    fun setVoiceListening(active: Boolean) {
        _isVoiceListening.value = active
        if (!active) {
            _lastVoiceFeedback.value = null
            _lastVoiceSuccess.value = false
        }
    }

    private fun phoneticNormalize(word: String): String {
        var w = word.lowercase().replace('ё', 'е').trim()
        // Сводим беглые гласные и окончания ед./мн. числа ("огурец" / "огурцы", "фриллис" / "фрилес")
        w = w.replace("ец", "ц").replace("иц", "ц")
        w = w.replace("лл", "л").replace("сс", "с").replace("нн", "н").replace("тт", "т").replace("мм", "м").replace("пп", "п")
        w = w.replace('е', 'и').replace('я', 'и').replace('ы', 'и').replace('о', 'а').replace('ю', 'у')
        val suffixes = listOf("ами", "ями", "ов", "ев", "ей", "ий", "ый", "ой", "ая", "яя", "ое", "ее", "ие", "ые", "ом", "ем", "ах", "ях", "ам", "ям", "у", "ю", "а", "я", "и", "е")
        for (suf in suffixes) {
            if (w.length > suf.length + 2 && w.endsWith(suf)) {
                w = w.dropLast(suf.length)
                break
            }
        }
        return w
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) prev else 1 + minOf(prev, dp[j], dp[j - 1])
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun formatSpokenAmount(valNum: Float, unitNominative: String, unitGenitiveSg: String, unitGenitivePl: String): String {
        val intPart = valNum.toInt()
        if (valNum % 1f == 0f) {
            val mod100 = intPart % 100
            val mod10 = intPart % 10
            val word = when {
                mod100 in 11..14 -> unitGenitivePl
                mod10 == 1 -> unitNominative
                mod10 in 2..4 -> unitGenitiveSg
                else -> unitGenitivePl
            }
            return "$intPart $word"
        }
        return "${String.format(java.util.Locale.US, "%.1f", valNum).replace('.', ',')} $unitGenitiveSg"
    }

    fun processVoiceCommand(
        rawTranscript: String,
        onStopListening: () -> Unit,
        onCloseApp: () -> Unit
    ) {
        val norm = rawTranscript.lowercase().replace('ё', 'е').trim()
        if (norm.isBlank()) return

        val closeAppPhrases = listOf(
            "стоп выход", "стоп, выход", "хватит выход", "хватит, выход",
            "закрыть приложение", "закрой приложение", "выйти из приложения", "выход из приложения"
        )
        if (closeAppPhrases.any { norm.contains(it) }) {
            _lastVoiceSuccess.value = true
            _lastVoiceFeedback.value = "Приятного аппетита! Закрываю приложение..."
            if (_voiceFeedbackTtsEnabled.value) {
                _voiceSpeakEvent.value = VoiceSpeechRequest(fallbackText = "Приятного аппетита!", specialKey = "bon_appetit")
            }
            onCloseApp()
            return
        }

        val stopPhrases = listOf(
            "стоп", "хватит", "достаточно", "окончание ввода", "закончить ввод",
            "все введено", "больше не надо", "выключи микрофон", "отключи голос"
        )
        if (stopPhrases.any { norm.contains(it) }) {
            _lastVoiceSuccess.value = true
            _lastVoiceFeedback.value = "Голосовой ввод остановлен"
            onStopListening()
            return
        }

        val addTriggers = listOf("добавить ", "добавь ", "внести ", "внеси ", "записать ", "запиши ")
        val matchedTrigger = addTriggers.firstOrNull { norm.startsWith(it) || norm.contains(" $it") }
        if (matchedTrigger == null) {
            _lastVoiceSuccess.value = false
            _lastVoiceFeedback.value = "Услышано: «$rawTranscript» (начните со слова «Добавить»)"
            return
        }

        val afterTrigger = norm.substringAfter(matchedTrigger).trim()
        if (afterTrigger.isBlank()) return

        val wordToNum = mapOf(
            "полпорции" to "0.5 порции", "половину" to "0.5", "пол" to "0.5",
            "один" to "1", "одна" to "1", "одну" to "1", "раз" to "1",
            "два" to "2", "две" to "2", "пару" to "2",
            "три" to "3", "четыре" to "4", "пять" to "5", "шесть" to "6",
            "семь" to "7", "восемь" to "8", "девять" to "9", "десять" to "10",
            "одиннадцать" to "11", "двенадцать" to "12", "тринадцать" to "13", "четырнадцать" to "14",
            "пятнадцать" to "15", "двадцать" to "20", "двадцать пять" to "25",
            "тридцать" to "30", "сорок" to "40", "пятьдесят" to "50",
            "шестьдесят" to "60", "семьдесят" to "70", "восемьдесят" to "80", "девяносто" to "90",
            "сто" to "100", "двести" to "200", "триста" to "300", "четыреста" to "400",
            "пятьсот" to "500", "шестьсот" to "600", "семьсот" to "700", "восемьсот" to "800", "девятьсот" to "900",
            "тысячу" to "1000", "тысяча" to "1000"
        )
        // Сначала склеиваем названия с цифрами ("омега 3" -> "omega3", "д 3" -> "d3", "б 12" -> "b12"),
        // чтобы цифра из названия не воспринималась как количество капсул/капель
        var tokenized = afterTrigger
            .replace(Regex("\\bомег[ауеы]?\\s*[-–]?\\s*(?:3|три)\\b"), "omega3")
            .replace(Regex("\\bомег[ауеы]?\\s*[-–]?\\s*(?:6|шесть)\\b"), "omega6")
            .replace(Regex("\\bомег[ауеы]?\\s*[-–]?\\s*(?:9|девять)\\b"), "omega9")
            .replace(Regex("\\b(?:витамин\\s+)?[дd]\\s*[-–]?\\s*(?:3|три)\\b"), "d3")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:12|двенадцать)\\b"), "b12")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:9|девять)\\b"), "b9")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:6|шесть)\\b"), "b6")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:3|три)\\b"), "b3")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:2|два)\\b"), "b2")
            .replace(Regex("\\b(?:витамин\\s+)?[бb]\\s*[-–]?\\s*(?:1|один)\\b"), "b1")

        for ((w, numStr) in wordToNum.entries.sortedByDescending { it.key.length }) {
            tokenized = tokenized.replace(Regex("\\b$w\\b"), numStr)
        }

        val qtyRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*(грамм\\w*|гр\\b|г\\b|порци\\w*|штук\\w*|шт\\b|капсул\\w*|таблет\\w*|капл\\w*|кап\\b)?")
        val matches = qtyRegex.findAll(tokenized).toList()
        val qtyMatch = matches.lastOrNull()

        val hasExplicitQty: Boolean
        var amountVal = 1f
        var isPortionUnit = false
        var productQuery = tokenized

        if (qtyMatch != null) {
            hasExplicitQty = true
            amountVal = qtyMatch.groupValues[1].replace(",", ".").toFloatOrNull() ?: 100f
            val unitWord = qtyMatch.groupValues[2]
            // Если сказано просто число без слова ("Добавить огурец 256"), это граммы (isPortionUnit = false)
            isPortionUnit = unitWord.startsWith("порци") || unitWord.startsWith("штук") || unitWord == "шт" ||
                unitWord.startsWith("капсул") || unitWord.startsWith("таблет") || unitWord.startsWith("капл") || unitWord == "кап"
            productQuery = (tokenized.substring(0, qtyMatch.range.first) + " " + tokenized.substring(qtyMatch.range.last + 1)).trim()
        } else {
            // Если число вообще не указано ("Добавить соль"), по умолчанию добавляем 1 порцию!
            hasExplicitQty = false
            amountVal = 1f
            isPortionUnit = true
        }

        val cleanQuery = productQuery
            .replace("(", " ").replace(")", " ").replace(",", " ").replace(".", " ")
            .replace("«", " ").replace("»", " ").replace("\"", " ")
            .split(" ").filter { it.isNotBlank() }.joinToString(" ")

        if (cleanQuery.isBlank()) {
            _lastVoiceSuccess.value = false
            _lastVoiceFeedback.value = "Не распознано название продукта в «$rawTranscript»"
            return
        }

        // Синонимы продуктов ("помидор" <-> "томат" и др.) + русско-латинские обозначения витаминов
        val synonymizedQuery = cleanQuery
            .replace(Regex("\\bпомидор\\w*\\b"), "томат")
            .replace(Regex("\\bчерри\\b"), "томат")

        val expandedQuery = synonymizedQuery
            .replace(Regex("\\bвитамин\\s+д\\s*3?\\b"), "d3")
            .replace(Regex("\\bвитамин\\s+d\\s*3?\\b"), "d3")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*12\\b"), "b12")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*9\\b"), "b9")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*6\\b"), "b6")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*3\\b"), "b3")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*2\\b"), "b2")
            .replace(Regex("\\bвитамин\\s+[бb]\\s*1\\b"), "b1")
            .replace(Regex("\\bвитамин\\s+[цc]\\b"), "c")
            .replace(Regex("\\bвитамин\\s+[еe]\\b"), "e")
            .replace(Regex("\\bвитамин\\s+[аa]\\b"), "a")
            .replace(Regex("\\bомега\\s*3\\b"), "omega3")

        // Определяем, не просит ли пользователь конкретный активный нутриент БАДа ("витамин д", "омега", "магний", "железо")
        val requestedNutrientSym = when {
            expandedQuery == "d3" || expandedQuery == "d" || expandedQuery == "д" || expandedQuery == "д3" -> "D"
            expandedQuery.contains("omega3") || expandedQuery.contains("омега") -> "Омега3"
            expandedQuery == "b12" -> "B12"
            expandedQuery == "b9" -> "B9"
            expandedQuery == "b6" -> "B6"
            expandedQuery == "b3" -> "B3"
            expandedQuery == "b2" -> "B2"
            expandedQuery == "b1" -> "B1"
            expandedQuery == "c" -> "C"
            expandedQuery == "e" -> "E"
            expandedQuery == "a" -> "A"
            expandedQuery.startsWith("магни") -> "Mg"
            expandedQuery.startsWith("желез") -> "Fe"
            expandedQuery.startsWith("цинк") -> "Zn"
            expandedQuery.startsWith("йод") -> "I"
            else -> null
        }

        val allProds = products.value.filter { it.usageCount >= 0 }
        val queryWords = expandedQuery.split(" ").filter { it.isNotBlank() }
        val queryPhoneticWords = queryWords.map { phoneticNormalize(it) }

        val candidates = allProds.filter { p ->
            val pNorm = p.name.lowercase().replace('ё', 'е')
                .replace(Regex("\\bпомидор\\w*\\b"), "томат")
            if (pNorm.contains(cleanQuery) || pNorm.contains(expandedQuery)) return@filter true

            // Если запрошен витамин/минерал (например "Добавить витамин Д"), ищем среди БАДов с этим активным веществом
            if (requestedNutrientSym != null && p.isPieces) {
                val hasActive = p.getNutrientsList().any {
                    normalizeNutrientSymbol(it.name).equals(requestedNutrientSym, ignoreCase = true) && it.amountPer100 > 0f
                }
                if (hasActive) return@filter true
            }

            if (queryWords.isEmpty()) return@filter false

            val prodWords = pNorm.replace("(", " ").replace(")", " ").split(" ").filter { it.isNotBlank() }
            val prodPhoneticWords = prodWords.map { phoneticNormalize(it) }

            queryPhoneticWords.all { qPhon ->
                prodPhoneticWords.any { pPhon ->
                    val maxDist = if (qPhon.length >= 7 && pPhon.length >= 7) 2 else if (qPhon.length >= 5 && pPhon.length >= 5) 1 else 0
                    pPhon == qPhon ||
                        (qPhon.length >= 3 && pPhon.startsWith(qPhon)) ||
                        (pPhon.length >= 3 && qPhon.startsWith(pPhon)) ||
                        (maxDist > 0 && levenshteinDistance(qPhon, pPhon) <= maxDist)
                }
            }
        }

        if (candidates.isEmpty()) {
            _lastVoiceSuccess.value = false
            _lastVoiceFeedback.value = "Продукт «$cleanQuery» не найден в базе"
            return
        }

        val diaryList = selectedDayDiary.value
        val selectedProduct = candidates.maxByOrNull { prod ->
            val lastDiaryTs = diaryList.filter { it.product.id == prod.id }.maxOfOrNull { it.entry.id } ?: 0
            (lastDiaryTs.toLong() * 10000L) + prod.usageCount.toLong()
        } ?: candidates.first()

        val finalGrams: Float
        val spokenPhrase: String
        val uiBadgeText: String
        val chunkAmount: Float
        val chunkUnitType: String

        if (selectedProduct.isPieces) {
            val pDose = selectedProduct.portionWeightGrams?.takeIf { it > 0f } ?: 1f
            val piecesCount = when {
                !hasExplicitQty -> pDose
                isPortionUnit && tokenized.contains("порци") -> amountVal * pDose
                else -> amountVal
            }
            finalGrams = piecesCount
            chunkAmount = piecesCount
            val isDrops = try {
                selectedProduct.recipeJson.contains("\"isDrops\":true")
            } catch (_: Exception) { false }
            chunkUnitType = if (isDrops) "d" else "s"
            val spokenQty = if (isDrops) {
                formatSpokenAmount(piecesCount, "капля", "капли", "капель")
            } else {
                formatSpokenAmount(piecesCount, "штука", "штуки", "штук")
            }
            uiBadgeText = "✓ Добавлено: ${selectedProduct.name} ($spokenQty)"
            spokenPhrase = "Продукт ${selectedProduct.name} добавлен, $spokenQty"
        } else if (isPortionUnit) {
            val pW = selectedProduct.portionWeightGrams?.takeIf { it > 0f } ?: 100f
            finalGrams = amountVal * pW
            chunkAmount = amountVal
            chunkUnitType = "p"
            val spokenPortions = formatSpokenAmount(amountVal, "порция", "порции", "порций")
            val fmtGrams = if (finalGrams % 1f == 0f) finalGrams.toInt().toString() else String.format(java.util.Locale.US, "%.1f", finalGrams)
            uiBadgeText = "✓ Добавлено: ${selectedProduct.name} ($spokenPortions • $fmtGrams г)"
            spokenPhrase = "Продукт ${selectedProduct.name} добавлен, $spokenPortions"
        } else {
            finalGrams = amountVal
            chunkAmount = finalGrams
            chunkUnitType = "g"
            val spokenGrams = formatSpokenAmount(finalGrams, "грамм", "грамма", "грамм")
            val fmtGrams = if (finalGrams % 1f == 0f) finalGrams.toInt().toString() else String.format(java.util.Locale.US, "%.1f", finalGrams)
            uiBadgeText = "✓ Добавлено: ${selectedProduct.name} ($fmtGrams г)"
            spokenPhrase = "Продукт ${selectedProduct.name} добавлен, $spokenGrams"
        }

        addFoodToDiary(selectedProduct, finalGrams)
        _lastVoiceSuccess.value = true
        _lastVoiceFeedback.value = uiBadgeText
        if (_voiceFeedbackTtsEnabled.value) {
            val naturalRuPhrase = spokenPhrase
                .replace("1WIN Super Omega-3", "Супер Омега три", ignoreCase = true)
                .replace("D3", "Д три", ignoreCase = true)
                .replace("B12", "Б двенадцать", ignoreCase = true)
                .replace("B9", "Б девять", ignoreCase = true)
                .replace("B6", "Б шесть", ignoreCase = true)
                .replace("B3", "Б три", ignoreCase = true)
                .replace("B2", "Б два", ignoreCase = true)
                .replace("B1", "Б один", ignoreCase = true)
            _voiceSpeakEvent.value = VoiceSpeechRequest(
                fallbackText = naturalRuPhrase,
                productId = selectedProduct.id,
                amount = chunkAmount,
                unitType = chunkUnitType
            )
        }
    }

    suspend fun loadDailyKcalForRange(startDayMillis: Long, endDayMillis: Long): Map<String, Float> {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val result = mutableMapOf<String, Float>()
            val allProdsById = products.value.associateBy { it.id }
            val cal = Calendar.getInstance()
            val cur = Calendar.getInstance().apply {
                timeInMillis = startDayMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = Calendar.getInstance().apply {
                timeInMillis = endDayMillis
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val allEntries = dao.getDiaryEntriesBetween(cur.timeInMillis, endCal.timeInMillis)
            for (entry in allEntries) {
                val prod = allProdsById[entry.productId] ?: continue
                cal.timeInMillis = entry.timestamp
                val key = String.format(
                    java.util.Locale.US,
                    "%04d-%02d-%02d",
                    cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.DAY_OF_MONTH)
                )
                val kcal = (prod.kcalPer100 * entry.gramsConsumed) / 100f
                result[key] = (result[key] ?: 0f) + kcal
            }
            result
        }
    }

    private var lastKnownTodayKey: Int = Calendar.getInstance().let {
        it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR)
    }

    fun syncDateIfNewDay() {
        val now = Calendar.getInstance()
        val currentTodayKey = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
        if (currentTodayKey != lastKnownTodayKey) {
            val selected = Calendar.getInstance().apply { timeInMillis = _selectedDateMillis.value }
            val selectedKey = selected.get(Calendar.YEAR) * 1000 + selected.get(Calendar.DAY_OF_YEAR)
            if (selectedKey == lastKnownTodayKey) {
                _selectedDateMillis.value = now.timeInMillis
            }
            lastKnownTodayKey = currentTodayKey
        }
    }

    fun shiftSelectedDate(deltaDays: Int) {
        val cal = Calendar.getInstance().apply {
            timeInMillis = _selectedDateMillis.value
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        _selectedDateMillis.value = cal.timeInMillis
    }

    fun addFoodToDiary(product: Product, grams: Float) {
        viewModelScope.launch {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                timeInMillis = _selectedDateMillis.value
                set(Calendar.HOUR_OF_DAY, now.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, now.get(Calendar.MINUTE))
                set(Calendar.SECOND, now.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, now.get(Calendar.MILLISECOND))
            }
            dao.insertDiaryEntry(DiaryEntry(productId = product.id, gramsConsumed = grams, timestamp = target.timeInMillis))
            dao.incrementUsage(product.id)
        }
    }

    fun updateDiaryEntryGrams(entry: DiaryEntry, newGrams: Float) {
        viewModelScope.launch { dao.updateDiaryEntry(entry.copy(gramsConsumed = newGrams)) }
    }
    fun removeDiaryEntry(entry: DiaryEntry) { viewModelScope.launch { dao.deleteDiaryEntry(entry) } }
    fun isProductPinned(product: Product): Boolean {
        return try {
            if (product.recipeJson.contains("isPinnedPhoto")) {
                org.json.JSONObject(product.recipeJson).optBoolean("isPinnedPhoto", false)
            } else false
        } catch (_: Exception) { false }
    }

    fun getProductPinOrder(product: Product): Int {
        return try {
            if (product.recipeJson.contains("pinOrder")) {
                org.json.JSONObject(product.recipeJson).optInt("pinOrder", Int.MAX_VALUE)
            } else Int.MAX_VALUE
        } catch (_: Exception) { Int.MAX_VALUE }
    }

    fun updatePinnedOrder(orderedPinnedProducts: List<Product>) {
        viewModelScope.launch {
            orderedPinnedProducts.forEachIndexed { idx, prod ->
                val obj = try {
                    if (prod.recipeJson.isNotBlank()) org.json.JSONObject(prod.recipeJson) else org.json.JSONObject()
                } catch (_: Exception) { org.json.JSONObject() }
                obj.put("isPinnedPhoto", true)
                obj.put("pinOrder", idx)
                dao.updateProduct(prod.copy(recipeJson = obj.toString()))
            }
        }
    }

    fun saveProduct(product: Product) {
        viewModelScope.launch { if (product.id == 0) dao.insertProduct(product) else dao.updateProduct(product) }
    }
    fun deleteProduct(product: Product) { viewModelScope.launch { dao.deleteProduct(product) } }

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
                onComplete(false, 0)
            }
        }
    }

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

                val jsonFile = dbJsonFile
                if (jsonFile != null && jsonFile.exists()) {
                    val root = JSONObject(jsonFile.readText(Charsets.UTF_8))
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
                        val currentLine = line ?: continue
                        val parts = currentLine.split(";")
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
