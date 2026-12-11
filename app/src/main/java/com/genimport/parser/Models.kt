package com.genimport.parser

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Одна карточка товара каталога b.genimport.org.
 * Поле id — стабильный уникальный ключ, вычисленный из URL товара.
 */
data class Product(
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val currentPrice: Double = 0.0,
    val oldPrice: Double? = null,
    val discountPercent: Int = 0,
    var isFavorite: Boolean = false,
    var isArchived: Boolean = false,
    var customGroup: String? = null,
    var lastUpdated: Long = 0L
)

/** Ссылка на категорию каталога, найденная на главной странице. */
data class CategoryLink(
    val title: String,
    val url: String
)

/** Состояние парсинга для отображения прогресса в UI. */
data class ParseProgress(
    val categoryIndex: Int = 0,
    val categoryCount: Int = 0,
    val categoryTitle: String = "",
    val productsFound: Int = 0,
    val message: String = ""
)

/** Единая точка настройки движка парсера. */
object CatalogConfig {
    const val BASE_URL = "https://b.genimport.org/"
    const val DB_FILE_NAME = "catalog_db.json"
    const val PAGE_SIZE = 100
    const val REQUEST_DELAY_MS = 300L
    const val TIMEOUT_MS = 15_000
    const val MAX_PAGES_PER_CATEGORY = 50
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
}

val Product.hasDiscount: Boolean
    get() = discountPercent > 0 || (oldPrice != null && oldPrice > currentPrice)

/** Детерминированный MD5-ключ по нормализованному URL товара. */
fun productIdFromUrl(url: String): String {
    val normalized = url.trim().substringBefore('#')
    val digest = MessageDigest.getInstance("MD5").digest(normalized.toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { byte ->
        "%02x".format(Locale.ROOT, byte.toInt() and 0xFF)
    }
}

/** Цена для показа пользователю. */
fun formatPrice(value: Double): String =
    String.format(Locale("ru", "RU"), "%,.2f ₽", value)

/** Цена для выгрузки в CSV: всегда точка как десятичный разделитель. */
fun formatPriceRaw(value: Double): String =
    String.format(Locale.ROOT, "%.2f", value)

/**
 * Локальная база каталога: context.filesDir/catalog_db.json.
 * Gson хранит плоский JSON-массив товаров; слияние идёт по ключу url.
 */
object CatalogStorage {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val productListType = object : TypeToken<MutableList<Product>>() {}.type

    fun databaseFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_FILE_NAME)

    fun load(context: Context): List<Product> {
        val target = databaseFile(context)
        if (!target.exists()) return emptyList()
        return try {
            val parsed: MutableList<Product>? =
                gson.fromJson(target.readText(Charsets.UTF_8), productListType)
            parsed?.filter { it.url.isNotBlank() } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, products: List<Product>) {
        val target = databaseFile(context)
        target.writeText(gson.toJson(products, productListType), Charsets.UTF_8)
    }

    /**
     * Обновляет название, цены и скидку по ключу url, но сохраняет пользовательские
     * поля isFavorite, isArchived и customGroup. Товары, не найденные в текущем
     * проходе, остаются в базе без изменений.
     */
    fun merge(existing: List<Product>, incoming: List<Product>): List<Product> {
        val now = System.currentTimeMillis()
        val merged = LinkedHashMap<String, Product>()
        existing.forEach { merged[it.url] = it }
        incoming.forEach { fresh ->
            val previous = merged[fresh.url]
            merged[fresh.url] = if (previous == null) {
                fresh.copy(lastUpdated = now)
            } else {
                fresh.copy(
                    isFavorite = previous.isFavorite,
                    isArchived = previous.isArchived,
                    customGroup = previous.customGroup,
                    lastUpdated = now
                )
            }
        }
        return merged.values.toList()
    }
}

private const val CSV_SEPARATOR = ';'

/** Экранирование значения для CSV с разделителем «;». */
fun csvEscape(value: Any?): String {
    val text = value?.toString().orEmpty()
    val mustQuote = text.any { it == '"' || it == CSV_SEPARATOR || it == '\n' || it == '\r' }
    return if (mustQuote) {
        "\"${text.replace("\"", "\"\"")}\""
    } else {
        text
    }
}

/** Полное содержимое CSV-файла (без BOM, BOM добавляется при записи в Downloads). */
fun buildCsv(products: List<Product>): String = buildString {
    append("ID;Название;URL;Цена;Старая цена;Скидка %;Избранное;В архиве;Группа;Обновлено\n")
    for (product in products) {
        append(csvEscape(product.id)).append(CSV_SEPARATOR)
        append(csvEscape(product.title)).append(CSV_SEPARATOR)
        append(csvEscape(product.url)).append(CSV_SEPARATOR)
        append(csvEscape(formatPriceRaw(product.currentPrice))).append(CSV_SEPARATOR)
        append(csvEscape(product.oldPrice?.let { formatPriceRaw(it) }.orEmpty())).append(CSV_SEPARATOR)
        append(csvEscape(product.discountPercent)).append(CSV_SEPARATOR)
        append(csvEscape(if (product.isFavorite) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(if (product.isArchived) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(product.customGroup.orEmpty())).append(CSV_SEPARATOR)
        append(csvEscape(product.lastUpdated)).append('\n')
    }
}
