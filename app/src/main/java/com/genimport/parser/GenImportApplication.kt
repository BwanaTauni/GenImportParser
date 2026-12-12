package com.genimport.parser

import android.app.Application
import com.genimport.parser.core.CatalogService
import com.genimport.parser.site.genimport.AutoCategorizer
import com.genimport.parser.site.genimport.ParserEngine

/**
 * Точка подключения магазина к ядру.
 *
 * Единственное место в приложении, где ядро узнаёт, каким магазином оно
 * наполняется. Чтобы клонировать проект под новый сайт, достаточно
 * заменить два файла в site/ и поправить android:name здесь.
 */
class GenImportApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        CatalogService.install(
            classifier = AutoCategorizer,
            source = ParserEngine
        )
    }
}
