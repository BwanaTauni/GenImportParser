package com.genimport.parser.core


/**
 * Точка подключения магазина к универсальному ядру.
 *
 * Приложение один раз при старте вызывает [install]: сообщает ядру, через
 * какой классификатор пересчитывать группы товаров, и какую реализацию
 * `SiteSource` использовать для обновления каталога. Дальше ядро и UI
 * работают только с ними и ничего не знают о разметке сайта.
 */

object CatalogService {

    /** Правила классификации товаров конкретного магазина. */
    lateinit var classifier: CatalogCategorizer
        private set

    /** Источник данных каталога конкретного магазина. */
    lateinit var source: SiteSourceAdapter
        private set

    /**
     * Подключение приложения к ядру. Грациозно переподключается при
     * повторном вызове: повторная установка просто заменяет реализацию.
     */
    fun install(newClassifier: CatalogCategorizer, newSource: SiteSourceAdapter) {
        classifier = newClassifier
        source = newSource
    }
}
