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
 * Встроенный локальный справочник веществ (без сетевых API).
 * Каждая запись возвращает верхнюю группу, нормализованную подгруппу
 * (склеивает объёмы и формы выпуска) и строку «алиасы + суть» для UI и CSV.
 * Порядок записей важен: более специфичные правила идут раньше общих.
 */
object SubstanceDictionary {

    data class Entry(
        val groupName: String,
        val subGroupName: String,
        val aliasesAndSummary: String,
        val pattern: Regex
    )

    /** Нормализация названия: нижний регистр, ё -> е, любые тире -> дефис. */
    fun normalize(title: String): String = title
        .lowercase(Locale.ROOT)
        .replace('ё', 'е')
        .replace(Regex("[\\u2010-\\u2015\\u2212]"), "-")
        .replace('\u00A0', ' ')
        .replace('\u202F', ' ')
        .trim()

    private fun entry(
        groupName: String,
        subGroupName: String,
        aliasesAndSummary: String,
        vararg alternatives: String
    ): Entry = Entry(
        groupName = groupName,
        subGroupName = subGroupName,
        aliasesAndSummary = aliasesAndSummary,
        pattern = Regex(alternatives.joinToString("|"), RegexOption.IGNORE_CASE)
    )

    private val ENTRIES: List<Entry> = listOf(

        // ---------- GLP-1 и метаболика ----------
        entry(
            AutoCategorizer.GROUP_GLP1, "Ретатрутид",
            "Ретатрутид (GLP-1/GIP/GCG) · жиросжигание, контроль аппетита",
            "ретатрутид", "retatrutide", "ly3437943", "retogen"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Тирзепатид",
            "Тирзепатид (GIP/GLP-1) · аппетит, вес, чувствительность к инсулину",
            "тирзепатид", "tirzepatide", "mounjaro", "tirzogen"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Семаглутид",
            "Семаглутид (GLP-1) · аппетит, вес, гликемия",
            "семаглутид", "semaglutide", "ozempic", "wegovy", "semogen"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Маздутид",
            "Маздутид (GLP-1/GCG) · жиросжигание, аппетит",
            "маздутид", "mazdutide", "ibi362"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "CagriSema",
            "CagriSema (семаглутид + кагрилинтид) · глубокое снижение веса",
            "cagrisema", "кагрисема"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Кагрилинтид",
            "Кагрилинтид (амилин-аналог) · насыщение, аппетит",
            "кагрилинтид", "cagrilintide", "cagrigen", "\\bcagri\\b"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Сурводутид",
            "Сурводутид (GLP-1/GCG) · вес, печёночный жир",
            "сурводутид", "survodutide"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Тезофензин",
            "Тезофензин · подавление аппетита, расход энергии",
            "тезофензин", "tesofensine", "tesogen"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Лираглутид",
            "Лираглутид (GLP-1) · аппетит, вес, гликемия",
            "лираглутид", "liraglutide", "victoza", "saxenda"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Дулаглутид",
            "Дулаглутид (GLP-1) · пролонгированный контроль гликемии",
            "дулаглутид", "dulaglutide", "trulicity"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Эксенатид",
            "Эксенатид (GLP-1) · гликемия, аппетит",
            "эксенатид", "exenatide", "byetta"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Орфорглипрон",
            "Орфорглипрон · пероральный GLP-1, вес и гликемия",
            "орфорглипрон", "orforglipron", "ly3502970"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Амикретин",
            "Амикретин · амилин + GLP-1, снижение веса",
            "амикретин", "amycretin"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "5-Amino-1MQ (NNMTI)",
            "ННМТИ (NNMTI) · ингибитор NNMT, ускорение метаболизма",
            "5[\\s-]?amino[\\s-]?1mq", "amino[\\s-]?1mq", "nnmti", "ннмти"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "BAM-15",
            "BAM-15 · разобщитель дыхательной цепи, расход энергии",
            "bam[\\s-]?15"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "SLU-PP-332",
            "SLU-PP-332 · агонист ERR, выносливость и метаболизм",
            "slu[\\s-]?pp[\\s-]?332"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "AICAR",
            "AICAR · активатор AMPK, выносливость",
            "\\baicar\\b", "айкар"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "SR-9009 (Stenabolic)",
            "SR-9009 (Stenabolic) · модулятор Rev-Erb, метаболизм",
            "sr[\\s-]?9009", "stenabolic"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "SR-9011",
            "SR-9011 · модулятор Rev-Erb, метаболизм и выносливость",
            "sr[\\s-]?9011"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "GW-501516 (Cardarine)",
            "GW-501516 (Cardarine) · PPAR-дельта, выносливость",
            "gw[\\s-]?501516", "cardarine", "кардарин"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "GW-0742",
            "GW-0742 (Fitorine) · PPAR-дельта, энергия и липолиз",
            "gw[\\s-]?0742", "gw[\\s-]?742", "fitorine", "фиторин"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "Адипотид",
            "Адипотид · мишень на жировую ткань, снижение массы",
            "adipotide", "адипотид"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "AOD-9604",
            "AOD-9604 (HGH фрагмент) · липолиз без роста IGF-1",
            "aod[\\s-]?9604"
        ),
        entry(
            AutoCategorizer.GROUP_GLP1, "HGH Fragment 176-191",
            "HGH Fragment 176-191 · жиросжигающий фрагмент гормона роста",
            "176[\\s-]?191", "hgh[\\s-]?frag"
        ),

        // ---------- Митохондриальные пептиды ----------
        entry(
            AutoCategorizer.GROUP_MITO, "MOTS-c",
            "MOTS-c · митохондриальный пептид, метаболизм и выносливость",
            "mots[\\s-]?c", "мотс[\\s-]?c"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "SS-31 (Elamipretide)",
            "SS-31 (Elamipretide) · защита митохондрий, энергия клеток",
            "ss[\\s-]?31", "elamipretide", "эламипретид"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "Humanin",
            "Гуманин · клеточная защита, метаболизм, нейропротекция",
            "humanin", "гуманин"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "NAD+",
            "NAD+ · клеточная энергия, восстановление, антиэйдж",
            "nad\\+", "над\\+", "(?<![a-z])nad(?![a-z])"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "NMN",
            "NMN · предшественник NAD+, энергия и антиэйдж",
            "\\bnmn\\b", "никотинамид мононуклеотид"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "NR (Nicotinamide Riboside)",
            "NR (Nicotinamide Riboside) · предшественник NAD+, антиэйдж",
            "nicotinamide riboside", "никотинамид рибозид"
        ),
        entry(
            AutoCategorizer.GROUP_MITO, "FOXO4-DRI",
            "FOXO4-DRI · сенолитик, элиминация стареющих клеток",
            "foxo4", "фоксо4"
        ),

        // ---------- Пептиды регенерации и GH ----------
        entry(
            AutoCategorizer.GROUP_REGEN, "GLOW 70 (GHK-Cu + BPC-157 + TB-500)",
            "GLOW 70 · тройной пептидный комплекс для кожи, связок и ЖКТ",
            "glow[\\s-]?70"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "KLOW 80 (GHK-Cu + BPC-157 + TB-500 + KPV)",
            "KLOW 80 · комплекс регенерации с противовоспалительным KPV",
            "klow[\\s-]?80"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "BPC-157 + TB-500",
            "BPC-157 + TB-500 · связки, сухожилия, заживление",
            "bpc[\\s-]?157\\s*(?:\\([^)]{0,20}\\)\\s*)?\\+\\s*tb[\\s-]?500"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "BPC-157 Arginate",
            "БПЦ-157 аргинат · регенерация связок и ЖКТ, стабильная форма",
            "bpc[\\s-]?157[\\s-]?arginate", "bpc[\\s-]?157[\\s-]?аргинат"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "BPC-157",
            "БПЦ-157 · регенерация связок, ЖКТ, сосудов",
            "bpc[\\s-]?157", "бпц[\\s-]?157"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Thymosin Alpha-1",
            "Тимозин альфа-1 · иммунитет, Т-клетки",
            "thymosin[\\s-]?alpha", "тимозин[\\s-]?альфа"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "TB-500",
            "TB-500 (тимозин бета-4) · подвижность, связки, заживление",
            "tb[\\s-]?500", "тимозин[\\s-]?бета", "thymosin[\\s-]?beta"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "GHK-Cu",
            "GHK-Cu (copper tripeptide-1) · кожа, коллаген, волосы",
            "ghk[\\s-]?cu", "гхк[\\s-]?cu", "copper tripeptide"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "AHK-Cu",
            "AHK-Cu · кожа головы, волосы, коллаген",
            "ahk[\\s-]?cu", "агк[\\s-]?cu"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "KPV",
            "KPV · противовоспалительное, ЖКТ и кожа",
            "\\bkpv\\b", "кпв"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "LL-37",
            "LL-37 · антимикробный пептид, иммунитет",
            "ll[\\s-]?37", "лл[\\s-]?37"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "CJC-1295 DAC",
            "CJC-1295 DAC · длинный GRF, фон гормона роста",
            "cjc[\\s-]?1295[\\s-]?dac", "cjc[\\s-]?1295dac"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "CJC-1295",
            "CJC-1295 (GRF 1-29) · стимуляция гормона роста",
            "cjc[\\s-]?1295", "сиджейси[\\s-]?1295"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Ipamorelin",
            "Ипаморелин · мягкая стимуляция гормона роста",
            "ipamorelin", "ipamoreline", "ипаморелин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "GHRP-2",
            "GHRP-2 · секретагог гормона роста, аппетит",
            "ghrp[\\s-]?2"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "GHRP-6",
            "GHRP-6 · секретагог гормона роста, аппетит",
            "ghrp[\\s-]?6"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Hexarelin",
            "Гексарелин · сильный релизер гормона роста",
            "hexarelin", "гексарелин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Tesamorelin",
            "Тезаморелин · гормон роста, висцеральный жир",
            "tesamorelin", "тезаморелин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Sermorelin",
            "Серморелин · GRF, естественная секреция гормона роста",
            "sermorelin", "серморелин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Mod GRF 1-29",
            "Mod GRF 1-29 · модифицированный GRF, гормон роста",
            "mod[\\s-]?grf"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "PEG-MGF",
            "PEG-MGF · пролонгированный механический фактор роста",
            "peg[\\s-]?mgf"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "MGF",
            "MGF (механический фактор роста) · локальный рост мышц",
            "\\bmgf\\b", "механический фактор роста"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "IGF-1 LR3",
            "IGF-1 LR3 · пролонгированный IGF-1, рост и восстановление",
            "igf[\\s-]?1[\\s-]?lr3", "igf1[\\s-]?lr3"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "IGF-1 DES",
            "IGF-1 DES · короткий IGF-1, локальное действие",
            "igf[\\s-]?1[\\s-]?des"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "IGF-1",
            "IGF-1 (соматомедин C) · рост, восстановление тканей",
            "igf[\\s-]?1", "соматомедин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Follistatin-344",
            "Фоллистатин-344 · блокада миостатина, мышечная масса",
            "follistatin", "фоллистатин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Thymalin",
            "Тималин · пептидный биорегулятор иммунитета",
            "thymalin", "тималин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Epithalon",
            "Эпиталон · теломеразная активность, антиэйдж",
            "epithalon", "epitalon", "эпиталон"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Pinealon",
            "Пинеалон · пептид эпифиза, нейропротекция",
            "pinealon", "пинеалон"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Semax",
            "Семакс · нейропротекция, память, BDNF",
            "semax", "семакс"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Selank",
            "Селанк · тревожность, GABA, ясность мышления",
            "selank", "селанк"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "DSIP",
            "DSIP (дельта-сон пептид) · сон, восстановление",
            "\\bdsip\\b", "дсип"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "VIP",
            "VIP (вазоактивный интестинальный пептид) · сосуды, воспаление",
            "\\bvip\\b", "вип\\b"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Kisspeptin-10",
            "Кисспептин-10 · ось ГГТ, ЛГ и тестостерон",
            "kisspeptin", "кисспептин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "PT-141 (Bremelanotide)",
            "PT-141 (Bremelanotide) · либидо, меланокортиновые рецепторы",
            "pt[\\s-]?141", "bremelanotide", "бремланотид"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Melanotan-II",
            "Меланотан-II · загар, либидо, аппетит",
            "melanotan[\\s-]?(?:ii|2)", "меланотан[\\s-]?(?:ii|2)"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Melanotan-I",
            "Меланотан-I · загар, меланокортиновые рецепторы",
            "melanotan[\\s-]?(?:i|1)\\b", "меланотан[\\s-]?(?:i|1)\\b"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "HCG (ХГЧ)",
            "ХГЧ (HCG) · стимуляция ЛГ, тестикулярная функция",
            "\\bhcg\\b", "хгч", "гонадотропин", "gonadotropin"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Cerebrolysin",
            "Церебролизин · нейропептидный комплекс, когниция",
            "cerebrolysin", "церебролизин"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "P-21",
            "P-21 · нейрогенез, BDNF, память",
            "\\bp[\\s-]?21\\b"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "PE 22-28",
            "PE 22-28 · нейрогенный пептид, настроение и когниция",
            "pe[\\s-]?22[\\s-]?28"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "Dihexa",
            "Дигекса · синаптогенез, память и обучение",
            "dihexa", "дигекса"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "PNC-27",
            "PNC-27 · противоопухолевый пептид, p53-механизм",
            "pnc[\\s-]?27"
        ),
        entry(
            AutoCategorizer.GROUP_REGEN, "ARA-290",
            "ARA-290 · тканезащитный пептид, воспаление и нервы",
            "ara[\\s-]?290", "аra[\\s-]?290"
        ),

        // ---------- Ноотропы и нейро ----------
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Фенилпирацетам гидразид",
            "Фенилпирацетам гидразид · фокус, внимание, стимуляция ЦНС",
            "phpir", "phenylpiracetam[\\s-]?hydrazide", "фенилпирацетам[\\s-]?гидразид",
            "фенилпирацетам[\\s-]?гидраз"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Фенилпирацетам",
            "Фенилпирацетам · концентрация, выносливость, ЦНС",
            "фенилпирацетам", "phenylpiracetam", "фенилпирацетам"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Бромантан",
            "Бромантан · мотивация, бодрость, дофамин",
            "бромантан", "bromantane"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Ноопепт",
            "Ноопепт (омберацетам) · память, нейропротекция",
            "ноопепт", "noopept", "омберацетам", "omberacetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "9-Me-BC",
            "9-Me-BC · нейрогенез, дофамин, ясность",
            "9[\\s-]?me[\\s-]?bc"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "NSI-189",
            "NSI-189 · нейрогенез гиппокампа, настроение",
            "nsi[\\s-]?189"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "PRL-8-53",
            "PRL-8-53 · память и удержание информации",
            "prl[\\s-]?8[\\s-]?53"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Метиленовый синий",
            "Метиленовый синий · митохондрии, когниция",
            "methylene[\\s-]?blue",
            "метиленов(?:ый|ого|ому|ым|ом)[\\s-]?син(?:ий|его|ему|им|ем)"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Alpha-GPC",
            "Alpha-GPC · ацетилхолин, фокус и память",
            "alpha[\\s-]?gpc", "альфа[\\s-]?gpc"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Цитиколин",
            "Цитиколин (CDP-холин) · ацетилхолин, мембраны нейронов",
            "цитиколин", "citicoline", "cdp[\\s-]?choline", "церетон"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Сульбутиамин",
            "Сульбутиамин · энергия нейронов, тиамин",
            "сульбутиамин", "sulbutiamine"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Фенибут",
            "Фенибут · GABA-спокойствие, сон, тревожность",
            "фенибут", "phenibut"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Пикамилон",
            "Пикамилон · GABA + никотиновая кислота, кровоток мозга",
            "пикамилон", "picamilon"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Мемантин",
            "Мемантин · NMDA-модуляция, память",
            "мемантин", "memantine"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Пирацетам",
            "Пирацетам · базовый ноотроп, память и кровоток",
            "пирацетам\\b", "piracetam\\b"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Анирацетам",
            "Анирацетам · ясность, настроение, память",
            "анирацетам", "aniracetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Оксирацетам",
            "Оксирацетам · концентрация, вербальная память",
            "оксирацетам", "oxiracetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Прамирацетам",
            "Прамирацетам · мощный фокус, ацетилхолин",
            "прамирацетам", "pramiracetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Колурацетам",
            "Колурацетам · AMPA-потенциация, зрение и память",
            "колурацетам", "coluracetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Фасорацетам",
            "Фасорацетам · AMPA-потенциация, тревожность и фокус",
            "фасорацетам", "fasoracetam"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Мельдоний",
            "Мельдоний (милдронат) · выносливость, энергия клеток",
            "мельдоний", "meldonium", "милдронат"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Эмоксипин",
            "Эмоксипин · антиоксидант, зрение и мозг",
            "эмоксипин", "emoxypine", "мексидол"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Уридин",
            "Уридин (UMP) · синаптогенез, память",
            "uridine", "уридин", "\\bump\\b"
        ),
        entry(
            AutoCategorizer.GROUP_NOOTROPES, "Хуперазин A",
            "Хуперазин A · ацетилхолин, память",
            "хуперазин", "huperzine"
        ),

        // ---------- SARMs и ПКТ ----------
        entry(
            AutoCategorizer.GROUP_SARMS, "LGD-4033 (Ligandrol)",
            "LGD-4033 (Ligandrol) · мышечная масса, сухая сила",
            "lgd[\\s-]?4033", "лигандрол", "ligandrol"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "LGD-3303",
            "LGD-3303 (LGD-3033) · мышечная масса, плотность",
            "lgd[\\s-]?3303", "lgd[\\s-]?3033"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "RAD-140 (Testolone)",
            "RAD-140 (Testolone) · сухая масса, силовые",
            "rad[\\s-]?140", "тестолон", "testolone"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "MK-2866 (Ostarine)",
            "MK-2866 (Ostarine) · мышцы, суставы, рекомпозиция",
            "mk[\\s-]?2866", "ostarine", "остерин"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "S-4 (Andarine)",
            "S-4 (Andarine) · сухость, силовые, рекомпозиция",
            "andarine", "андарин", "\\bs[\\s-]?4\\b"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "S-23",
            "S-23 · мощный SARM, масса и сухость",
            "\\bs[\\s-]?23\\b"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "YK-11",
            "YK-11 · миостатин-модуляция, мышечная масса",
            "yk[\\s-]?11"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "AC-262 (Accadine)",
            "AC-262 (Accadine) · селективный SARM, мягкий профиль",
            "ac[\\s-]?262", "accadine"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "ACP-105 (Testorine)",
            "ACP-105 (Testorine) · SARM, масса и сила",
            "acp[\\s-]?105", "testorine"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "MK-677 (Ibutamoren)",
            "MK-677 (Ibutamoren) · гормон роста, аппетит, сон",
            "mk[\\s-]?677", "ibutamoren", "ибутаморен"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "RU-58841",
            "RU-58841 · антиандроген местно, волосы",
            "ru[\\s-]?58841"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Энкломифен",
            "Энкломифен · ПКТ, восстановление ЛГ/ФСГ",
            "энкломифен", "enclomiphene"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Кломифен",
            "Кломифен (Clomid) · ПКТ, восстановление оси",
            "кломифен", "clomiphene", "кломид", "clomid"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Тамоксифен",
            "Тамоксифен (Nolvadex) · ПКТ, антиэстроген",
            "тамоксифен", "tamoxifen", "нолвадекс", "nolvadex"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Анастрозол",
            "Анастрозол (Arimidex) · ингибитор ароматазы",
            "анастрозол", "anastrozole", "аримидекс", "arimidex"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Летрозол",
            "Летрозол (Femara) · ингибитор ароматазы",
            "летрозол", "letrozole", "фемара", "femara"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Экземестан",
            "Экземестан (Aromasin) · стероидный ингибитор ароматазы",
            "экземестан", "exemestane", "аромазин", "aromasin"
        ),
        entry(
            AutoCategorizer.GROUP_SARMS, "Каберголин",
            "Каберголин (Dostinex) · пролактин, либидо",
            "каберголин", "cabergoline", "достинекс", "dostinex"
        ),

        // ---------- Гормоны щитовидной (Т3/Т4) ----------
        entry(
            AutoCategorizer.GROUP_THYROID, "Т3 (Лиотиронин)",
            "Т3 (лиотиронин) · активный гормон щитовидной железы",
            "\\bt[\\s-]?3\\b", "т3", "лиотиронин", "liothyronine", "трийодтиронин"
        ),
        entry(
            AutoCategorizer.GROUP_THYROID, "Т4 (Тироксин)",
            "Т4 (тироксин) · гормон щитовидной железы, обмен",
            "\\bt[\\s-]?4\\b", "т4", "тироксин", "levothyroxine", "левотироксин"
        ),

        // ---------- PDE-5 и урология ----------
        entry(
            AutoCategorizer.GROUP_PDE5, "Тадалафил",
            "Тадалафил (Cialis) · PDE-5, кровоток, потенция",
            "тадалафил", "tadalafil", "сиалис", "cialis"
        ),
        entry(
            AutoCategorizer.GROUP_PDE5, "Силденафил",
            "Силденафил (Viagra) · PDE-5, кровоток, потенция",
            "силденафил", "sildenafil", "виагра", "viagra"
        ),
        entry(
            AutoCategorizer.GROUP_PDE5, "Варденафил",
            "Варденафил (Levitra) · PDE-5, кровоток",
            "варденафил", "vardenafil", "левитра", "levitra"
        ),
        entry(
            AutoCategorizer.GROUP_PDE5, "Дапоксетин",
            "Дапоксетин · SSRI короткого действия, контроль эякуляции",
            "дапоксетин", "dapoxetine"
        ),
        entry(
            AutoCategorizer.GROUP_PDE5, "Йохимбин",
            "Йохимбин · альфа-2 блокада, кровоток, либидо",
            "йохимбин", "yohimbine"
        ),

        // ---------- Аминокислоты и спорт ----------
        entry(
            AutoCategorizer.GROUP_AMINO, "ALCAR (Ацетил-L-карнитин)",
            "ALCAR · энергия и жирный обмен, мозг и мышцы",
            "ацетил[\\s-]?l[\\s-]?карнитин", "acetyl[\\s-]?l[\\s-]?carnitine", "\\balcar\\b"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "L-Карнитин",
            "L-карнитин · жирный обмен, выносливость",
            "l[\\s-]?карнитин", "l[\\s-]?carnitine", "карнитин", "carnitine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "NAC (N-ацетилцистеин)",
            "NAC (N-ацетилцистеин) · антиоксидант, глутатион",
            "\\bnac\\b", "ацетилцистеин", "acetylcysteine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "L-Тирозин",
            "L-тирозин · дофамин, бодрость, стресс",
            "l[\\s-]?тирозин", "тирозин", "l[\\s-]?tyrosine", "tyrosine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "L-Теанин",
            "L-теанин · спокойный фокус, GABA",
            "теанин", "theanine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Таурин",
            "Таурин · энергия, сердце, гидратация",
            "таурин", "taurine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Глицин",
            "Глицин · сон, нейропротекция, коллаген",
            "глицин\\b", "glycine\\b"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Глютамин",
            "Глютамин · ЖКТ, иммунитет, восстановление",
            "глютамин", "glutamine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Аргинин",
            "L-аргинин · оксид азота, кровоток",
            "аргинин", "arginine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Цитруллин",
            "Цитруллин · NO-путь, пампинг и выносливость",
            "цитруллин", "citrulline"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Бета-аланин",
            "Бета-аланин · карнозин, выносливость",
            "бета[\\s-]?аланин", "beta[\\s-]?alanine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Креатин",
            "Креатин · сила, АТФ, объём мышц",
            "креатин(?!ин)", "creatine(?!\\w)"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Агматин",
            "Агматин · NO, нейромедиаторы, восстановление",
            "агматин", "agmatine"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "GABA",
            "GABA · торможение, спокойствие, сон",
            "\\bgaba\\b", "гамк"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "5-HTP",
            "5-HTP · серотонин, настроение и сон",
            "5[\\s-]?htp", "5[\\s-]?гидрокситриптофан"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "Триптофан",
            "L-триптофан · серотонин, сон",
            "триптофан", "tryptophan"
        ),
        entry(
            AutoCategorizer.GROUP_AMINO, "D-Аспарагиновая кислота",
            "DAA (D-аспарагиновая кислота) · тестостерон, ось ГГТ",
            "\\bdaa\\b", "аспарагинов"
        ),

        // ---------- Адаптогены и травы ----------
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Ашваганда",
            "Ашваганда (Withania somnifera) · стресс, сон, кортизол",
            "ашваганда", "ashwagandha", "withania", "индийск\\w* женьшен"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Родиола розовая",
            "Родиола розовая · стресс, выносливость, настроение",
            "родиола", "rhodiola"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Кордицепс",
            "Кордицепс · энергия, выносливость, дыхание",
            "кордицепс", "cordyceps"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Ежовик гребенчатый",
            "Ежовик гребенчатый (Lion's Mane) · NGF, память",
            "ежовик", "lion'?s mane", "hericium"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Рейши",
            "Рейши (Ganoderma) · иммунитет, адаптация",
            "рейши", "reishi", "ганодерма", "ganoderma"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Чага",
            "Чага · антиоксидант, иммунитет",
            "чага\\b", "chaga\\b"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Шиладжит",
            "Шиладжит (мумиё) · минералы, энергия, восстановление",
            "шиладжит", "shilajit", "мумие", "mumio"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Берберин",
            "Берберин · гликемия, липиды, ЖКТ",
            "берберин", "berberine"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Пиперин",
            "Пиперин · биодоступность, пищеварение",
            "пиперин", "piperine"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Куркумин",
            "Куркумин · противовоспалительное, антиоксидант",
            "куркумин", "curcumin", "турмерик", "turmeric"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Бакопа",
            "Бакопа (Brahmi) · память, тревожность",
            "бакопа", "bacopa", "брахми", "brahmi"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Гинкго билоба",
            "Гинкго билоба · кровоток мозга, память",
            "гинкго", "ginkgo"
        ),
        entry(
            AutoCategorizer.GROUP_ADAPTOGENS, "Женьшень",
            "Женьшень · тонус, выносливость, адаптация",
            "женьшен", "ginseng", "панакс", "panax"
        ),

        // ---------- Прочее (расходники и растворители) ----------
        entry(
            AutoCategorizer.GROUP_OTHER, "Бактериостатическая вода",
            "Бактериостатическая вода · растворитель для лиофилизатов",
            "bacteriostatic", "бактериостатическ"
        ),
        entry(
            AutoCategorizer.GROUP_OTHER, "Уксусная вода",
            "Уксусная вода · растворитель для пептидов",
            "acetic water", "уксусная вода"
        ),
        entry(
            AutoCategorizer.GROUP_OTHER, "Картридж для шприц-ручки",
            "Картридж 3 мл · расходник для шприц-ручки",
            "картридж", "cartridge"
        ),
        entry(
            AutoCategorizer.GROUP_OTHER, "Хладоэлемент",
            "Хладоэлемент · аккумулятор холода для доставки",
            "хладоэлемент", "аккумулятор холода", "cold pack"
        ),
        entry(
            AutoCategorizer.GROUP_OTHER, "Шприц-ручка",
            "Шприц-ручка 3 мл · устройство для инъекций",
            "шприц[\\s-]?ручка", "шприц ручка"
        )
    )

    /** Поиск записи по уже нормализованному названию (первое совпадение). */
    fun find(normalizedTitle: String): Entry? =
        ENTRIES.firstOrNull { entry -> entry.pattern.containsMatchIn(normalizedTitle) }

    /** Поиск записи по исходному названию товара. */
    fun lookup(title: String): Entry? = find(normalize(title))

    /** Количество записей справочника (для диагностики и тестов). */
    val size: Int get() = ENTRIES.size
}

/**
 * Детерминированный автокаталогизатор: по названию товара назначает
 * верхнюю группу, нормализованное действующее вещество (подгруппу)
 * и строку «алиасы + суть» из локального справочника SubstanceDictionary.
 * Разные дозировки/объёмы одного препарата получают одинаковую подгруппу.
 * Регистр не важен; словарь содержит русские и английские написания.
 */
object AutoCategorizer {

    const val GROUP_GLP1 = "GLP-1 и метаболика"
    const val GROUP_REGEN = "Пептиды регенерации и GH"
    const val GROUP_NOOTROPES = "Ноотропы и нейро"
    const val GROUP_SARMS = "SARMs и ПКТ"
    const val GROUP_THYROID = "Гормоны щитовидной (Т3/Т4)"
    const val GROUP_PDE5 = "PDE-5 и урология"
    const val GROUP_MITO = "Митохондриальные пептиды"
    const val GROUP_AMINO = "Аминокислоты и спорт"
    const val GROUP_ADAPTOGENS = "Адаптогены и травы"
    const val GROUP_OTHER = "Прочее"

    val ALL_GROUPS: List<String> = listOf(
        GROUP_GLP1,
        GROUP_REGEN,
        GROUP_NOOTROPES,
        GROUP_SARMS,
        GROUP_THYROID,
        GROUP_PDE5,
        GROUP_MITO,
        GROUP_AMINO,
        GROUP_ADAPTOGENS,
        GROUP_OTHER
    )

    data class Classification(
        val groupName: String,
        val subGroupName: String,
        val aliasesAndSummary: String = ""
    )

    private val BRAND_WORDS = setOf(
        "hglab", "genimport", "genlab", "лиофилизат", "лиофилизированный",
        "капсулы", "капсула", "раствор", "флакон", "флаконы", "банка",
        "спрей", "таблетки", "порошок", "виала", "упаковка", "сырье", "сырьё"
    )

    private val DOSAGE_REGEX = Regex(
        """\d+(?:[.,]\d+)?\s*(?:мг|мкг|г|мл|mg|mcg|ug|µg|ml|iu|ме|ед|шт|капс|флак)""",
        RegexOption.IGNORE_CASE
    )

    /** Нормализация названия: нижний регистр, ё -> е, любые тире -> дефис. */
    fun normalizeTitle(title: String): String = SubstanceDictionary.normalize(title)

    /**
     * Классификация по названию: сначала встроенный справочник,
     * затем очищенное первое слово без дозировки и формы выпуска.
     */
    fun categorize(title: String): Classification {
        val found = SubstanceDictionary.lookup(title)
        if (found != null) {
            return Classification(
                groupName = found.groupName,
                subGroupName = found.subGroupName,
                aliasesAndSummary = found.aliasesAndSummary
            )
        }
        return Classification(
            groupName = GROUP_OTHER,
            subGroupName = cleanSubstance(title),
            aliasesAndSummary = ""
        )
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
            ?.let { match -> head.substring(0, match.range.first) }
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
     * Алиасы/описание из справочника попадают в aliasesAndSummary.
     */
    fun applyTo(product: Product): Product {
        val classification = categorize(product.title)
        val manual = product.customGroup?.trim().orEmpty()
        return product.copy(
            groupName = if (manual.isNotEmpty()) manual else classification.groupName,
            subGroupName = classification.subGroupName,
            aliasesAndSummary = classification.aliasesAndSummary
                .ifBlank { product.aliasesAndSummary }
        )
    }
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
     * прогоняет товары через AutoCategorizer и справочник. Если основной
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
                val migrated = loaded.map { product -> migrate(product) }
                if (migrated != loaded) save(context, migrated)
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

    /**
     * Миграция одной записи:
     * - группа/подгруппа/алиасы пересчитываются по справочнику, если это
     *   не ручная группа пользователя;
     * - firstSeenAt берётся из lastUpdated, если ещё не заполнен;
     * - inStock по умолчанию true, isNew по умолчанию false.
     */
    private fun migrate(product: Product): Product {
        val manual = product.customGroup?.trim().orEmpty()
        val classification = AutoCategorizer.categorize(product.title)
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
            val categorized = AutoCategorizer.applyTo(fresh)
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
     * Снимает метку «новинка» только у выбранного товара: он остаётся
     * в каталоге, не архивируется и не удаляется.
     */
    fun dismissNew(context: Context, url: String): List<Product> =
        updateAll(context) { product ->
            if (product.url == url) product.copy(isNew = false) else product
        }

    /**
     * Массово снимает метку «новинка» у всей подгруппы внутри группы:
     * товары остаются в каталоге, не архивируются и не удаляются.
     */
    fun dismissSubGroupNew(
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
    fun setCustomGroup(context: Context, url: String, group: String?): List<Product> =
        updateAll(context) { product ->
            if (product.url != url) {
                product
            } else {
                val manual = group?.trim()?.takeIf { it.isNotEmpty() }
                val classification = AutoCategorizer.categorize(product.title)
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
    fun clearPriceDropFlags(context: Context): List<Product> =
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
    fun createCustomGroup(
        context: Context,
        groupName: String,
        parentGroupName: String? = null
    ): CustomGroupTree.Snapshot {
        val name = groupName.trim()
        val parent = parentGroupName?.trim()?.takeIf { it.isNotEmpty() }
        if (name.isEmpty()) return CustomGroupTree.load(context)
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
            return updated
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
        return updated
    }

    /**
     * Удаляет пользовательскую группу/подгруппу. Встроенную группу не
     * удаляется физически — она уходит в hiddenBuiltInGroups, а её товары
     * переводятся в архив. У товаров сбрасывается привязка customGroup /
     * customSubCategory, группа пересчитывается автокаталогизатором.
     */
    fun deleteCustomGroup(
        context: Context,
        groupName: String,
        childName: String? = null
    ): List<Product> {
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
                if (AutoCategorizer.ALL_GROUPS.any { it.equals(target, ignoreCase = true) }) {
                    tree.copy(hiddenBuiltInGroups = tree.hiddenBuiltInGroups + target)
                } else {
                    tree
                }
            }
        }
        CustomGroupTree.save(context, updatedTree)
        val builtInHidden = updatedTree.hiddenBuiltInGroups.any { it.equals(target, ignoreCase = true) }

        return updateAll(context) { product ->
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
                    val classification = AutoCategorizer.categorize(product.title)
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

    /** Удаляет все пользовательские группы и сбрасывает привязку у товаров. */
    fun deleteAllCustomGroups(context: Context): List<Product> {
        val tree = CustomGroupTree.load(context)
        CustomGroupTree.save(context, tree.copy(groups = emptyList()))
        return updateAll(context) { product ->
            if (product.customGroup == null && product.customSubCategory == null) {
                product
            } else {
                val classification = AutoCategorizer.categorize(product.title)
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
    fun resetAllCatalogSettings(context: Context): List<Product> {
        CustomGroupTree.save(context, CustomGroupTree.Snapshot())
        return updateAll(context) { product ->
            val classification = AutoCategorizer.categorize(product.title)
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
    fun assignCustomPath(
        context: Context,
        url: String,
        groupName: String?,
        subCategoryName: String?
    ): List<Product> {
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

        return updateAll(context) { product ->
            if (product.url != url) {
                product
            } else {
                val classification = AutoCategorizer.categorize(product.title)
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
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /** Читает дерево; отсутствующий или битый файл даёт пустой снимок. */
    fun load(context: Context): Snapshot = synchronized(lock) {
        val target = file(context)
        if (!target.exists()) return Snapshot()
        try {
            val parsed = gson.fromJson(target.readText(Charsets.UTF_8), Snapshot::class.java)
            if (parsed == null) Snapshot() else parsed
        } catch (e: Exception) {
            Snapshot()
        }
    }

    /** Атомарная запись через временный файл: недописанный JSON не останется. */
    fun save(context: Context, snapshot: Snapshot) {
        synchronized(lock) {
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
