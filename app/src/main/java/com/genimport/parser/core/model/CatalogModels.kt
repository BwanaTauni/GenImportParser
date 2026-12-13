package com.genimport.parser.core.model

import android.content.Context
import com.genimport.parser.core.CatalogCategorizer
import com.genimport.parser.core.CatalogService
import com.genimport.parser.core.log.EventLog
import com.genimport.parser.core.log.LogKind
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Универсальная модель каталога: товар, ссылка категории, прогресс парсинга,
 * конфигурация движка, справочник пользовательских групп и атомарное
 * JSON-хранилище базы.
 *
 * Здесь нет ни одного упоминания конкретного магазина. Правила классификации
 * товаров подключаются через [CatalogCategorizer], а сам каталог наполняет
 * site/-слой, реализующий `SiteSource`.
 */

/**
 * Одна карточка товара каталога b.genimport.org.
 * Поля v0.2/v0.3 сохранены полностью; v0.5 добавляет наличие на складе,
 * строку алиасов/описания из локального справочника и учёт новинок.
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
    /** Пользовательская подгруппа 2-го уровня внутри customGroup (например «Сармы»). */
    var customSubCategory: String? = null,
    var lastUpdated: Long = 0L,
    var groupName: String = "",
    var subGroupName: String = "",
    var priceDropFlag: Boolean = false,
    var inStock: Boolean = true,
    var aliasesAndSummary: String = "",
    var firstSeenAt: Long = 0L,
    var isNew: Boolean = false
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
    val priceDrops: Int = 0,
    val message: String = ""
)

/** Единая точка настройки движка парсера. */
object CatalogConfig {
    const val BASE_URL = "https://b.genimport.org/"
    const val DB_FILE_NAME = "catalog_db.json"
    const val DB_TMP_FILE_NAME = "catalog_db.json.tmp"

    /** Резервная копия базы: снимается перед каждой атомарной записью. */
    const val DB_BAK_FILE_NAME = "catalog_db.json.bak"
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
 * Узел пользовательского дерева: группа 1-го уровня и её подгруппы
 * 2-го уровня. Техническая подгруппа вещества сюда не попадает —
 * она остаётся третьим, нерасчленяемым уровнем товара.
 */
data class CustomGroupNode(
    val name: String,
    val children: List<String> = emptyList()
)

/**
 * Хранилище дерева пользовательских групп: filesDir/custom_groups.json.
 * Отдельный файл, поэтому удаление групп не трогает каталог товаров,
 * а повреждение файла дерева не ломает базу каталога.
 */
object CustomGroupTree {

    /** Снимок дерева: группы + скрытые встроенные группы. */
    data class Snapshot(
        val groups: List<CustomGroupNode> = emptyList(),
        val hiddenBuiltInGroups: Set<String> = emptySet()
    )

    private const val FILE_NAME = "custom_groups.json"
    private const val BAK_FILE_NAME = "custom_groups.json.bak"
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /** Резервная копия предыдущего удачного дерева. */
    private fun backupFile(context: Context): File =
        File(context.filesDir, BAK_FILE_NAME)

    /**
     * Читает дерево.
     *
     * Порядок восстановления тот же, что у [CatalogStorage]: основной файл,
     * затем `.bak`, затем пустой снимок. Раньше битый `custom_groups.json`
     * молча давал пустое дерево — все пользовательские группы и скрытые
     * встроенные группы исчезали из интерфейса без единой строки в консоли,
     * хотя сами товары оставались в базе.
     */
    fun load(context: Context): Snapshot = synchronized(lock) {
        val target = file(context)
        if (target.exists()) {
            parseOrNull(target)?.let { return it }
        }
        // Основной файл отсутствует или повреждён — пробуем копию.
        val restored = parseOrNull(backupFile(context))
        if (restored != null) {
            /*
             * Копию нашли и прочитали: сразу возвращаем её на место
             * основного файла. Иначе следующее сохранение сняло бы .bak
             * с уже испорченного файла, и спасать стало бы нечего.
             */
            writeAtomically(context, restored)
            EventLog.log(
                LogKind.INFO,
                "[ГРУППЫ]",
                "Дерево восстановлено из копии",
                "групп: ${restored.groups.size}"
            )
            return restored
        }
        Snapshot()
    }

    /** Разбор файла; `null`, если файла нет, он пуст или битый. */
    private fun parseOrNull(target: File): Snapshot? {
        if (!target.exists() || target.length() == 0L) return null
        return try {
            val text = target.readText(Charsets.UTF_8)
            if (text.isBlank()) return null
            gson.fromJson(text, Snapshot::class.java)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Атомарная запись через временный файл с резервной копией: недописанный
     * JSON не останется, а предыдущее валидное дерево сохраняется в `.bak`.
     */
    fun save(context: Context, snapshot: Snapshot) {
        synchronized(lock) {
            val target = file(context)
            /*
             * Снимок делается ДО перезаписи и только если текущий файл
             * читается: иначе бэкапом стал бы уже битый файл.
             */
            if (parseOrNull(target) != null) {
                try {
                    target.copyTo(backupFile(context), overwrite = true)
                } catch (ignored: Exception) {
                    // Нет места или файл занят — пишем без копии, но не падаем.
                }
            }
            writeAtomically(context, snapshot)
        }
    }

    /** Запись через временный файл; вызывается под [lock]. */
    private fun writeAtomically(context: Context, snapshot: Snapshot) {
        val target = file(context)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        val json = gson.toJson(snapshot)
        tmp.outputStream().bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(json)
            writer.flush()
        }
        if (!tmp.renameTo(target)) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Список имён пользовательских групп 1-го уровня. */
    fun groupNames(context: Context): List<String> = load(context).groups.map { it.name }

    /** Подгруппы 2-го уровня конкретной пользовательской группы. */
    fun childNames(context: Context, groupName: String): List<String> =
        load(context).groups
            .firstOrNull { it.name.equals(groupName, ignoreCase = true) }
            ?.children
            .orEmpty()

    /** Встроенная группа скрыта пользователем. */
    fun isHidden(context: Context, groupName: String): Boolean =
        load(context).hiddenBuiltInGroups.any { it.equals(groupName, ignoreCase = true) }
}

/**
 * DTO для чтения JSON: все поля nullable, поэтому базы v0.2/v0.3 без новых
 * полей десериализуются без исключений и получают совместимые дефолты.
 */
private data class ProductJson(
    var id: String? = null,
    var title: String? = null,
    var url: String? = null,
    var currentPrice: Double? = null,
    var oldPrice: Double? = null,
    var discountPercent: Int? = null,
    var isFavorite: Boolean? = null,
    var isArchived: Boolean? = null,
    var customGroup: String? = null,
    var customSubCategory: String? = null,
    var lastUpdated: Long? = null,
    var groupName: String? = null,
    var subGroupName: String? = null,
    var priceDropFlag: Boolean? = null,
    var inStock: Boolean? = null,
    var aliasesAndSummary: String? = null,
    var firstSeenAt: Long? = null,
    var isNew: Boolean? = null
) {
    fun toProduct(): Product = Product(
        id = id.orEmpty(),
        title = title.orEmpty(),
        url = url.orEmpty(),
        currentPrice = currentPrice ?: 0.0,
        oldPrice = oldPrice,
        discountPercent = discountPercent ?: 0,
        isFavorite = isFavorite ?: false,
        isArchived = isArchived ?: false,
        customGroup = customGroup,
        customSubCategory = customSubCategory,
        lastUpdated = lastUpdated ?: 0L,
        groupName = groupName.orEmpty(),
        subGroupName = subGroupName.orEmpty(),
        priceDropFlag = priceDropFlag ?: false,
        inStock = inStock ?: true,
        aliasesAndSummary = aliasesAndSummary.orEmpty(),
        firstSeenAt = firstSeenAt ?: 0L,
        isNew = isNew ?: false
    )
}

/**
 * Локальная база каталога: context.filesDir/catalog_db.json.
 * Запись атомарная (tmp + flush + renameTo), чтение с миграцией
 * v0.2/v0.3 -> v0.5 (наличие, алиасы, firstSeenAt, новинки).
 */
/**
 * Локальная база каталога: context.filesDir/catalog_db.json.
 *
 * Ядро не знает о конкретном магазине: правила пересчёта групп и алиасов
 * приходят снаружи через [CatalogCategorizer]. Приложение передаёт сюда
 * реализацию из site/-слоя (см. `CatalogService.classifier`), поэтому при
 * адаптации под новый магазин этот файл не трогается вовсе.
 */
object CatalogStorage {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val productListType = object : TypeToken<MutableList<Product>>() {}.type
    private val jsonListType = object : TypeToken<MutableList<ProductJson>>() {}.type

    /**
     * Единая блокировка над базой. Раньше здесь был `synchronized(lock)`:
     * он держит МОНИТОР ПОТОКА, поэтому пока один тап писал файл, второй
     * тап и парсинг стояли в очереди на потоке. Заменено на [Mutex] —
     * приостановка корутины вместо блокировки потока: UI-поток и пул IO
     * не заняты ожиданием, а порядок операций тот же, что и раньше.
     *
     * Все публичные операции (load/save/update*) берут этот мьютекс.
     * `load` вызывается внутри `updateAll`, поэтому внутренняя версия
     * выделена в [loadLocked] — повторный захват того же мьютекса из
     * другой корутины поймал бы взаимоблокировку.
     */
    private val mutex = Mutex()

    /**
     * Кэш загруженной базы в памяти.
     *
     * Раньше каждый тап по звёздочке или архиву заново читал и парсил
     * `catalog_db.json` через `gson.fromJson` на 180+ товаров, а затем
     * прогонял каждый товар через `migrate` — то есть через классификатор
     * с его 159 регулярками. Теперь база парсится один раз и живёт в
     * памяти: тап меняет поле в готовом списке и пишет файл.
     *
     * `null` означает «ещё не читали»; пустой список — валидное состояние
     * (база очищена пользователем), и его тоже нужно кэшировать, иначе
     * каждый такой тап снова читал бы диск.
     */
    private var cachedProducts: List<Product>? = null

    /**
     * Признак «последняя запись дошла до диска».
     *
     * `true` — кэш и файл синхронны, повторное чтение бессмысленно.
     * `false` — запись сорвалась (нет места / файл занят), и следующий
     * `load` обязан перечитать файл: в памяти мог остаться список,
     * которого на диске нет.
     *
     * Смысл флага в связке с [cachedProducts]: пока он `true`, серия
     * быстрых тапов по звёздочке идёт по памяти и не поднимает JSON с
     * диска между нажатиями. До v2.5 кэша не было вовсе, и каждый тап
     * парсил всю базу заново.
     */
    private var lastWriteOk = true

    /** Сбрасывает кэш: следующий `load` перечитает файл с диска. */
    fun invalidateCache() {
        cachedProducts = null
        lastWriteOk = true
    }

    fun databaseFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_FILE_NAME)

    private fun tempFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_TMP_FILE_NAME)

    /** Резервная копия предыдущей удачной базы. */
    private fun backupFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_BAK_FILE_NAME)

    /**
     * Читает базу, нормализует отсутствующие поля и при необходимости
     * прогоняет товары через классификатор магазина.
     *
     * Порядок восстановления при повреждении основного файла:
     *  1. `catalog_db.json.bak` — снимок предыдущей удачной записи;
     *  2. `catalog_db.json.tmp` — недописанный хвост последнего сохранения.
     * Если не читается ни один, возвращается пустой список — вызывающий код
     * трактует это как первый запуск и наполняет базу заново.
     */
    suspend fun load(context: Context): List<Product> = mutex.withLock {
        loadLocked(context)
    }

    /**
     * Чтение без захвата мьютекса: вызывается только из операций, которые
     * уже держат [mutex] ([load], `updateAll`, `save`-цепочки при миграции).
     * Отдельный метод нужен, чтобы `updateAll` не пытался захватить тот же
     * мьютекс второй раз — для [Mutex] это гарантированная взаимоблокировка.
     */
    private fun loadLocked(context: Context): List<Product> {
        /*
         * Кэш отдаётся, только если он есть И последняя запись удалась.
         * После сорванной записи список в памяти может отличаться от
         * файла, поэтому он перечитывается.
         */
        cachedProducts?.let { cached -> if (lastWriteOk) return cached }

        val target = databaseFile(context)
        val loaded = if (!target.exists()) {
            recoverFromBackup(context).ifEmpty { recoverFromTemp(context) }
        } else {
            try {
                val parsed: MutableList<ProductJson>? =
                    gson.fromJson(target.readText(Charsets.UTF_8), jsonListType)
                val raw = parsed.orEmpty()
                    .map { json -> json.toProduct() }
                    .filter { product -> product.url.isNotBlank() }
                val migrated = raw.map { product -> migrate(product) }
                if (migrated != raw) {
                    // Миграция меняет данные — сразу фиксируем результат на
                    // диске. saveLocked, а не save: мьютекс уже наш.
                    saveLocked(context, migrated)
                }
                migrated
            } catch (e: Exception) {
                /*
                 * Основной файл не читается (битый JSON, обрыв записи,
                 * повреждённая файловая система). Поднимаем резервную копию
                 * и, если она валидна, немедленно восстанавливаем из неё
                 * рабочий файл — иначе следующее сохранение сняло бы .bak
                 * с уже испорченной базы, и спасать стало бы нечего.
                 */
                val recovered = recoverFromBackup(context).ifEmpty {
                    recoverFromTemp(context)
                }
                if (recovered.isNotEmpty()) {
                    saveLocked(context, recovered)
                    EventLog.log(
                        LogKind.INFO,
                        "[БАЗА]",
                        "Восстановлено из копии",
                        "товаров: ${recovered.size}"
                    )
                }
                recovered
            }
        }
        cachedProducts = loaded
        /*
         * Файл только что прочитан с диска — кэш снова ему соответствует,
         * даже если до этого запись срывалась. Без сброса флага каждый
         * следующий load перечитывал бы JSON заново, и кэш перестал бы
         * работать после первой же неудачной записи.
         */
        lastWriteOk = true
        return loaded
    }

    /**
     * Читает резервную копию. Возвращает пустой список, если файла нет
     * или он тоже повреждён — тогда вызывающий пробует `.tmp`.
     */
    private fun recoverFromBackup(context: Context): List<Product> {
        val bak = backupFile(context)
        if (!bak.exists()) return emptyList()
        return try {
            val parsed: MutableList<ProductJson>? =
                gson.fromJson(bak.readText(Charsets.UTF_8), jsonListType)
            parsed.orEmpty()
                .map { json -> migrate(json.toProduct()) }
                .filter { product -> product.url.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun recoverFromTemp(context: Context): List<Product> {
        val tmp = tempFile(context)
        if (!tmp.exists()) return emptyList()
        return try {
            val parsed: MutableList<ProductJson>? =
                gson.fromJson(tmp.readText(Charsets.UTF_8), jsonListType)
            parsed.orEmpty()
                .map { json -> migrate(json.toProduct()) }
                .filter { product -> product.url.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Миграция одной записи:
     * - группа/подгруппа/алиасы пересчитываются по справочнику, если это
     *   не ручная группа пользователя;
     * - firstSeenAt берётся из lastUpdated, если ещё не заполнен;
     * - inStock по умолчанию true, isNew по умолчанию false.
     */
    private fun migrate(product: Product): Product {
        val manual = product.customGroup?.trim().orEmpty()
        val classification = CatalogService.classifier.categorize(product.title)
        val known = classification.aliasesAndSummary.isNotBlank()
        val resolvedGroup = when {
            manual.isNotEmpty() -> manual
            known -> classification.groupName
            product.groupName.isNotBlank() -> product.groupName
            else -> classification.groupName
        }
        val resolvedSubGroup = when {
            known -> classification.subGroupName
            product.subGroupName.isNotBlank() -> product.subGroupName
            else -> classification.subGroupName
        }
        val firstSeen = if (product.firstSeenAt > 0L) product.firstSeenAt else product.lastUpdated
        return product.copy(
            groupName = resolvedGroup,
            subGroupName = resolvedSubGroup,
            aliasesAndSummary = classification.aliasesAndSummary
                .ifBlank { product.aliasesAndSummary },
            firstSeenAt = firstSeen
        )
    }

    /**
     * Атомарная запись: `catalog_db.json.tmp` -> flush() -> renameTo(`catalog_db.json`).
     *
     * Перед перезаписью снимается резервная копия `catalog_db.json.bak`, но
     * только если текущий файл сейчас валидно читается: непустой и парсится
     * как список товаров. Иначе бэкапом стал бы уже битый файл, и спасать
     * было бы нечего — в этом случае старый `.bak` остаётся нетронутым.
     */
    suspend fun save(context: Context, products: List<Product>) = mutex.withLock {
        saveLocked(context, products)
    }

    /**
     * Запись без захвата мьютекса — только для вызовов, которые его уже
     * держат (`loadLocked`, `updateAll`). Порядок шагов прежний:
     * tmp -> flush -> резервная копия -> rename. Кэш обновляется сразу
     * после записи: на диске и в памяти оказывается один и тот же список.
     */
    private fun saveLocked(context: Context, products: List<Product>) {
        val target = databaseFile(context)
        val tmp = tempFile(context)
        val json = gson.toJson(products, productListType)
        try {
            tmp.outputStream().bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json)
                writer.flush()
            }
            // Снимок делается ДО rename: после него старых данных уже нет.
            if (isReadableDatabase(target)) {
                copyToBackup(target, backupFile(context))
            }
            if (!tmp.renameTo(target)) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            cachedProducts = products
            lastWriteOk = true
        } catch (e: Exception) {
            /*
             * Запись не удалась: помечаем кэш как ненадёжный. Следующий
             * load перечитает файл и заодно восстановит флаг.
             */
            lastWriteOk = false
            /*
             * Диск переполнен или файл занят: кэш НЕ трогаем, иначе UI
             * показал бы изменение, которого нет в базе, и после перезапуска
             * оно бы молча пропало. Событие уходит в консоль, экран получит
             * прежний список из updateAll.
             */
            EventLog.log(
                LogKind.INFO,
                "[БАЗА]",
                "Ошибка записи",
                e.message.orEmpty().ifBlank { "файл недоступен" }
            )
            throw e
        }
    }

    /**
     * Годится ли файл в резервную копию: существует, непустой и парсится
     * как список записей. Пустой массив `[]` — валидная база (каталог
     * очищен пользователем), он тоже копируется.
     */
    private fun isReadableDatabase(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            return false
        }
        if (text.isBlank()) return false
        return try {
            // `null` — не база: файл содержит литерал null или мусор.
            // Пустой список `[]` — валидная, просто очищенная база.
            gson.fromJson<MutableList<ProductJson>>(text, jsonListType) != null
        } catch (e: Exception) {
            false
        }
    }

    /** Копирование базы в `.bak`; ошибка копирования не должна ломать сохранение. */
    private fun copyToBackup(source: File, backup: File) {
        try {
            source.copyTo(backup, overwrite = true)
        } catch (ignored: Exception) {
            // Нет места или файл занят: пишем без резервной копии, но не падаем.
        }
    }

    /**
     * Слияние по ключу url: обновляет цены/скидки/названия/наличие,
     * но сохраняет isFavorite, isArchived, customGroup, firstSeenAt и isNew.
     * Новый URL получает firstSeenAt = now; isNew = true только если база
     * не была пустой (первый прогон на пустом каталоге не помечает всё
     * скопом как «новинки»).
     * priceDropUrls вычисляется движком парсера по сравнению цен.
     * Результат отсортирован по убыванию discountPercent.
     */
    fun merge(
        existing: List<Product>,
        incoming: List<Product>,
        priceDropUrls: Set<String> = emptySet()
    ): List<Product> {
        val now = System.currentTimeMillis()
        // Первый парсинг на пустой базе — это наполнение каталога, а не поток новинок.
        val isInitialSeed = existing.isEmpty()
        val oldByUrl = existing.associateBy { it.url }
        val merged = LinkedHashMap<String, Product>(oldByUrl)
        for (fresh in incoming) {
            val categorized = CatalogService.classifier.applyTo(fresh)
            val previous = oldByUrl[fresh.url]
            merged[fresh.url] = if (previous == null) {
                categorized.copy(
                    priceDropFlag = false,
                    firstSeenAt = now,
                    isNew = !isInitialSeed,
                    lastUpdated = now
                )
            } else {
                val firstSeen = previous.firstSeenAt
                    .takeIf { it > 0L }
                    ?: previous.lastUpdated.takeIf { it > 0L }
                    ?: now
                categorized.copy(
                    isFavorite = previous.isFavorite,
                    isArchived = previous.isArchived,
                    customGroup = previous.customGroup,
                    customSubCategory = previous.customSubCategory,
                    groupName = previous.customGroup?.trim()?.takeIf { it.isNotEmpty() }
                        ?: categorized.groupName,
                    subGroupName = categorized.subGroupName,
                    aliasesAndSummary = categorized.aliasesAndSummary
                        .ifBlank { previous.aliasesAndSummary },
                    priceDropFlag = fresh.url in priceDropUrls,
                    firstSeenAt = firstSeen,
                    isNew = previous.isNew,
                    lastUpdated = now
                )
            }
        }
        return merged.values.sortedByDescending { product -> product.discountPercent }
    }

    /**
     * Атомарное изменение всей базы: читает АКТУАЛЬНОЕ состояние, применяет
     * [transform] и пишет результат — всё под одним захватом [mutex].
     *
     * Раньше здесь стояло `load` + `save` двумя отдельными вызовами. Между
     * ними успевал вклиниться второй тап (или парсинг), и последняя запись
     * затирала первую: отметили два товара в избранное быстро — оставался
     * один. Теперь оба шага неразделимы.
     *
     * Внутри используются [loadLocked]/[saveLocked]: публичные версии взяли
     * бы тот же мьютекс второй раз, а [Mutex] не реентрантен.
     */
    internal suspend fun updateAll(
        context: Context,
        transform: (Product) -> Product
    ): List<Product> = mutex.withLock {
        updateAllLocked(context, transform)
    }

    /**
     * Тело [updateAll] без захвата мьютекса — для составных операций,
     * которые уже держат [mutex] и внутри меняют НЕ ТОЛЬКО каталог, но и
     * дерево групп (`deleteCustomGroup`, `assignCustomPath`). Для них важно,
     * чтобы обе записи — дерева и каталога — шли одной критической секцией:
     * иначе между ними могла вклиниться другая операция.
     */
    private fun updateAllLocked(
        context: Context,
        transform: (Product) -> Product
    ): List<Product> {
        val current = loadLocked(context)
        val updated = current.map(transform)
        return try {
            saveLocked(context, updated)
            updated
        } catch (e: Exception) {
            /*
             * Запись не удалась (нет места / файл занят). Возвращаем то, что
             * реально лежит в базе: экран не покажет изменение, которого
             * нет на диске, и не «потеряет» его молча после перезапуска.
             */
            current
        }
    }

    /**
     * Слияние свежей выгрузки парсера с базой — одной транзакцией.
     *
     * Это то место, где правки пользователя терялись чаще всего: парсер
     * делал `load` перед сетью (сотни запросов, десятки секунд), затем
     * `merge` и `save` уже с устаревшим снимком. Всё, что пользователь
     * успел отметить за это время — избранное, архив, ручная группа, —
     * молча откатывалось.
     *
     * Теперь снимок берётся ВНУТРИ блокировки и прямо перед записью:
     * список из сети (параметр [incoming]) — это только данные витрины,
     * а состояние пользователя читается из актуального кэша.
     *
     * @return итоговая база, отсортированная по убыванию скидки.
     */
    suspend fun mergeAndSave(
        context: Context,
        incoming: List<Product>,
        priceDropUrls: Set<String> = emptySet()
    ): List<Product> = mutex.withLock {
        val live = loadLocked(context)
        val merged = merge(live, incoming, priceDropUrls)
        saveLocked(context, merged)
        merged
    }

    /** Массовое архивирование / разархивирование всей верхней группы. */
    suspend fun setGroupArchived(context: Context, groupName: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.groupName.equals(groupName, ignoreCase = true)) {
                product.copy(isArchived = archived)
            } else {
                product
            }
        }

    /** Массовое архивирование / разархивирование подгруппы во всех группах. */
    suspend fun setSubGroupArchived(context: Context, subGroupName: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.subGroupName.equals(subGroupName, ignoreCase = true)) {
                product.copy(isArchived = archived)
            } else {
                product
            }
        }

    /** Массовое архивирование / разархивирование подгруппы внутри конкретной группы. */
    suspend fun setSubGroupArchived(
        context: Context,
        groupName: String,
        subGroupName: String,
        archived: Boolean
    ): List<Product> = updateAll(context) { product ->
        if (product.groupName.equals(groupName, ignoreCase = true) &&
            product.subGroupName.equals(subGroupName, ignoreCase = true)
        ) {
            product.copy(isArchived = archived)
        } else {
            product
        }
    }

    suspend fun setFavorite(context: Context, url: String, favorite: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isFavorite = favorite) else product
        }

    suspend fun toggleFavorite(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isFavorite = !product.isFavorite) else product
        }

    suspend fun setArchived(context: Context, url: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isArchived = archived) else product
        }

    suspend fun toggleArchived(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isArchived = !product.isArchived) else product
        }

    /**
     * Снимает метку «новинка» только у выбранного товара: он остаётся
     * в каталоге, не архивируется и не удаляется.
     */
    suspend fun dismissNew(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isNew = false) else product
        }

    /**
     * Массово снимает метку «новинка» у всей подгруппы внутри группы:
     * товары остаются в каталоге, не архивируются и не удаляются.
     */
    suspend fun dismissSubGroupNew(
        context: Context,
        groupName: String,
        subGroupName: String
    ): List<Product> = updateAll(context) { product ->
        if (product.groupName.equals(groupName, ignoreCase = true) &&
            product.subGroupName.equals(subGroupName, ignoreCase = true)
        ) {
            product.copy(isNew = false)
        } else {
            product
        }
    }

    /**
     * Ручное назначение группы. При group == null группа пересчитывается
     * автокаталогизатором, подгруппа всегда нормализуется заново.
     */
    suspend fun setCustomGroup(context: Context, url: String, group: String?): List<Product> =
        updateAll(context) { product ->
            if (product.url != url) {
                product
            } else {
                val manual = group?.trim()?.takeIf { it.isNotEmpty() }
                val classification = CatalogService.classifier.categorize(product.title)
                product.copy(
                    customGroup = manual,
                    customSubCategory = if (manual == null) null else product.customSubCategory,
                    groupName = manual ?: classification.groupName,
                    subGroupName = classification.subGroupName,
                    aliasesAndSummary = classification.aliasesAndSummary
                        .ifBlank { product.aliasesAndSummary }
                )
            }
        }

    /** Сброс меток «цена снизилась» после просмотра пользователем. */
    suspend fun clearPriceDropFlags(context: Context): List<Product> =
        updateAll(context) { product ->
            if (product.priceDropFlag) product.copy(priceDropFlag = false) else product
        }

    // ---------------------------------------------------------------
    // Пользовательская двухуровневая иерархия:
    // Группа (customGroup) -> Подгруппа (customSubCategory) -> вещество.
    // Дерево хранится отдельно от каталога в filesDir/custom_groups.json,
    // поэтому удаление группы не задевает сами товары.
    // ---------------------------------------------------------------

    /**
     * Создаёт пользовательскую группу 1-го уровня или подгруппу 2-го
     * уровня внутри parentGroupName. Пустые имена игнорируются,
     * дубликаты не создаются (сравнение без учёта регистра).
     */
    suspend fun createCustomGroup(
        context: Context,
        groupName: String,
        parentGroupName: String? = null
    ): CustomGroupTree.Snapshot = mutex.withLock {
        val name = groupName.trim()
        val parent = parentGroupName?.trim()?.takeIf { it.isNotEmpty() }
        if (name.isEmpty()) return@withLock CustomGroupTree.load(context)
        val current = CustomGroupTree.load(context)

        if (parent == null) {
            val exists = current.groups.any { it.name.equals(name, ignoreCase = true) }
            val hidden = current.hiddenBuiltInGroups - name
            val updated = current.copy(
                groups = if (exists) {
                    current.groups
                } else {
                    current.groups + CustomGroupNode(name = name)
                },
                hiddenBuiltInGroups = hidden
            )
            CustomGroupTree.save(context, updated)
            return@withLock updated
        }

        val parentNode = current.groups.firstOrNull { it.name.equals(parent, ignoreCase = true) }
        val updated = if (parentNode == null) {
            // Родителя нет в дереве — создаём его вместе с дочерней подгруппой.
            current.copy(
                groups = current.groups + CustomGroupNode(
                    name = parent,
                    children = listOf(name)
                ),
                hiddenBuiltInGroups = current.hiddenBuiltInGroups - parent
            )
        } else {
            val childExists = parentNode.children.any { it.equals(name, ignoreCase = true) }
            val newParent = if (childExists) {
                parentNode
            } else {
                parentNode.copy(children = parentNode.children + name)
            }
            current.copy(
                groups = current.groups.map { node ->
                    if (node === parentNode) newParent else node
                }
            )
        }
        CustomGroupTree.save(context, updated)
        return@withLock updated
    }

    /**
     * Удаляет пользовательскую группу/подгруппу. Встроенную группу не
     * удаляется физически — она уходит в hiddenBuiltInGroups, а её товары
     * переводятся в архив. У товаров сбрасывается привязка customGroup /
     * customSubCategory, группа пересчитывается автокаталогизатором.
     */
    suspend fun deleteCustomGroup(
        context: Context,
        groupName: String,
        childName: String? = null
    ): List<Product> = mutex.withLock {
        val target = groupName.trim()
        val child = childName?.trim()?.takeIf { it.isNotEmpty() }
        val tree = CustomGroupTree.load(context)
        val node = tree.groups.firstOrNull { it.name.equals(target, ignoreCase = true) }

        val updatedTree = when {
            node != null && child != null -> {
                val filtered = node.children.filterNot { it.equals(child, ignoreCase = true) }
                tree.copy(
                    groups = tree.groups.map { item ->
                        if (item.name.equals(target, ignoreCase = true)) {
                            item.copy(children = filtered)
                        } else {
                            item
                        }
                    }
                )
            }
            node != null -> tree.copy(
                groups = tree.groups.filterNot { it.name.equals(target, ignoreCase = true) }
            )
            else -> {
                // Группа не пользовательская: значит встроенная — прячем её.
                if (CatalogService.classifier.allGroups.any { it.equals(target, ignoreCase = true) }) {
                    tree.copy(hiddenBuiltInGroups = tree.hiddenBuiltInGroups + target)
                } else {
                    tree
                }
            }
        }
        CustomGroupTree.save(context, updatedTree)
        val builtInHidden = updatedTree.hiddenBuiltInGroups.any { it.equals(target, ignoreCase = true) }

        return@withLock updateAllLocked(context) { product ->
            val inGroup = product.customGroup?.trim()?.equals(target, ignoreCase = true) == true ||
                product.groupName.trim().equals(target, ignoreCase = true)
            if (!inGroup) {
                product
            } else {
                val dropChild = child == null ||
                    product.customSubCategory?.trim()?.equals(child, ignoreCase = true) == true
                if (!dropChild) {
                    product
                } else {
                    val classification = CatalogService.classifier.categorize(product.title)
                    product.copy(
                        customGroup = null,
                        customSubCategory = null,
                        groupName = classification.groupName,
                        subGroupName = classification.subGroupName,
                        aliasesAndSummary = classification.aliasesAndSummary
                            .ifBlank { product.aliasesAndSummary },
                        isArchived = if (builtInHidden) true else product.isArchived
                    )
                }
            }
        }
    }

    suspend fun deleteAllCustomGroups(context: Context): List<Product> = mutex.withLock {
        val tree = CustomGroupTree.load(context)
        CustomGroupTree.save(context, tree.copy(groups = emptyList()))
        return@withLock updateAllLocked(context) { product ->
            if (product.customGroup == null && product.customSubCategory == null) {
                product
            } else {
                val classification = CatalogService.classifier.categorize(product.title)
                product.copy(
                    customGroup = null,
                    customSubCategory = null,
                    groupName = classification.groupName,
                    subGroupName = classification.subGroupName
                )
            }
        }
    }

    /**
     * Полный сброс пользовательских настроек каталога: ручные группы и
     * подкатегории, архив, избранное, скрытые встроенные группы и дерево.
     * Сами товары и история новинок остаются.
     */
    suspend fun resetAllCatalogSettings(context: Context): List<Product> = mutex.withLock {
        CustomGroupTree.save(context, CustomGroupTree.Snapshot())
        return@withLock updateAllLocked(context) { product ->
            val classification = CatalogService.classifier.categorize(product.title)
            product.copy(
                customGroup = null,
                customSubCategory = null,
                groupName = classification.groupName,
                subGroupName = classification.subGroupName,
                aliasesAndSummary = classification.aliasesAndSummary
                    .ifBlank { product.aliasesAndSummary },
                isArchived = false,
                isFavorite = false,
                priceDropFlag = false
            )
        }
    }

    /**
     * Назначает товару связку «Группа -> Подгруппа» (1-й и 2-й уровень).
     * Если groupName == null, товар возвращается к автоматической
     * классификации, а подкатегория сбрасывается.
     * Техническая подгруппа вещества (subGroupName) не меняется.
     */
    suspend fun assignCustomPath(
        context: Context,
        url: String,
        groupName: String?,
        subCategoryName: String?
    ): List<Product> = mutex.withLock {
        val manualGroup = groupName?.trim()?.takeIf { it.isNotEmpty() }
        val manualChild = subCategoryName?.trim()?.takeIf { it.isNotEmpty() }

        // Дерево пополняется, чтобы назначенная связка сразу была видна в UI.
        if (manualGroup != null) {
            val tree = CustomGroupTree.load(context)
            val exists = tree.groups.any { it.name.equals(manualGroup, ignoreCase = true) }
            val withGroup = if (exists) {
                tree
            } else {
                tree.copy(
                    groups = tree.groups + CustomGroupNode(name = manualGroup),
                    hiddenBuiltInGroups = tree.hiddenBuiltInGroups - manualGroup
                )
            }
            if (manualChild != null) {
                val node = withGroup.groups.firstOrNull {
                    it.name.equals(manualGroup, ignoreCase = true)
                }
                if (node != null && node.children.none { it.equals(manualChild, ignoreCase = true) }) {
                    CustomGroupTree.save(
                        context,
                        withGroup.copy(
                            groups = withGroup.groups.map { item ->
                                if (item.name.equals(manualGroup, ignoreCase = true)) {
                                    item.copy(children = item.children + manualChild)
                                } else {
                                    item
                                }
                            }
                        )
                    )
                } else {
                    CustomGroupTree.save(context, withGroup)
                }
            } else {
                CustomGroupTree.save(context, withGroup)
            }
        }

        return@withLock updateAllLocked(context) { product ->
            if (product.url != url) {
                product
            } else {
                val classification = CatalogService.classifier.categorize(product.title)
                product.copy(
                    customGroup = manualGroup,
                    customSubCategory = if (manualGroup == null) null else manualChild,
                    groupName = manualGroup ?: classification.groupName,
                    subGroupName = classification.subGroupName,
                    aliasesAndSummary = classification.aliasesAndSummary
                        .ifBlank { product.aliasesAndSummary }
                )
            }
        }
    }
}
