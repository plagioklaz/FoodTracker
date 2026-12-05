package com.example.foodtracker

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "products")
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val kcalPer100: Float,
    val proteinPer100: Float,
    val fatPer100: Float,
    val carbsPer100: Float,
    val portionWeightGrams: Float? = null, // Например, 80г для упаковки
    val photoPath: String? = null,
    val extraNutrients: String = "", // Соль, витамины, минералы (от ИИ или вручную)
    val usageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
) {
    // Автоматический пересчет на порцию
    val portionKcal: Float? get() = portionWeightGrams?.let { (kcalPer100 * it) / 100f }
    val portionProtein: Float? get() = portionWeightGrams?.let { (proteinPer100 * it) / 100f }
    val portionFat: Float? get() = portionWeightGrams?.let { (fatPer100 * it) / 100f }
    val portionCarbs: Float? get() = portionWeightGrams?.let { (carbsPer100 * it) / 100f }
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
    // Сортировка: сначала самые часто используемые, при равенстве — самые свежие по времени добавления
    @Query("""
        SELECT * FROM products 
        WHERE name LIKE '%' || :query || '%' 
        ORDER BY usageCount DESC, createdAt DESC
    """)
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

    @Delete
    suspend fun deleteDiaryEntry(entry: DiaryEntry)
}

@Database(entities = [Product::class, DiaryEntry::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "food_tracker_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
