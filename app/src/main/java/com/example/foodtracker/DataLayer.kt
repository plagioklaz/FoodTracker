package com.example.foodtracker

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

data class NutrientItem(
    val name: String,
    val amountPer100: Float,
    val unit: String
)

data class RecipeIngredient(
    val productId: Int,
    val productName: String,
    val weightGrams: Float
)

@Entity(tableName = "products")
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val kcalPer100: Float,
    val proteinPer100: Float,
    val fatPer100: Float,
    val carbsPer100: Float,
    val fiberPer100: Float = 0f,
    val portionWeightGrams: Float? = null,
    val photoPath: String? = null,
    val extraNutrients: String = "",
    val recipeJson: String = "",
    val isPieces: Boolean = false, // true = учет в штуках (капли, капсулы, яйца)
    val usageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
) {
    val portionKcal: Float? get() = portionWeightGrams?.let { (kcalPer100 * it) / 100f }

    fun getNutrientsList(): List<NutrientItem> {
        if (extraNutrients.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(extraNutrients)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                NutrientItem(
                    name = obj.getString("name"),
                    amountPer100 = obj.getDouble("amount").toFloat(),
                    unit = obj.optString("unit", "мг")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getRecipeData(): Pair<Float?, List<RecipeIngredient>> {
        if (recipeJson.isBlank()) return null to emptyList()
        return try {
            val root = JSONObject(recipeJson)
            val finalW = if (root.has("finalWeight") && !root.isNull("finalWeight")) {
                root.getDouble("finalWeight").toFloat()
            } else null
            val arr = root.optJSONArray("items") ?: JSONArray()
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RecipeIngredient(
                    productId = o.getInt("id"),
                    productName = o.getString("name"),
                    weightGrams = o.getDouble("grams").toFloat()
                )
            }
            finalW to list
        } catch (_: Exception) {
            null to emptyList()
        }
    }

    companion object {
        fun nutrientsToJson(list: List<NutrientItem>): String {
            val valid = list.filter { it.name.isNotBlank() && it.amountPer100 > 0f }
            if (valid.isEmpty()) return ""
            val arr = JSONArray()
            valid.forEach { item ->
                arr.put(JSONObject().apply {
                    put("name", item.name.trim())
                    put("amount", item.amountPer100.toDouble())
                    put("unit", item.unit.trim().ifBlank { "мг" })
                })
            }
            return arr.toString()
        }

        fun recipeToJson(finalWeight: Float?, items: List<RecipeIngredient>): String {
            val valid = items.filter { it.weightGrams > 0f }
            if (valid.isEmpty()) return ""
            val arr = JSONArray()
            valid.forEach { ing ->
                arr.put(JSONObject().apply {
                    put("id", ing.productId)
                    put("name", ing.productName)
                    put("grams", ing.weightGrams.toDouble())
                })
            }
            return JSONObject().apply {
                if (finalWeight != null && finalWeight > 0f) put("finalWeight", finalWeight.toDouble())
                put("items", arr)
            }.toString()
        }
    }
}

@Entity(
    tableName = "diary_entries",
    foreignKeys = [ForeignKey(
        entity = Product::class,
        parentColumns = ["id"],
        childColumns = ["productId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("productId")]
)
data class DiaryEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val productId: Int,
    val gramsConsumed: Float,
    val timestamp: Long = System.currentTimeMillis()
)

data class DiaryItemWithProduct(
    @Embedded val entry: DiaryEntry,
    @Relation(parentColumn = "productId", entityColumn = "id")
    val product: Product
)

@Dao
interface FoodDao {
    @Query("SELECT * FROM products WHERE name != '__QUICK_KCAL__' AND name LIKE '%' || :query || '%' ORDER BY usageCount DESC, createdAt DESC")
    fun getProductsSorted(query: String): Flow<List<Product>>

    @Query("SELECT * FROM products ORDER BY usageCount DESC, createdAt DESC")
    suspend fun getAllProductsSync(): List<Product>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProduct(product: Product): Long

    @Update
    suspend fun updateProduct(product: Product)

    @Delete
    suspend fun deleteProduct(product: Product)

    @Query("UPDATE products SET usageCount = usageCount + 1 WHERE id = :productId")
    suspend fun incrementUsage(productId: Int)

    @Transaction
    @Query("SELECT * FROM diary_entries WHERE timestamp >= :startOfDay AND timestamp <= :endOfDay ORDER BY timestamp DESC")
    fun getDiaryForDay(startOfDay: Long, endOfDay: Long): Flow<List<DiaryItemWithProduct>>

    @Insert
    suspend fun insertDiaryEntry(entry: DiaryEntry)

    @Update
    suspend fun updateDiaryEntry(entry: DiaryEntry)

    @Delete
    suspend fun deleteDiaryEntry(entry: DiaryEntry)
    @Query("SELECT * FROM diary_entries WHERE timestamp BETWEEN :startMillis AND :endMillis ORDER BY timestamp ASC")
    suspend fun getDiaryEntriesBetween(startMillis: Long, endMillis: Long): List<DiaryEntry>
}

@Database(entities = [Product::class, DiaryEntry::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN recipeJson TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN fiberPer100 REAL NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN isPieces INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "food_tracker_db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
