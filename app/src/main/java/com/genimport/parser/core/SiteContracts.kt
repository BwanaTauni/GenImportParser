package com.genimport.parser.core

import android.content.Context
import com.genimport.parser.core.model.ParseProgress
import com.genimport.parser.core.model.Product

/**
 * Контракты между ядром и слоем магазина.
 *
 * Ядро зависит только от этих двух интерфейсов, поэтому папку site/ можно
 * заменить целиком, не открывая ни одного файла в core/ или ui/.
 */

/**
 * Единый контракт источника данных. Реализация живёт в site/<магазин>/ и
 * знает, как читать HTML конкретного сайта; для UI и ядра это просто
 * «магазин со своим именем, адресом и парсером».
 */
interface SiteSourceAdapter {

    /** Человеческое имя магазина: используется в текстах и логах. */
    val siteName: String

    /** Корневой адрес каталога; по нему строится главная и страницы товаров. */
    val baseUrl: String

    /**
     * Полный прогон каталога: загрузка всех категорий, разбор карточек,
     * слияние с локальной базой и запись на диск.
     *
     * Реализация выполняется на `Dispatchers.IO` и возвращает уже
     * отсортированный по убыванию скидки список. [onProgress] вызывается
     * по ходу разбора для строки прогресса в интерфейсе.
     *
     * Именно этот метод зовёт экран по кнопке «Обновить» — через него
     * ядро и UI не знают ничего о разметке конкретного сайта.
     */
    suspend fun refreshCatalog(
        context: Context,
        onProgress: (ParseProgress) -> Unit = {}
    ): List<Product>
}

/**
 * Правила классификации товаров магазина: верхняя группа, подгруппа
 * (действующее вещество) и строка «алиасы + суть» для UI и CSV.
 *
 * Реализация в `site/<магазин>/<Магазин>Dictionary.kt`; по умолчанию
 * подставляется [DefaultCategorizer], который оставляет товар в «Прочем».
 */
interface CatalogCategorizer {

    /** Название группы для товаров, которые правила не узнали. */
    val otherGroup: String

    /** Полный стабильный порядок встроенных групп (для шкалы и меню). */
    val allGroups: List<String>

    /** Разбор названия: группа, подгруппа и строка алиасов. */
    fun categorize(title: String): Classification

    /** Копия товара с проставленными полями классификации. */
    fun applyTo(product: Product): Product
}

/** Результат разбора названия товара. */
data class Classification(
    val groupName: String,
    val subGroupName: String,
    val aliasesAndSummary: String = ""
)

/**
 * Аварийная реализация на случай, если магазин не установил свои правила:
 * все товары попадают в одну группу «Прочее». Используется только для
 * безопасного старта ядра — рабочие сборки всегда подключают настоящий
 * классификатор из site/.
 */
object DefaultCategorizer : CatalogCategorizer {
    override val otherGroup: String = "Прочее"
    override val allGroups: List<String> = listOf(otherGroup)

    override fun categorize(title: String): Classification =
        Classification(groupName = otherGroup, subGroupName = title.trim())

    override fun applyTo(product: Product): Product = product.copy(
        groupName = product.customGroup?.trim()?.takeIf { it.isNotEmpty() } ?: otherGroup,
        subGroupName = categorize(product.title).subGroupName
    )
}
