package com.genimport.parser.site.genimport

import android.content.Context
import com.genimport.parser.core.CatalogService
import com.genimport.parser.core.SiteSourceAdapter
import com.genimport.parser.core.log.EventLog
import com.genimport.parser.core.log.LogKind
import com.genimport.parser.core.model.CatalogConfig
import com.genimport.parser.core.model.CatalogStorage
import com.genimport.parser.core.model.CategoryLink
import com.genimport.parser.core.model.ParseProgress
import com.genimport.parser.core.model.Product
import com.genimport.parser.core.model.formatPrice
import com.genimport.parser.core.model.productIdFromUrl
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Connection
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements

/**
 * Движок парсера каталога b.genimport.org (OpenCart 3 + тема UniShop2).
 *
 * Схема работы:
 * 1) главная страница -> уникальные ссылки на категории из меню каталога;
 * 2) каждая категория -> страницы ?limit=100&page=N, пока есть карточки товаров
 *    и пока не начались повторы URL товаров;
 * 3) слияние с локальной базой по ключу url: сравнение цен, выставление
 *    priceDropFlag, наличие (inStock), автокаталогизация и алиасы из
 *    встроенного справочника, учёт новинок (firstSeenAt/isNew), сохранение
 *    пользовательских полей и атомарная запись catalog_db.json.
 *
 * Результат всегда отсортирован по убыванию discountPercent.
 */
object ParserEngine : SiteSourceAdapter {

    override val siteName: String = "GenImport"
    override val baseUrl: String = CatalogConfig.BASE_URL


    private const val CATEGORY_ANCHOR_SELECTOR =
        "#menu a[href], nav a[href], .menu a[href], .navbar a[href], " +
            "#column-left a[href], .sidebar a[href], .list-group a[href], " +
            ".category-list a[href], .catalog-menu a[href], a[href*='route=product/category']"

    private val EXCLUDED_CATEGORY_PARTS = listOf(
        "javascript:", "mailto:", "tel:",
        "route=information", "route=checkout", "route=account", "route=affiliate",
        "route=product/product", "route=product/search", "route=product/compare",
        "route=product/manufacturer", "route=product/special", "route=common/",
        "/how_to_buy", "/how-to-buy", "/delivery", "/dostavka", "/shipping",
        "/pay-metod", "/payment", "/oplata", "/terms", "/oferta", "/privacy",
        "/contacts", "/contact", "/kontakt", "/certificates", "/sertifikat",
        "/information", "/article", "/news", "/blog", "/stati",
        "/affiliate", "/partner", "/voucher", "/testimonials", "/reviews", "/otzyvy",
        "/nmr", "/cart", "/checkout", "/wishlist", "/compare", "/login",
        "/register", "/account", "/lk", "/search", "/sitemap", "/faq",
        "/promotions", "/akcii", "/garantiya", "/warranty", "/about", "/o-nas",
        ".html", ".htm", ".jpg", ".jpeg", ".png", ".webp", ".pdf", ".css", ".js"
    )

    private val CARD_SELECTORS = listOf(
        ".product-thumb.uni-item",
        ".product-thumb",
        ".product-layout",
        ".product-item",
        ".product-card",
        ".catalog-item",
        "[itemtype='http://schema.org/Product']",
        ".uni-item",
        ".product-grid > div",
        ".product-list > div"
    )

    private val PRODUCT_LINK_SELECTORS = listOf(
        "a.product-thumb__name[href]",
        ".caption h4 a[href]",
        ".name a[href]",
        ".product-name a[href]",
        ".product-thumb__image a[href]",
        ".image a[href]",
        "h4 a[href]",
        "h3 a[href]",
        "h2 a[href]",
        "a[href]"
    )

    private const val PRICE_BOX_SELECTOR =
        ".product-thumb__price, .price, .product-price, .price-box, [itemprop=offers]"

    private const val NEW_PRICE_SELECTOR =
        ".price-new, .price-special, .special-price, .price-current, [itemprop=price]"

    private const val OLD_PRICE_SELECTOR =
        ".price-old, .price-regular, .old-price, .price-del, strike, s, del"

    private const val DISCOUNT_HINT_SELECTOR =
        ".discount, .saving, .percent, .sticker__item, .label-danger, .product-discount"

    /**
     * Порог снятия с витрины: доля активной базы, выше которой «пропавшие»
     * позиции считаются ошибкой обхода, а не реальным исчезновением.
     */
    private const val VANISHED_RATIO_PERCENT = 25

    /** В теме UniShop2 блок корзины получает класс disabled у отсутствующих товаров. */
    private const val CART_BLOCK_SELECTOR = ".product-thumb__cart, .cart"

    private const val OUT_OF_STOCK_SELECTOR = ".out-of-stock, .product-thumb__cart.disabled"

    /** Тексты кнопки/подписи, которыми сайт помечает отсутствующий товар. */
    private val OUT_OF_STOCK_TEXTS = listOf("уведомить", "нет в наличии")

    /** Значение title у индикатора количества, означающее «закончился». */
    private const val QTY_EMPTY_TITLE = "закончился"

    /** Подпись атрибута карточки, из которого берётся запасная строка вещества. */
    private const val ACTIVE_SUBSTANCE_LABEL = "действующее вещество"

    private data class PriceData(
        val current: Double,
        val old: Double?,
        val discount: Int
    )

    /** Единый порядок выдачи базы: сначала самые большие скидки. */
    fun sortByDiscount(products: List<Product>): List<Product> =
        products.sortedByDescending { product -> product.discountPercent }

    /**
     * Полный проход каталога. Возвращает актуальное содержимое локальной базы,
     * отсортированное по убыванию discountPercent.
     * onProgress вызывается на Dispatchers.IO и предназначен только для обновления UI-состояния.
     */
    override suspend fun refreshCatalog(
        context: Context,
        onProgress: (ParseProgress) -> Unit
    ): List<Product> = withContext(Dispatchers.IO) {
        // Читаем базу до сетевых запросов: она нужна для миграции и сравнения цен.
        val existing = CatalogStorage.load(context)
        val fallback = sortByDiscount(existing)
        val isInitialSeed = existing.isEmpty()
        val previousByUrl = existing.associateBy { it.url }

        // С этого момента консоль показывает живую строку прогресса.
        // finally гарантированно её сбрасывает, чем бы дело ни кончилось.
        try {

            onProgress(ParseProgress(message = "Загрузка главной страницы…"))
            EventLog.liveStatus = "Загрузка главной страницы…"

            val home: Document? = fetchDocument(CatalogConfig.BASE_URL, "Главная страница")
            if (home == null) {
                onProgress(
                    ParseProgress(
                        productsFound = fallback.size,
                        message = "Не удалось загрузить главную страницу"
                    )
                )
                EventLog.log(LogKind.INFO, "[ПАРСЕР]", "Главная страница недоступна", "база не изменена")
                return@withContext fallback
            }

            val categories = collectCategories(home)
            if (categories.isEmpty()) {
                onProgress(
                    ParseProgress(
                        productsFound = fallback.size,
                        message = "Категории каталога не найдены"
                    )
                )
                EventLog.log(LogKind.INFO, "[ПАРСЕР]", "Категории не найдены", "база не изменена")
                return@withContext fallback
            }

            val collected = mutableListOf<Product>()
            /*
             * ДВА разных множества — и это принципиально.
             *
             * В v2.4 здесь было одно `globalSeen`, и URL карточки попадал в
             * него ещё до разбора. Следующая проверка `globalSeen.add(url)`
             * для того же товара возвращала false ВСЕГДА, поэтому `collected`
             * оставался пустым и обновление заканчивалось строкой
             * «Товары не найдены, база не изменена». Каталог не собирался
             * вообще.
             *
             * Теперь множества разделены по смыслу:
             *  - [onShowcase] — «этот URL виден на витрине». Заполняется по
             *    карточке ДО разбора, поэтому битая карточка тоже считается
             *    присутствующей и не попадает в «снятые с продажи»;
             *  - [collectedUrls] — «этот товар уже добавлен в collected».
             *    Нужно только для защиты от дублей между категориями.
             */
            val onShowcase = HashSet<String>()
            val collectedUrls = HashSet<String>()

            /*
             * Счётчики неполноты обхода.
             *
             * `networkErrors` — категории/страницы, которые не удалось
             * получить по сети (обрыв, таймаут, 4xx/5xx). `failedCategories`
             * — сколько категорий в итоге осталось не досмотрено.
             *
             * Эти два числа решают, можно ли считать недостижимые товары
             * «снятыми с витрины». Если сеть моргнула и категория не
             * открылась, её товары никуда не делись — просто мы их не
             * видели. Пометить их отсутствующими значило бы устроить
             * массовую ложную распродажу при одном таймауте.
             */
            var networkErrors = 0
            var failedCategories = 0

            categories.forEachIndexed { index, category ->
                val categorySeen = HashSet<String>()
                val categoryProducts = mutableListOf<Product>()
                var page = 1

                while (page <= CatalogConfig.MAX_PAGES_PER_CATEGORY) {
                    val pageUrl = buildPageUrl(category.url, page)
                    EventLog.liveStatus = "Обновляю [${index + 1}/${categories.size}]: " +
                        "${category.title} · стр. $page (${collected.size})"
                    onProgress(
                        ParseProgress(
                            categoryIndex = index + 1,
                            categoryCount = categories.size,
                            categoryTitle = category.title,
                            productsFound = collected.size,
                            message = "Категория ${index + 1}/${categories.size}: ${category.title} · стр. $page"
                        )
                    )

                    delay(CatalogConfig.REQUEST_DELAY_MS)

                    val document: Document? = fetchDocument(
                        pageUrl,
                        "Категория ${category.title} · стр. $page"
                    )
                    if (document == null) {
                        /*
                         * Страница не получена по сети. Это НЕ конец категории:
                         * пагинация могла кончиться раньше, но мог и сервер
                         * ответить 500 на середине. Помечаем обход неполным и
                         * выходим из цикла страниц этой категории.
                         */
                        networkErrors += 1
                        if (page == 1) failedCategories += 1
                        break
                    }

                    val cards = findCards(document)
                    if (cards.isEmpty()) break

                    var addedOnPage = 0
                    for (card in cards) {
                        /*
                         * URL карточки фиксируется ДО разбора.
                         *
                         * `parseCard` возвращает null на битой карточке: нет
                         * ссылки, пустое название, цена 0. Но сама карточка
                         * на сайте ЕСТЬ — значит её товар не «снят с витрины»,
                         * просто конкретная запись не разобралась. Если бы мы
                         * опирались только на успешно разобранные товары, то
                         * на следующем шаге такие позиции попали бы в список
                         * «исчезнувших» и получили ложный inStock = false.
                         */
                        val cardUrl = cardUrlOf(card, pageUrl)
                        if (cardUrl != null) onShowcase.add(cardUrl)

                        val product = parseCard(card, pageUrl) ?: continue
                        if (categorySeen.add(product.url)) {
                            addedOnPage++
                            categoryProducts.add(product)
                            if (collectedUrls.add(product.url)) {
                                collected.add(product)
                            }
                        }
                    }

                    // Отмечаем страницу как пройденную, чтобы живая строка
                    // не замирала на последней странице категории.
                    EventLog.liveStatus = "Обновляю [${index + 1}/${categories.size}]: " +
                        "${category.title} · стр. $page (${collected.size})"

                    // Пагинация упёрлась в повтор уже собранных карточек.
                    if (addedOnPage == 0) break
                    page++
                }

                // Отчёт по категории сразу после её обхода — до перехода к следующей.
                reportCategoryChanges(category.title, categoryProducts, previousByUrl, isInitialSeed)
            }

            if (collected.isEmpty()) {
                onProgress(
                    ParseProgress(
                        categoryIndex = categories.size,
                        categoryCount = categories.size,
                        productsFound = fallback.size,
                        message = "Товары не найдены, база не изменена"
                    )
                )
                EventLog.log(LogKind.INFO, "[ПАРСЕР]", "Товары не найдены", "база не изменена")
                return@withContext fallback
            }

            val priceDropUrls = computePriceDropUrls(existing, collected)
            val prepared = preserveUserState(existing, collected)
            /*
             * mergeAndSave, а не merge + save по отдельности.
             *
             * Обход каталога идёт десятки секунд, и всё это время `existing`
             * — устаревший снимок: пользователь успевает отметить избранное,
             * отправить товар в архив или задать ручную группу. Прежняя
             * пара `CatalogStorage.save(context, merge(existing, ...))`
             * затирала такие правки: merge считал их по старому снимку.
             *
             * Теперь слияние и запись идут одной транзакцией под мьютексом,
             * а актуальное состояние читается внутри неё, а не за минуту
             * до сети.
             */
            var merged = CatalogStorage.mergeAndSave(context, prepared, priceDropUrls)

            /*
             * Товары, которых больше нет ни в одной категории сайта.
             *
             * Считаем «пропавшими» те записи базы, чей URL не встретился ни
             * разу за весь обход. Раньше они оставались в базе с прежним
             * `inStock = true` навсегда: товар убрали с витрины, а приложение
             * продолжало показывать его как доступный к заказу.
             *
             * Условие безопасности — обход должен быть полным:
             *  - ни одной сетевой ошибки (`networkErrors == 0`);
             *  - ни одна категория не осталась недосмотренной.
             * При обрыве сети или ответе 500 часть каталога просто не видна,
             * и «снятие с витрины» превратилось бы в массовую ложную
             * распродажу по одному таймауту.
             *
             * Пользовательские метки (избранное, архив, ручная группа)
             * не трогаются — меняется только признак наличия.
             */
            val cleanPass = networkErrors == 0 && failedCategories == 0
            val activeBase = merged.count { product -> product.inStock }
            val missingCandidates = if (cleanPass) {
                merged.asSequence()
                    .filter { product -> product.inStock && product.url !in onShowcase }
                    .map { product -> product.url }
                    .toList()
            } else {
                emptyList()
            }

            /*
             * Предохранитель «слишком много пропало».
             *
             * Даже при чистом обходе массовое исчезновение — почти всегда
             * признак того, что сайт сменил вёрстку, отдал капчу или
             * редиректнул категорию на страницу-заглушку: карточки есть,
             * но наш селектор их больше не видит. Снимать с витрины
             * четверть каталога по такой причине нельзя.
             *
             * Порог — 25 % активной базы. Выше — наличие не трогаем и
             * пишем громкое предупреждение в консоль.
             */
            val vanishedUrls = if (
                missingCandidates.isNotEmpty() &&
                missingCandidates.size * 100 < activeBase * VANISHED_RATIO_PERCENT
            ) {
                missingCandidates
            } else {
                emptyList()
            }

            val vanishedTooMany = missingCandidates.isNotEmpty() && vanishedUrls.isEmpty()
            if (vanishedTooMany) {
                val share = if (activeBase > 0) {
                    (missingCandidates.size * 100) / activeBase
                } else {
                    100
                }
                EventLog.log(
                    LogKind.INFO,
                    "[ПАРСЕР]",
                    "Пропало слишком много",
                    "не найдено ${missingCandidates.size} из $activeBase (${share}%) — " +
                        "порог $VANISHED_RATIO_PERCENT%, наличие не изменено"
                )
            }

            if (vanishedUrls.isNotEmpty()) {
                val vanished = vanishedUrls.toSet()
                merged = CatalogStorage.updateAll(context) { product ->
                    if (product.url in vanished) product.copy(inStock = false) else product
                }
                merged.filter { product -> product.url in vanished }.forEach { product ->
                    EventLog.log(
                        LogKind.INFO,
                        "[НАЛИЧИЕ]",
                        product.subGroupName,
                        "${product.title} снят с витрины"
                    )
                }
            } else if (networkErrors > 0 || failedCategories > 0) {
                /*
                 * Обход неполный, но пропавших товаров мы всё равно не
                 * размечаем: в консоль уходит явное предупреждение, чтобы
                 * пользователь понимал, почему каталог мог «поредеть» не
                 * полностью и почему старые позиции остались в базе.
                 */
                EventLog.log(
                    LogKind.INFO,
                    "[ПАРСЕР]",
                    "Обход неполный",
                    "сеть: ошибок $networkErrors, категорий не досмотрено $failedCategories — " +
                        "товары не снимались с витрины"
                )
            }

            val result = sortByDiscount(merged)

            val newCount = result.count { product -> product.isNew }
            val outOfStock = result.count { product -> !product.inStock }
            onProgress(
                ParseProgress(
                    categoryIndex = categories.size,
                    categoryCount = categories.size,
                    productsFound = result.size,
                    priceDrops = priceDropUrls.size,
                    message = "Готово: товаров ${result.size}, снижений цены ${priceDropUrls.size}, " +
                        "новинок $newCount, нет в наличии $outOfStock"
                )
            )

            if (isInitialSeed) {
                // Первый прогон на пустой базе — одна строка вместо сотни «новинок».
                EventLog.log(
                    LogKind.INFO,
                    "[БАЗА]",
                    "Каталог наполнен",
                    "всего ${result.size}, нет в наличии $outOfStock"
                )
            } else {
                EventLog.log(
                    LogKind.INFO,
                    "[ПАРСЕР]",
                    "Готово",
                    "всего ${result.size}, снижений цены ${priceDropUrls.size}, новинок $newCount"
                )
            }
            result
        } finally {
            // Живая строка живёт только на время прогона.
            EventLog.liveStatus = null
        }
    }

    /**
     * Отчёт по одной категории сразу после её обхода. Пишет в консоль
     * только то, что реально изменилось в этой категории: новые товары,
     * новые скидки и позиции, которые закончились.
     * На первом прогоне по пустой базе новинки не пишутся — иначе консоль
     * забивается сотней строк; вместо этого будет одна сводка в конце.
     */
    private fun reportCategoryChanges(
        categoryTitle: String,
        found: List<Product>,
        previousByUrl: Map<String, Product>,
        isInitialSeed: Boolean
    ) {
        if (found.isEmpty()) return

        val newItems = if (isInitialSeed) {
            emptyList()
        } else {
            found.filter { product -> product.url !in previousByUrl }
        }
        val freshDiscounts = found.filter { product ->
            val previous = previousByUrl[product.url] ?: return@filter false
            product.discountPercent > previous.discountPercent
        }
        val goneOutOfStock = found.filter { product ->
            val previous = previousByUrl[product.url] ?: return@filter false
            previous.inStock && !product.inStock
        }

        if (newItems.isEmpty() && freshDiscounts.isEmpty() && goneOutOfStock.isEmpty()) return

        EventLog.log(LogKind.INFO, "[КАТЕГ]", categoryTitle, "изменения: ${found.size} поз.")

        newItems.forEach { product ->
            EventLog.log(LogKind.NEW_ITEM, "[НОВИНКА]", product.subGroupName, product.title)
        }
        freshDiscounts.forEach { product ->
            EventLog.log(
                LogKind.PRICE_DROP,
                "[СКИДКА]",
                product.subGroupName,
                "-${product.discountPercent}% (${formatPrice(product.currentPrice)})"
            )
        }
        goneOutOfStock.forEach { product ->
            EventLog.log(LogKind.INFO, "[НАЛИЧИЕ]", product.subGroupName, "закончился")
        }
    }

    /**
     * Сравнивает новую цену с сохранённой. Флаг выставляется, если цена стала
     * ниже прежней, впервые появилась скидка (discountPercent либо oldPrice)
     * либо скидка выросла. Для новых товаров флаг не выставляется.
     */
    private fun computePriceDropUrls(existing: List<Product>, incoming: List<Product>): Set<String> {
        val previousByUrl = existing.associateBy { it.url }
        val result = HashSet<String>()
        for (fresh in incoming) {
            val previous = previousByUrl[fresh.url] ?: continue
            val priceBecameLower = fresh.currentPrice < previous.currentPrice
            val discountAppeared = fresh.discountPercent > 0 && previous.discountPercent == 0
            val oldPriceAppeared = fresh.oldPrice != null &&
                previous.oldPrice == null &&
                fresh.oldPrice > fresh.currentPrice
            val discountGrew = fresh.discountPercent > previous.discountPercent
            if (priceBecameLower || discountAppeared || oldPriceAppeared || discountGrew) {
                result.add(fresh.url)
            }
        }
        return result
    }

    /**
     * Прогоняет свежие карточки через классификатор магазина и переносит на них
     * пользовательские поля из базы. Ручной customGroup имеет приоритет над
     * автоматической группой; isFavorite и isArchived не изменяются.
     * firstSeenAt и isNew окончательно решает CatalogStorage.merge.
     */
    private fun preserveUserState(existing: List<Product>, incoming: List<Product>): List<Product> {
        val previousByUrl = existing.associateBy { it.url }
        return incoming.map { fresh ->
            val previous = previousByUrl[fresh.url]
                ?: return@map CatalogService.classifier.applyTo(fresh)
            val withManualGroup = fresh.copy(customGroup = previous.customGroup)
            CatalogService.classifier.applyTo(withManualGroup).copy(
                isFavorite = previous.isFavorite,
                isArchived = previous.isArchived,
                customGroup = previous.customGroup,
                aliasesAndSummary = CatalogService.classifier.applyTo(withManualGroup)
                    .aliasesAndSummary
                    .ifBlank { previous.aliasesAndSummary }
            )
        }
    }

    /**
     * Загружает страницу и проверяет HTTP-статус.
     *
     * `ignoreHttpErrors(true)` в [newConnection] нужен, чтобы ошибка 4xx/5xx
     * не бросала исключение и страницу можно было разобрать как есть — но
     * молча писать «категория пуста» по ответу 500 нельзя: пользователь
     * должен видеть, что дело в сервере. Поэтому код ответа проверяется
     * явно, и всё вне 200..299 уходит предупреждением в консоль событий.
     *
     * Возвращает `null`, только если подключились с ошибкой: разбирать
     * страницу ошибки бессмысленно, а обход категории на этом прерывается.
     */
    private fun fetchDocument(url: String, label: String = ""): Document? {
        val where = label.ifBlank { url.substringAfterLast('/').ifBlank { url.take(64) } }
        val response: Connection.Response = try {
            newConnection(url).execute()
        } catch (e: Exception) {
            /*
             * Исключение на уровне соединения раньше возвращало null молча:
             * в консоли не оставалось ни следа, и «категория пуста» выглядела
             * как пустая категория, а не как обрыв сети. Теперь это явная
             * строка [ОШИБКА], и обход помечается неполным на месте вызова.
             */
            EventLog.log(
                LogKind.INFO,
                "[ОШИБКА]",
                "$where: сеть недоступна",
                e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            )
            return null
        }
        val status = response.statusCode()
        if (status != 200) {
            /*
             * Тело ответа не разбираем: на 404/500 там страница ошибки,
             * а не каталог, и «пустая категория» в логе была бы ложью.
             * Код возвращается в консоль с названием категории — иначе
             * непонятно, какой именно раздел не отдался.
             */
            EventLog.log(
                LogKind.INFO,
                "[ОШИБКА]",
                "$where: код $status",
                url
            )
            return null
        }
        return try {
            response.parse()
        } catch (e: Exception) {
            EventLog.log(
                LogKind.INFO,
                "[ОШИБКА]",
                "$where: разбор HTML",
                e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            )
            null
        }
    }

    /** Подключение с реалистичным User-Agent, таймаутом 15 с и ignoreHttpErrors(true). */
    private fun newConnection(url: String): Connection = Jsoup.connect(url)
        .userAgent(CatalogConfig.USER_AGENT)
        .timeout(CatalogConfig.TIMEOUT_MS)
        .ignoreHttpErrors(true)
        .ignoreContentType(true)
        /*
         * Jsoup по умолчанию обрезает тело ответа на 1 МБ (maxBodySize).
         * Категории с `limit=100` и разметкой UniShop2 легко переваливают
         * за 2 МБ, и страница приходила бы укороченной: часть карточек
         * терялась бы молча, а «найдено меньше товаров» выглядело бы как
         * «товары сняли с продажи». 0 = без ограничения.
         */
        .maxBodySize(0)
        .followRedirects(true)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
        .header("Referer", CatalogConfig.BASE_URL)

    /**
     * Уникальные ссылки на категории с главной страницы.
     * Отсекаются информационные разделы, доставка, оплата, контакты,
     * корзина, личный кабинет, якоря и ссылки на сами товары.
     */
    private fun collectCategories(home: Document): List<CategoryLink> {
        val baseHost = hostOf(CatalogConfig.BASE_URL)
        val homeUrl = CatalogConfig.BASE_URL.lowercase(Locale.ROOT).trimEnd('/')
        val candidates = LinkedHashSet<Element>()
        candidates.addAll(home.select(CATEGORY_ANCHOR_SELECTOR))
        if (candidates.isEmpty()) {
            candidates.addAll(home.select("a[href]"))
        }

        val result = LinkedHashMap<String, CategoryLink>()
        for (anchor in candidates) {
            val raw = anchor.attr("href").trim()
            if (raw.isEmpty() || raw.startsWith("#")) continue

            val absolute = normalizeUrl(resolveUrl(CatalogConfig.BASE_URL, raw))
            val lower = absolute.lowercase(Locale.ROOT)
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) continue

            val host = hostOf(absolute)
            if (host.isEmpty() || (host != baseHost && !host.endsWith(".$baseHost"))) continue
            if (lower.trimEnd('/') == homeUrl) continue
            if (EXCLUDED_CATEGORY_PARTS.any { lower.contains(it) }) continue
            if (result.containsKey(absolute)) continue

            val title = anchor.text().trim()
                .ifBlank { anchor.attr("title").trim() }
                .ifBlank { absolute.trimEnd('/').substringAfterLast('/') }

            result[absolute] = CategoryLink(title = title, url = absolute)
        }
        return result.values.toList()
    }

    /** Карточки товаров: сначала специфичные селекторы UniShop2, затем универсальные. */
    private fun findCards(document: Document): Elements {
        for (selector in CARD_SELECTORS) {
            val found = document.select(selector)
            if (found.isNotEmpty()) return found
        }
        return Elements()
    }

    /**
     * Разбор одной карточки товара с немедленной автокаталогизацией.
     * null — если это не товар (нет ссылки, названия или цены).
     */
    /**
     * URL карточки товара — без разбора остальных полей.
     *
     * Нужен отдельно от [parseCard], чтобы отметить «этот товар на витрине
     * есть» даже когда карточка не разобралась целиком (нет цены, пустое
     * название). Иначе такие позиции выглядели бы исчезнувшими с сайта и
     * получали ложный признак «нет в наличии».
     *
     * Возвращает null, если ссылки в карточке нет вовсе.
     */
    private fun cardUrlOf(card: Element, pageUrl: String): String? {
        val link = PRODUCT_LINK_SELECTORS.firstNotNullOfOrNull { selector ->
            card.selectFirst(selector)?.takeIf { it.attr("href").isNotBlank() }
        } ?: return null
        val url = normalizeUrl(resolveUrl(pageUrl, link.attr("href").trim()))
        return url.takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true)
        }
    }

    private fun parseCard(card: Element, pageUrl: String): Product? {
        val link = PRODUCT_LINK_SELECTORS.firstNotNullOfOrNull { selector ->
            card.selectFirst(selector)?.takeIf { it.attr("href").isNotBlank() }
        } ?: return null

        val url = normalizeUrl(resolveUrl(pageUrl, link.attr("href").trim()))
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null

        val title = link.text().trim()
            .ifBlank { link.attr("title").trim() }
            .ifBlank { card.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty() }
        if (title.isBlank()) return null

        val priceData = extractPriceData(card)
        if (priceData.current <= 0.0) return null

        val categorized = CatalogService.classifier.applyTo(
            Product(
                id = productIdFromUrl(url),
                title = title,
                url = url,
                currentPrice = priceData.current,
                oldPrice = priceData.old?.takeIf { it > priceData.current },
                discountPercent = priceData.discount,
                isFavorite = false,
                isArchived = false,
                customGroup = null,
                lastUpdated = System.currentTimeMillis(),
                inStock = detectInStock(card)
            )
        )

        if (categorized.aliasesAndSummary.isBlank()) {
            val substance = extractActiveSubstance(card)
            if (substance.isNotBlank()) {
                return categorized.copy(aliasesAndSummary = substance)
            }
        }
        return categorized
    }

    /**
     * Наличие товара на складе по разметке карточки UniShop2.
     *
     * Наличие обозначается блоком `.product-thumb__cart.disabled` и кнопкой
     * «Уведомить о наличии» — они идут строго парой. Дополнительно проверяются
     * класс `.out-of-stock`, `data-quantity="0"` и индикатор количества с
     * title «Закончился» или классом percent-0.
     *
     * Внимание: ссылка `.uni-href` в этой теме — счётчик отзывов (data-href на
     * #tab-review), а не признак отсутствия, поэтому на наличие не влияет.
     * Промежуточные значения индикатора («Почти закончился», «Мало») означают,
     * что товар ещё в наличии.
     */
    private fun detectInStock(card: Element): Boolean {
        val cart = card.selectFirst(CART_BLOCK_SELECTOR)
        if (cart != null && cart.hasClass("disabled")) return false
        if (card.selectFirst(OUT_OF_STOCK_SELECTOR) != null) return false

        if (card.attr("data-quantity").trim() == "0") return false
        val qtyZero = card.select("[data-quantity]").any { element ->
            element.attr("data-quantity").trim() == "0"
        }
        if (qtyZero) return false

        val buttonsText = card.select("button, .btn").joinToString(separator = " ") { it.text() }
            .lowercase(Locale.ROOT)
        if (OUT_OF_STOCK_TEXTS.any { text -> buttonsText.contains(text) }) return false
        val cardText = card.text().lowercase(Locale.ROOT)
        if (cardText.contains("нет в наличии")) return false

        val qtyBar = card.selectFirst(".qty-indicator__bar")
        if (qtyBar != null && qtyBar.attr("title").trim().lowercase(Locale.ROOT) == QTY_EMPTY_TITLE) {
            return false
        }
        val qtyPercent = card.selectFirst(".qty-indicator__percent")
        if (qtyPercent != null && qtyPercent.hasClass("percent-0")) return false

        return true
    }

    /**
     * Запасная строка описания: значение первого атрибута карточки
     * («Действующее вещество: BPC-157 Acetate 10 мг»). Берётся только для
     * товаров, которых нет во встроенном справочнике; лишних запросов не делает.
     */
    private fun extractActiveSubstance(card: Element): String {
        val valueSpan = card.selectFirst(".product-thumb__attribute-value")
        val direct = valueSpan?.text()?.trim().orEmpty()
        if (direct.isNotBlank()) return direct.take(90)

        val attributeText = card.selectFirst(".product-thumb__attribute, .attribute")
            ?.text()
            .orEmpty()
        val lower = attributeText.lowercase(Locale.ROOT)
        val labelIndex = lower.indexOf(ACTIVE_SUBSTANCE_LABEL)
        if (labelIndex < 0) return ""

        val tail = attributeText.substring(labelIndex + ACTIVE_SUBSTANCE_LABEL.length)
            .trim()
            .removePrefix(":")
            .trim()
        val cut = tail
            .substringBefore("Цена за")
            .substringBefore("Упаковка")
            .substringBefore("Цена")
            .trim()
        return cut.take(90)
    }

    /**
     * Цены: приоритет у .price-new / .price-old, затем у атрибутов
     * data-price / data-special / data-discount контейнера UniShop2,
     * затем у текста всего ценового блока.
     */
    private fun extractPriceData(card: Element): PriceData {
        val box = card.selectFirst(PRICE_BOX_SELECTOR)
        val oldElement = card.selectFirst(OLD_PRICE_SELECTOR)
        val newElement = card.selectFirst(NEW_PRICE_SELECTOR)

        val dataPrice = box?.attr("data-price")?.trim()?.toDoubleOrNull()
        val dataSpecial = box?.attr("data-special")?.trim()?.toDoubleOrNull()
        val parsedNew = newElement?.text()?.let { parsePrice(it) }
        val parsedOld = oldElement?.text()?.let { parsePrice(it) }

        val boxText = box?.text().orEmpty()
        val oldText = oldElement?.text().orEmpty()
        val boxTextWithoutOld = if (oldText.isBlank()) boxText else boxText.replace(oldText, "")

        val current = when {
            parsedNew != null && parsedNew > 0.0 -> parsedNew
            dataSpecial != null && dataSpecial > 0.0 -> dataSpecial
            dataPrice != null && dataPrice > 0.0 -> dataPrice
            else -> parsePrice(boxTextWithoutOld) ?: 0.0
        }

        val old = when {
            parsedOld != null && parsedOld > 0.0 -> parsedOld
            dataSpecial != null && dataSpecial > 0.0 &&
                dataPrice != null && dataPrice > dataSpecial -> dataPrice
            else -> null
        }

        return PriceData(
            current = current,
            old = old,
            discount = extractDiscount(card, box, current, old)
        )
    }

    /** Процент скидки: из старой/новой цены, иначе из разметки или data-discount. */
    private fun extractDiscount(card: Element, box: Element?, current: Double, old: Double?): Int {
        if (old != null && old > current && old > 0.0) {
            return (((old - current) / old) * 100.0).roundToInt().coerceIn(0, 100)
        }
        val hints = listOfNotNull(
            box?.attr("data-discount"),
            card.selectFirst(DISCOUNT_HINT_SELECTOR)?.text()
        )
        for (hint in hints) {
            val value = Regex("""(\d{1,3})\s*%""").find(hint)
                ?.groupValues?.get(1)?.toIntOrNull()
            if (value != null) return value.coerceIn(0, 100)
        }
        return 0
    }

    /** "1 730,00 ₽", "6170.00 ₽", "$1,234.56" -> Double. */
    private fun parsePrice(raw: String): Double? {
        val cleaned = raw
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
            .replace(Regex("""[^\d.,-]"""), "")
        if (cleaned.isBlank()) return null

        val lastComma = cleaned.lastIndexOf(',')
        val lastDot = cleaned.lastIndexOf('.')
        val normalized = when {
            lastComma > lastDot -> cleaned.replace(".", "").replace(',', '.')
            lastDot > lastComma && cleaned.count { it == '.' } > 1 -> cleaned.replace(".", "")
            else -> cleaned
        }

        normalized.toDoubleOrNull()?.let { return it }
        return Regex("""\d+(?:[.,]\d{1,2})?""").find(cleaned)
            ?.value
            ?.replace(',', '.')
            ?.toDoubleOrNull()
    }

    /** ?limit=100&page=1 или &limit=100&page=1 в зависимости от наличия query. */
    private fun buildPageUrl(categoryUrl: String, page: Int): String {
        val clean = stripPagingParams(normalizeUrl(categoryUrl))
        val separator = if (clean.contains('?')) "&" else "?"
        return "$clean${separator}limit=${CatalogConfig.PAGE_SIZE}&page=$page"
    }

    private fun stripPagingParams(url: String): String {
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return url
        val path = url.substring(0, queryStart)
        val kept = url.substring(queryStart + 1)
            .split('&')
            .filter { part ->
                val key = part.substringBefore('=').lowercase(Locale.ROOT)
                part.isNotBlank() && key != "limit" && key != "page"
            }
        return if (kept.isEmpty()) path else "$path?${kept.joinToString("&")}"
    }

    private fun resolveUrl(base: String, href: String): String {
        if (href.startsWith("http://", true) || href.startsWith("https://", true)) return href
        return try {
            URL(URL(base), href).toExternalForm()
        } catch (e: Exception) {
            if (href.startsWith("/")) CatalogConfig.BASE_URL.trimEnd('/') + href else href
        }
    }

    private fun normalizeUrl(raw: String): String = raw.trim().substringBefore('#')

    private fun hostOf(url: String): String = try {
        URL(url).host.lowercase(Locale.ROOT)
    } catch (e: Exception) {
        ""
    }
}
