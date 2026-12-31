package com.example.foodtracker

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush

import android.app.Activity
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val UNIT_PRESETS = listOf(
    "г" to "г  (1 г = 1 000 мг)",
    "мг" to "мг  (1 мг = 1 000 мкг)",
    "мкг" to "мкг  (1 000 мкг = 1 мг)"
)

val NUTRIENT_PRESETS = listOf(
    Triple("Ca", "Кальций", "мг"),
    Triple("Fe", "Железо", "мг"),
    Triple("I", "Йод", "мкг"),
    Triple("K", "Калий", "мг"),
    Triple("Mg", "Магний", "мг"),
    Triple("Na", "Натрий", "мг"),
    Triple("P", "Фосфор", "мг"),
    Triple("Zn", "Цинк", "мг"),
    Triple("A", "Витамин A", "мкг"),
    Triple("B1", "Витамин B1 (Тиамин)", "мг"),
    Triple("B2", "Витамин B2 (Рибофлавин)", "мг"),
    Triple("B3", "Витамин B3 / PP (Ниацин)", "мг"),
    Triple("B6", "Витамин B6 (Пиридоксин)", "мг"),
    Triple("B9", "Витамин B9 (Фолиевая кислота)", "мкг"),
    Triple("B12", "Витамин B12 (Кобаламин)", "мкг"),
    Triple("C", "Витамин C", "мг"),
    Triple("D", "Витамин D", "мкг"),
    Triple("E", "Витамин E", "мг"),
    Triple("Омега3", "Омега-3 (ЭПК+ДГК)", "г"),
    Triple("Омега6", "Омега-6 (Линолевая)", "г"),
    Triple("Омега9", "Омега-9 (Олеиновая)", "г"),
    Triple("NaCl", "Соль поваренная", "г")
)

fun normalizeNutrientNameClient(raw: String): String {
    var s = raw.trim()
    if (s.isEmpty()) return ""
    if (s.lowercase().startsWith("витамин ")) s = s.substring(8).trim()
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
    val homoglyphs = mapOf(
        'А' to 'A', 'а' to 'A', 'В' to 'B', 'в' to 'B', 'С' to 'C', 'с' to 'C',
        'Е' to 'E', 'е' to 'E', 'К' to 'K', 'к' to 'K', 'Р' to 'P', 'р' to 'P'
    )
    val mapped = s.map { homoglyphs[it] ?: it }.joinToString("")
    return when (mapped.uppercase()) {
        "A", "B1", "B2", "B3", "B5", "B6", "B7", "B9", "B12", "C", "D", "E", "PP" -> mapped.uppercase()
        "D3" -> "D"
        "CA" -> "Ca"
        "FE" -> "Fe"
        "MG" -> "Mg"
        "NA" -> "Na"
        "ZN" -> "Zn"
        "NACL" -> "NaCl"
        else -> mapped
    }
}

fun formatCompactVal(v: Float): String {
    val absV = kotlin.math.abs(v)
    return when {
        absV >= 10f -> kotlin.math.round(v).toInt().toString()
        else -> {
            val r = kotlin.math.round(v * 10f) / 10f
            if (r % 1f == 0f) r.toInt().toString() else String.format(Locale.US, "%.1f", r)
        }
    }
}

fun formatCompactChipData(n: DailyNutrientTotal, displayMode: Int): Pair<String, String> {
    var absVal = n.totalAmount
    var rawVal = n.rawTotalAmount
    var normVal = n.dailyNorm
    var unit = n.unit.trim()

    val maxRef = maxOf(absVal, rawVal, normVal ?: 0f)
    if (unit.equals("мг", ignoreCase = true) && maxRef >= 1000f) {
        absVal /= 1000f
        rawVal /= 1000f
        if (normVal != null) normVal /= 1000f
        unit = "г"
    } else if (unit.equals("мкг", ignoreCase = true) && maxRef >= 1000f) {
        absVal /= 1000f
        rawVal /= 1000f
        if (normVal != null) normVal /= 1000f
        unit = "мг"
    }

    val hasNorm = normVal != null && normVal > 0f
    val numStr = when (displayMode) {
        2 -> if (hasNorm) {
            "${formatCompactVal(absVal)}/${formatCompactVal(rawVal)}/${formatCompactVal(normVal!!)} $unit"
        } else {
            "${formatCompactVal(absVal)}/${formatCompactVal(rawVal)} $unit"
        }
        else -> if (hasNorm) {
            "${formatCompactVal(absVal)}/${formatCompactVal(normVal!!)} $unit"
        } else {
            "${formatCompactVal(absVal)} $unit"
        }
    }
    return n.name to numStr
}

fun packChipsIntoTightRows(
    items: List<DailyNutrientTotal>,
    displayMode: Int,
    maxCharsPerRow: Int = 52
): List<List<DailyNutrientTotal>> {
    if (items.isEmpty()) return emptyList()
    // Оцениваем ширину каждого чипа в символах и сортируем по убыванию длины для плотной упаковки (First-Fit Decreasing)
    val weighted = items.map { item ->
        val (sym, numStr) = formatCompactChipData(item, displayMode)
        val estChars = sym.length + numStr.length + 4 // +4 на двоеточие, пробел и боковые отступы плашки
        item to estChars
    }.sortedByDescending { it.second }

    val rows = mutableListOf<Pair<MutableList<DailyNutrientTotal>, Int>>()
    for ((item, w) in weighted) {
        val targetRowIdx = rows.indexOfFirst { (_, used) -> used + w <= maxCharsPerRow }
        if (targetRowIdx != -1) {
            rows[targetRowIdx].first.add(item)
            rows[targetRowIdx] = rows[targetRowIdx].first to (rows[targetRowIdx].second + w)
        } else {
            rows.add(mutableListOf(item) to w)
        }
    }
    return rows.map { it.first }
}

fun formatAgeYearsRu(age: Int): String {
    val mod100 = age % 100
    val mod10 = age % 10
    val word = when {
        mod100 in 11..14 -> "лет"
        mod10 == 1 -> "год"
        mod10 in 2..4 -> "года"
        else -> "лет"
    }
    return "$age $word"
}

fun getNutrientHumanTitle(symbol: String): String {
    val s = symbol.trim()
    return when (s.uppercase()) {
        "A" -> "Витамин A (Ретинол)"
        "B1" -> "Витамин B1 (Тиамин)"
        "B2" -> "Витамин B2 (Рибофлавин)"
        "B3", "PP" -> "Витамин B3 / PP (Ниацин)"
        "B5" -> "Витамин B5 (Пантотеновая кислота)"
        "B6" -> "Витамин B6 (Пиридоксин)"
        "B7" -> "Витамин B7 (Биотин)"
        "B9" -> "Витамин B9 (Фолиевая кислота)"
        "B12" -> "Витамин B12 (Кобаламин)"
        "C" -> "Витамин C (Аскорбиновая кислота)"
        "D", "D3" -> "Витамин D (Кальциферол)"
        "E" -> "Витамин E (Токоферол)"
        "K1" -> "Витамин K1 (Филлохинон)"
        "ОМЕГА3", "OMEGA3" -> "Омега-3 (ЭПК+ДГК)"
        "ОМЕГА6", "OMEGA6" -> "Омега-6 (Линолевая)"
        "ОМЕГА9", "OMEGA9" -> "Омега-9 (Олеиновая)"
        "CA" -> "Нутриент Ca (Кальций)"
        "FE" -> "Нутриент Fe (Железо)"
        "I" -> "Нутриент I (Йод)"
        "K" -> "Нутриент K (Калий)"
        "MG" -> "Нутриент Mg (Магний)"
        "NA" -> "Нутриент Na (Натрий)"
        "P" -> "Нутриент P (Фосфор)"
        "ZN" -> "Нутриент Zn (Цинк)"
        "SE" -> "Нутриент Se (Селен)"
        "CU" -> "Нутриент Cu (Медь)"
        "MN" -> "Нутриент Mn (Марганец)"
        "NACL" -> "Нутриент NaCl (Соль поваренная)"
        else -> "Нутриент $s"
    }
}

fun getNutrientPhysiologyNote(symbol: String): String? {
    return when (symbol.trim().uppercase()) {
        "A" -> "Поддерживает сумеречное и цветовое зрение (синтез родопсина), обновление кожи и слизистых оболочек, барьерный иммунитет и синтез стероидных гормонов."
        "B1" -> "Ключевой кофермент углеводного обмена: превращает глюкозу в энергию (АТФ), необходим для проведения нервных импульсов и работы сердечной мышцы."
        "B2" -> "Входит в состав коферментов ФАД и ФМН, обеспечивающих клеточное дыхание в митохондриях, расщепление жиров и белков, здоровье кожи, слизистых и глаз."
        "B3", "PP" -> "Основа коферментов НАД и НАДФ, участвующих в более чем 400 реакциях выработки клеточной энергии, восстановлении ДНК, микроциркуляции и липидном обмене."
        "B5" -> "Необходим для синтеза кофермента А (CoA), расщепления жирных кислот и углеводов, выработки гормонов надпочечников и регенерации тканей."
        "B6" -> "Главный витамин белкового и аминокислотного обмена: участвует в синтезе нейромедиаторов (серотонина, дофамина, ГАМК), гемоглобина и регуляции гомоцистеина."
        "B7" -> "Участвует в регуляции уровня глюкозы, синтезе жирных кислот и кератина, поддерживает здоровье кожи, волос, ногтей и нервной системы."
        "B9" -> "Необходим для синтеза ДНК и РНК, деления клеток, нормального кроветворения (образования эритроцитов) и снижения уровня гомоцистеина."
        "B12" -> "Обеспечивает созревание эритроцитов, синтез миелиновой оболочки нервных волокон и клеточный энергообмен. Содержится только в продуктах животного происхождения."
        "C" -> "Мощный водорастворимый антиоксидант: необходим для синтеза коллагена (сосуды, связки, кожа), работы иммунных клеток и в 2–3 раза повышает усвоение негемового железа."
        "D", "D3" -> "Регулирует всасывание кальция и фосфора в кишечнике, минерализацию костей, мышечную силу, врождённый иммунитет и выработку тестостерона."
        "E" -> "Главный жирорастворимый антиоксидант: защищает мембраны клеток и полиненасыщенные жирные кислоты (Омега-3) от окисления, поддерживает эластичность сосудов."
        "K1" -> "Необходим для синтеза факторов свёртывания крови в печени и активации белков, удерживающих кальций в костной ткани."
        "CA" -> "Основа минеральной плотности костей и зубов; ионы кальция запускают сокращение мышечных волокон, передачу нервных импульсов и свёртывание крови."
        "FE" -> "Входит в состав гемоглобина и миоглобина (перенос кислорода к мышцам и мозгу), а также цитохромов митохондрий, отвечающих за выработку энергии и выносливость."
        "I" -> "Обязательный компонент гормонов щитовидной железы (Т3 и Т4), которые задают скорость основного обмена, терморегуляцию, когнитивную активность и работу сердца."
        "K" -> "Основной внутриклеточный электролит: поддерживает водно-солевой баланс, нормальное артериальное давление, ритм сердца и нервно-мышечную возбудимость (профилактика судорог)."
        "MG" -> "Кофактор более 300 ферментов: активирует молекулы АТФ, отвечает за расслабление мышц после сокращения, стрессоустойчивость нервной системы и сердечный ритм."
        "NA" -> "Главный внеклеточный электролит: удерживает объём плазмы крови, поддерживает осмотическое давление и генерацию нервных импульсов. В избытке повышает давление."
        "NACL" -> "Поваренная соль (источник натрия и хлора): необходима для выработки соляной кислоты в желудке и водно-электролитного баланса при потоотделении, но в избытке задерживает воду."
        "P" -> "Входит в состав молекул АТФ (главного аккумулятора энергии клеток), ДНК, фосфолипидов клеточных мембран и костной ткани."
        "ZN" -> "Участвует в работе более 200 ферментов, синтезе белка и тестостерона, работе Т-клеточного иммунитета, заживлении тканей и антиоксидантной защите."
        "SE" -> "Входит в состав антиоксидантного фермента глутатионпероксидазы и дейодиназ, переводящих гормон щитовидной железы Т4 в активный Т3."
        "CU" -> "Необходима для встраивания железа в гемоглобин, синтеза коллагена, эластина и работы антиоксидантных ферментов."
        "MN" -> "Активирует ферменты антиоксидантной защиты митохондрий (MnSOD), участвует в формировании хрящевой ткани и углеводном обмене."
        "ОМЕГА3", "OMEGA3" -> "Незаменимые жирные кислоты (морские ЭПК/ДГК усваиваются на ~90%, растительная АЛК — лишь на ~10%). Снижают системное воспаление, укрепляют сосуды, суставы, мозг и сетчатку."
        "ОМЕГА6", "OMEGA6" -> "Незаменимые жирные кислоты (подсолнечное, кукурузное масла, орехи). Нужны для кожи и иммунного ответа, но в избытке конкурируют с Омега-3 и усиливают воспаление (оптимум Омега-6 : Омега-3 — не выше 4:1)."
        "ОМЕГА9", "OMEGA9" -> "Мононенасыщенная олеиновая кислота (оливковое масло, авокадо, миндаль). Организм синтезирует её и сам; не конкурирует с Омега-3, устойчива к окислению и служит безопасным базовым источником жиров."
        else -> null
    }
}

class MainActivity : ComponentActivity() {
    private val vm: FoodViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                FoodTrackerApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val type = intent.type ?: return
            if (type == "text/plain") {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { vm.handleSharedText(it) }
            } else if (type.startsWith("image/")) {
                @Suppress("DEPRECATION")
                val imageUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (imageUri != null) {
                    uriToBitmap(this, imageUri)?.let { vm.handleSharedImage(it) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FoodTrackerApp(vm: FoodViewModel = viewModel()) {
    val context = LocalContext.current
    val summary by vm.dailySummary.collectAsState()
    val nutrientDisplayMode by vm.nutrientDisplayMode.collectAsState()
    val showNutrientProgressFill by vm.showNutrientProgressFill.collectAsState()
    val settingsScope = rememberCoroutineScope()
    val voiceInputAutoStart by vm.voiceInputAutoStart.collectAsState()
    val voiceFeedbackTtsEnabled by vm.voiceFeedbackTtsEnabled.collectAsState()

    val diary by vm.selectedDayDiary.collectAsState()
    val products by vm.products.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val selectedDateMillis by vm.selectedDateMillis.collectAsState()
    val incomingParsedProduct by vm.incomingParsedProduct.collectAsState()
    val isParsingIncoming by vm.isParsingIncoming.collectAsState()
    val isVoiceListening by vm.isVoiceListening.collectAsState()
    val lastVoiceFeedback by vm.lastVoiceFeedback.collectAsState()
    val lastVoiceSuccess by vm.lastVoiceSuccess.collectAsState()
    val voiceSpeakEvent by vm.voiceSpeakEvent.collectAsState()
    val ttsEnginePackage by vm.ttsEnginePackage.collectAsState()
    val ttsPitch by vm.ttsPitch.collectAsState()
    val ttsSpeed by vm.ttsSpeed.collectAsState()
    var isTtsSpeaking by remember { mutableStateOf(false) }
    var pendingAppExit by remember { mutableStateOf(false) }



    val appCoroutineScope = rememberCoroutineScope()
    val opusPackManager = remember { OpusVoicePackManager(context) }
    var isTtsReady by remember { mutableStateOf(false) }
    val ttsEngine = remember {
        var engine: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale("ru", "RU")
                engine?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                engine?.setPitch(vm.ttsPitch.value)
                engine?.setSpeechRate(vm.ttsSpeed.value)
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isTtsSpeaking = true
                    }
                    override fun onDone(utteranceId: String?) {
                        isTtsSpeaking = false
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isTtsSpeaking = false
                    }
                })
                isTtsReady = true
            } else {
                isTtsReady = false
            }
        }
        engine = TextToSpeech(context, listener)
        engine
    }

    DisposableEffect(ttsEngine) {
        onDispose {
            try {
                ttsEngine?.stop()
                ttsEngine?.shutdown()
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(voiceSpeakEvent) {
        val event = voiceSpeakEvent ?: return@LaunchedEffect
        val textToSpeak = event.fallbackText
        val utteranceId = "ft_voice_${event.id}"

        isTtsSpeaking = true
        ttsEngine?.setPitch(vm.ttsPitch.value)
        ttsEngine?.setSpeechRate(vm.ttsSpeed.value)
        ttsEngine?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    // Гарантированное закрытие приложения после полного окончания фразы "Приятного аппетита!"
    LaunchedEffect(pendingAppExit) {
        if (pendingAppExit) {
            delay(400)
            var waitedMs = 0
            while (isTtsSpeaking && waitedMs < 4500) {
                delay(150)
                waitedMs += 150
            }
            delay(350)
            (context as? Activity)?.let { act ->
                act.finishAndRemoveTask()
                act.finish()
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.setVoiceListening(true)
        } else {
            Toast.makeText(context, "Для голосового ввода нужно разрешение на микрофон", Toast.LENGTH_LONG).show()
            vm.setVoiceListening(false)
        }
    }

    // Удерживаем экран включённым (FLAG_KEEP_SCREEN_ON), пока активен голосовой ввод
    DisposableEffect(isVoiceListening) {
        val window = (context as? Activity)?.window
        if (isVoiceListening) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showStatsScreen by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppResumed by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    vm.syncDateIfNewDay()
                    isAppResumed = true
                }
                Lifecycle.Event.ON_PAUSE -> isAppResumed = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Непрерывный онлайн-движок распознавания речи Google (запускается автоматически после ON_RESUME окна)
    DisposableEffect(isVoiceListening, isAppResumed, showSettingsDialog, isTtsSpeaking) {
        if (!isVoiceListening || !isAppResumed || showSettingsDialog || isTtsSpeaking) {
            onDispose {}
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            onDispose {}
        } else {
            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
            var recognizer: SpeechRecognizer? = null
            var stopped = false

            val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }

            fun restartListening() {
                if (!stopped) {
                    try {
                        recognizer?.startListening(recIntent)
                    } catch (_: Exception) {}
                }
            }

            // Небольшая задержка 350мс, чтобы окно активности гарантированно получило фокус при старте
            mainHandler.postDelayed({
                if (stopped) return@postDelayed
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}

                    override fun onError(error: Int) {
                        if (!stopped) {
                            mainHandler.postDelayed({ restartListening() }, 350)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val bestText = matches?.firstOrNull()
                        if (!bestText.isNullOrBlank()) {
                            vm.processVoiceCommand(
                                rawTranscript = bestText,
                                onStopListening = {
                                    stopped = true
                                    vm.setVoiceListening(false)
                                },
                                onCloseApp = {
                                stopped = true
                                vm.setVoiceListening(false)
                                pendingAppExit = true
                            }
                            )
                        }
                        if (!stopped) {
                            mainHandler.postDelayed({ restartListening() }, 250)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                restartListening()
            }, 350)

            onDispose {
                stopped = true
                mainHandler.removeCallbacksAndMessages(null)
                try {
                    recognizer?.stopListening()
                    recognizer?.cancel()
                    recognizer?.destroy()
                } catch (_: Exception) {}
            }
        }
    }

    var showDatabaseSheet by remember { mutableStateOf(false) }
    var showQuickCaloriesDialog by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var prefilledData by remember { mutableStateOf<ParsedProductData?>(null) }
    var isCreatingNewProduct by remember { mutableStateOf(false) }
    var startCameraImmediately by remember { mutableStateOf(false) }
    var addingToDiaryProduct by remember { mutableStateOf<Product?>(null) }
    var editingDiaryItem by remember { mutableStateOf<DiaryItemWithProduct?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var selectedNutrientDetail by remember { mutableStateOf<DailyNutrientTotal?>(null) }
    var selectedMacroType by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(incomingParsedProduct) {
        incomingParsedProduct?.let { data ->
            prefilledData = data
            editingProduct = null
            isCreatingNewProduct = true
            vm.clearIncomingProduct()
        }
    }

    val formattedDateLabel = remember(selectedDateMillis) { formatFriendlyDate(selectedDateMillis) }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // 1. Верхняя строка: Лого + Навигатор даты + Настройки
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FoodTracker",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        ) {
                            IconButton(onClick = { vm.shiftDateByDays(-1) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Назад", modifier = Modifier.size(18.dp))
                            }
                            Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { vm.shiftSelectedDate(-1) },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChevronLeft,
                                contentDescription = "Предыдущий день",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { showStatsScreen = true },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = "Статистика",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.shiftSelectedDate(1) },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Следующий день",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                            IconButton(onClick = { vm.shiftDateByDays(1) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Вперёд", modifier = Modifier.size(18.dp))
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (!isVoiceListening) {
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                            vm.setVoiceListening(true)
                                        } else {
                                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    } else {
                                        vm.setVoiceListening(false)
                                    }
                                },
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isVoiceListening) Color(0xFFD32F2F) else Color.Transparent)
                            ) {
                                Icon(
                                    imageVector = if (isVoiceListening) Icons.Default.Mic else Icons.Default.MicOff,
                                    contentDescription = "Голосовой ввод",
                                    tint = if (isVoiceListening) Color.White else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = { showSettingsDialog = true }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Settings, contentDescription = "Настройки", modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    if (isParsingIncoming) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
                    }

                    if (isVoiceListening || lastVoiceFeedback != null) {
                        val bannerBg = when {
                            lastVoiceSuccess -> Color(0xFFE8F5E9)
                            isVoiceListening -> Color(0xFFFFEBEE)
                            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                        }
                        val bannerBorder = when {
                            lastVoiceSuccess -> BorderStroke(1.5.dp, Color(0xFF2E7D32))
                            isVoiceListening -> BorderStroke(1.dp, Color(0xFFEF9A9A))
                            else -> BorderStroke(1.dp, Color.LightGray)
                        }
                        val bannerTextColor = when {
                            lastVoiceSuccess -> Color(0xFF1B5E20)
                            isVoiceListening -> Color(0xFFB71C1C)
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = bannerBg,
                            border = bannerBorder,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = lastVoiceFeedback ?: "Слушаю (экран активен): скажите «Добавить [продукт] [вес/порций]» или «Стоп»",
                                    fontSize = 11.sp,
                                    fontWeight = if (lastVoiceSuccess) FontWeight.SemiBold else FontWeight.Medium,
                                    color = bannerTextColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isVoiceListening) {
                                    TextButton(
                                        onClick = { vm.setVoiceListening(false) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(24.dp)
                                    ) {
                                        Text("Стоп", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB71C1C))
                                    }
                                }
                            }
                        }
                    }

                    // 2. Чистая сумма калорий за день (без нормы)
                    Text(
                        text = String.format(Locale.US, "%.0f ккал", summary.totalKcal),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // 3. Сумма БЖУ + особняком 4-м столбцом Клетчатка через вертикальный разделитель
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MacroSumBadge("Белки", summary.totalProtein, Color(0xFF1976D2)) { selectedMacroType = "protein" }
                        MacroSumBadge("Жиры", summary.totalFat, Color(0xFFF57C00)) { selectedMacroType = "fat" }
                        MacroSumBadge("Углеводы", summary.totalCarbs, Color(0xFF388E3C)) { selectedMacroType = "carbs" }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .padding(vertical = 2.dp)
                                .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f))
                        )

                        MacroSumBadge("Клетчатка", summary.totalFiber, Color(0xFF6A1B9A))
                    }

                    // 4. Плотно упакованные строки микронутриентов (пиксельная упаковка First-Fit Decreasing по ширине экрана)
                    if (summary.nutrients.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val textMeasurer = rememberTextMeasurer()
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val chipTextStyle = TextStyle(
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val maxRowWidthPx = constraints.maxWidth
                            val gapPx = with(density) { 3.dp.roundToPx() }
                            val hPadPx = with(density) { 12.dp.roundToPx() }

                            val packedRows = remember(summary.nutrients, nutrientDisplayMode, maxRowWidthPx) {
                                val measured = summary.nutrients.map { item ->
                                    val (sym, numStr) = formatCompactChipData(item, nutrientDisplayMode)
                                    val symW = textMeasurer.measure(
                                        text = "$sym:",
                                        style = chipTextStyle.copy(fontWeight = FontWeight.ExtraBold),
                                        softWrap = false,
                                        maxLines = 1
                                    ).size.width
                                    val numW = textMeasurer.measure(
                                        text = numStr,
                                        style = chipTextStyle.copy(fontWeight = FontWeight.Normal),
                                        softWrap = false,
                                        maxLines = 1
                                    ).size.width
                                    item to (symW + numW + hPadPx)
                                }.sortedByDescending { it.second }

                                fun packWithOrder(ordered: List<Pair<DailyNutrientTotal, Int>>): List<Pair<List<DailyNutrientTotal>, Int>> {
                                    val bins = mutableListOf<Pair<MutableList<DailyNutrientTotal>, Int>>()
                                    for ((item, w) in ordered) {
                                        var bestBinIdx = -1
                                        var minRem = Int.MAX_VALUE
                                        for (bIdx in bins.indices) {
                                            val newW = bins[bIdx].second + gapPx + w
                                            if (newW <= maxRowWidthPx && (maxRowWidthPx - newW) < minRem) {
                                                minRem = maxRowWidthPx - newW
                                                bestBinIdx = bIdx
                                            }
                                        }
                                        if (bestBinIdx != -1) {
                                            bins[bestBinIdx].first.add(item)
                                            bins[bestBinIdx] = bins[bestBinIdx].first to (bins[bestBinIdx].second + gapPx + w)
                                        } else {
                                            bins.add(mutableListOf(item) to w)
                                        }
                                    }
                                    return bins.sortedByDescending { it.second }
                                }

                                var bestPacking = packWithOrder(measured)
                                for (shift in 1 until measured.size) {
                                    val shifted = measured.drop(shift) + measured.take(shift)
                                    val candidate = packWithOrder(shifted)
                                    if (candidate.size < bestPacking.size ||
                                        (candidate.size == bestPacking.size && candidate.first().second > bestPacking.first().second)
                                    ) {
                                        bestPacking = candidate
                                    }
                                }
                                bestPacking.map { it.first }
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                packedRows.forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        rowItems.forEach { n ->
                                            val hasNorm = n.dailyNorm != null && n.dailyNorm > 0f
                                            val (chipSym, numbersStr) = formatCompactChipData(n, nutrientDisplayMode)
                                            val isLimitNutrient = n.name.equals("NaCl", ignoreCase = true) || n.name.equals("Na", ignoreCase = true) || n.name.equals("Омега6", ignoreCase = true)
                                            val progress = if (hasNorm) (n.totalAmount / n.dailyNorm!!).coerceIn(0f, 1f) else 0f
                                            val reached = hasNorm && n.totalAmount >= n.dailyNorm!!
                                            val textColor = when {
                                                isLimitNutrient && reached -> Color(0xFF8E0000)
                                                !isLimitNutrient && reached -> Color(0xFF0D3B12)
                                                else -> MaterialTheme.colorScheme.onSurface
                                            }

                                            val fillBrushColor = if (showNutrientProgressFill && hasNorm) {
                                                val startColor = if (isLimitNutrient) Color(0xFF66BB6A) else Color(0xFFEF5350)
                                                val endColor = if (isLimitNutrient) Color(0xFFEF5350) else Color(0xFF66BB6A)
                                                val gradColor = if (progress <= 0.5f) {
                                                    lerp(startColor, Color(0xFFFFA726), progress * 2f)
                                                } else {
                                                    lerp(Color(0xFFFFA726), endColor, (progress - 0.5f) * 2f)
                                                }
                                                gradColor.copy(alpha = 0.28f)
                                            } else {
                                                Color.Transparent
                                            }

                                            val baseSurfaceColor = if (!showNutrientProgressFill && reached) {
                                                if (isLimitNutrient) Color(0xFFFFCDD2) else Color(0xFFC8E6C9)
                                            } else {
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                            }

                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = baseSurfaceColor,
                                                modifier = Modifier.clickable { selectedNutrientDetail = n }
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .drawBehind {
                                                            if (showNutrientProgressFill && hasNorm && progress > 0f) {
                                                                drawRect(
                                                                    color = fillBrushColor,
                                                                    size = size.copy(width = size.width * progress)
                                                                )
                                                            }
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                                ) {
                                                    Text(
                                                        text = "$chipSym:",
                                                        style = chipTextStyle.copy(fontWeight = FontWeight.ExtraBold),
                                                        color = textColor,
                                                        softWrap = false,
                                                        maxLines = 1
                                                    )
                                                    Text(
                                                        text = numbersStr,
                                                        style = chipTextStyle.copy(fontWeight = FontWeight.Normal),
                                                        color = textColor,
                                                        softWrap = false,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showDatabaseSheet = true },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.Add, contentDescription = "Открыть базу продуктов", tint = Color.White)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(top = 4.dp)
        ) {

            if (diary.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Записей нет. Нажмите + или отправьте товар из Магнита", fontSize = 13.sp, color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 76.dp)
                ) {
                    items(diary) { item ->
                        DiaryRowItem(
                            item = item,
                            onDelete = { vm.removeDiaryEntry(item.entry) },
                            onEditGrams = { editingDiaryItem = item }
                        )
                    }
                }
            }
        }
    }

    selectedNutrientDetail?.let { info ->
        val bioActive = nutrientDisplayMode == 1 || nutrientDisplayMode == 2
        val bioPct = if (info.rawTotalAmount > 0f) ((info.totalAmount / info.rawTotalAmount) * 100f).coerceIn(0f, 100f) else 100f
        val normPct = if (info.dailyNorm != null && info.dailyNorm > 0f) (info.totalAmount / info.dailyNorm) * 100f else null

        AlertDialog(
            onDismissRequest = { selectedNutrientDetail = null },
            title = { Text(getNutrientHumanTitle(info.name), fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = String.format(Locale.US, "• Съедено всего (валово): %.1f %s", info.rawTotalAmount, info.unit),
                        fontSize = 14.sp
                    )
                    if (bioActive) {
                        Text(
                            text = String.format(Locale.US, "• Реально усвоено (~%.0f%%): %.1f %s", bioPct, info.totalAmount, info.unit),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Text(
                            text = "Режим биодоступности сейчас выключен (включите режим 2 или 3 в настройках для расчёта всасывания).",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                    }
                    if (info.dailyNorm != null && info.dailyNorm > 0f && normPct != null) {
                        val isLimit = info.name.equals("NaCl", ignoreCase = true) || info.name.equals("Na", ignoreCase = true) || info.name.equals("Омега6", ignoreCase = true)
                        val barProg = (normPct / 100f).coerceIn(0f, 1f)
                        val sCol = if (isLimit) Color(0xFF66BB6A) else Color(0xFFEF5350)
                        val eCol = if (isLimit) Color(0xFFEF5350) else Color(0xFF66BB6A)
                        val barColor = if (barProg <= 0.5f) {
                            lerp(sCol, Color(0xFFFFA726), barProg * 2f)
                        } else {
                            lerp(Color(0xFFFFA726), eCol, (barProg - 0.5f) * 2f)
                        }
                        Text(
                            text = String.format(Locale.US, "• Суточная норма: %.0f %s (выполнено %.0f%%)", info.dailyNorm, info.unit, normPct),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        LinearProgressIndicator(
                            progress = { barProg },
                            color = barColor,
                            trackColor = Color.LightGray.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                        )
                    }

                    getNutrientPhysiologyNote(info.name)?.let { note ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Действие на организм:",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = note,
                                    fontSize = 11.sp,
                                    color = Color.DarkGray,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }

                    if (info.topSources.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            text = if (bioActive) "Топ-5 источников (усвоено / съедено):" else "Топ-5 источников за день:",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        info.topSources.forEachIndexed { idx, src ->
                            val srcValStr = if (bioActive) {
                                String.format(Locale.US, "%.1f / %.1f %s", src.absorbedAmount, src.rawAmount, info.unit)
                            } else {
                                String.format(Locale.US, "%.1f %s", src.rawAmount, info.unit)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. ${src.productName}",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Text(
                                    text = srcValStr,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { selectedNutrientDetail = null }) { Text("Понятно") }
            }
        )
    }

    selectedMacroType?.let { mType ->
        val titleStr = when (mType) {
            "protein" -> "Белки: качество и усвоение"
            "fat" -> "Жиры: животные и растительные"
            else -> "Углеводы: структура и фруктоза"
        }
        AlertDialog(
            onDismissRequest = { selectedMacroType = null },
            title = { Text(titleStr, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (mType) {
                        "protein" -> {
                            val tot = summary.totalProtein.coerceAtLeast(0.01f)
                            val animPct = (summary.animalProtein / tot) * 100f
                            val plantPct = (summary.plantProtein / tot) * 100f
                            val bioPct = (summary.bioProtein / tot) * 100f
                            Text(String.format(Locale.US, "• Всего съедено: %.1f г", summary.totalProtein), fontSize = 14.sp)
                            Text(String.format(Locale.US, "• Животные белки: %.1f г (%.0f%%)", summary.animalProtein, animPct), fontSize = 14.sp)
                            Text(String.format(Locale.US, "• Растительные белки: %.1f г (%.0f%%)", summary.plantProtein, plantPct), fontSize = 14.sp)
                            Text(
                                text = String.format(Locale.US, "• Эффективно усвоено (DIAAS ~%.0f%%): %.1f г", bioPct, summary.bioProtein),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Животные белки усваиваются на ~95% на синтез тканей, растительные — на ~65% из-за аминокислотного профиля и фитатов.",
                                fontSize = 11.sp,
                                color = Color.Gray,
                                lineHeight = 14.sp
                            )
                            if (summary.topProteinSources.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                Text("Топ-3 источника белка:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                summary.topProteinSources.forEachIndexed { idx, s ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${idx + 1}. ${s.productName}", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        Text(String.format(Locale.US, "%.1f г", s.amountGrams), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                        "fat" -> {
                            val tot = summary.totalFat.coerceAtLeast(0.01f)
                            val animPct = (summary.animalFat / tot) * 100f
                            val plantPct = (summary.plantOrMarineFat / tot) * 100f
                            Text(String.format(Locale.US, "• Всего съедено: %.1f г", summary.totalFat), fontSize = 14.sp)
                            Text(String.format(Locale.US, "• Животные жиры: %.1f г (%.0f%%)", summary.animalFat, animPct), fontSize = 14.sp)
                            Text(
                                text = String.format(Locale.US, "• Растительные и морские жиры: %.1f г (%.0f%%)", summary.plantOrMarineFat, plantPct),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Животные жиры содержат насыщенные кислоты и холестерин (гормоны, желчь), растительные и рыбные — поли- и мононенасыщенные (Омега-3/6/9).",
                                fontSize = 11.sp,
                                color = Color.Gray,
                                lineHeight = 14.sp
                            )
                            if (summary.topFatSources.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                Text("Топ-3 источника жиров:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                summary.topFatSources.forEachIndexed { idx, s ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${idx + 1}. ${s.productName}", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        Text(String.format(Locale.US, "%.1f г", s.amountGrams), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                        else -> {
                            val tot = summary.totalCarbs.coerceAtLeast(0.01f)
                            val frucPct = (summary.fructoseCarbs / tot) * 100f
                            Text(String.format(Locale.US, "• Всего углеводов: %.1f г", summary.totalCarbs), fontSize = 14.sp)
                            Text(String.format(Locale.US, "• Сложные (крахмал): %.1f г", summary.complexCarbs), fontSize = 14.sp)
                            Text(String.format(Locale.US, "• Глюкоза / лактоза: %.1f г", summary.glucoseCarbs), fontSize = 14.sp)
                            Text(
                                text = String.format(Locale.US, "• Фруктоза: %.1f г (%.0f%%)", summary.fructoseCarbs, frucPct),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (summary.fructoseCarbs > 35f) Color(0xFFD32F2F) else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Крахмал и глюкоза напрямую питают мышцы и мозг. Фруктоза (фрукты, мёд, 50% обычного сахара) перерабатывается только печенью и при избытке уходит в жир.",
                                fontSize = 11.sp,
                                color = Color.Gray,
                                lineHeight = 14.sp
                            )
                            if (summary.topCarbSources.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                Text("Топ-3 источника углеводов:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                summary.topCarbSources.forEachIndexed { idx, s ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${idx + 1}. ${s.productName}", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                                        Text(String.format(Locale.US, "%.1f г", s.amountGrams), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { selectedMacroType = null }) { Text("Понятно") }
            }
        )
    }

    if (showQuickCaloriesDialog) {
        QuickCaloriesDialog(
            dateLabel = formattedDateLabel,
            onDismiss = { showQuickCaloriesDialog = false },
            onConfirm = { kcalVal, noteText ->
                vm.addQuickCalories(kcalVal, noteText)
                showQuickCaloriesDialog = false
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { vm.selectDate(it) }
                    showDatePicker = false
                }) { Text("Выбрать") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Отмена") }
            }
        ) { DatePicker(state = datePickerState) }
    }

    if (showDatabaseSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDatabaseSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.fillMaxHeight(0.92f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("База продуктов", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = {
                                showDatabaseSheet = false
                                showQuickCaloriesDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ккал", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = {
                                prefilledData = null; startCameraImmediately = false; isCreatingNewProduct = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Новый", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { vm.updateSearchQuery(it) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    placeholder = { Text("Поиск в базе...", maxLines = 1, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { vm.updateSearchQuery("") }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Clear, contentDescription = "Очистить", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp)
                )

                val visibleProducts = remember(products) { products.filter { it.usageCount >= 0 } }
                val pinnedProducts = remember(visibleProducts) {
                    visibleProducts
                        .filter { vm.isProductPinned(it) }
                        .sortedWith(compareBy({ vm.getProductPinOrder(it) }, { it.id }))
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    if (pinnedProducts.isNotEmpty() && searchQuery.isBlank()) {
                        item(key = "pinned_photo_grid") {
                            PinnedPhotoGrid(
                                items = pinnedProducts,
                                onSelectToEat = { prod ->
                                    addingToDiaryProduct = prod
                                    showDatabaseSheet = false
                                },
                                onReorder = { newOrdered ->
                                    vm.updatePinnedOrder(newOrdered)
                                }
                            )
                        }
                    }

                    items(visibleProducts, key = { it.id }) { prod ->
                        ProductRowItem(
                            product = prod,
                            onSelectToEat = { addingToDiaryProduct = prod; showDatabaseSheet = false },
                            onEditClick = { prefilledData = null; editingProduct = prod }
                        )
                    }
                }
            }
        }
    }

    // Если продукт обновился в базе во время редактирования из диалога веса — подхватываем свежую версию
    val currentAddingProd = addingToDiaryProduct?.let { target ->
        products.firstOrNull { it.id == target.id } ?: target
    }

    currentAddingProd?.let { prod ->
        AddConsumptionDialog(
            product = prod,
            dateLabel = formattedDateLabel,
            onDismiss = { addingToDiaryProduct = null },
            onEditCard = {
                prefilledData = null
                editingProduct = prod
            },
            onConfirm = { grams ->
                vm.addFoodToDiary(prod, grams)
                vm.updateSearchQuery("")
                addingToDiaryProduct = null
            }
        )
    }

    editingDiaryItem?.let { item ->
        EditDiaryEntryDialog(
            item = item,
            onDismiss = { editingDiaryItem = null },
            onConfirm = { newGrams ->
                vm.updateDiaryEntryGrams(item.entry, newGrams)
                editingDiaryItem = null
            }
        )
    }

    if (isCreatingNewProduct || editingProduct != null) {
        ProductEditorDialog(
            vm = vm,
            product = editingProduct,
            allProducts = products,
            prefilledData = prefilledData,
            parser = vm.parser,
            autoLaunchCamera = startCameraImmediately,
            onDismiss = {
                isCreatingNewProduct = false; editingProduct = null; prefilledData = null; startCameraImmediately = false
            },
            onSave = { savedProd ->
                vm.saveProduct(savedProd)
                val engineRef = ttsEngine
                if (engineRef != null && opusPackManager.hasPackInstalled()) {
                    appCoroutineScope.launch {
                        kotlinx.coroutines.delay(400)
                        val savedProd = if (savedProd.id > 0) {
                            products.firstOrNull { it.id == savedProd.id } ?: savedProd
                        } else {
                            products.filter { it.name == savedProd.name }.maxByOrNull { it.id } ?: savedProd
                        }
                        engineRef.language = Locale("ru", "RU")
                        engineRef.setPitch(vm.ttsPitch.value)
                        engineRef.setSpeechRate(vm.ttsSpeed.value)
                        opusPackManager.ensureProductChunk(engineRef, savedProd, forceOverwrite = true)
                    }
                }
                isCreatingNewProduct = false; editingProduct = null; prefilledData = null; startCameraImmediately = false
            },
            onDelete = editingProduct?.let { prod -> { vm.deleteProduct(prod); editingProduct = null } }
        )
    }

    if (showStatsScreen) {
        StatsFullScreen(
            vm = vm,
            onDismiss = { showStatsScreen = false }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(vm = vm, onDismiss = { showSettingsDialog = false })
    }
}

fun isToday(millis: Long): Boolean {
    val c1 = Calendar.getInstance()
    val c2 = Calendar.getInstance().apply { timeInMillis = millis }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) && c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatFriendlyDate(millis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = millis }
    if (now.get(Calendar.YEAR) == target.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)) return "Сегодня"
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (now.get(Calendar.YEAR) == target.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)) return "Вчера"
    return SimpleDateFormat("d MMM yyyy", Locale("ru")).format(Date(millis))
}

@Composable
fun MacroSumBadge(label: String, value: Float, color: Color, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.Start,
        modifier = if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable { onClick() }.padding(horizontal = 4.dp, vertical = 2.dp) else Modifier
    ) {
        Text(text = label, fontSize = 11.sp, color = Color.DarkGray)
        Text(
            text = String.format(Locale.US, "%.1f г", value),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
fun FullHeightThumbnail(photoPath: String?, contentDescription: String?) {
    if (photoPath != null && File(photoPath).exists()) {
        AsyncImage(
            model = File(photoPath),
            contentDescription = contentDescription,
            modifier = Modifier
                .width(74.dp)
                .fillMaxHeight(),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .width(74.dp)
                .fillMaxHeight()
                .background(Color(0xFFE0E0E0)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White)
        }
    }
}

@Composable
fun ProductRowItem(
    product: Product,
    onSelectToEat: () -> Unit,
    onEditClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clickable { onSelectToEat() },
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (product.photoPath != null && File(product.photoPath).exists()) {
                AsyncImage(
                    model = File(product.photoPath),
                    contentDescription = product.name,
                    modifier = Modifier.size(58.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(Color(0xFFE0E0E0)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    product.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val infoLine = buildString {
                    append(
                        String.format(
                            Locale.US,
                            "%.0f ккал (Б:%.1f Ж:%.1f У:%.1f)",
                            product.kcalPer100, product.proteinPer100, product.fatPer100, product.carbsPer100
                        )
                    )
                    if (product.portionWeightGrams != null && product.portionWeightGrams > 0f) {
                        append(String.format(Locale.US, " • П:%.0fг", product.portionWeightGrams))
                    }
                }
                Text(
                    text = infoLine,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onEditClick, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Редактировать", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun DiaryRowItem(
    item: DiaryItemWithProduct,
    onDelete: () -> Unit,
    onEditGrams: () -> Unit
) {
    val ratio = item.entry.gramsConsumed / 100f
    val kcal = item.product.kcalPer100 * ratio

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clickable { onEditGrams() },
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.product.photoPath != null && File(item.product.photoPath).exists()) {
                AsyncImage(
                    model = File(item.product.photoPath),
                    contentDescription = item.product.name,
                    modifier = Modifier
                        .size(58.dp),
                    contentScale = ContentScale.Crop
                )
            } else if (item.product.usageCount < 0) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = "Быстрые калории", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(Color(0xFFE0E0E0)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    item.product.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val isQuickCal = item.product.usageCount < 0
                Text(
                    text = if (isQuickCal) {
                        String.format(Locale.US, "%.0f ккал (быстрый ввод)", kcal)
                    } else {
                        String.format(
                            Locale.US,
                            "%.0f%s • %.0f ккал (Б:%.1f Ж:%.1f У:%.1f)",
                            item.entry.gramsConsumed,
                            if (item.product.isPieces) " шт." else "г",
                            kcal,
                            item.product.proteinPer100 * ratio,
                            item.product.fatPer100 * ratio,
                            item.product.carbsPer100 * ratio
                        )
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFFD32F2F), modifier = Modifier.size(18.dp))
            }
        }
    }
}

fun formatCleanWeight(v: Float): String {
    return if (v % 1f == 0f) v.toInt().toString() else String.format(Locale.US, "%.1f", v).trimEnd('0').trimEnd('.')
}

@Composable
fun AddConsumptionDialog(
    product: Product,
    dateLabel: String,
    onDismiss: () -> Unit,
    onEditCard: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    val initialStr = remember(product.id, product.portionWeightGrams) {
        product.portionWeightGrams?.let { formatCleanWeight(it) } ?: "100"
    }
    var gramsField by remember(product.id, product.portionWeightGrams) {
        mutableStateOf(TextFieldValue(text = initialStr, selection = TextRange(0, initialStr.length)))
    }
    var portionTaps by remember(product.id, product.portionWeightGrams) {
        mutableIntStateOf(if (product.portionWeightGrams != null && product.portionWeightGrams > 0f) 1 else 0)
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Внести ($dateLabel)",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = product.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (product.photoPath != null && File(product.photoPath).exists()) {
                        AsyncImage(
                            model = File(product.photoPath),
                            contentDescription = product.name,
                            modifier = Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Color.LightGray, RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFE0E0E0)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = gramsField,
                    onValueChange = {
                        gramsField = it
                        val pW = product.portionWeightGrams
                        val curW = it.text.replace(",", ".").toFloatOrNull() ?: 0f
                        portionTaps = if (pW != null && pW > 0f && curW > 0f && kotlin.math.abs((curW / pW) - kotlin.math.round(curW / pW)) < 0.02f) {
                            kotlin.math.round(curW / pW).toInt()
                        } else 0
                    },
                    label = { Text(if (product.isPieces) "Количество (шт. / капсул / капель)" else "Вес (граммы)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        val g = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                        if (g > 0f) onConfirm(g)
                    }),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (product.portionWeightGrams != null && product.portionWeightGrams > 0f) {
                        val pW = product.portionWeightGrams
                        val pStr = formatCleanWeight(pW)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AssistChip(
                                onClick = {
                                    val curW = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                                    val nextW = if (portionTaps == 0) pW else curW + pW
                                    val nextTaps = if (portionTaps == 0) 1 else portionTaps + 1
                                    portionTaps = nextTaps
                                    val nextStr = formatCleanWeight(nextW)
                                    gramsField = TextFieldValue(nextStr, TextRange(nextStr.length))
                                },
                                label = { Text(if (product.isPieces) "+ Приём ($pStr шт.)" else "+ Порция (${pStr}г)") }
                            )
                            if (portionTaps > 0) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "×$portionTaps",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    TextButton(
                        onClick = onEditCard,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ред. карточку", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val g = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                if (g > 0) onConfirm(g)
            }) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditDiaryEntryDialog(
    item: DiaryItemWithProduct,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    val initialStr = remember { formatCleanWeight(item.entry.gramsConsumed) }
    var gramsField by remember {
        mutableStateOf(TextFieldValue(text = initialStr, selection = TextRange(0, initialStr.length)))
    }
    var portionTaps by remember {
        val pW = item.product.portionWeightGrams
        val curW = item.entry.gramsConsumed
        mutableIntStateOf(
            if (pW != null && pW > 0f && curW > 0f && kotlin.math.abs((curW / pW) - kotlin.math.round(curW / pW)) < 0.02f) {
                kotlin.math.round(curW / pW).toInt()
            } else 0
        )
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val currentWeight = (gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f).coerceAtLeast(0f)
    val ratio = currentWeight / 100f
    val calcKcal = item.product.kcalPer100 * ratio
    val calcProt = item.product.proteinPer100 * ratio
    val calcFat = item.product.fatPer100 * ratio
    val calcCarbs = item.product.carbsPer100 * ratio
    val calcFiber = item.product.fiberPer100 * ratio

    val sortedPortionNutrients = remember(item.product, currentWeight) {
        fun toGrams(amt: Float, u: String): Double = amt.toDouble() * when (u.trim().lowercase()) {
            "г", "g", "гр" -> 1.0
            "мг", "mg" -> 0.001
            "мкг", "mcg", "ug" -> 0.000001
            else -> 0.001
        }
        item.product.getNutrientsList()
            .mapNotNull { n ->
                val scaled = n.amountPer100 * ratio
                if (scaled <= 0.0001f) null
                else Triple(n.name, scaled, n.unit.trim().ifBlank { "мг" })
            }
            .sortedByDescending { (_, amt, u) -> toGrams(amt, u) }
            .map { (sym, amt, rawUnit) ->
                var v = amt
                var u = rawUnit
                if (u.equals("мг", ignoreCase = true) && v >= 1000f) {
                    v /= 1000f; u = "г"
                } else if (u.equals("мкг", ignoreCase = true) && v >= 1000f) {
                    v /= 1000f; u = "мг"
                }
                val vStr = if (v >= 10f) kotlin.math.round(v).toInt().toString()
                else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
                "$sym: $vStr $u"
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Изменить вес в рационе",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.product.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (item.product.photoPath != null && File(item.product.photoPath).exists()) {
                        AsyncImage(
                            model = File(item.product.photoPath),
                            contentDescription = item.product.name,
                            modifier = Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, Color.LightGray, RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else if (item.product.usageCount < 0) {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFE0E0E0)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = gramsField,
                    onValueChange = {
                        gramsField = it
                        val pW = item.product.portionWeightGrams
                        val curW = it.text.replace(",", ".").toFloatOrNull() ?: 0f
                        portionTaps = if (pW != null && pW > 0f && curW > 0f && kotlin.math.abs((curW / pW) - kotlin.math.round(curW / pW)) < 0.02f) {
                            kotlin.math.round(curW / pW).toInt()
                        } else 0
                    },
                    label = { Text(if (item.product.isPieces) "Принято (шт. / капсул / капель)" else "Съедено (граммы)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        val g = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                        if (g > 0f) onConfirm(g)
                    }),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )

                if (item.product.portionWeightGrams != null && item.product.portionWeightGrams > 0f) {
                    val pW = item.product.portionWeightGrams
                    val pStr = formatCleanWeight(pW)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(
                            onClick = {
                                val curW = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                                val nextW = if (portionTaps == 0) pW else curW + pW
                                val nextTaps = if (portionTaps == 0) 1 else portionTaps + 1
                                portionTaps = nextTaps
                                val nextStr = formatCleanWeight(nextW)
                                gramsField = TextFieldValue(nextStr, TextRange(nextStr.length))
                            },
                            label = { Text(if (item.product.isPieces) "+ Приём ($pStr шт.)" else "+ Порция (${pStr}г)") }
                        )
                        if (portionTaps > 0) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "×$portionTaps",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Блок живого расчёта КБЖУ и нутриентов порции (по убыванию количества)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Итого: %.0f ккал • Б: %.1f г • Ж: %.1f г • У: %.1f г${if (calcFiber > 0.05f) " • Кл: %.1f г" else ""}",
                                calcKcal, calcProt, calcFat, calcCarbs, calcFiber
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            lineHeight = 15.sp
                        )

                        if (sortedPortionNutrients.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f))
                            Text(
                                text = "Нутриенты в порции (по убыванию):",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.DarkGray
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                sortedPortionNutrients.forEach { chipText ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                    ) {
                                        Text(
                                            text = chipText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val g = gramsField.text.replace(",", ".").toFloatOrNull() ?: 0f
                if (g > 0) onConfirm(g)
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductEditorDialog(
    vm: FoodViewModel? = null,
    product: Product?,
    allProducts: List<Product> = emptyList(),
    prefilledData: ParsedProductData? = null,
    parser: ProductParser,
    autoLaunchCamera: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (Product) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(prefilledData?.name ?: product?.name ?: "") }
    var kcal100 by remember { mutableStateOf(prefilledData?.kcal?.toString() ?: product?.kcalPer100?.toString() ?: "") }
    var prot100 by remember { mutableStateOf(prefilledData?.protein?.toString() ?: product?.proteinPer100?.toString() ?: "") }
    var fat100 by remember { mutableStateOf(prefilledData?.fat?.toString() ?: product?.fatPer100?.toString() ?: "") }
    var carbs100 by remember { mutableStateOf(prefilledData?.carbs?.toString() ?: product?.carbsPer100?.toString() ?: "") }
    var fiber100 by remember { mutableStateOf(prefilledData?.fiber?.toString() ?: product?.fiberPer100?.takeIf { it > 0f }?.toString() ?: "") }
    var portionGrams by remember { mutableStateOf(prefilledData?.weightGrams?.toString() ?: product?.portionWeightGrams?.toString() ?: "") }
    var isPinnedPhoto by remember {
        mutableStateOf(
            try {
                product?.recipeJson?.contains("\"isPinnedPhoto\":true") == true ||
                    (product?.recipeJson?.contains("isPinnedPhoto") == true && org.json.JSONObject(product.recipeJson).optBoolean("isPinnedPhoto", false))
            } catch (_: Exception) { false }
        )
    }
    val existingPinOrder = remember(product) {
        try {
            if (product?.recipeJson?.contains("pinOrder") == true) {
                org.json.JSONObject(product.recipeJson).optInt("pinOrder", Int.MAX_VALUE)
            } else Int.MAX_VALUE
        } catch (_: Exception) { Int.MAX_VALUE }
    }
    var isSupplementPieces by remember { mutableStateOf(product?.isPieces ?: false) }
    var isLiquidDrops by remember {
        mutableStateOf(
            try {
                product?.recipeJson?.contains("\"isDrops\":true") == true ||
                    (product?.recipeJson?.contains("isDrops") == true && org.json.JSONObject(product.recipeJson).optBoolean("isDrops", false))
            } catch (_: Exception) { false }
        )
    }
    var labelServingCountText by remember {
        mutableStateOf(
            try {
                if (product?.recipeJson?.contains("labelServingCount") == true) {
                    formatCleanWeight(org.json.JSONObject(product.recipeJson).optDouble("labelServingCount", 1.0).toFloat())
                } else "1"
            } catch (_: Exception) { "1" }
        )
    }
    var selectedChemFormId by remember {
        mutableStateOf(
            try {
                if (product?.recipeJson?.contains("chemFormId") == true) {
                    org.json.JSONObject(product.recipeJson).optString("chemFormId", "elemental_direct")
                } else "elemental_direct"
            } catch (_: Exception) { "elemental_direct" }
        )
    }
    var chemDropdownExpanded by remember { mutableStateOf(false) }

    val nutrientsList = remember {
        mutableStateListOf<NutrientItem>().apply {
            if (prefilledData != null) addAll(prefilledData.nutrients)
            else if (product != null) {
                val rawList = product.getNutrientsList()
                if (product.isPieces) {
                    val srvCnt = try {
                        org.json.JSONObject(product.recipeJson).optDouble("labelServingCount", 1.0).toFloat().coerceAtLeast(1f)
                    } catch (_: Exception) { 1f }
                    addAll(rawList.map { it.copy(amountPer100 = (kotlin.math.round((it.amountPer100 / 100f * srvCnt) * 100f) / 100f)) })
                } else {
                    addAll(rawList)
                }
            }
        }
    }

    // Состав сложного блюда (рецепт из простых продуктов базы)
    val initialRecipe = remember(product) { product?.getRecipeData() ?: (null to emptyList()) }
    val recipeItems = remember {
        mutableStateListOf<RecipeIngredient>().apply { addAll(initialRecipe.second) }
    }
    var cookedWeightText by remember {
        mutableStateOf(initialRecipe.first?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() } ?: "")
    }
    var showIngredientPicker by remember { mutableStateOf(false) }

    val rawTotalWeight = recipeItems.sumOf { it.weightGrams.toDouble() }.toFloat()

    fun recalculateFromRecipe() {
        if (recipeItems.isEmpty()) return
        val finalW = cookedWeightText.replace(",", ".").toFloatOrNull()?.takeIf { it > 0f } ?: rawTotalWeight
        if (finalW <= 0f) return

        var sumKcal = 0f; var sumP = 0f; var sumF = 0f; var sumC = 0f; var sumFiber = 0f
        fun toGrams(u: String): Double = when (u.trim().lowercase()) {
            "г", "g", "гр" -> 1.0
            "мг", "mg" -> 0.001
            "мкг", "mcg", "ug" -> 0.000001
            else -> 1.0
        }
        val nutrGramsTotals = linkedMapOf<String, Pair<Double, String>>()

        for (ing in recipeItems) {
            val baseProd = allProducts.firstOrNull { it.id == ing.productId }
                ?: allProducts.firstOrNull { it.name.equals(ing.productName, ignoreCase = true) }
            if (baseProd != null && ing.weightGrams > 0f) {
                val r = ing.weightGrams / 100f
                sumKcal += baseProd.kcalPer100 * r
                sumP += baseProd.proteinPer100 * r
                sumF += baseProd.fatPer100 * r
                sumC += baseProd.carbsPer100 * r
                val effectiveFiber = if (baseProd.fiberPer100 > 0f) baseProd.fiberPer100 else parser.calculateRecipeFiber(baseProd.name)
                sumFiber += effectiveFiber * r

                val effectiveNutrients = baseProd.getNutrientsList().ifEmpty { parser.calculateRecipeNutrients(baseProd.name) }
                effectiveNutrients.forEach { n ->
                    val sym = normalizeNutrientNameClient(n.name)
                    val u = n.unit.trim().ifBlank { "мг" }
                    val gVal = (n.amountPer100 * r).toDouble() * toGrams(u)
                    val prev = nutrGramsTotals[sym]
                    if (prev == null) nutrGramsTotals[sym] = gVal to u
                    else nutrGramsTotals[sym] = (prev.first + gVal) to prev.second
                }
            }
        }

        val factor = 100f / finalW
        kcal100 = String.format(Locale.US, "%.1f", sumKcal * factor)
        prot100 = String.format(Locale.US, "%.1f", sumP * factor)
        fat100 = String.format(Locale.US, "%.1f", sumF * factor)
        carbs100 = String.format(Locale.US, "%.1f", sumC * factor)
        fiber100 = if (sumFiber > 0f) String.format(Locale.US, "%.1f", sumFiber * factor) else ""

        nutrientsList.clear()
        nutrGramsTotals.forEach { (sym, pair) ->
            val (totalGrams, unit) = pair
            val unitFactor = toGrams(unit)
            val per100 = if (unitFactor > 0.0) ((totalGrams / unitFactor) * factor).toFloat() else 0f
            if (per100 >= 0.01f) {
                val rounded = (per100 * 100f).toInt() / 100f
                nutrientsList.add(NutrientItem(sym, rounded, unit))
            }
        }
        Toast.makeText(context, "Пересчитано на 100г готового блюда!", Toast.LENGTH_SHORT).show()
    }

    var photoPath by remember { mutableStateOf(prefilledData?.photoPath ?: product?.photoPath) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var scanResultAlert by remember { mutableStateOf<String?>(null) }
    var showImageCropper by remember { mutableStateOf(false) }
    val isLoading = statusMessage != null

    val k100Val = kcal100.replace(",", ".").toFloatOrNull() ?: 0f
    val pGramsVal = portionGrams.replace(",", ".").toFloatOrNull()
    val calculatedPortionKcal = if (pGramsVal != null && pGramsVal > 0) (k100Val * pGramsVal) / 100f else null

    fun applyParsedData(parsed: ParsedProductData, isLabelOnly: Boolean = false) {
        if ((!isLabelOnly || name.isBlank()) && parsed.name.isNotBlank()) {
            name = parsed.name
        }
        if (parsed.kcal > 0f) kcal100 = parsed.kcal.toString()
        if (parsed.protein > 0f) prot100 = parsed.protein.toString()
        if (parsed.fat > 0f || parsed.kcal > 0f) fat100 = parsed.fat.toString()
        if (parsed.carbs > 0f || parsed.kcal > 0f) carbs100 = parsed.carbs.toString()
        if (parsed.fiber > 0f) fiber100 = parsed.fiber.toString()
        if (parsed.weightGrams != null) portionGrams = parsed.weightGrams.toString()
        if (parsed.photoPath != null) photoPath = parsed.photoPath
        if (parsed.nutrients.isNotEmpty()) {
            nutrientsList.clear()
            nutrientsList.addAll(parsed.nutrients)
        }
    }

    var labelCameraUri by remember { mutableStateOf<Uri?>(null) }
    var rawLabelPathForCrop by remember { mutableStateOf<String?>(null) }

    val takeLabelPictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && labelCameraUri != null) {
            labelCameraUri?.let { uriToBitmap(context, it) }?.let { bmp ->
                // Сохраняем снимок и открываем рамку обрезки, чтобы выделить только белую этикетку без фона
                rawLabelPathForCrop = parser.saveBitmapToInternalStorage(bmp)
            }
        }
    }

    fun startLabelCamera() {
        val photoFile = File(context.cacheDir, "label_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        labelCameraUri = uri
        takeLabelPictureLauncher.launch(uri)
    }

    val labelPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startLabelCamera()
        else scanResultAlert = "Для съёмки этикетки нужно разрешение на использование камеры."
    }

    fun launchLabelScanner() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startLabelCamera()
        } else {
            labelPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchBarcodeScanner() {
        statusMessage = "Запуск сканера штрихкодов..."
        val scanner = GmsBarcodeScanning.getClient(context)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val codeValue = barcode.rawValue
                if (!codeValue.isNullOrBlank()) {
                    statusMessage = "Штрихкод $codeValue считан. Поиск в базах..."
                    scope.launch {
                        val parsed = parser.lookupBarcode(codeValue)
                        statusMessage = null
                        applyParsedData(parsed)
                        if (parsed.kcal == 0f && parsed.protein == 0f) {
                            scanResultAlert = "Штрихкод $codeValue успешно считан, но товар не найден в открытых базах.\n\nВы можете нажать «Этикетка» и сфотографировать состав и КБЖУ прямо с упаковки."
                        } else {
                            Toast.makeText(context, "Товар найден по штрихкоду!", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    statusMessage = null
                    scanResultAlert = "Штрихкод не распознан. Попробуйте навести камеру ближе."
                }
            }
            .addOnCanceledListener {
                statusMessage = null
            }
            .addOnFailureListener { e ->
                statusMessage = null
                scanResultAlert = "Модуль сканера Google Play Services ещё загружается или недоступен (${e.localizedMessage ?: "ошибка"}).\n\nПопробуйте через 10 секунд или используйте кнопку «Этикетка» для фото упаковки."
            }
    }

    LaunchedEffect(autoLaunchCamera) { if (autoLaunchCamera) launchBarcodeScanner() }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { uriToBitmap(context, it)?.let { bmp -> photoPath = parser.saveBitmapToInternalStorage(bmp) } }
    }

    val screenshotParserLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            uriToBitmap(context, it)?.let { bmp ->
                statusMessage = "Распознавание скриншота (Tesseract OCR)..."
                scope.launch {
                    val parsed = parser.parseStoreScreenshot(bmp)
                    statusMessage = null
                    applyParsedData(parsed)
                    Toast.makeText(context, "Данные со скриншота извлечены!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    statusMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Обработка", fontSize = 17.sp) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(msg, fontSize = 14.sp)
                }
            },
            confirmButton = {}
        )
    }

    scanResultAlert?.let { alertMsg ->
        AlertDialog(
            onDismissRequest = { scanResultAlert = null },
            title = { Text("Результат сканирования", fontSize = 17.sp) },
            text = { Text(alertMsg, fontSize = 14.sp) },
            confirmButton = {
                Button(onClick = { scanResultAlert = null }) { Text("Понятно") }
            }
        )
    }

    rawLabelPathForCrop?.takeIf { File(it).exists() }?.let { validLabelPath ->
        ImageCropperDialog(
            imagePath = validLabelPath,
            parser = parser,
            onDismiss = { rawLabelPathForCrop = null },
            onImageSaved = { croppedPath ->
                rawLabelPathForCrop = null
                val croppedBmp = android.graphics.BitmapFactory.decodeFile(croppedPath)
                if (croppedBmp != null) {
                    statusMessage = "Распознавание текста этикетки (OCR)..."
                    scope.launch {
                        val parsed = parser.parsePackageLabelPhoto(croppedBmp)
                        statusMessage = null
                        applyParsedData(parsed, isLabelOnly = true)
                        if (parsed.kcal == 0f && parsed.protein == 0f && parsed.nutrients.isEmpty()) {
                            scanResultAlert = "Не удалось прочитать цифры КБЖУ с выделенной области. Попробуйте приблизить текст Пищевой ценности и Состава."
                        } else {
                            Toast.makeText(context, "Этикетка распознана!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        )
    }

    val currentPhotoForCrop = photoPath
    if (showImageCropper && currentPhotoForCrop != null && File(currentPhotoForCrop).exists()) {
        ImageCropperDialog(
            imagePath = currentPhotoForCrop,
            parser = parser,
            onDismiss = { showImageCropper = false },
            onImageSaved = { updatedPath -> photoPath = updatedPath; showImageCropper = false }
        )
    }

    if (showIngredientPicker) {
        IngredientPickerDialog(
            products = allProducts.filter { it.id != (product?.id ?: -1) },
            onDismiss = { showIngredientPicker = false },
            onSelect = { selectedProd ->
                recipeItems.add(RecipeIngredient(selectedProd.id, selectedProd.name, 100f))
                val newRawSum = recipeItems.sumOf { it.weightGrams.toDouble() }.toFloat()
                if (cookedWeightText.isBlank()) {
                    cookedWeightText = newRawSum.toInt().toString()
                }
                showIngredientPicker = false
            }
        )
    }

    // Широкое окно на 96% ширины экрана, чтобы надписи не переносились в столбик
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.96f)
            .padding(vertical = 12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = if (product == null) "Новый продукт" else "Редактировать карточку",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { launchBarcodeScanner() },
                        modifier = Modifier.weight(1f),
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Штрихкод", fontSize = 12.sp, maxLines = 1)
                    }

                    FilledTonalButton(
                        onClick = { launchLabelScanner() },
                        modifier = Modifier.weight(1f),
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Этикетка", fontSize = 12.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { screenshotParserLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Скрин", fontSize = 12.sp, maxLines = 1)
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }

                Spacer(Modifier.height(8.dp))

                // Блок фото + кнопки редактирования
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    if (photoPath != null && File(photoPath!!).exists()) {
                        AsyncImage(
                            model = File(photoPath!!),
                            contentDescription = null,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, Color.LightGray, RoundedCornerShape(8.dp))
                                .clickable { showImageCropper = true },
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEEEEEE)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Image, contentDescription = null, tint = Color.Gray) }
                    }

                    Spacer(Modifier.width(8.dp))

                    Column {
                        TextButton(
                            onClick = { photoPicker.launch("image/*") },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Выбрать фото", fontSize = 13.sp, maxLines = 1)
                        }

                        if (photoPath != null && File(photoPath!!).exists()) {
                            TextButton(
                                onClick = { showImageCropper = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Default.CropRotate, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Обрезать / Повернуть", fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название продукта") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = kcal100,
                        onValueChange = { kcal100 = it },
                        label = { Text("Ккал/100г", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = prot100,
                        onValueChange = { prot100 = it },
                        label = { Text("Белки", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = fat100,
                        onValueChange = { fat100 = it },
                        label = { Text("Жиры", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = carbs100,
                        onValueChange = { carbs100 = it },
                        label = { Text("Углеводы", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = fiber100,
                        onValueChange = { fiber100 = it },
                        label = { Text("Клетчатка/100г", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = portionGrams,
                        onValueChange = { portionGrams = it },
                        label = { Text(if (isSupplementPieces) (if (isLiquidDrops) "Один приём (капель)" else "Один приём (шт.)") else "Порция (г)", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isPinnedPhoto) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isPinnedPhoto = !isPinnedPhoto }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Закрепить как фото вверху базы", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Крупная фото-плитка без текста для быстрого выбора без скролла", fontSize = 10.sp, color = Color.DarkGray, lineHeight = 13.sp)
                        }
                        Switch(
                            checked = isPinnedPhoto,
                            onCheckedChange = { isPinnedPhoto = it }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSupplementPieces) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("БАД (капсулы / таблетки / капли)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    when {
                                        isSupplementPieces && isLiquidDrops -> "Укажите капель в 1 мл и концентрацию активного вещества на 1 мл с флакона"
                                        isSupplementPieces -> "Активные вещества вводятся НА 1 ПОРЦИЮ с этикетки, а ваш приём задаётся в шт."
                                        else -> "Обычный продукт: нутриенты и порция задаются на 100 г"
                                    },
                                    fontSize = 10.sp,
                                    color = Color.DarkGray,
                                    lineHeight = 13.sp
                                )
                            }
                            Switch(
                                checked = isSupplementPieces,
                                onCheckedChange = { isSupplementPieces = it }
                            )
                        }

                        if (isSupplementPieces) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                val typeBorder = BorderStroke(1.dp, Color(0xFF9E9E9E))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = typeBorder,
                                    color = if (!isLiquidDrops) Color(0xFFC8E6C9) else Color.Transparent,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (isLiquidDrops) {
                                                isLiquidDrops = false
                                                labelServingCountText = "1"
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Капсулы / табл.",
                                            fontSize = 11.sp,
                                            fontWeight = if (!isLiquidDrops) FontWeight.Bold else FontWeight.Normal,
                                            color = if (!isLiquidDrops) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = typeBorder,
                                    color = if (isLiquidDrops) Color(0xFFC8E6C9) else Color.Transparent,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (!isLiquidDrops) {
                                                isLiquidDrops = true
                                                if (labelServingCountText == "1") labelServingCountText = "40"
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Капли (раствор)",
                                            fontSize = 11.sp,
                                            fontWeight = if (isLiquidDrops) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isLiquidDrops) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = labelServingCountText,
                                onValueChange = { labelServingCountText = it },
                                label = {
                                    Text(
                                        text = if (isLiquidDrops) "Капель в 1 мл (с инструкции, напр. 40)" else "Размер порции с этикетки (шт. / капсул)",
                                        fontSize = 11.sp
                                    )
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                val currentForm = SUPPLEMENT_CHEM_FORMS.firstOrNull { it.id == selectedChemFormId } ?: SUPPLEMENT_CHEM_FORMS.first()
                Box(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    OutlinedButton(
                        onClick = { chemDropdownExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Форма нутриента: ${currentForm.title}",
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = chemDropdownExpanded,
                        onDismissRequest = { chemDropdownExpanded = false }
                    ) {
                        SUPPLEMENT_CHEM_FORMS.forEach { form ->
                            DropdownMenuItem(
                                text = { Text(form.title, fontSize = 12.sp) },
                                onClick = {
                                    selectedChemFormId = form.id
                                    chemDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Блок рецепта (скрываем для БАДов)
                if (!isSupplementPieces) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Рецепт (из базы):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(
                                onClick = { showIngredientPicker = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Ингредиент", fontSize = 12.sp)
                            }
                        }

                        if (recipeItems.isNotEmpty()) {
                            recipeItems.forEachIndexed { idx, ing ->
                                var wStr by remember(idx, ing.productId) {
                                    mutableStateOf(if (ing.weightGrams % 1f == 0f) ing.weightGrams.toInt().toString() else ing.weightGrams.toString())
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = ing.productName,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1.5f)
                                    )
                                    OutlinedTextField(
                                        value = wStr,
                                        onValueChange = {
                                            wStr = it
                                            val v = it.replace(",", ".").toFloatOrNull() ?: 0f
                                            recipeItems[idx] = ing.copy(weightGrams = v)
                                        },
                                        suffix = { Text("г", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    IconButton(
                                        onClick = { recipeItems.removeAt(idx) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Удалить", modifier = Modifier.size(15.dp), tint = Color.Gray)
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = String.format(Locale.US, "Сырая масса: %.0f г", rawTotalWeight),
                                fontSize = 12.sp,
                                color = Color.DarkGray
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = cookedWeightText,
                                    onValueChange = { cookedWeightText = it },
                                    label = { Text("Вес готового (г)", fontSize = 11.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1.1f)
                                )
                                Button(
                                    onClick = { recalculateFromRecipe() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Пересчитать", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                }

                Spacer(Modifier.height(10.dp))

                // Построчная таблица соли, витаминов и минералов
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = when {
                                isSupplementPieces && isLiquidDrops -> "Концентрация в 1 мл (с флакона):"
                                isSupplementPieces -> "Активные вещества в порции:"
                                else -> "Нутриенты (на 100 г):"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("1 г = 1 000 мг = 1 000 000 мкг", fontSize = 10.sp, color = Color.Gray)
                    }
                    Row {
                        if (name.isNotBlank() && !isSupplementPieces) {
                            TextButton(
                                onClick = {
                                    if (recipeItems.isNotEmpty()) {
                                        recalculateFromRecipe()
                                        return@TextButton
                                    }
                                    val guessed = parser.calculateRecipeNutrients(name)
                                    val guessedFiber = parser.calculateRecipeFiber(name)
                                    if (guessedFiber > 0f) {
                                        fiber100 = formatCleanWeight(guessedFiber)
                                    }
                                    if (guessed.isNotEmpty()) {
                                        nutrientsList.clear()
                                        nutrientsList.addAll(guessed)
                                        Toast.makeText(context, "Обновлено по справочнику (${guessed.size} нутр.)!", Toast.LENGTH_SHORT).show()
                                    }

                                    // Если локально нашлось мало нутриентов (< 4) или не нашлось вовсе — дополняем из онлайн-базы без потери локальных данных
                                    if (guessed.size < 4) {
                                        if (guessed.isEmpty()) {
                                            statusMessage = "Онлайн-поиск «$name» в открытой базе..."
                                        }
                                        scope.launch {
                                            val online = parser.lookupProductOnlineByName(name)
                                            statusMessage = null
                                            if (online != null) {
                                                if (kcal100.isBlank() && online.kcal > 0f) kcal100 = formatCleanWeight(online.kcal)
                                                if (prot100.isBlank() && online.protein > 0f) prot100 = formatCleanWeight(online.protein)
                                                if (fat100.isBlank() && online.fat > 0f) fat100 = formatCleanWeight(online.fat)
                                                if (carbs100.isBlank() && online.carbs > 0f) carbs100 = formatCleanWeight(online.carbs)
                                                if (fiber100.isBlank() && online.fiber > 0f) fiber100 = formatCleanWeight(online.fiber)

                                                val existingNames = nutrientsList.map { normalizeNutrientNameClient(it.name).lowercase() }.toSet()
                                                val addedFromOnline = online.nutrients.filter {
                                                    normalizeNutrientNameClient(it.name).lowercase() !in existingNames
                                                }
                                                if (addedFromOnline.isNotEmpty()) {
                                                    nutrientsList.addAll(addedFromOnline)
                                                }
                                                if (guessed.isEmpty()) {
                                                    Toast.makeText(context, "Найдено онлайн (${online.nutrients.size} нутр.)!", Toast.LENGTH_SHORT).show()
                                                } else if (addedFromOnline.isNotEmpty()) {
                                                    Toast.makeText(context, "Дополнено онлайн (+${addedFromOnline.size} нутр.)!", Toast.LENGTH_SHORT).show()
                                                }
                                            } else if (guessed.isEmpty() && guessedFiber == 0f) {
                                                Toast.makeText(context, "Продукт не найден ни в локальной, ни в онлайн-базе", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Text("Авто", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        TextButton(
                            onClick = { nutrientsList.add(NutrientItem("", 0f, "мг")) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Поле", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }

                nutrientsList.forEachIndexed { index, item ->
                    var amountStr by remember(index, item.name, item.amountPer100) {
                        mutableStateOf(if (item.amountPer100 > 0f) formatCleanWeight(item.amountPer100) else "")
                    }
                    var presetExpanded by remember(index) { mutableStateOf(false) }
                    var unitExpanded by remember(index) { mutableStateOf(false) }

                    val matchingPresets = remember(item.name) {
                        val q = item.name.trim().lowercase()
                        if (q.isEmpty()) NUTRIENT_PRESETS
                        else NUTRIENT_PRESETS.filter { (sym, full, _) ->
                            sym.lowercase().contains(q) || full.lowercase().contains(q)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1.3f)) {
                            OutlinedTextField(
                                value = item.name,
                                onValueChange = {
                                    nutrientsList[index] = item.copy(name = it)
                                    presetExpanded = true
                                },
                                placeholder = { Text("Элемент", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = {
                                    IconButton(onClick = { presetExpanded = !presetExpanded }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Список", modifier = Modifier.size(18.dp))
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            DropdownMenu(
                                expanded = presetExpanded && matchingPresets.isNotEmpty(),
                                onDismissRequest = { presetExpanded = false },
                                properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                                modifier = Modifier.heightIn(max = 220.dp)
                            ) {
                                matchingPresets.forEach { (sym, fullName, defUnit) ->
                                    DropdownMenuItem(
                                        text = { Text("$sym — $fullName ($defUnit)", fontSize = 12.sp) },
                                        onClick = {
                                            nutrientsList[index] = item.copy(name = sym, unit = defUnit)
                                            presetExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = amountStr,
                            onValueChange = {
                                amountStr = it
                                val v = it.replace(",", ".").toFloatOrNull() ?: 0f
                                nutrientsList[index] = item.copy(amountPer100 = v)
                            },
                            placeholder = { Text("Кол-во", fontSize = 12.sp, maxLines = 1) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.85f)
                        )

                        Box(modifier = Modifier.weight(0.75f)) {
                            OutlinedButton(
                                onClick = { unitExpanded = true },
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                shape = RoundedCornerShape(4.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = item.unit.ifBlank { "мг" },
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            DropdownMenu(
                                expanded = unitExpanded,
                                onDismissRequest = { unitExpanded = false }
                            ) {
                                UNIT_PRESETS.forEach { (uCode, uLabel) ->
                                    DropdownMenuItem(
                                        text = { Text(uLabel, fontSize = 12.sp) },
                                        onClick = {
                                            nutrientsList[index] = item.copy(unit = uCode)
                                            unitExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { nutrientsList.removeAt(index) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Удалить", modifier = Modifier.size(16.dp), tint = Color.Gray)
                        }
                    }
                }
                if (isSupplementPieces && vm != null && nutrientsList.isNotEmpty()) {
                    val userNorms by vm.nutrientNorms.collectAsState()
                    val dispMode by vm.nutrientDisplayMode.collectAsState()
                    val srvCnt = (labelServingCountText.replace(",", ".").toFloatOrNull() ?: 1f).coerceAtLeast(1f)
                    val firstActive = nutrientsList.firstOrNull { it.name.isNotBlank() && it.amountPer100 > 0f }
                    if (firstActive != null) {
                        val sym = normalizeNutrientNameClient(firstActive.name)
                        val perPieceRaw = firstActive.amountPer100 / srvCnt
                        val formFactor = if (currentForm.targetSymbol == sym || currentForm.targetSymbol == "ALL") {
                            if (currentForm.id == "elemental_direct") 1.0f else (currentForm.elementalShare * currentForm.absorptionRate).toFloat()
                        } else 1.0f
                        val useBio = dispMode == 1 || dispMode == 2
                        val perPieceEffective = if (useBio) perPieceRaw * formFactor else perPieceRaw

                        val normObj = userNorms.firstOrNull { normalizeNutrientNameClient(it.name).equals(sym, ignoreCase = true) }
                        if (normObj != null && normObj.dailyNorm > 0f && perPieceEffective > 0f) {
                            fun uFactor(u: String) = when (u.trim().lowercase()) {
                                "г", "g", "гр" -> 1.0f
                                "мг", "mg" -> 0.001f
                                "мкг", "mcg", "ug" -> 0.000001f
                                else -> 1.0f
                            }
                            val normInItemUnit = normObj.dailyNorm * (uFactor(normObj.unit) / uFactor(firstActive.unit))
                            val recommendedPieces = kotlin.math.ceil(normInItemUnit / perPieceEffective).toInt().coerceAtLeast(1)

                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFE8F5E9),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Расчёт дозы под вашу норму ($sym):",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF1B5E20)
                                    )
                                    val unitWord = if (isLiquidDrops) "кап." else "шт."
                                    val rawPerPieceStr = String.format(Locale.US, "%.4f", perPieceRaw).trimEnd('0').trimEnd('.')
                                    val effPerPieceStr = String.format(Locale.US, "%.4f", perPieceEffective).trimEnd('0').trimEnd('.')
                                    val bioSuffix = if (useBio && formFactor < 0.99f) " (усв. $effPerPieceStr)" else ""
                                    Text(
                                        text = "В 1 $unitWord: $rawPerPieceStr ${firstActive.unit}$bioSuffix • Ваша норма: ${formatCleanWeight(normObj.dailyNorm)} ${normObj.unit}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF2E7D32)
                                    )
                                    FilledTonalButton(
                                        onClick = { portionGrams = recommendedPieces.toString() },
                                        modifier = Modifier.fillMaxWidth().height(34.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Установить один приём: $recommendedPieces $unitWord (закроет 100% нормы)",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        if (name.isNotBlank()) {
                            val srvCnt = (labelServingCountText.replace(",", ".").toFloatOrNull() ?: 1f).coerceAtLeast(1f)
                            val finalNutrients = nutrientsList.map { nItem ->
                                val normSym = normalizeNutrientNameClient(nItem.name)
                                val scaledAmt = if (isSupplementPieces) (nItem.amountPer100 / srvCnt) * 100f else nItem.amountPer100
                                nItem.copy(name = normSym, amountPer100 = scaledAmt)
                            }

                            val baseJsonStr = Product.recipeToJson(cookedWeightText.replace(",", ".").toFloatOrNull(), recipeItems)
                            val metaObj = if (baseJsonStr.isNotBlank()) org.json.JSONObject(baseJsonStr) else org.json.JSONObject()
                            if (selectedChemFormId != "elemental_direct") {
                                metaObj.put("chemFormId", selectedChemFormId)
                            }
                            if (isSupplementPieces) {
                                metaObj.put("labelServingCount", srvCnt.toDouble())
                                metaObj.put("isDrops", isLiquidDrops)
                            }
                            if (isPinnedPhoto) {
                                metaObj.put("isPinnedPhoto", true)
                                if (existingPinOrder != Int.MAX_VALUE) {
                                    metaObj.put("pinOrder", existingPinOrder)
                                }
                            }
                            val finalRecipeJson = if (metaObj.length() > 0) metaObj.toString() else ""

                            onSave(
                                Product(
                                    id = product?.id ?: 0,
                                    name = name.trim(),
                                    kcalPer100 = kcal100.replace(",", ".").toFloatOrNull() ?: 0f,
                                    proteinPer100 = prot100.replace(",", ".").toFloatOrNull() ?: 0f,
                                    fatPer100 = fat100.replace(",", ".").toFloatOrNull() ?: 0f,
                                    carbsPer100 = carbs100.replace(",", ".").toFloatOrNull() ?: 0f,
                                    fiberPer100 = fiber100.replace(",", ".").toFloatOrNull() ?: 0f,
                                    portionWeightGrams = portionGrams.replace(",", ".").toFloatOrNull(),
                                    photoPath = photoPath,
                                    extraNutrients = Product.nutrientsToJson(finalNutrients),
                                    recipeJson = finalRecipeJson,
                                    isPieces = isSupplementPieces,
                                    usageCount = product?.usageCount ?: 0,
                                    createdAt = product?.createdAt ?: System.currentTimeMillis()
                                )
                            )
                        }
                    }) { Text("Сохранить") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    vm: FoodViewModel,
    ttsEngine: TextToSpeech? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val savedNorms by vm.nutrientNorms.collectAsState()
    val savedProfile by vm.userProfile.collectAsState()
    val nutrientDisplayMode by vm.nutrientDisplayMode.collectAsState()
    val showNutrientProgressFill by vm.showNutrientProgressFill.collectAsState()
    val settingsScope = rememberCoroutineScope()
    val voiceInputAutoStart by vm.voiceInputAutoStart.collectAsState()
    val voiceFeedbackTtsEnabled by vm.voiceFeedbackTtsEnabled.collectAsState()
    val ttsPitch by vm.ttsPitch.collectAsState()
    val ttsSpeed by vm.ttsSpeed.collectAsState()
    val editableNorms = remember { mutableStateListOf<NutrientNorm>().apply { addAll(savedNorms) } }

    var isMale by remember { mutableStateOf(savedProfile.isMale) }
    var birthDateMillis by remember { mutableLongStateOf(savedProfile.birthDateMillis) }
    var showBirthDatePicker by remember { mutableStateOf(false) }
    var showNormsExplanationDialog by remember { mutableStateOf(false) }
    var isRefreshingDb by remember { mutableStateOf(false) }
    var refreshProgressText by remember { mutableStateOf<String?>(null) }
    var heightText by remember { mutableStateOf(formatCleanWeight(savedProfile.heightCm)) }
    var weightText by remember { mutableStateOf(formatCleanWeight(savedProfile.weightKg)) }
    var bodyFatText by remember { mutableStateOf(savedProfile.bodyFatPercent?.let { formatCleanWeight(it) } ?: "") }
    var activityLevel by remember { mutableIntStateOf(savedProfile.activityLevel) }

    val draftProfile = remember(isMale, birthDateMillis, heightText, weightText, bodyFatText, activityLevel) {
        UserProfile(
            isMale = isMale,
            birthDateMillis = birthDateMillis,
            heightCm = heightText.replace(",", ".").toFloatOrNull()?.coerceIn(100f, 240f) ?: savedProfile.heightCm,
            weightKg = weightText.replace(",", ".").toFloatOrNull()?.coerceIn(30f, 300f) ?: savedProfile.weightKg,
            bodyFatPercent = bodyFatText.replace(",", ".").toFloatOrNull()?.takeIf { it in 3f..65f },
            activityLevel = activityLevel
        )
    }
    val dobFormatted = remember(birthDateMillis) {
        SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(birthDateMillis))
    }
    val liveMetrics = remember(draftProfile) { vm.computeProfileMetrics(draftProfile) }

    val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let {
            vm.exportFullBackupZip(it) { ok, count ->
                Toast.makeText(
                    context,
                    if (ok) "Полная база с фото сохранена ($count шт.)" else "Ошибка экспорта ZIP",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            vm.importFullBackupZip(it) { count ->
                Toast.makeText(context, "Восстановлено продуктов с фото: $count", Toast.LENGTH_LONG).show()
            }
        }
    }

    if (showNormsExplanationDialog) {
        AlertDialog(
            onDismissRequest = { showNormsExplanationDialog = false },
            title = { Text("Нормы ВОЗ vs Физиологическая потребность", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "1. Суточные нормы ВОЗ / РСП (валовые — Режим 1)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Это количество нутриента, которое должно содержаться в съеденной пище («на тарелке»). В эти цифры заранее заложены средние потери при переваривании и неполном всасывании в кишечнике.\n• Примеры норм ВОЗ: Железо (Fe) — 10–18 мг, Кальций (Ca) — 1000 мг, Магний (Mg) — 400 мг.",
                        fontSize = 12.sp,
                        lineHeight = 15.sp
                    )

                    HorizontalDivider()

                    Text(
                        "2. Физиологическая потребность (Physiological Requirement — Режимы 2 и 3)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1B5E20)
                    )
                    Text(
                        "Это количество чистого вещества, которое должно реально пройти через стенку кишечника в кровь и дойти до тканей, чтобы восполнить суточные траты организма.\n• Примеры чистой потребности: Железо (Fe) — ~1.1–1.5 мг/сут (~11% от валовой нормы), Кальций (Ca) — ~350 мг (35%), Магний (Mg) — ~160 мг (40%), Цинк (Zn) — ~3.6 мг (30%).",
                        fontSize = 12.sp,
                        lineHeight = 15.sp
                    )

                    HorizontalDivider()

                    Text(
                        "Как считает FoodTracker:",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "В таблице настроек всегда задаются привычные валовые нормы (как на этикетках). При включении режимов «Усвоено» (2 или 3) приложение автоматически переводит вашу валовую норму в чистую физиологическую потребность и сравнивает её с реально усвоенным количеством (с учётом формы БАДа, гемового/негемового железа, синергии и оксалатов).",
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        color = Color.DarkGray
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showNormsExplanationDialog = false }) { Text("Понятно") }
            }
        )
    }

    if (showBirthDatePicker) {
        BirthDateInputDialog(
            initialDateMillis = birthDateMillis,
            onDismiss = { showBirthDatePicker = false },
            onConfirm = { newMillis ->
                birthDateMillis = newMillis
                showBirthDatePicker = false
            }
        )
    }

    BasicAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.96f)
            .padding(vertical = 12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Профиль и тощая масса тела (LBM):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val commonBorder = BorderStroke(1.dp, Color(0xFF9E9E9E))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = commonBorder,
                                color = if (isMale) Color(0xFFC8E6C9) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { isMale = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Мужской",
                                        fontSize = 13.sp,
                                        fontWeight = if (isMale) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isMale) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = commonBorder,
                                color = if (!isMale) Color(0xFFC8E6C9) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { isMale = false }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Женский",
                                        fontSize = 13.sp,
                                        fontWeight = if (!isMale) FontWeight.Bold else FontWeight.Normal,
                                        color = if (!isMale) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = formatAgeYearsRu(draftProfile.age),
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Возраст ($dobFormatted)", fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clickable { showBirthDatePicker = true }
                                )
                            }
                            OutlinedTextField(
                                value = heightText,
                                onValueChange = { heightText = it },
                                label = { Text("Рост (см)", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = weightText,
                                onValueChange = { weightText = it },
                                label = { Text("Вес (кг)", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = bodyFatText,
                                onValueChange = { bodyFatText = it },
                                label = { Text("% жира (опц.)", fontSize = 11.sp) },
                                placeholder = { Text("~${liveMetrics.usedBodyFatPct}%", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text("Уровень активности (бытовая ходьба + спорт):", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        val activityOptions = listOf(
                            Triple(0, "1. Низкий (×1.20 — сидячий образ жизни)", "Работа за компьютером, поездки на транспорте, < 4 000 шагов в день (< 3 км), без тренировок."),
                            Triple(1, "2. Умеренный (×1.375 — ходьба или лёгкий спорт)", "Ежедневная ходьба 7–10 км (~10–13 тыс. шагов) без зала ИЛИ сидячая работа + 2–3 тренировки в неделю по 45–60 мин."),
                            Triple(2, "3. Высокий (×1.55 — активный день + зал)", "Ежедневная ходьба 8–12 км / подвижная работа ПЛЮС регулярные силовые или кардио-тренировки 3–5 раз в неделю по 1–1.5 ч."),
                            Triple(3, "4. Очень высокий (×1.725 — интенсивный спорт / труд)", "Тяжёлый физический труд на ногах ИЛИ ежедневные интенсивные тренировки (6–7 раз в неделю, повышенное потоотделение).")
                        )
                        activityOptions.forEach { (idx, title, desc) ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (activityLevel == idx) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activityLevel = idx }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    RadioButton(
                                        selected = activityLevel == idx,
                                        onClick = { activityLevel = idx },
                                        modifier = Modifier.size(28.dp).padding(top = 2.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp)
                                        Text(desc, fontSize = 10.sp, color = Color.DarkGray, lineHeight = 13.sp)
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Тощая масса (LBM): ${liveMetrics.lbmKg} кг (жир ${liveMetrics.usedBodyFatPct}%${if (liveMetrics.isBodyFatEstimated) " авто" else ""}) • Обмен: ${liveMetrics.bmrKcal} ккал • Расход: ~${liveMetrics.tdeeKcal} ккал/сут",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 14.sp,
                                modifier = Modifier.padding(8.dp)
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                vm.saveUserProfile(draftProfile)
                                val updated = vm.calculatePersonalizedNorms(draftProfile, editableNorms.toList())
                                editableNorms.clear()
                                editableNorms.addAll(updated)
                                Toast.makeText(context, "Нормы рассчитаны по LBM (${liveMetrics.lbmKg} кг)!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Рассчитать и подставить мои нормы", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Формат нутриентов и биодоступность:",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { showNormsExplanationDialog = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = "Справка", modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Нормы ВОЗ?", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        val modeOptions = listOf(
                            0 to "1. Съедено / норма (без пересчёта биодоступности)",
                            1 to "2. Усвоено / норма (с расчётом биодоступности)",
                            2 to "3. Усвоено / съедено / норма (0.2/0.4/100)"
                        )
                        modeOptions.forEach { (mIdx, mLabel) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.setNutrientDisplayMode(mIdx) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = nutrientDisplayMode == mIdx,
                                    onClick = { vm.setNutrientDisplayMode(mIdx) },
                                    modifier = Modifier.size(30.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(mLabel, fontSize = 11.sp, lineHeight = 14.sp)
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Цветная шкала прогресса в плашках (красный → жёлтый → зелёный)",
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Switch(
                                checked = showNutrientProgressFill,
                                onCheckedChange = { vm.setShowNutrientProgressFill(it) }
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Автозапуск голосового ввода (Google онлайн)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 14.sp
                                )
                                Text(
                                    text = "Удерживает экран включённым и слушает команды «Добавить ...» до фразы «Стоп» / «Хватит»",
                                    fontSize = 10.sp,
                                    color = Color.DarkGray,
                                    lineHeight = 13.sp
                                )
                            }
                            Switch(
                                checked = voiceInputAutoStart,
                                onCheckedChange = { vm.setVoiceInputAutoStart(it) }
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Голосовой ответ при добавлении продукта",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 14.sp
                                )
                                Text(
                                    text = "Озвучивает женским голосом название и добавленный вес/порции",
                                    fontSize = 10.sp,
                                    color = Color.DarkGray,
                                    lineHeight = 13.sp
                                )
                            }
                            Switch(
                                checked = voiceFeedbackTtsEnabled,
                                onCheckedChange = { vm.setVoiceFeedbackTtsEnabled(it) }
                            )
                        }

                        if (voiceFeedbackTtsEnabled) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                

                                // Ползунок тона голоса (Pitch)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = String.format(Locale.US, "Тон: %.2f", ttsPitch),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.width(68.dp)
                                    )
                                    Slider(
                                        value = ttsPitch,
                                        onValueChange = { vm.setTtsPitch(it); ttsEngine?.setPitch(it) },
                                        valueRange = 0.50f..2.20f,
                                        modifier = Modifier.weight(1f).height(28.dp)
                                    )
                                }

                                // Ползунок скорости речи (Speed)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = String.format(Locale.US, "Темп: %.2f", ttsSpeed),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.width(68.dp)
                                    )
                                    Slider(
                                        value = ttsSpeed,
                                        onValueChange = { vm.setTtsSpeed(it); ttsEngine?.setSpeechRate(it) },
                                        valueRange = 0.60f..1.60f,
                                        modifier = Modifier.weight(1f).height(28.dp)
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        vm.speakTestPhrase("Продукт салат Фриллис добавлен, сто грамм!")
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.fillMaxWidth().height(32.dp)
                                ) {
                                    Text("Проверить голос", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }

                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Суточные нормы нутриентов", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(
                        onClick = { editableNorms.add(NutrientNorm("", 0f, "мг")) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Добавить", fontSize = 12.sp)
                    }
                }

                Text(
                    "Включите переключатель для нутриентов, которые нужно показывать в плашках на главном экране:",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
                Spacer(Modifier.height(6.dp))

                editableNorms.forEachIndexed { index, item ->
                    var valStr by remember(index, item.name) {
                        mutableStateOf(if (item.dailyNorm > 0f) item.dailyNorm.toString() else "")
                    }
                    val isFiberRow = item.name.trim().equals("Клетчатка", ignoreCase = true)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { editableNorms.removeAt(index) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Удалить", modifier = Modifier.size(16.dp), tint = Color(0xFFD32F2F))
                        }
                        OutlinedTextField(
                            value = item.name,
                            onValueChange = { editableNorms[index] = item.copy(name = it) },
                            placeholder = { Text("Нутриент", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1.3f)
                        )
                        OutlinedTextField(
                            value = valStr,
                            onValueChange = {
                                valStr = it
                                val v = it.replace(",", ".").toFloatOrNull() ?: 0f
                                editableNorms[index] = item.copy(dailyNorm = v)
                            },
                            placeholder = { Text("Норма", fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                        OutlinedTextField(
                            value = item.unit,
                            onValueChange = { editableNorms[index] = item.copy(unit = it) },
                            placeholder = { Text("ед.", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(0.6f)
                        )
                        if (!isFiberRow) {
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { editableNorms[index] = item.copy(enabled = it) },
                                modifier = Modifier.scale(0.75f).width(42.dp).height(28.dp)
                            )
                        } else {
                            Spacer(Modifier.width(42.dp))
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Массовая сверка нутриентов по всей базе:",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Обновляет витамины, минералы и клетчатку у всех продуктов по справочнику и онлайн-базе. Ваши КБЖУ, БАДы и быстрые калории не изменяются.",
                            fontSize = 11.sp,
                            color = Color.DarkGray,
                            lineHeight = 14.sp
                        )
                        FilledTonalButton(
                            onClick = {
                                if (!isRefreshingDb) {
                                    isRefreshingDb = true
                                    refreshProgressText = "Запуск сверки..."
                                    vm.refreshAllProductsNutrients(
                                        onProgress = { cur, tot ->
                                            refreshProgressText = "Сверка: $cur из $tot..."
                                        },
                                        onComplete = { updated ->
                                            isRefreshingDb = false
                                            refreshProgressText = "Готово! Обновлено карточек: $updated"
                                            Toast.makeText(context, "Обновлено продуктов: $updated", Toast.LENGTH_LONG).show()
                                        }
                                    )
                                }
                            },
                            enabled = !isRefreshingDb,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = refreshProgressText ?: "Сверить и обновить нутриенты всей базы",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Перенос базы на другой телефон (с фото и рецептами):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportZipLauncher.launch("foodtracker_backup.zip") }, modifier = Modifier.weight(1f)) {
                        Text("Экспорт ZIP", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { importZipLauncher.launch(arrayOf("application/zip", "text/csv", "*/*")) }, modifier = Modifier.weight(1f)) {
                        Text("Импорт ZIP", fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        vm.saveUserProfile(draftProfile)
                        vm.saveNutrientNorms(editableNorms)
                        onDismiss()
                    }) { Text("Сохранить") }
                }
            }
        }
    }
}

fun uriToBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ -> decoder.isMutableRequired = true }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
        val maxDim = 2600
        if (raw.width > maxDim || raw.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(raw.width, raw.height)
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
        } else raw
    } catch (e: Exception) { null }
}

@Composable
fun IngredientPickerDialog(
    products: List<Product>,
    onDismiss: () -> Unit,
    onSelect: (Product) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, products) {
        if (query.isBlank()) products else products.filter { it.name.contains(query, ignoreCase = true) }
    }


    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выбрать ингредиент", fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Поиск продукта...", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(filtered) { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(p) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(p.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                String.format(Locale.US, "%.0f ккал", p.kcalPer100),
                                fontSize = 12.sp,
                                color = Color.Gray,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                        HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

@Composable
fun QuickCaloriesDialog(
    dateLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (Float, String) -> Unit
) {
    var kcalText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Быстрые калории ($dateLabel)", fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Добавление калорийности в дневник без создания карточки в базе (например, домашний торт или блюдо в гостях):",
                    fontSize = 12.sp,
                    color = Color.Gray,
                    lineHeight = 15.sp
                )
                OutlinedTextField(
                    value = kcalText,
                    onValueChange = { kcalText = it },
                    label = { Text("Калории (ккал)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        val k = kcalText.replace(",", ".").toFloatOrNull() ?: 0f
                        if (k > 0f) onConfirm(k, noteText)
                    }),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Название / примечание (опционально)") },
                    placeholder = { Text("Например: Кусок торта", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val k = kcalText.replace(",", ".").toFloatOrNull() ?: 0f
                if (k > 0f) onConfirm(k, noteText)
            }) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
fun BirthDateInputDialog(
    initialDateMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialStr = remember(initialDateMillis) {
        SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(initialDateMillis))
    }
    var dateField by remember {
        mutableStateOf(TextFieldValue(text = initialStr, selection = TextRange(0, initialStr.length)))
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    fun formatDigitsToDate(raw: String): String {
        val digits = raw.filter { it.isDigit() }.take(8)
        return buildString {
            digits.forEachIndexed { idx, ch ->
                if (idx == 2 || idx == 4) append('.')
                append(ch)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Дата рождения", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Введите дату в формате дд.мм.гггг:", fontSize = 12.sp, color = Color.Gray)
                OutlinedTextField(
                    value = dateField,
                    onValueChange = { tfv ->
                        errorMsg = null
                        val formatted = formatDigitsToDate(tfv.text)
                        dateField = TextFieldValue(text = formatted, selection = TextRange(formatted.length))
                    },
                    label = { Text("дд.мм.гггг") },
                    placeholder = { Text("15.05.1990") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = errorMsg != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val parts = dateField.text.split(".")
                val d = parts.getOrNull(0)?.toIntOrNull()
                val m = parts.getOrNull(1)?.toIntOrNull()
                val y = parts.getOrNull(2)?.toIntOrNull()
                val curYear = Calendar.getInstance().get(Calendar.YEAR)
                if (d == null || m == null || y == null || d !in 1..31 || m !in 1..12 || y !in (curYear - 110)..(curYear - 10)) {
                    errorMsg = "Проверьте корректность даты (например, 15.05.1990)"
                } else {
                    val cal = Calendar.getInstance().apply {
                        isLenient = false
                        set(y, m - 1, d, 12, 0, 0)
                    }
                    try {
                        onConfirm(cal.timeInMillis)
                    } catch (_: Exception) {
                        errorMsg = "Такой даты не существует в календаре"
                    }
                }
            }) { Text("ОК") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PinnedPhotoGrid(
    items: List<Product>,
    onSelectToEat: (Product) -> Unit,
    onReorder: (List<Product>) -> Unit
) {
    val localList = remember(items) { mutableStateListOf<Product>().apply { addAll(items) } }
    var draggedId by remember { mutableStateOf<Int?>(null) }
    var pointerPos by remember { mutableStateOf(Offset.Zero) }
    var grabOffsetInItem by remember { mutableStateOf(Offset.Zero) }
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Offset, Offset>>() } // id -> (topLeft, size)

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { startOffset ->
                        val hit = itemBounds.entries.firstOrNull { (_, bounds) ->
                            val (tl, sz) = bounds
                            startOffset.x in tl.x..(tl.x + sz.x) &&
                                startOffset.y in tl.y..(tl.y + sz.y)
                        }
                        if (hit != null) {
                            draggedId = hit.key
                            pointerPos = startOffset
                            grabOffsetInItem = startOffset - hit.value.first
                        }
                    },
                    onDrag = { change, dragAmount ->
                        val activeId = draggedId ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        pointerPos += dragAmount

                        val currentIndex = localList.indexOfFirst { it.id == activeId }
                        if (currentIndex == -1 || itemBounds.isEmpty()) return@detectDragGesturesAfterLongPress

                        // Находим ближайшую плитку в сетке (в любой строке, включая промежутки и края)
                        val nearestEntry = itemBounds.entries.minByOrNull { (_, bounds) ->
                            val center = Offset(
                                bounds.first.x + bounds.second.x / 2f,
                                bounds.first.y + bounds.second.y / 2f
                            )
                            val dx = pointerPos.x - center.x
                            val dy = pointerPos.y - center.y
                            dx * dx + dy * dy
                        } ?: return@detectDragGesturesAfterLongPress

                        val nearestIdx = localList.indexOfFirst { it.id == nearestEntry.key }
                        if (nearestIdx != -1 && nearestIdx != currentIndex) {
                            val movedItem = localList.removeAt(currentIndex)
                            localList.add(nearestIdx, movedItem)
                        }
                    },
                    onDragEnd = {
                        if (draggedId != null) {
                            draggedId = null
                            onReorder(localList.toList())
                        }
                    },
                    onDragCancel = {
                        draggedId = null
                    }
                )
            },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        localList.forEach { prod ->
            key(prod.id) {
                val isDragging = draggedId == prod.id
                val bounds = itemBounds[prod.id]
                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .zIndex(if (isDragging) 10f else 0f)
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInParent()
                            itemBounds[prod.id] = pos to Offset(
                                coords.size.width.toFloat(),
                                coords.size.height.toFloat()
                            )
                        }
                        .graphicsLayer {
                            if (isDragging && bounds != null) {
                                // Плитка следует точно за пальцем в координатах сетки, даже когда ячейки перестраиваются
                                translationX = pointerPos.x - grabOffsetInItem.x - bounds.first.x
                                translationY = pointerPos.y - grabOffsetInItem.y - bounds.first.y
                                scaleX = 1.10f
                                scaleY = 1.10f
                                alpha = 0.92f
                                shadowElevation = 14f
                            }
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .border(
                            width = if (isDragging) 2.5.dp else 1.dp,
                            color = if (isDragging) MaterialTheme.colorScheme.primary else Color.LightGray.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .background(Color(0xFFE0E0E0))
                        .clickable {
                            if (draggedId == null) onSelectToEat(prod)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (prod.photoPath != null && File(prod.photoPath).exists()) {
                        AsyncImage(
                            model = File(prod.photoPath),
                            contentDescription = prod.name,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Default.Fastfood, contentDescription = prod.name, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
}


@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun StatsFullScreen(
    vm: FoodViewModel,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = true) { onDismiss() }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val coroutineScope = rememberCoroutineScope()

    val todayCal = remember { Calendar.getInstance() }
    var selectedYear by remember { mutableIntStateOf(todayCal.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableIntStateOf(todayCal.get(Calendar.MONTH)) } // 0..11

    var selectedWeekMondayMillis by remember {
        val mon = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            val dow = get(Calendar.DAY_OF_WEEK)
            val offsetFromMonday = if (dow == Calendar.SUNDAY) -6 else (Calendar.MONDAY - dow)
            add(Calendar.DAY_OF_MONTH, offsetFromMonday)
        }
        mutableStateOf(mon.timeInMillis)
    }

    val weekDays = remember(selectedWeekMondayMillis) {
        val mon = Calendar.getInstance().apply { timeInMillis = selectedWeekMondayMillis }
        val labels = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ", "ВС")
        labels.mapIndexed { idx, lbl ->
            val c = (mon.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, idx) }
            val key = String.format(
                Locale.US,
                "%04d-%02d-%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH)
            )
            lbl to key
        }
    }

    val weekRangeTitle = remember(selectedWeekMondayMillis) {
        val mon = Calendar.getInstance().apply { timeInMillis = selectedWeekMondayMillis }
        val sun = (mon.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 6) }
        String.format(
            Locale.US,
            "%02d.%02d – %02d.%02d",
            mon.get(Calendar.DAY_OF_MONTH),
            mon.get(Calendar.MONTH) + 1,
            sun.get(Calendar.DAY_OF_MONTH),
            sun.get(Calendar.MONTH) + 1
        )
    }

    var weekKcalMap by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var monthKcalMap by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var yearKcalMap by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }

    LaunchedEffect(selectedWeekMondayMillis) {
        val mon = Calendar.getInstance().apply { timeInMillis = selectedWeekMondayMillis }
        val sun = (mon.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 6) }
        weekKcalMap = vm.loadDailyKcalForRange(mon.timeInMillis, sun.timeInMillis)
    }

    LaunchedEffect(selectedYear, selectedMonth) {
        val mStart = Calendar.getInstance().apply {
            clear()
            set(selectedYear, selectedMonth, 1, 0, 0, 0)
        }
        val mEnd = (mStart.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }
        monthKcalMap = vm.loadDailyKcalForRange(mStart.timeInMillis, mEnd.timeInMillis)
    }

    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    LaunchedEffect(currentYear) {
        val yStart = Calendar.getInstance().apply {
            clear()
            set(currentYear, Calendar.JANUARY, 1, 0, 0, 0)
        }
        val yEnd = Calendar.getInstance().apply {
            clear()
            set(currentYear, Calendar.DECEMBER, 31, 23, 59, 59)
        }
        yearKcalMap = vm.loadDailyKcalForRange(yStart.timeInMillis, yEnd.timeInMillis)
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .systemBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        HorizontalPager(
            state = pagerState,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> StatsWeekPage(
                    weekTitle = weekRangeTitle,
                    weekDays = weekDays,
                    kcalMap = weekKcalMap,
                    onPrevWeek = {
                        val c = Calendar.getInstance().apply {
                            timeInMillis = selectedWeekMondayMillis
                            add(Calendar.DAY_OF_MONTH, -7)
                        }
                        selectedWeekMondayMillis = c.timeInMillis
                    },
                    onNextWeek = {
                        val c = Calendar.getInstance().apply {
                            timeInMillis = selectedWeekMondayMillis
                            add(Calendar.DAY_OF_MONTH, 7)
                        }
                        selectedWeekMondayMillis = c.timeInMillis
                    }
                )
                1 -> StatsMonthPage(
                    year = selectedYear,
                    month = selectedMonth,
                    kcalMap = monthKcalMap,
                    onPrevMonth = {
                        if (selectedMonth == 0) {
                            selectedMonth = 11
                            selectedYear -= 1
                        } else {
                            selectedMonth -= 1
                        }
                    },
                    onNextMonth = {
                        if (selectedMonth == 11) {
                            selectedMonth = 0
                            selectedYear += 1
                        } else {
                            selectedMonth += 1
                        }
                    },
                    onSelectWeekMonday = { mondayMillis ->
                        selectedWeekMondayMillis = mondayMillis
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(0)
                        }
                    }
                )
                else -> StatsYearPage(
                    year = currentYear,
                    kcalMap = yearKcalMap,
                    onSelectMonth = { targetMonth ->
                        selectedYear = currentYear
                        selectedMonth = targetMonth
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(1)
                        }
                    }
                )
            }
        }
    }
}

private val STAT_GREEN = Color(0xFF2E7D32)
private val STAT_RED = Color(0xFFD32F2F)
private val STAT_BORDEAUX = Color(0xFF6A0DAD).copy(red = 0.50f, green = 0.0f, blue = 0.13f, alpha = 1f)
private const val STAT_MAX_KCAL = 4000f

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHorizontalKcalBar(
    kcal: Float,
    top: Float,
    barHeight: Float
) {
    if (kcal <= 0f) return
    val clampedTotal = kcal.coerceAtMost(STAT_MAX_KCAL)
    val width3000 = size.width * (3000f / STAT_MAX_KCAL)
    val mainKcal = clampedTotal.coerceAtMost(3000f)
    val mainWidth = size.width * (mainKcal / STAT_MAX_KCAL)

    if (mainWidth > 0f) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(STAT_GREEN, Color(0xFFF9A825), STAT_RED),
                startX = 0f,
                endX = width3000.coerceAtLeast(1f)
            ),
            topLeft = Offset(0f, top),
            size = Size(mainWidth, barHeight)
        )
    }

    if (kcal > 3000f) {
        val extraWidth = (size.width * (clampedTotal / STAT_MAX_KCAL)) - width3000
        if (extraWidth > 0f) {
            drawRect(
                color = STAT_BORDEAUX,
                topLeft = Offset(width3000, top),
                size = Size(extraWidth, barHeight)
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawReferenceThresholdLines() {
    val x2500 = size.width * (2500f / STAT_MAX_KCAL)
    val x3000 = size.width * (3000f / STAT_MAX_KCAL)
    drawLine(
        color = STAT_GREEN,
        start = Offset(x2500, 0f),
        end = Offset(x2500, size.height),
        strokeWidth = 2.5f
    )
    drawLine(
        color = STAT_RED,
        start = Offset(x3000, 0f),
        end = Offset(x3000, size.height),
        strokeWidth = 2.5f
    )
}

@Composable
private fun StatsWeekPage(
    weekTitle: String,
    weekDays: List<Pair<String, String>>,
    kcalMap: Map<String, Float>,
    onPrevWeek: () -> Unit,
    onNextWeek: () -> Unit
) {
    val avgKcal = remember(weekDays, kcalMap) {
        val nonZero = weekDays.mapNotNull { (_, key) ->
            val v = kcalMap[key] ?: 0f
            if (v > 0f) v else null
        }
        if (nonZero.isEmpty()) 0 else kotlin.math.round(nonZero.average()).toInt()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            IconButton(onClick = onPrevWeek, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущая неделя", modifier = Modifier.size(28.dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 10.dp)
            ) {
                Text(
                    text = weekTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Среднее: $avgKcal ккал",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onNextWeek, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Следующая неделя", modifier = Modifier.size(28.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        // График недели занимает не больше половины высоты экрана
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.48f)
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(92.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    weekDays.forEach { (label, key) ->
                        val kcal = kotlin.math.round(kcalMap[key] ?: 0f).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "$kcal",
                                fontSize = 13.sp,
                                color = if (kcal > 3000) STAT_BORDEAUX else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }
                    }
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    val count = weekDays.size
                    val slotH = size.height / count.toFloat()
                    val barH = slotH * 0.56f
                    weekDays.forEachIndexed { idx, (_, key) ->
                        val kcal = kcalMap[key] ?: 0f
                        val top = idx * slotH + (slotH - barH) / 2f
                        drawHorizontalKcalBar(kcal = kcal, top = top, barHeight = barH)
                    }
                    drawReferenceThresholdLines()
                }
            }
        }
    }
}

private data class MonthWeekSlice(
    val label: String,
    val dayCount: Int,
    val mondayMillis: Long
)

@Composable
private fun StatsMonthPage(
    year: Int,
    month: Int,
    kcalMap: Map<String, Float>,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectWeekMonday: (Long) -> Unit
) {
    val monthNamesRu = remember {
        listOf(
            "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
            "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
        )
    }
    val daysInMonth = remember(year, month) {
        Calendar.getInstance().apply {
            clear()
            set(year, month, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    val avgKcal = remember(year, month, daysInMonth, kcalMap) {
        val nonZero = (1..daysInMonth).mapNotNull { day ->
            val key = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
            val v = kcalMap[key] ?: 0f
            if (v > 0f) v else null
        }
        if (nonZero.isEmpty()) 0 else kotlin.math.round(nonZero.average()).toInt()
    }

    // Разбиваем дни месяца на календарные недели (ПН–ВС) для засечек на левой оси и перехода по тапу
    val weekSlices = remember(year, month, daysInMonth) {
        fun mondayOf(y: Int, m: Int, d: Int): Long {
            val c = Calendar.getInstance().apply {
                clear()
                set(y, m, d, 0, 0, 0)
                val dow = get(Calendar.DAY_OF_WEEK)
                val offset = if (dow == Calendar.SUNDAY) -6 else (Calendar.MONDAY - dow)
                add(Calendar.DAY_OF_MONTH, offset)
            }
            return c.timeInMillis
        }

        val list = mutableListOf<MonthWeekSlice>()
        var currentMon = mondayOf(year, month, 1)
        var countInSlice = 0
        var weekNum = 1
        for (day in 1..daysInMonth) {
            val mon = mondayOf(year, month, day)
            if (mon != currentMon && countInSlice > 0) {
                list.add(MonthWeekSlice("Н$weekNum", countInSlice, currentMon))
                weekNum += 1
                currentMon = mon
                countInSlice = 1
            } else {
                countInSlice += 1
            }
        }
        if (countInSlice > 0) {
            list.add(MonthWeekSlice("Н$weekNum", countInSlice, currentMon))
        }
        list
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            IconButton(onClick = onPrevMonth, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий месяц", modifier = Modifier.size(28.dp))
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 10.dp)
            ) {
                Text(
                    text = "${monthNamesRu[month]} $year",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Среднее: $avgKcal ккал",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onNextMonth, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Следующий месяц", modifier = Modifier.size(28.dp))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // Левая ось с засечками по неделям (как в годовом экране по месяцам)
            Column(
                modifier = Modifier
                    .width(24.dp)
                    .fillMaxHeight()
            ) {
                weekSlices.forEachIndexed { idx, slice ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(slice.dayCount.toFloat())
                            .clickable { onSelectWeekMonday(slice.mondayMillis) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (slice.dayCount >= 2) {
                            Text(
                                text = slice.label,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.graphicsLayer { rotationZ = -90f }
                            )
                        }
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.align(Alignment.TopCenter),
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(year, month, daysInMonth) {
                        detectTapGestures { offset ->
                            val ratioY = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 0.9999f)
                            val targetDay = (ratioY * daysInMonth).toInt().coerceIn(0, daysInMonth - 1) + 1
                            val c = Calendar.getInstance().apply {
                                clear()
                                set(year, month, targetDay, 0, 0, 0)
                                val dow = get(Calendar.DAY_OF_WEEK)
                                val diff = if (dow == Calendar.SUNDAY) -6 else (Calendar.MONDAY - dow)
                                add(Calendar.DAY_OF_MONTH, diff)
                            }
                            onSelectWeekMonday(c.timeInMillis)
                        }
                    }
            ) {
                val totalHeightPx = constraints.maxHeight.toFloat()
                val slotH = if (daysInMonth > 0) totalHeightPx / daysInMonth.toFloat() else 0f

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val barH = (slotH * 0.72f).coerceAtLeast(2f)
                    var dayCursor = 0
                    weekSlices.forEachIndexed { idx, slice ->
                        if (idx > 0) {
                            val sepY = dayCursor * slotH
                            drawLine(
                                color = Color.Gray.copy(alpha = 0.25f),
                                start = Offset(0f, sepY),
                                end = Offset(size.width, sepY),
                                strokeWidth = 1f
                            )
                        }
                        dayCursor += slice.dayCount
                    }
                    for (day in 1..daysInMonth) {
                        val key = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                        val kcal = kcalMap[key] ?: 0f
                        val top = (day - 1) * slotH + (slotH - barH) / 2f
                        drawHorizontalKcalBar(kcal = kcal, top = top, barHeight = barH)
                    }
                    drawReferenceThresholdLines()
                }

                val density = androidx.compose.ui.platform.LocalDensity.current
                for (day in 1..daysInMonth) {
                    val key = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                    val kcal = kcalMap[key] ?: 0f
                    if (kcal > 3000f) {
                        val valInt = kotlin.math.round(kcal).toInt()
                        val fraction = (kcal.coerceAtMost(STAT_MAX_KCAL) / STAT_MAX_KCAL).coerceAtMost(0.88f)
                        val topDp = with(density) { ((day - 1) * slotH).toDp() }
                        val xDp = maxWidth * fraction + 3.dp
                        Text(
                            text = "$valInt",
                            fontSize = 9.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = STAT_BORDEAUX,
                            modifier = Modifier.offset(x = xDp, y = topDp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsYearPage(
    year: Int,
    kcalMap: Map<String, Float>,
    onSelectMonth: (Int) -> Unit
) {
    val monthShortRu = remember {
        listOf("ЯНВ", "ФЕВ", "МАР", "АПР", "МАЙ", "ИЮН", "ИЮЛ", "АВГ", "СЕН", "ОКТ", "НОЯ", "ДЕК")
    }
    val yearDays = remember(year) {
        val list = mutableListOf<Triple<Int, String, Boolean>>()
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, Calendar.JANUARY, 1)
        }
        val totalDays = cal.getActualMaximum(Calendar.DAY_OF_YEAR)
        for (i in 0 until totalDays) {
            val m = cal.get(Calendar.MONTH)
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val key = String.format(Locale.US, "%04d-%02d-%02d", year, m + 1, d)
            list.add(Triple(m, key, d == 1))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        list
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight()
        ) {
            for (m in 0..11) {
                val daysCount = yearDays.count { it.first == m }.coerceAtLeast(28)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(daysCount.toFloat())
                        .clickable { onSelectMonth(m) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = monthShortRu[m],
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer { rotationZ = -90f }
                    )
                    HorizontalDivider(
                        modifier = Modifier.align(Alignment.TopCenter),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(yearDays) {
                    detectTapGestures { offset ->
                        val ratioY = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 0.9999f)
                        val dayIdx = (ratioY * yearDays.size).toInt().coerceIn(0, yearDays.lastIndex)
                        onSelectMonth(yearDays[dayIdx].first)
                    }
                }
        ) {
            val total = yearDays.size.coerceAtLeast(1)
            val stepH = size.height / total.toFloat()
            yearDays.forEachIndexed { idx, (_, key, isMonthStart) ->
                val y = idx * stepH
                if (isMonthStart && idx > 0) {
                    drawLine(
                        color = Color.Gray.copy(alpha = 0.25f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }
                val kcal = kcalMap[key] ?: 0f
                if (kcal > 0f) {
                    drawHorizontalKcalBar(kcal = kcal, top = y, barHeight = stepH.coerceAtLeast(1.1f))
                }
            }
            drawReferenceThresholdLines()
        }
    }
}

