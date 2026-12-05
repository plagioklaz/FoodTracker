package com.example.foodtracker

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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                FoodTrackerApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodTrackerApp(vm: FoodViewModel = viewModel()) {
    val summary by vm.dailySummary.collectAsState()
    val diary by vm.todayDiary.collectAsState()
    val products by vm.products.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val apiKey by vm.apiKey.collectAsState()

    var showDatabaseSheet by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var isCreatingNewProduct by remember { mutableStateOf(false) }
    var addingToDiaryProduct by remember { mutableStateOf<Product?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            // ШАПКА: Сводка ккал и БЖУ за день
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FoodTracker",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Настройки ИИ и Таблиц")
                        }
                    }

                    Text(
                        text = String.format(Locale.US, "%.0f ккал", summary.totalKcal),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MacroBadge("Белки", summary.totalProtein, Color(0xFF1976D2))
                        MacroBadge("Жиры", summary.totalFat, Color(0xFFF57C00))
                        MacroBadge("Углеводы", summary.totalCarbs, Color(0xFF388E3C))
                    }
                }
            }
        },
        floatingActionButton = {
            // Кнопка + для открытия базы продуктов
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
        ) {
            // ПОИСКОВАЯ СТРОКА для быстрого поиска по базе прямо с главного экрана
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { vm.updateSearchQuery(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                placeholder = { Text("Быстрый поиск по базе продуктов...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.updateSearchQuery("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Очистить")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            // Если введена строка поиска — показываем быстрые результаты из базы (отсортированные по частоте)
            if (searchQuery.isNotEmpty()) {
                Text(
                    "Результаты из базы (нажмите, чтобы съесть):",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(products) { prod ->
                        ProductRowItem(
                            product = prod,
                            onSelectToEat = { addingToDiaryProduct = prod },
                            onEditClick = { editingProduct = prod }
                        )
                    }
                }
            } else {
                // Иначе показываем список съеденного за сегодня
                Text(
                    "Съедено сегодня:",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.titleSmall
                )
                if (diary.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Пока пусто. Нажмите + или введите название в поиск", color = Color.Gray)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(diary) { item ->
                            DiaryRowItem(
                                item = item,
                                onDelete = { vm.removeDiaryEntry(item.entry) },
                                onEditProduct = { editingProduct = item.product }
                            )
                        }
                    }
                }
            }
        }
    }

    // МОДАЛЬНОЕ ОКНО: База продуктов (открывается по кнопке +)
    if (showDatabaseSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDatabaseSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.fillMaxHeight(0.9f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("База продуктов", style = MaterialTheme.typography.titleLarge)
                    Button(onClick = {
                        isCreatingNewProduct = true
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Новый продукт")
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { vm.updateSearchQuery(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    placeholder = { Text("Поиск в базе...") },
                    singleLine = true
                )

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(products) { prod ->
                        ProductRowItem(
                            product = prod,
                            onSelectToEat = {
                                addingToDiaryProduct = prod
                                showDatabaseSheet = false
                            },
                            onEditClick = { editingProduct = prod }
                        )
                    }
                }
            }
        }
    }

    // ДИАЛОГ: Внесение съеденного количества (граммы или 1 порция)
    addingToDiaryProduct?.let { prod ->
        AddConsumptionDialog(
            product = prod,
            onDismiss = { addingToDiaryProduct = null },
            onConfirm = { grams ->
                vm.addFoodToDiary(prod, grams)
                vm.updateSearchQuery("")
                addingToDiaryProduct = null
            }
        )
    }

    // ЭКРАН РЕДАКТИРОВАНИЯ / СОЗДАНИЯ КАРТОЧКИ ПРОДУКТА
    if (isCreatingNewProduct || editingProduct != null) {
        ProductEditorDialog(
            product = editingProduct,
            apiKey = apiKey,
            aiService = vm.aiService,
            onDismiss = {
                isCreatingNewProduct = false
                editingProduct = null
            },
            onSave = { savedProd ->
                vm.saveProduct(savedProd)
                isCreatingNewProduct = false
                editingProduct = null
            },
            onDelete = editingProduct?.let { prod ->
                {
                    vm.deleteProduct(prod)
                    editingProduct = null
                }
            }
        )
    }

    // ДИАЛОГ НАСТРОЕК (API ключ ИИ + Экспорт/Импорт CSV для Google Таблиц)
    if (showSettingsDialog) {
        SettingsDialog(
            currentApiKey = apiKey,
            onSaveKey = { vm.saveApiKey(it) },
            vm = vm,
            onDismiss = { showSettingsDialog = false }
        )
    }
}

@Composable
fun MacroBadge(label: String, value: Float, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, fontSize = 12.sp, color = Color.DarkGray)
        Text(
            text = String.format(Locale.US, "%.1f г", value),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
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
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable { onSelectToEat() },
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(10.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Фото продукта
            if (product.photoPath != null && File(product.photoPath).exists()) {
                AsyncImage(
                    model = File(product.photoPath),
                    contentDescription = product.name,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.LightGray),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White)
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(product.name, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    text = String.format(
                        Locale.US,
                        "100г: %.0f ккал (Б:%.1f Ж:%.1f У:%.1f)",
                        product.kcalPer100, product.proteinPer100, product.fatPer100, product.carbsPer100
                    ),
                    fontSize = 12.sp,
                    color = Color.DarkGray
                )
                if (product.portionWeightGrams != null && product.portionKcal != null) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Порция (%.0fг): %.0f ккал",
                            product.portionWeightGrams, product.portionKcal
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Кнопка редактирования карточки
            IconButton(onClick = onEditClick) {
                Icon(Icons.Default.Edit, contentDescription = "Редактировать карточку")
            }
        }
    }
}

@Composable
fun DiaryRowItem(
    item: DiaryItemWithProduct,
    onDelete: () -> Unit,
    onEditProduct: () -> Unit
) {
    val ratio = item.entry.gramsConsumed / 100f
    val kcal = item.product.kcalPer100 * ratio

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable { onEditProduct() }
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.product.name, fontWeight = FontWeight.SemiBold)
                Text(
                    text = String.format(
                        Locale.US,
                        "%.0f г  •  %.0f ккал (Б:%.1f Ж:%.1f У:%.1f)",
                        item.entry.gramsConsumed,
                        kcal,
                        item.product.proteinPer100 * ratio,
                        item.product.fatPer100 * ratio,
                        item.product.carbsPer100 * ratio
                    ),
                    fontSize = 13.sp,
                    color = Color.Gray
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить запись", tint = Color.Red)
            }
        }
    }
}

@Composable
fun AddConsumptionDialog(
    product: Product,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    var gramsText by remember {
        mutableStateOf(product.portionWeightGrams?.toInt()?.toString() ?: "100")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить: ${product.name}") },
        text = {
            Column {
                OutlinedTextField(
                    value = gramsText,
                    onValueChange = { gramsText = it },
                    label = { Text("Вес съеденного (граммы)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                // Быстрая кнопка выбора 1 порции, если она задана в карточке
                if (product.portionWeightGrams != null) {
                    AssistChip(
                        onClick = { gramsText = product.portionWeightGrams.toInt().toString() },
                        label = { Text("1 порция (${product.portionWeightGrams.toInt()} г)") }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val g = gramsText.replace(",", ".").toFloatOrNull() ?: 0f
                if (g > 0) onConfirm(g)
            }) {
                Text("Внести в дневник")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
fun ProductEditorDialog(
    product: Product?,
    apiKey: String,
    aiService: AiService,
    onDismiss: () -> Unit,
    onSave: (Product) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(product?.name ?: "") }
    var kcal100 by remember { mutableStateOf(product?.kcalPer100?.toString() ?: "") }
    var prot100 by remember { mutableStateOf(product?.proteinPer100?.toString() ?: "") }
    var fat100 by remember { mutableStateOf(product?.fatPer100?.toString() ?: "") }
    var carbs100 by remember { mutableStateOf(product?.carbsPer100?.toString() ?: "") }
    var portionGrams by remember { mutableStateOf(product?.portionWeightGrams?.toString() ?: "") }
    var extraNutrients by remember { mutableStateOf(product?.extraNutrients ?: "") }
    var photoPath by remember { mutableStateOf(product?.photoPath) }
    var isLoadingAi by remember { mutableStateOf(false) }

    // Динамический пересчет калорийности порции из показателей на 100 г
    val k100Val = kcal100.replace(",", ".").toFloatOrNull() ?: 0f
    val pGramsVal = portionGrams.replace(",", ".").toFloatOrNull()
    val calculatedPortionKcal = if (pGramsVal != null && pGramsVal > 0) (k100Val * pGramsVal) / 100f else null

    // Лаунчер выбора обычного фото продукта
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val bmp = uriToBitmap(context, it)
            if (bmp != null) {
                photoPath = aiService.saveBitmapToInternalStorage(bmp)
            }
        }
    }

    // Лаунчер парсинга скриншота из Магнита / Пятерочки
    val screenshotParserLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val bmp = uriToBitmap(context, it)
            if (bmp != null) {
                isLoadingAi = true
                scope.launch {
                    val parsed = aiService.parseStoreScreenshot(bmp, apiKey)
                    isLoadingAi = false
                    if (parsed != null) {
                        name = parsed.name
                        kcal100 = parsed.kcal.toString()
                        prot100 = parsed.protein.toString()
                        fat100 = parsed.fat.toString()
                        carbs100 = parsed.carbs.toString()
                        if (parsed.weightGrams != null) portionGrams = parsed.weightGrams.toString()
                        if (parsed.photoPath != null) photoPath = parsed.photoPath
                        Toast.makeText(context, "Данные и фото успешно извлечены!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Не удалось распознать. Проверьте API-ключ в настройках.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (product == null) "Новый продукт" else "Редактировать карточку") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Кнопка распознавания скриншота Магнит / Пятёрочка
                OutlinedButton(
                    onClick = { screenshotParserLauncher.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoadingAi
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Загрузить скриншот Магнит / Пятёрочка")
                }

                if (isLoadingAi) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }

                Spacer(Modifier.height(8.dp))

                // Превью и загрузка фото вручную
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (photoPath != null && File(photoPath!!).exists()) {
                        AsyncImage(
                            model = File(photoPath!!),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { photoPicker.launch("image/*") }) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Выбрать фото")
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название продукта") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kcal100,
                        onValueChange = { kcal100 = it },
                        label = { Text("Ккал / 100г") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = prot100,
                        onValueChange = { prot100 = it },
                        label = { Text("Белки") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fat100,
                        onValueChange = { fat100 = it },
                        label = { Text("Жиры") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = carbs100,
                        onValueChange = { carbs100 = it },
                        label = { Text("Углеводы") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Опциональный ввод веса порции (упаковки) и автоматический пересчет
                OutlinedTextField(
                    value = portionGrams,
                    onValueChange = { portionGrams = it },
                    label = { Text("Вес 1 порции / упаковки в г (опционально)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (calculatedPortionKcal != null) {
                    Text(
                        text = String.format(Locale.US, "Пересчёт на 1 порцию: %.1f ккал", calculatedPortionKcal),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Блок ИИ для поиска соли, витаминов и минералов
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Соль, витамины, минералы:", style = MaterialTheme.typography.labelLarge)
                    TextButton(
                        onClick = {
                            if (name.isNotBlank()) {
                                isLoadingAi = true
                                scope.launch {
                                    extraNutrients = aiService.fetchMicronutrients(name, apiKey)
                                    isLoadingAi = false
                                }
                            }
                        },
                        enabled = !isLoadingAi && name.isNotBlank()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Найти через ИИ")
                    }
                }

                OutlinedTextField(
                    value = extraNutrients,
                    onValueChange = { extraNutrients = it },
                    placeholder = { Text("Например: Соль 1.2г, Витамин C, Железо...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                if (onDelete != null) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = Color.Red)) {
                        Text("Удалить продукт из базы")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank()) {
                    onSave(
                        Product(
                            id = product?.id ?: 0,
                            name = name.trim(),
                            kcalPer100 = kcal100.replace(",", ".").toFloatOrNull() ?: 0f,
                            proteinPer100 = prot100.replace(",", ".").toFloatOrNull() ?: 0f,
                            fatPer100 = fat100.replace(",", ".").toFloatOrNull() ?: 0f,
                            carbsPer100 = carbs100.replace(",", ".").toFloatOrNull() ?: 0f,
                            portionWeightGrams = portionGrams.replace(",", ".").toFloatOrNull(),
                            photoPath = photoPath,
                            extraNutrients = extraNutrients,
                            usageCount = product?.usageCount ?: 0,
                            createdAt = product?.createdAt ?: System.currentTimeMillis()
                        )
                    )
                }
            }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
fun SettingsDialog(
    currentApiKey: String,
    onSaveKey: (String) -> Unit,
    vm: FoodViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var keyInput by remember { mutableStateOf(currentApiKey) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let {
            vm.exportToCsvUri(it) { ok ->
                Toast.makeText(context, if (ok) "База выгружена! Откройте файл в Google Таблицах" else "Ошибка экспорта", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            vm.importFromCsvUri(it) { count ->
                Toast.makeText(context, "Обновлено/добавлено продуктов: $count", Toast.LENGTH_LONG).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки ИИ и Google Таблиц") },
        text = {
            Column {
                Text("Gemini API Key (для парсинга скриншотов Магнит/Пятёрочка и витаминов):", fontSize = 12.sp)
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    placeholder = { Text("AIzaSy...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Text("Синхронизация базы через CSV (Google Таблицы):", fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("food_database.csv") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Экспорт CSV")
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Импорт CSV")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSaveKey(keyInput)
                onDismiss()
            }) {
                Text("Сохранить")
            }
        }
    )
}

fun uriToBitmap(context: android.content.Context, uri: Uri): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.isMutableRequired = true
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
    } catch (e: Exception) {
        null
    }
}
