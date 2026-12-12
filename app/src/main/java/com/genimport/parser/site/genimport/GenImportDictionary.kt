package com.genimport.parser.site.genimport

import com.genimport.parser.core.CatalogCategorizer
import com.genimport.parser.core.Classification
import com.genimport.parser.core.model.Product
import java.util.Locale

/**
 * Встроенный справочник веществ GenImport и правила автогруппировки.
 *
 * Единственный файл, который знает, из каких групп состоит каталог этого
 * магазина. Замена магазина = замена этого файла (см. ARCHITECTURE.md).
 */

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
object AutoCategorizer : CatalogCategorizer {

    override val otherGroup: String get() = GROUP_OTHER

    override val allGroups: List<String> get() = ALL_GROUPS

    /** Разбор названия: справочник, затем первое слово без дозировки. */
    override fun categorize(title: String): Classification = categorizeTitle(title)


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
    /**
     * Классификация по названию: сначала встроенный справочник,
     * затем очищенное первое слово без дозировки и формы выпуска.
     */
    private fun categorizeTitle(title: String): Classification {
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
    override fun applyTo(product: Product): Product {
        val classification = categorizeTitle(product.title)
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

    /**

    /**

    /** Удаляет все пользовательские группы и сбрасывает привязку у товаров. */

    /**

    /**