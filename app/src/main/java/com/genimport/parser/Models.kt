package com.genimport.parser

import android.content.Context
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

/**
 * Одна карточка товара каталога b.genimport.org.
 * Поля версии v0.2 сохранены полностью; v0.3 добавляет авто-группировку
 * и флаг снижения цены / появления скидки при последнем обновлении.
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
    var lastUpdated: Long = 0L,
    var groupName: String = "",
    var subGroupName: String = "",
    var priceDropFlag: Boolean = false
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
 * Детерминированный автокаталогизатор: по названию товара назначает
 * верхнюю группу и нормализованное действующее вещество (подгруппу).
 * Разные дозировки/объёмы одного препарата получают одинаковую подгруппу.
 * Регистр не важен; словарь содержит русские и английские написания.
 */
object AutoCategorizer {

    const val GROUP_GLP1 = "GLP-1 и метаболика"
    const val GROUP_REGEN = "Пептиды регенерации и GH"
    const val GROUP_NOOTROPES = "Ноотропы и нейро"
    const val GROUP_SARMS = "SARMs и ПКТ"
    const val GROUP_THYROID = "Гормоны щитовидной (Т3/Т4)"
    const val GROUP_OTHER = "Прочее"

    val ALL_GROUPS: List<String> = listOf(
        GROUP_GLP1,
        GROUP_REGEN,
        GROUP_NOOTROPES,
        GROUP_SARMS,
        GROUP_THYROID,
        GROUP_OTHER
    )

    data class Classification(
        val groupName: String,
        val subGroupName: String
    )

    private data class Rule(
        val groupName: String,
        val subGroupName: String,
        val pattern: Regex
    )

    private fun rule(groupName: String, subGroupName: String, vararg alternatives: String): Rule =
        Rule(
            groupName = groupName,
            subGroupName = subGroupName,
            pattern = Regex(alternatives.joinToString("|"), RegexOption.IGNORE_CASE)
        )

    private val RULES: List<Rule> = listOf(
        // ---- GLP-1 и метаболика ----
        rule(GROUP_GLP1, "Ретатрутид", """ретатрутид""", """retatrutide""", """ly3437943"""),
        rule(GROUP_GLP1, "Тирзепатид", """тирзепатид""", """tirzepatide""", """mounjaro"""),
        rule(GROUP_GLP1, "Семаглутид", """семаглутид""", """semaglutide""", """ozempic""", """wegovy"""),
        rule(GROUP_GLP1, "Маздутид", """маздутид""", """mazdutide""", """ibi362"""),
        rule(GROUP_GLP1, "Кагрилинтид", """кагрилинтид""", """cagrilintide""", """\bcagri\b"""),
        rule(GROUP_GLP1, "Сурводутид", """сурводутид""", """survodutide"""),
        rule(GROUP_GLP1, "BAM-15", """bam[\s-]?15"""),
        rule(GROUP_GLP1, "GW-0742", """gw[\s-]?0742""", """gw[\s-]?742"""),
        rule(GROUP_GLP1, "GW-501516", """gw[\s-]?501516""", """cardarine""", """кардарин"""),
        rule(GROUP_GLP1, "SLU-PP-332", """slu[\s-]?pp[\s-]?332"""),
        rule(GROUP_GLP1, "Тезофензин", """тезофензин""", """tesofensine""", """tesogen"""),
        rule(
            GROUP_GLP1,
            "5-Amino-1MQ (NNMTI)",
            """5[\s-]?amino[\s-]?1mq""",
            """amino[\s-]?1mq""",
            """5-amino-1mq""",
            """nnmti""",
            """ннмти"""
        ),

        // ---- Пептиды регенерации и GH ----
        rule(GROUP_REGEN, "BPC-157", """bpc[\s-]?157""", """бпц[\s-]?157"""),
        rule(GROUP_REGEN, "TB-500", """tb[\s-]?500""", """тимозин[\s-]?бета""", """thymosin[\s-]?beta"""),
        rule(GROUP_REGEN, "GHK-Cu", """ghk[\s-]?cu""", """гхк[\s-]?cu"""),
        rule(GROUP_REGEN, "Epithalon", """эпиталон""", """epithalon""", """epitalon"""),
        rule(GROUP_REGEN, "CJC-1295", """cjc[\s-]?1295""", """сиджейси[\s-]?1295"""),
        rule(GROUP_REGEN, "Ipamorelin", """ипаморелин""", """ipamorelin"""),
        rule(GROUP_REGEN, "Semax", """семакс""", """semax"""),
        rule(GROUP_REGEN, "Selank", """селанк""", """selank"""),
        rule(GROUP_REGEN, "Dihexa", """dihexa""", """дигекса"""),
        rule(GROUP_REGEN, "PE-22-28", """pe[\s-]?22[\s-]?28"""),
        rule(GROUP_REGEN, "P21", """\bp[\s-]?21\b"""),
        rule(GROUP_REGEN, "MOTS-c", """mots[\s-]?c"""),
        rule(GROUP_REGEN, "SS-31", """ss[\s-]?31"""),
        rule(GROUP_REGEN, "Humanin", """humanin""", """гуманин"""),
        rule(GROUP_REGEN, "LL-37", """ll[\s-]?37"""),
        rule(GROUP_REGEN, "PT-141", """pt[\s-]?141"""),
        rule(GROUP_REGEN, "Kisspeptin", """kisspeptin""", """кисспептин"""),
        rule(GROUP_REGEN, "Cerebrolysin", """cerebrolysin""", """церебролизин"""),

        // ---- Ноотропы и нейро ----
        rule(GROUP_NOOTROPES, "9-Me-BC", """9[\s-]?me[\s-]?bc"""),
        rule(GROUP_NOOTROPES, "Бромантан", """бромантан""", """bromantane"""),
        rule(GROUP_NOOTROPES, "Ноопепт", """ноопепт""", """noopept""", """омберацетам""", """omberacetam"""),
        rule(GROUP_NOOTROPES, "Фенилпирацетам", """фенилпирацетам""", """phenylpiracetam"""),
        rule(GROUP_NOOTROPES, "Alpha-GPC", """alpha[\s-]?gpc""", """альфа[\s-]?gpc"""),
        rule(GROUP_NOOTROPES, "NSI-189", """nsi[\s-]?189"""),
        rule(GROUP_NOOTROPES, "PRL-8-53", """prl[\s-]?8[\s-]?53"""),
        rule(
            GROUP_NOOTROPES,
            "Метиленовый синий",
            """methylene[\s-]?blue""",
            """метиленов(?:ый|ого|ому|ым|ом)[\s-]?син(?:ий|его|ему|им|ем)"""
        ),

        // ---- SARMs и ПКТ ----
        rule(GROUP_SARMS, "LGD-4033", """lgd[\s-]?4033""", """лигандрол"""),
        rule(GROUP_SARMS, "LGD-3303", """lgd[\s-]?3303"""),
        rule(GROUP_SARMS, "RAD-140", """rad[\s-]?140""", """тестолон"""),
        rule(GROUP_SARMS, "MK-677", """mk[\s-]?677""", """ибутаморен""", """ibutamoren"""),
        rule(GROUP_SARMS, "YK-11", """yk[\s-]?11"""),
        rule(GROUP_SARMS, "Энкломифен", """энкломифен""", """enclomiphene"""),
        rule(GROUP_SARMS, "Тадалафил", """тадалафил""", """tadalafil""", """cialis"""),
        rule(GROUP_SARMS, "Остерин", """остерин""", """ostarine""", """mk[\s-]?2866"""),
        rule(GROUP_SARMS, "Андарин", """андарин""", """andarine""", """\bs[\s-]?4\b"""),

        // ---- Гормоны щитовидной (Т3/Т4) ----
        rule(
            GROUP_THYROID,
            "Т3 (Лиотиронин)",
            """\bt[\s-]?3\b""",
            """лиотиронин""",
            """liothyronine""",
            """трийодтиронин"""
        ),
        rule(
            GROUP_THYROID,
            "Т4 (Тироксин)",
            """\bt[\s-]?4\b""",
            """тироксин""",
            """levothyroxine""",
            """левотироксин"""
        )
    )

    private val BRAND_WORDS = setOf(
        "hglab", "genimport", "genlab", "лиофилизат", "лиофилизированный",
        "капсулы", "капсула", "раствор", "флакон", "флаконы", "банка",
        "спрей", "таблетки", "порошок", "виала", "упаковка"
    )

    private val DOSAGE_REGEX = Regex(
        """\d+(?:[.,]\d+)?\s*(?:мг|мкг|г|мл|mg|mcg|ug|µg|ml|iu|ме|ед|шт|капс|флак)""",
        RegexOption.IGNORE_CASE
    )

    private fun normalize(title: String): String =
        title.lowercase(Locale.ROOT).replace('ё', 'е')

    /** Классификация по названию: сначала словарь, затем очищенное первое слово. */
    fun categorize(title: String): Classification {
        val normalized = normalize(title)
        for (rule in RULES) {
            if (rule.pattern.containsMatchIn(normalized)) {
                return Classification(groupName = rule.groupName, subGroupName = rule.subGroupName)
            }
        }
        return Classification(groupName = GROUP_OTHER, subGroupName = cleanSubstance(title))
    }

    /**
     * Запасной вариант подгруппы: основное слово/словосочетание названия
     * до дозировки, без скобок, бренда и описания формы выпуска.
     */
    fun cleanSubstance(title: String): String {
        val head = title.trim()
            .substringBefore('(')
            .substringBefore(" - ")
            .substringBefore(" — ")
            .substringBefore(" – ")
            .trim()
        val beforeDose = DOSAGE_REGEX.find(head)
            ?.let { head.substring(0, it.range.first) }
            ?.trim()
            ?: head
        val words = beforeDose
            .replace(Regex("""[,;|]"""), " ")
            .split(Regex("""\s+"""))
            .map { word -> word.trim().trim('-', ',', '.') }
            .filter { word -> word.isNotEmpty() && word.lowercase(Locale.ROOT) !in BRAND_WORDS }
        return words.take(2).joinToString(separator = " ").trim().ifBlank { GROUP_OTHER }
    }

    /**
     * Применяет классификацию к товару. Ручной customGroup имеет приоритет:
     * он становится groupName, пользовательские поля не перезаписываются.
     */
    fun applyTo(product: Product): Product {
        val classification = categorize(product.title)
        val manual = product.customGroup?.trim().orEmpty()
        return product.copy(
            groupName = if (manual.isNotEmpty()) manual else classification.groupName,
            subGroupName = classification.subGroupName
        )
    }
}

/**
 * DTO для чтения JSON: все поля nullable, поэтому база v0.2 без groupName,
 * subGroupName и priceDropFlag десериализуется без исключений.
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
    var lastUpdated: Long? = null,
    var groupName: String? = null,
    var subGroupName: String? = null,
    var priceDropFlag: Boolean? = null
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
        lastUpdated = lastUpdated ?: 0L,
        groupName = groupName.orEmpty(),
        subGroupName = subGroupName.orEmpty(),
        priceDropFlag = priceDropFlag ?: false
    )
}

/**
 * Локальная база каталога: context.filesDir/catalog_db.json.
 * Запись атомарная (tmp + flush + renameTo), чтение с миграцией v0.2 -> v0.3.
 */
object CatalogStorage {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val productListType = object : TypeToken<MutableList<Product>>() {}.type
    private val jsonListType = object : TypeToken<MutableList<ProductJson>>() {}.type
    private val lock = Any()

    fun databaseFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_FILE_NAME)

    private fun tempFile(context: Context): File =
        File(context.filesDir, CatalogConfig.DB_TMP_FILE_NAME)

    /**
     * Читает базу, нормализует отсутствующие поля и при необходимости
     * прогоняет товары без groupName через AutoCategorizer. Если основной
     * файл повреждён, пытается восстановиться из .tmp.
     */
    fun load(context: Context): List<Product> = synchronized(lock) {
        val target = databaseFile(context)
        if (!target.exists()) {
            recoverFromTemp(context)
        } else {
            try {
                val parsed: MutableList<ProductJson>? =
                    gson.fromJson(target.readText(Charsets.UTF_8), jsonListType)
                val loaded = parsed.orEmpty()
                    .map { json -> json.toProduct() }
                    .filter { product -> product.url.isNotBlank() }
                val needsMigration = loaded.any { product ->
                    product.groupName.isBlank() || product.subGroupName.isBlank()
                }
                val migrated = loaded.map { product -> migrate(product) }
                if (needsMigration) save(context, migrated)
                migrated
            } catch (e: Exception) {
                recoverFromTemp(context)
            }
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

    private fun migrate(product: Product): Product {
        val manual = product.customGroup?.trim().orEmpty()
        val classification = if (manual.isEmpty()) AutoCategorizer.categorize(product.title) else null
        val resolvedGroup = when {
            product.groupName.isNotBlank() -> product.groupName
            manual.isNotEmpty() -> manual
            else -> classification?.groupName ?: AutoCategorizer.GROUP_OTHER
        }
        val resolvedSubGroup = when {
            product.subGroupName.isNotBlank() -> product.subGroupName
            classification != null -> classification.subGroupName
            else -> AutoCategorizer.cleanSubstance(product.title)
        }
        return product.copy(groupName = resolvedGroup, subGroupName = resolvedSubGroup)
    }

    /** Атомарная запись: catalog_db.json.tmp -> flush() -> renameTo(catalog_db.json). */
    fun save(context: Context, products: List<Product>) {
        synchronized(lock) {
            val target = databaseFile(context)
            val tmp = tempFile(context)
            val json = gson.toJson(products, productListType)
            tmp.outputStream().bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json)
                writer.flush()
            }
            if (!tmp.renameTo(target)) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    /**
     * Слияние по ключу url: обновляет цены/скидки/названия, но сохраняет
     * isFavorite, isArchived и customGroup. priceDropUrls вычисляется движком
     * парсера (Волна 2) по сравнению старой и новой цены.
     * Результат отсортирован по убыванию discountPercent.
     */
    fun merge(
        existing: List<Product>,
        incoming: List<Product>,
        priceDropUrls: Set<String> = emptySet()
    ): List<Product> {
        val now = System.currentTimeMillis()
        val oldByUrl = existing.associateBy { it.url }
        val merged = LinkedHashMap<String, Product>(oldByUrl)
        for (fresh in incoming) {
            val categorized = AutoCategorizer.applyTo(fresh)
            val previous = oldByUrl[fresh.url]
            merged[fresh.url] = if (previous == null) {
                categorized.copy(priceDropFlag = false, lastUpdated = now)
            } else {
                categorized.copy(
                    isFavorite = previous.isFavorite,
                    isArchived = previous.isArchived,
                    customGroup = previous.customGroup,
                    groupName = previous.customGroup?.trim()?.takeIf { it.isNotEmpty() }
                        ?: categorized.groupName,
                    priceDropFlag = fresh.url in priceDropUrls,
                    lastUpdated = now
                )
            }
        }
        return merged.values.sortedByDescending { product -> product.discountPercent }
    }

    private fun updateAll(context: Context, transform: (Product) -> Product): List<Product> {
        val updated = load(context).map(transform)
        save(context, updated)
        return updated
    }

    /** Массовое архивирование / разархивирование всей верхней группы. */
    fun setGroupArchived(context: Context, groupName: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.groupName.equals(groupName, ignoreCase = true)) {
                product.copy(isArchived = archived)
            } else {
                product
            }
        }

    /** Массовое архивирование / разархивирование подгруппы во всех группах. */
    fun setSubGroupArchived(context: Context, subGroupName: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.subGroupName.equals(subGroupName, ignoreCase = true)) {
                product.copy(isArchived = archived)
            } else {
                product
            }
        }

    /** Массовое архивирование / разархивирование подгруппы внутри конкретной группы. */
    fun setSubGroupArchived(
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

    fun setFavorite(context: Context, url: String, favorite: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isFavorite = favorite) else product
        }

    fun toggleFavorite(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isFavorite = !product.isFavorite) else product
        }

    fun setArchived(context: Context, url: String, archived: Boolean): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isArchived = archived) else product
        }

    fun toggleArchived(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isArchived = !product.isArchived) else product
        }

    /**
     * Ручное назначение группы. При group == null группа пересчитывается
     * автокаталогизатором, подгруппа всегда нормализуется заново.
     */
    fun setCustomGroup(context: Context, url: String, group: String?): List<Product> =
        updateAll(context) { product ->
            if (product.url != url) {
                product
            } else {
                val manual = group?.trim()?.takeIf { it.isNotEmpty() }
                val classification = AutoCategorizer.categorize(product.title)
                product.copy(
                    customGroup = manual,
                    groupName = manual ?: classification.groupName,
                    subGroupName = classification.subGroupName
                )
            }
        }

    /** Сброс меток «цена снизилась» после просмотра пользователем. */
    fun clearPriceDropFlags(context: Context): List<Product> =
        updateAll(context) { product ->
            if (product.priceDropFlag) product.copy(priceDropFlag = false) else product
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
    append(
        "ID;Название;Группа;Подгруппа;URL;Цена;Старая цена;Скидка %;" +
            "Снижение цены;Избранное;В архиве;Группа (ручная);Обновлено\n"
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
        append(csvEscape(product.lastUpdated)).append('\n')
    }
}
