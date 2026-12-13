package com.genimport.parser.core.export

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import com.genimport.parser.core.model.Product
import com.genimport.parser.core.model.formatPriceRaw
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Экспорт каталога в CSV: генератор содержимого ([buildCsv], [csvEscape]) и
 * системное сохранение в «Загрузки» через MediaStore.
 */

private const val CSV_SEPARATOR = ';'

/**
 * Символы, с которых Excel и LibreOffice начинают вычисление формулы:
 * значение товара с таким первым символом при открытии CSV исполнилось бы
 * как формула — классическая CSV-инъекция.
 */
private val FORMULA_PREFIXES = setOf('=', '+', '-', '@')

/**
 * Экранирование значения для CSV с разделителем «;».
 *
 * Защита от инъекций: если значение начинается с `=`, `+`, `-` или `@`,
 * перед ним ставится апостроф — Excel показывает такой текст как есть,
 * а не вычисляет его. Проверка идёт до кавычек, чтобы префикс попал
 * внутрь квотированного поля, а не оказался снаружи.
 */
fun csvEscape(value: Any?): String {
    val raw = value?.toString().orEmpty()
    val text = if (raw.isNotEmpty() && raw[0] in FORMULA_PREFIXES) "'" + raw else raw
    val mustQuote = text.any { it == '"' || it == CSV_SEPARATOR || it == '\n' || it == '\r' }
    return if (mustQuote) {
        "\"" + text.replace("\"", "\"\"") + "\""
    } else {
        text
    }
}

/** Полное содержимое CSV-файла (без BOM, BOM добавляется при записи в Downloads). */
fun buildCsv(products: List<Product>): String = buildString {
    append(
        "ID;Название;Группа;Подгруппа;URL;Цена;Старая цена;Скидка %;" +
            "Снижение цены;Избранное;В архиве;Группа (ручная);Подгруппа (ручная);В наличии;" +
            "Алиасы и описание;Найдено (timestamp);Новинка;Обновлено\n"
    )
    for (product in products) {
        append(csvEscape(product.id)).append(CSV_SEPARATOR)
        append(csvEscape(product.title)).append(CSV_SEPARATOR)
        append(csvEscape(product.groupName)).append(CSV_SEPARATOR)
        append(csvEscape(product.subGroupName)).append(CSV_SEPARATOR)
        append(csvEscape(product.url)).append(CSV_SEPARATOR)
        append(csvEscape(formatPriceRaw(product.currentPrice))).append(CSV_SEPARATOR)
        append(csvEscape(product.oldPrice?.let { formatPriceRaw(it) }.orEmpty())).append(CSV_SEPARATOR)
        append(csvEscape(product.discountPercent)).append(CSV_SEPARATOR)
        append(csvEscape(if (product.priceDropFlag) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(if (product.isFavorite) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(if (product.isArchived) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(product.customGroup.orEmpty())).append(CSV_SEPARATOR)
        append(csvEscape(product.customSubCategory.orEmpty())).append(CSV_SEPARATOR)
        append(csvEscape(if (product.inStock) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(product.aliasesAndSummary)).append(CSV_SEPARATOR)
        append(csvEscape(product.firstSeenAt)).append(CSV_SEPARATOR)
        append(csvEscape(if (product.isNew) "Да" else "Нет")).append(CSV_SEPARATOR)
        append(csvEscape(product.lastUpdated)).append('\n')
    }
}

/**
 * Экспорт CSV в Downloads. API 29+ — MediaStore.Downloads с IS_PENDING;
 * API 26–28 — попытка MediaStore.Files и безопасный откат на каталог приложения.
 * Возвращает имя файла, чтобы экран записал событие в консоль, или null при ошибке.
 */
fun exportCatalogCsv(context: Context, products: List<Product>): String? {
    val content = "\uFEFF" + buildCsv(products)
    val fileName = "genimport_catalog_" +
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".csv"
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore не вернул Uri")
            resolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("Не удалось открыть поток записи")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Toast.makeText(context, "CSV сохранён: $fileName", Toast.LENGTH_LONG).show()
            return fileName
        } else {
            val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            val file = File(directory, fileName)
            file.writeText(content, Charsets.UTF_8)
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName)
                put(MediaStore.Files.FileColumns.MIME_TYPE, "text/csv")
                put(MediaStore.Files.FileColumns.DATA, file.absolutePath)
            }
            try {
                context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
            } catch (ignored: Exception) {
            }
            Toast.makeText(context, "CSV сохранён: ${file.absolutePath}", Toast.LENGTH_LONG).show()
            return fileName
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка экспорта: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        return null
    }
}
