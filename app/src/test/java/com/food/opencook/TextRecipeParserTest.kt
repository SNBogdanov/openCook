/*
 *  openCook
 *  Copyright (C) 2026 olie.xdev <olie.xdeveloper@googlemail.com>
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.food.opencook

import com.food.opencook.data.recipeimport.IngredientLineParser
import com.food.opencook.data.recipeimport.TextRecipeParser
import com.food.opencook.data.remote.dto.RecipeDto
import com.food.opencook.util.DurationFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The "paste a recipe text" parser, against real post-style recipes. */
class TextRecipeParserTest {

    private val originalUnits = IngredientLineParser.activeUnits
    private val originalSuggestions = IngredientLineParser.activeUnitSuggestions

    @Before fun units() {
        IngredientLineParser.setUnits(
            setOf("г", "гр", "кг", "мл", "л", "шт", "шт.", "ч. л.", "ч. л", "ст. л.", "ст. л", "щепотка", "стакан", "пучок"),
            listOf("г", "гр", "кг", "мл", "л", "шт.", "ч. л.", "ст. л.", "щепотка", "стакан", "пучок"),
        )
        DurationFormat.setUnits(
            listOf("stunden", "stunde", "std", "h", "час", "часа", "часов", "ч", "ч."),
            listOf("minuten", "minute", "min", "m", "минут", "минута", "минуты", "мин", "мин."),
        )
    }

    @After fun restore() {
        IngredientLineParser.setUnits(originalUnits, originalSuggestions)
        DurationFormat.setUnits(listOf("stunden", "stunde", "std", "h"), listOf("minuten", "minute", "min", "m"))
    }

    private fun RecipeDto.triples() = openCookIngredients.map { Triple(it.quantity, it.unit, it.name) }

    // A short post-style recipe: title, bulleted ingredients with grouping headers, no steps.
    private val kosiska = """
        Ароматная творожная косичка с корицей 

        Ингредиенты:
        ▫️ творог (5%) - 180 гр
        ▫️ мука - 180 гр
        ▫️ сахар - 50 гр
        ▫️ яйцо - 1 шт
        ▫️ ванильный сахар
        ▫️ соль - щепотка
        ▫️ сливочное масло - 50 гр
        ▫️ разрыхлитель - 1 ч. л

        Для начинки:
        ▫️ сливочное масло - 30 гр
        ▫️ сахар - 30 гр
        ▫️ молотая корица - 1,5 ч. л

        Оставьте любую реакцию 😉

        Наш канал о здоровье 👇Семейное здоровье
    """.trimIndent()

    @Test fun parsesBulletedIngredientsAndIgnoresChannelNoise() {
        val recipe = TextRecipeParser.parse(kosiska)!!
        assertEquals("Ароматная творожная косичка с корицей", recipe.name)
        assertEquals(11, recipe.openCookIngredients.size)
        assertEquals(Triple(180.0, "гр", "творог (5%)"), recipe.triples().first())
        assertEquals(Triple(null, "щепотка", "соль"), recipe.triples()[5])
        assertEquals(Triple(null, null, "ванильный сахар"), recipe.triples()[4])
        assertEquals(1.5, recipe.openCookIngredients.last().quantity!!, 1e-9)
        assertTrue(recipe.recipeInstructions.isEmpty())
        assertTrue(recipe.openCookIngredients.none { it.name.contains("реакцию", true) })
    }

    // Sectioned recipe: description, grouped ingredients, numbered headings with bullet steps,
    // nutrition, cooking time and source noise.
    private val hokkaido = """
        Японский молочный тостовый хлеб (Хоккайдо)

        Этот хлеб отличается невероятно нежной, волокнистой текстурой и долго сохраняет свежесть благодаря особой заварной основе — «тангжонг» (tangzhong). Именно она делает мякиш воздушным и влажным, а корочку — тонкой и мягкой.

        Ингредиенты

        Для заварной основы (тангжонг):

        - Мука пшеничная — 40 г
        - Вода — 200 мл
        - Сахар — 30 г

        Для основного теста:

        - Мука пшеничная — 600 г
        - Молоко — 260 мл
        - Яйцо — 1 шт.
        - Сахар — 30 г
        - Соль — 10 г
        - Дрожжи сухие — 10 г
        - Сливочное масло — 50 г (комнатной температуры)

        Для смазывания:

        - Желток — 1 шт.
        - Молоко — 30 мл

        Пошаговый рецепт

        1. Приготовление заварной основы (тангжонг)

        - В сотейнике смешайте 40 г муки, 200 мл воды и 30 г сахара.
        - Поставьте на слабый огонь и, постоянно помешивая, доведите до загустения (консистенция пудинга).
        - Переложите в миску, накройте плёнкой «в контакт» и остудите до комнатной температуры.

        2. Активация дрожжей

        - В тёплом молоке (260 мл) растворите дрожжи и 30 г сахара, оставьте на 10–15 минут до появления пены.

        3. Замес теста

        - В большой миске смешайте яйцо, соль, остывшую заварную основу и дрожжевую смесь.
        - Постепенно добавляйте просеянную муку, замешивая мягкое, липкое тесто.
        - Введите мягкое сливочное масло и вымешивайте до гладкости (10–15 минут руками или 7–10 минут в миксере).

        4. Первая расстойка

        - Переложите тесто в смазанную маслом миску, накройте и оставьте в тёплом месте на 1,5 часа (до увеличения вдвое).

        5. Формовка

        - Обомните тесто, разделите на 3–4 части, скатайте шарики.
        - Каждый шарик раскатайте в овал, сложите края к центру, затем раскатайте в прямоугольник и сверните в рулет.
        - Выложите рулеты в смазанную форму швом вниз, накройте и оставьте на 30–40 минут для второй расстойки.

        6. Выпечка

        - Смажьте верх хлеба смесью желтка и молока.
        - Выпекайте при 180°C 35–40 минут до румяной корочки. Если верх быстро румянится — накройте фольгой.

        Советы

        - Для ещё более нежного мякиша используйте сильную муку (с высоким содержанием белка).
        - Не добавляйте лишнюю муку при замесе — тесто должно быть мягким и слегка липким.
        - Храните хлеб в бумажном пакете при комнатной температуре до 5 дней.

        Пищевая ценность (на 100 г):

        - Калории: ~225–284 ккал
        - Белки: 6,6–6,9 г
        - Жиры: 5,6–6,7 г
        - Углеводы: 33–52 г

        Время приготовления: около 4,5 часов (активная работа — 1 час).

        Этот хлеб — настоящий фаворит для завтраков и сэндвичей.

        Для ответа использовал актуальные интернет-источники:

        1. food.ru: Японский молочный тостовый хлеб – пошаговый рецепт...
    """.trimIndent()

    @Test fun parsesSectionsStepsNutritionAndTime() {
        val recipe = TextRecipeParser.parse(hokkaido)!!
        assertEquals("Японский молочный тостовый хлеб (Хоккайдо)", recipe.name)
        assertTrue(recipe.description!!.startsWith("Этот хлеб отличается"))
        assertEquals(12, recipe.openCookIngredients.size)
        assertEquals(Triple(40.0, "г", "Мука пшеничная"), recipe.triples().first())
        assertEquals(13, recipe.recipeInstructions.size)
        assertEquals(3, recipe.openCookNotes.size)
        assertEquals("225–284", recipe.nutrition?.calories)
        assertEquals("6,6–6,9", recipe.nutrition?.proteinContent)
        assertEquals("на 100 г", recipe.nutrition?.openCookBasis)
        assertEquals("PT270M", recipe.cookTime)
    }

    // "Шаг N." headings with a paragraph below each; a serving note after the last step.
    private val meringue = """
        Рецепт меренгового рулета

        Ингредиенты

        Для коржа:

        - Белки куриные — 200 г (примерно от 6 яиц С1, комнатной температуры)
        - Сахар мелкий — 340 г (лучше смолоть в пудру)
        - Крахмал кукурузный — 35 г
        - Уксус винный (или яблочный) — 1 ч. л.
        - Лимонная кислота — щепотка
        - Миндальные лепестки — 100 г (по желанию)

        Для крема:

        - Сливки 33–35% — 250 г (очень холодные)
        - Творожный сыр или маскарпоне — 250 г (комнатной температуры)
        - Сахарная пудра — 30 г (по вкусу)

        Начинка и украшение:

        - Ягоды свежие (клубника, малина, черника) или густой конфитюр — 200–300 г
        - Мята для подачи

        Пошаговое приготовление

        Шаг 1. Взбивание белков
        В чистой сухой миске взбейте белки с лимонной кислотой на средней скорости до появления пены. Постепенно добавляйте сахар по ложке, увеличивая скорость миксера. Взбивайте до плотных глянцевых пиков (около 10 минут).

        Шаг 2. Добавление крахмала и уксуса
        Аккуратно вмешайте лопаткой крахмал и уксус движениями снизу вверх, чтобы не разрушить воздушность массы.

        Шаг 3. Формирование коржа
        Противень застелите пергаментом. Выложите меренгу ровным слоем толщиной около 1,5 см. Посыпьте миндальными лепестками.

        Шаг 4. Выпекание
        Разогрейте духовку до 150 °C. Выпекайте 30 минут: корочка должна стать золотистой, а внутри меренга останется мягкой. Остудите прямо на противне.

        Шаг 5. Приготовление крема
        Взбейте холодные сливки с сахарной пудрой до устойчивых пиков. Отдельно взбейте творожный сыр до гладкости, затем аккуратно соедините со сливками.

        Шаг 6. Сборка рулета
        Остывший корж переверните на новый лист пергамента, снимите бумагу, на которой он выпекался. Распределите крем, выложите ягоды или конфитюр. Аккуратно сверните рулет при помощи пергамента.

        Шаг 7. Охлаждение
        Уберите рулет в холодильник минимум на 2 часа для стабилизации.

        Подача: украсьте остатками крема, свежими ягодами и мятой.

        ⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯
        Советы

        - Используйте только чистую сухую посуду без следов жира.
        - Если нет винного уксуса — замените на яблочный или столовый.
        - Не пересушивайте меренгу, иначе она будет ломаться при сворачивании.
        - Храните готовый рулет в холодильнике не более 2 суток[2][3][4].

        Этот десерт сочетает хрустящую корочку и нежную сердцевину!

        Для ответа использовал актуальные интернет-источники:

        1. ria.ru: Меренговый рулет с клубникой: рецепт утонченного...
    """.trimIndent()

    @Test fun parsesStepHeadingsWithParagraphsAndNotes() {
        val recipe = TextRecipeParser.parse(meringue)!!
        assertEquals("Рецепт меренгового рулета", recipe.name)
        assertEquals(11, recipe.openCookIngredients.size)
        assertEquals(8, recipe.recipeInstructions.size) // 7 steps + the serving note
        assertTrue(recipe.recipeInstructions.first().text.startsWith("В чистой сухой миске"))
        assertEquals(4, recipe.openCookNotes.size)
        assertTrue(recipe.recipeInstructions.none { it.text.contains("Для ответа") })
    }

    // Emoji title, ungrouped ingredients, a subscribe line right behind them.
    private val emojiRoll = """
        🍰 Нежный меренговый рулет

        Ингредиенты:

        Яйца - 6 шт
        Сахар - 300 гр
        Соль - щепотка 
        Кукурузный крахмал - 25 гр
        Малина, голубика (по вкусу)
        Мята (по вкусу)
        Сливки (33%) - 260 мл
        Сахарная пудра - 100 гр
        Творожный сыр - 400 гр

        🥘Подписаться
    """.trimIndent()

    @Test fun stripsEmojiTitleAndSubscribeNoise() {
        val recipe = TextRecipeParser.parse(emojiRoll)!!
        assertEquals("Нежный меренговый рулет", recipe.name)
        assertEquals(9, recipe.openCookIngredients.size)
        assertEquals(Triple(6.0, "шт", "Яйца"), recipe.triples().first())
        assertEquals(Triple(null, null, "Мята (по вкусу)"), recipe.triples()[5])
        assertTrue(recipe.openCookIngredients.none { it.name.contains("Подписаться", true) })
    }

    // Title and description on one line ("Мадлен — … на 18–20 штук"), numbered steps, advice.
    private val madeleines = """
        Мадлен — французское бисквитное печенье в форме ракушки. Классический рецепт на 18–20 штук:

        Ингредиенты

        - яйца — 2 шт., комнатной температуры
        - сахар — 100 г
        - мука пшеничная — 120 г, просеянная
        - сливочное масло 82,5% — 100 г, растопить и остудить
        - разрыхлитель — 1 ч. л. без горки
        - цедра лимона — 1 ч. л. (только жёлтая часть)
        - ванильный сахар или экстракт — 1 ч. л.
        - соль — щепотка
        - мёд — 1 ч. л. по желанию

        Как готовить

        1. Яйца взбить с сахаром и солью до посветления и пышной массы (2–4 минуты миксером). Вмешать цедру и ваниль.
        2. Просеять муку с разрыхлителем, аккуратно вмешать в яичную массу лопаткой.
        3. Влить остывшее растопленное масло, перемешать до однородного текучего теста.
        4. Накрыть плёнкой и охладить минимум 1–3 часа — это даёт характерный «горбик», без охлаждения мадлен превращается в обычный кекс.
        5. Духовку разогреть до 180–200 °C. Форму для мадлен (ракушки) смазать маслом и слегка присыпать мукой, если нет антипригарного покрытия; силиконовую — не смазывать.
        6. Заполнить ячейки тестом на ⅔–¾, разравнивать не нужно.
        7. Выпекать 7–12 минут до золотистого цвета (точное время зависит от духовки: при 200 °C — около 10–12 минут, при 180 °C — 10–15).
        8. Дать постоять в форме 5–8 минут, затем вынуть и полностью остудить.

        Что учесть

        - Муки больше, чем в рецепте, не добавлять — текстура станет плотной.
        - 2–3 ст. л. молока в тесте делают печенье мягче.
        - Тесто хранится в холодильнике до 2 дней — можно печь порциями.
        - Без формы для мадлен подойдёт обычная форма для кексов: вид другой, вкус тот же.
        - Классическая подача — с чёрным чаем, кислым вареньем или мёдом.

        Источники: syl.ru, povar.ru, recepty.shashlik-piknik.ru и 7 других
    """.trimIndent()

    @Test fun readsTitleDescriptionServingsAndNumberedSteps() {
        val recipe = TextRecipeParser.parse(madeleines)!!
        assertEquals("Мадлен", recipe.name)
        assertTrue(recipe.description!!.contains("французское"))
        assertEquals(18, recipe.openCookServings)
        assertEquals("18–20 штук", recipe.recipeYield)
        assertEquals(9, recipe.openCookIngredients.size)
        assertEquals(Triple(2.0, "шт.", "яйца"), recipe.triples().first())
        assertEquals(Triple(1.0, "ч. л.", "разрыхлитель"), recipe.triples()[4])
        assertEquals(8, recipe.recipeInstructions.size)
        assertEquals(5, recipe.openCookNotes.size)
    }

    /** A text without a title, or without any ingredient/step, cannot become a recipe. */
    @Test fun rejectsUnparseableText() {
        assertNull(TextRecipeParser.parse(""))
        assertNull(TextRecipeParser.parse("Просто заметка без рецепта"))
    }

    // The format the user now asks sources for: Markdown headings and a dedicated yield block.
    private val lemonCake = """
        **Лимонный кекс**

        **Ингредиенты**
        - Мука пшеничная — 220 г
        - Сахар — 180 г
        - Масло сливочное (размягчённое) — 150 г
        - Яйца — 3 шт.
        - Лимон — 1 шт. (цедра и 3 ст. ложки сока)
        - Разрыхлитель — 1,5 ч. ложки
        - Соль — щепотка
        - Молоко — 60 мл

        **Выход по рецепту**
        1 кекс в форме 22–24 см, примерно 8–10 порций.

        **Приготовление**
        1. Разогрей духовку до 175 °C. Форму смажь маслом и присыпь мукой.
        2. Сними с лимона цедру мелкой тёркой, выжми сок.
        3. Масло взбей с сахаром до светлой пышной массы, 3–4 минуты.
        4. По одному введи яйца, каждый раз взбивая до однородности.
        5. Добавь цедру и лимонный сок, перемешай.
        6. Муку смешай с разрыхлителем и солью. Всыпь половину в масляную смесь, перемешай.
        7. Влей молоко, перемешай, затем добавь оставшуюся муку.
        8. Вылей тесто в форму, разровняй верх.
        9. Выпекай 45–55 минут при 175 °C. Готовность проверь шпажкой в центре.
        10. Оставь кекс в форме на 10 минут, затем переложи на решётку и полностью остуди.

        По желанию: остывший кекс можно пропитать смесью 2 ст. ложек лимонного сока и 3 ст. ложек сахарной пудры.
    """.trimIndent()

    @Test fun readsMarkdownHeadingsYieldAndOptionalNote() {
        val recipe = TextRecipeParser.parse(lemonCake)!!
        assertEquals("Лимонный кекс", recipe.name)
        assertEquals(8, recipe.openCookIngredients.size)
        assertEquals(Triple(220.0, "г", "Мука пшеничная"), recipe.triples().first())
        assertEquals(Triple(1.0, "шт.", "Лимон"), recipe.triples()[4])
        assertEquals(Triple(1.5, "ч. ложки", "Разрыхлитель"), recipe.triples()[5])
        assertEquals(10, recipe.recipeInstructions.size)
        assertEquals(8, recipe.openCookServings)
        assertTrue(recipe.recipeYield!!.contains("8–10 порций"))
        assertEquals(1, recipe.openCookNotes.size)
        assertTrue(recipe.openCookNotes.first().startsWith("По желанию"))
    }
}
