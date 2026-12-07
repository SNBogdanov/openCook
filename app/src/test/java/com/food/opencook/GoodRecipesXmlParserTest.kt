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

import com.food.opencook.data.recipeimport.GoodRecipesXmlParser
import com.food.opencook.data.recipeimport.RecipeBundle
import com.food.opencook.util.DurationFormat
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoodRecipesXmlParserTest {

    // Duration words normally arrive from arrays.xml via LocalizedLists; seed them here.
    @Before fun units() {
        DurationFormat.setUnits(
            listOf("stunden", "stunde", "std", "h", "час", "часа", "часов", "ч", "ч."),
            listOf("minuten", "minute", "min", "m", "минут", "минута", "минуты", "мин", "мин."),
        )
    }

    @After fun restoreUnits() {
        DurationFormat.setUnits(listOf("stunden", "stunde", "std", "h"), listOf("minuten", "minute", "min", "m"))
    }

    /** The Good Recipes shape, including its split-surrogate emoji and a quantity-only unit. */
    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?><recipes>
        <recipe name=" Сырники" image="content://media/external/images/media/1" serves="4" time="25 мин" rating="0">
        <directions>Протереть творог.
        Смешать с яйцом.
        | Обжарить.</directions>
        <ingredient name="Творог" quantity="350 г"/>
        <ingredient name="Яйцо" quantity="2 шт."/>
        <ingredient name="Соль" quantity="по вкусу"/>
        <ingredient name="Мука" quantity="3,5 ст."/>
        <ingredient name="Сахар" quantity=""/>
        <tags>tag_dessert,tag_baked</tags>
        </recipe>
        <recipe name="Кекс &#55357;&#56613;" serves="12 шт." time="1,5 ч">
        <directions/>
        <ingredient name="Flour" quantity="400 g"/>
        </recipe>
        <recipe name="Без порций" serves="">
        <directions/>
        <ingredient name="Соль" quantity="1 щепотка"/>
        </recipe>
        <recipe name="Без всего"/>
        </recipes>
    """.trimIndent()

    @Test fun readsRecipesAndSkipsEmptyOnes() {
        val recipes = GoodRecipesXmlParser.parse(xml)
        assertEquals(3, recipes.size)

        val pancakes = recipes[0]
        assertEquals("Сырники", pancakes.name) // leading space trimmed
        assertEquals(4, pancakes.openCookServings)
        assertNull(pancakes.recipeYield) // a bare number needs no wording
        assertEquals("PT25M", pancakes.cookTime)
        assertEquals("dessert", pancakes.openCookCategory)
        assertEquals(listOf("dessert", "baked"), pancakes.openCookTags)
        assertTrue(pancakes.image.isEmpty()) // content:// pictures are not importable

        assertEquals(
            listOf("Протереть творог.", "Смешать с яйцом.", "Обжарить."),
            pancakes.recipeInstructions.map { it.text },
        )
        assertEquals(
            listOf(
                Triple(350.0, "г", "Творог"),
                Triple(2.0, "шт.", "Яйцо"),
                Triple(null, "по вкусу", "Соль"),
                Triple(3.5, "ст.", "Мука"),
                Triple(null, null, "Сахар"),
            ),
            pancakes.openCookIngredients.map { Triple(it.quantity, it.unit, it.name) },
        )
    }

    @Test fun readsWordingServingsDecimalHoursAndSurrogateEmoji() {
        val cake = GoodRecipesXmlParser.parse(xml)[1]
        assertEquals("Кекс 🔥", cake.name) // two surrogate references folded into one character
        assertEquals(12, cake.openCookServings) // leading number anchors the scaling
        assertEquals("12 шт.", cake.recipeYield) // wording kept for the detail screen
        assertEquals("PT90M", cake.cookTime) // 1,5 ч — not "5 ч."
    }

    /** A missing yield is anchored at 1, so the recipe can still be scaled (×1.25, ×1.5, …). */
    @Test fun missingServingsDefaultToOne() {
        val noYield = GoodRecipesXmlParser.parse(xml)[2]
        assertEquals("Без порций", noYield.name)
        assertEquals(1, noYield.openCookServings)
        assertNull(noYield.recipeYield)
    }

    @Test fun recognisesXmlAndRoutesItThroughTheBundle() {
        assertTrue(GoodRecipesXmlParser.looksLikeXml("\uFEFF  \n" + xml))
        assertFalse(GoodRecipesXmlParser.looksLikeXml("""{"recipes":[]}"""))

        val viaBundle = RecipeBundle.read(xml.toByteArray(), Json)
        assertEquals(3, viaBundle.size)
        assertEquals("Сырники", viaBundle[0].dto.name)
    }
}
