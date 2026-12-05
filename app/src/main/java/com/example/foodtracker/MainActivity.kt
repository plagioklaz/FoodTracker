package com.example.foodtracker

import android.Manifest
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    vm.handleSharedText(sharedText)
                }
            } else if (type.startsWith("image/")) {
                @Suppress("DEPRECATION")
                val imageUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (imageUri != null) {
                    val bmp = uriToBitmap(this, imageUri)
                    if (bmp != null) {
                        vm.handleSharedImage(bmp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodTrackerApp(vm: FoodViewModel = viewModel()) {
    val summary by vm.dailySummary.collectAsState()
    val diary by vm.selectedDayDiary.collectAsState()
    val products by vm.products.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val selectedDateMillis by vm.selectedDateMillis.collectAsState()
    val incomingParsedProduct by vm.incomingParsedProduct.collectAsState()
    val isParsingIncoming by vm.isParsingIncoming.collectAsState()

    var showDatabaseSheet by remember { mutableStateOf(false) }
    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var prefilledData by remember { mutableStateOf<ParsedProductData?>(null) }
    var isCreatingNewProduct by remember { mutableStateOf(false) }
    var startCameraImmediately by remember { mutableStateOf(false) }
    var addingToDiaryProduct by remember { mutableStateOf<Product?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(incomingParsedProduct) {
        incomingParsedProduct?.let { data ->
            prefilledData = data
            editingProduct = null
            isCreatingNewProduct = true
            vm.clearIncomingProduct()
        }
    }

    val formattedDateLabel = remember(selectedDateMillis) {
        formatFriendlyDate(selectedDateMillis)
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 4.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FoodTracker",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                                .padding(horizontal = 4.dp)
                        ) {
                            IconButton(
                                onClick = { vm.shiftDateByDays(-1) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Предыдущий день")
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable { showDatePicker = true }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Default.CalendarToday,
                                    contentDescription = "Выбрать дату",
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = formattedDateLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = { vm.shiftDateByDays(1) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Следующий день")
                            }
                        }

                        IconButton(
                            onClick = { showSettingsDialog = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = "Настройки")
                        }
                    }

                    if (isParsingIncoming) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = String.format(Locale.US, "%.0f ккал", summary.totalKcal),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(6.dp))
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

            if (searchQuery.isNotEmpty()) {
                Text(
                    "Результаты из базы (нажмите, чтобы добавить в «$formattedDateLabel»):",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(products) { prod ->
                        ProductRowItem(
                            product = prod,
                            onSelectToEat = { addingToDiaryProduct = prod },
                            onEditClick = {
                                prefilledData = null
                                editingProduct = prod
                            }
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Рацион за $formattedDateLabel:",
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (!isToday(selectedDateMillis)) {
                        TextButton(
                            onClick = { vm.selectDate(System.currentTimeMillis()) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Вернуться в сегодня", fontSize = 12.sp)
                        }
                    }
                }

                if (diary.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("За этот день записей нет. Нажмите + или отправьте товар из Магнита", color = Color.Gray)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(diary) { item ->
                            DiaryRowItem(
                                item = item,
                                onDelete = { vm.removeDiaryEntry(item.entry) },
                                onEditProduct = {
                                    prefilledData = null
                                    editingProduct = item.product
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { vm.selectDate(it) }
                    showDatePicker = false
                }) {
                    Text("Выбрать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Отмена")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(onClick = {
                            prefilledData = null
                            startCameraImmediately = true
                            isCreatingNewProduct = true
                        }) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "Сканировать штрихкод")
                        }
                        Button(onClick = {
                            prefilledData = null
                            startCameraImmediately = false
                            isCreatingNewProduct = true
                        }) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Новый")
                        }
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
                            onEditClick = {
                                prefilledData = null
                                editingProduct = prod
                            }
                        )
                    }
                }
            }
        }
    }

    addingToDiaryProduct?.let { prod ->
        AddConsumptionDialog(
            product = prod,
            dateLabel = formattedDateLabel,
            onDismiss = { addingToDiaryProduct = null },
            onConfirm = { grams ->
                vm.addFoodToDiary(prod, grams)
                vm.updateSearchQuery("")
                addingToDiaryProduct = null
            }
        )
    }

    if (isCreatingNewProduct || editingProduct != null) {
        ProductEditorDialog(
            product = editingProduct,
            prefilledData = prefilledData,
            parser = vm.parser,
            autoLaunchCamera = startCameraImmediately,
            onDismiss = {
                isCreatingNewProduct = false
                editingProduct = null
                prefilledData = null
                startCameraImmediately = false
            },
            onSave = { savedProd ->
                vm.saveProduct(savedProd)
                isCreatingNewProduct = false
                editingProduct = null
                prefilledData = null
                startCameraImmediately = false
            },
            onDelete = editingProduct?.let { prod ->
                {
                    vm.deleteProduct(prod)
                    editingProduct = null
                }
            }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            vm = vm,
            onDismiss = { showSettingsDialog = false }
        )
    }
}

fun isToday(millis: Long): Boolean {
    val c1 = Calendar.getInstance()
    val c2 = Calendar.getInstance().apply { timeInMillis = millis }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
            c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatFriendlyDate(millis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = millis }

    if (now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    ) {
        return "Сегодня"
    }

    now.add(Calendar.DAY_OF_YEAR, -1)
    if (now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    ) {
        return "Вчера"
    }

    val sdf = SimpleDateFormat("d MMM yyyy", Locale("ru"))
    return sdf.format(Date(millis))
}

@Composable
fun ProductThumbnail(photoPath: String?, contentDescription: String?) {
    if (photoPath != null && File(photoPath).exists()) {
        AsyncImage(
            model = File(photoPath),
            contentDescription = contentDescription,
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFFE0E0E0)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Fastfood, contentDescription = null, tint = Color.White)
        }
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
            ProductThumbnail(product.photoPath, product.name)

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
            .clickable { onEditProduct() },
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(10.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProductThumbnail(item.product.photoPath, item.product.name)

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(item.product.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    text = String.format(
                        Locale.US,
                        "%.0f г  •  %.0f ккал",
                        item.entry.gramsConsumed,
                        kcal
                    ),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Б: %.1f г  Ж: %.1f г  У: %.1f г",
                        item.product.proteinPer100 * ratio,
                        item.product.fatPer100 * ratio,
                        item.product.carbsPer100 * ratio
                    ),
                    fontSize = 12.sp,
                    color = Color.Gray
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить запись", tint = Color(0xFFD32F2F))
            }
        }
    }
}

@Composable
fun AddConsumptionDialog(
    product: Product,
    dateLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    var gramsText by remember {
        mutableStateOf(product.portionWeightGrams?.toInt()?.toString() ?: "100")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить ($dateLabel): ${product.name}") },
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
    var portionGrams by remember { mutableStateOf(prefilledData?.weightGrams?.toString() ?: product?.portionWeightGrams?.toString() ?: "") }
    var extraNutrients by remember { mutableStateOf(prefilledData?.extraNutrients ?: product?.extraNutrients ?: "") }
    var photoPath by remember { mutableStateOf(prefilledData?.photoPath ?: product?.photoPath) }
    var isLoading by remember { mutableStateOf(false) }

    // Состояние открытия простого редактора обрезки и поворота фото
    var showImageCropper by remember { mutableStateOf(false) }

    val k100Val = kcal100.replace(",", ".").toFloatOrNull() ?: 0f
    val pGramsVal = portionGrams.replace(",", ".").toFloatOrNull()
    val calculatedPortionKcal = if (pGramsVal != null && pGramsVal > 0) (k100Val * pGramsVal) / 100f else null

    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }

    fun applyParsedData(parsed: ParsedProductData) {
        name = parsed.name
        if (parsed.kcal > 0f) kcal100 = parsed.kcal.toString()
        if (parsed.protein > 0f) prot100 = parsed.protein.toString()
        if (parsed.fat >= 0f) fat100 = parsed.fat.toString()
        if (parsed.carbs >= 0f) carbs100 = parsed.carbs.toString()
        if (parsed.weightGrams != null) portionGrams = parsed.weightGrams.toString()
        if (parsed.photoPath != null) photoPath = parsed.photoPath
        if (parsed.extraNutrients.isNotBlank()) extraNutrients = parsed.extraNutrients
        Toast.makeText(context, "Данные извлечены!", Toast.LENGTH_SHORT).show()
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && tempCameraUri != null) {
            val bmp = uriToBitmap(context, tempCameraUri!!)
            if (bmp != null) {
                isLoading = true
                scope.launch {
                    val parsed = parser.parseBarcodePhoto(bmp)
                    isLoading = false
                    applyParsedData(parsed)
                }
            }
        }
    }

    fun startCameraCapture() {
        val photoFile = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        tempCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCameraCapture()
        else Toast.makeText(context, "Нужно разрешение на камеру", Toast.LENGTH_SHORT).show()
    }

    fun launchBarcodeScanner() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(autoLaunchCamera) {
        if (autoLaunchCamera) launchBarcodeScanner()
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val bmp = uriToBitmap(context, it)
            if (bmp != null) {
                photoPath = parser.saveBitmapToInternalStorage(bmp)
            }
        }
    }

    val screenshotParserLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val bmp = uriToBitmap(context, it)
            if (bmp != null) {
                isLoading = true
                scope.launch {
                    val parsed = parser.parseStoreScreenshot(bmp)
                    isLoading = false
                    applyParsedData(parsed)
                }
            }
        }
    }

    // Диалог масштабирования, обрезки и поворота изображения
    if (showImageCropper && photoPath != null && File(photoPath!!).exists()) {
        ImageCropperDialog(
            imagePath = photoPath!!,
            parser = parser,
            onDismiss = { showImageCropper = false },
            onImageSaved = { updatedPath ->
                photoPath = updatedPath
                showImageCropper = false
            }
        )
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
                Button(
                    onClick = { launchBarcodeScanner() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoading
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Скан штрихкода камерой")
                }

                Spacer(Modifier.height(6.dp))

                OutlinedButton(
                    onClick = { screenshotParserLauncher.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoading
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Скриншот Магнит / Пятёрочка")
                }

                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }

                Spacer(Modifier.height(8.dp))

                // Блок изображения продукта + кнопки выбора и редактирования (обрезка/поворот)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (photoPath != null && File(photoPath!!).exists()) {
                        AsyncImage(
                            model = File(photoPath!!),
                            contentDescription = "Фото продукта",
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, Color.LightGray, RoundedCornerShape(8.dp))
                                .clickable { showImageCropper = true },
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFEEEEEE)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = Color.Gray)
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    Column {
                        TextButton(
                            onClick = { photoPicker.launch("image/*") },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Выбрать фото", fontSize = 13.sp)
                        }

                        if (photoPath != null && File(photoPath!!).exists()) {
                            TextButton(
                                onClick = { showImageCropper = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.CropRotate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Обрезать / Повернуть", fontSize = 13.sp)
                            }
                        }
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Соль, витамины, минералы:", style = MaterialTheme.typography.labelLarge)
                    TextButton(
                        onClick = {
                            if (name.isNotBlank()) {
                                extraNutrients = parser.getMicronutrientsHint(name)
                            }
                        },
                        enabled = name.isNotBlank()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Справка")
                    }
                }

                OutlinedTextField(
                    value = extraNutrients,
                    onValueChange = { extraNutrients = it },
                    placeholder = { Text("Соль, витамины, минералы...") },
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
    vm: FoodViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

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
        title = { Text("Синхронизация с Google Таблицами") },
        text = {
            Column {
                Text(
                    "Приложение работает полностью автономно без API-ключей. Вы можете выгрузить базу в CSV для правки в Google Таблицах и загрузить обратно:",
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(16.dp))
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
            Button(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}

fun uriToBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.isMutableRequired = true
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
        val maxDim = 1600
        if (raw.width > maxDim || raw.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(raw.width, raw.height)
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
        } else {
            raw
        }
    } catch (e: Exception) {
        null
    }
}
