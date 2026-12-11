package com.genimport.parser

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GenImportParserScreen()
        }
    }
}

private val AppDarkColors = darkColorScheme(
    primary = Color(0xFF4DD0E1),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF004F54),
    onPrimaryContainer = Color(0xFF9EEFFF),
    secondary = Color(0xFF80DEEA),
    background = Color(0xFF0F1417),
    onBackground = Color(0xFFE1E6E8),
    surface = Color(0xFF171D21),
    onSurface = Color(0xFFE1E6E8),
    surfaceVariant = Color(0xFF232A2F),
    onSurfaceVariant = Color(0xFFB8C1C6),
    error = Color(0xFFFFB4AB)
)

@Composable
private fun GenImportParserScreen() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()

    var products by remember { mutableStateOf(emptyList<Product>()) }
    var isLoading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(ParseProgress()) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyDiscounted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        products = withContext(Dispatchers.IO) {
            CatalogStorage.load(appContext)
        }
    }

    val discountedCount = products.count { it.hasDiscount }
    val visibleProducts = products.filter { product ->
        val matchesQuery = searchQuery.isBlank() ||
            product.title.contains(searchQuery.trim(), ignoreCase = true)
        val matchesDiscount = !onlyDiscounted || product.hasDiscount
        matchesQuery && matchesDiscount
    }

    MaterialTheme(colorScheme = AppDarkColors) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Text(
                    text = "GenImport Parser",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Всего в базе: ${products.size} | Со скидкой: $discountedCount",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            isLoading = true
                            progress = ParseProgress(message = "Запуск парсинга…")
                            scope.launch {
                                try {
                                    val updated = ParserEngine.refreshCatalog(appContext) { state ->
                                        progress = state
                                    }
                                    products = updated
                                    Toast.makeText(
                                        appContext,
                                        "Каталог обновлён: ${updated.size} товаров",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        appContext,
                                        "Ошибка обновления: ${e.message.orEmpty()}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                } finally {
                                    isLoading = false
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Обновить каталог")
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val message = withContext(Dispatchers.IO) {
                                        exportCatalogCsv(appContext, products)
                                    }
                                    Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                                } catch (e: Exception) {
                                    Toast.makeText(
                                        appContext,
                                        "Не удалось экспортировать CSV: ${e.message.orEmpty()}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        enabled = !isLoading && products.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = "Экспорт CSV")
                    }
                }

                if (isLoading) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${progress.message}\nСобрано товаров: ${progress.productsFound}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (progress.message.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = progress.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(text = "Поиск по названию") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                FilterChip(
                    selected = onlyDiscounted,
                    onClick = { onlyDiscounted = !onlyDiscounted },
                    label = { Text(text = "Только со скидкой") }
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (visibleProducts.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (products.isEmpty()) {
                                "База пуста. Нажмите «Обновить каталог»."
                            } else {
                                "По заданным условиям ничего не найдено."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(items = visibleProducts, key = { it.url }) { product ->
                            ProductCard(
                                product = product,
                                onClick = { openUrl(context, product.url) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductCard(product: Product, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = product.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatPrice(product.currentPrice),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                val oldPrice = product.oldPrice
                if (oldPrice != null && oldPrice > product.currentPrice) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = formatPrice(oldPrice),
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = TextDecoration.LineThrough,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (product.discountPercent > 0) {
                    Spacer(modifier = Modifier.width(10.dp))
                    DiscountBadge(percent = product.discountPercent)
                }
            }
        }
    }
}

@Composable
private fun DiscountBadge(percent: Int) {
    Box(
        modifier = Modifier
            .background(
                color = Color(0xFFD32F2F),
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "-$percent%",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Экспорт всей базы в CSV: UTF-8 с BOM (\uFEFF) и запись в публичную папку
 * Downloads через MediaStore. На API 26–28 при отсутствии прав на внешнее
 * хранилище используется каталог Downloads приложения.
 */
@Suppress("DEPRECATION")
private fun exportCatalogCsv(context: Context, products: List<Product>): String {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
    val fileName = "genimport_catalog_$stamp.csv"
    val bytes = ("\uFEFF" + buildCsv(products)).toByteArray(Charsets.UTF_8)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStore не вернул URI")
        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
        } ?: throw IllegalStateException("Не удалось открыть поток для записи")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return "CSV сохранён в Downloads: $fileName"
    }

    val legacyFile = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        fileName
    )
    val legacyValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
        put(MediaStore.MediaColumns.DATA, legacyFile.absolutePath)
    }
    return try {
        val uri = context.contentResolver.insert(
            MediaStore.Files.getContentUri("external"),
            legacyValues
        ) ?: throw IllegalStateException("MediaStore не вернул URI")
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
        } ?: throw IllegalStateException("Не удалось открыть поток для записи")
        "CSV сохранён в Downloads: $fileName"
    } catch (e: Exception) {
        val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val fallback = File(directory, fileName)
        fallback.writeBytes(bytes)
        "CSV сохранён: ${fallback.absolutePath}"
    }
}
