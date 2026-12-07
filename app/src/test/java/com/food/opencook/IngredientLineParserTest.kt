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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IngredientLineParserTest {

    private fun p(s: String) = IngredientLineParser.parse(s)

    /** Snapshot of the default vocabulary, restored after a test swaps it. */
    private val units = IngredientLineParser.activeUnits

    @Test fun amountUnitName() {
        val i = p("600 g Hackfleisch, halb und halb")
        assertEquals(600.0, i.quantity!!, 1e-9)
        assertEquals("g", i.unit)
        assertEquals("Hackfleisch, halb und halb", i.name)
    }

    @Test fun fractionAttachedToUnit() {
        val i = p("1/2TL Kümmel, ganzer")
        assertEquals(0.5, i.quantity!!, 1e-9)
        assertEquals("TL", i.unit)
        assertEquals("Kümmel, ganzer", i.name)
    }

    @Test fun mixedNumber() {
        val i = p("1 1/2 EL Zucker")
        assertEquals(1.5, i.quantity!!, 1e-9)
        assertEquals("EL", i.unit)
        assertEquals("Zucker", i.name)
    }

    @Test fun decimalWithComma() {
        val i = p("1,5 l Wasser")
        assertEquals(1.5, i.quantity!!, 1e-9)
        assertEquals("l", i.unit)
        assertEquals("Wasser", i.name)
    }

    /** French measures are several words — a single-token unit test would leave them in the name. */
    @Test fun multiWordUnit() {
        IngredientLineParser.setUnits(setOf("g", "c. à soupe", "cuillère à café"))
        try {
            val i = p("2 c. à soupe de sucre")
            assertEquals(2.0, i.quantity!!, 1e-9)
            assertEquals("c. à soupe", i.unit)
            assertEquals("de sucre", i.name)

            val j = p("1 cuillère à café sel")
            assertEquals("cuillère à café", j.unit)
            assertEquals("sel", j.name)

            // The longest match wins, but a unit is only taken when a name is left over.
            assertNull(p("2 c. à soupe").unit)
        } finally {
            IngredientLineParser.setUnits(units)
        }
    }

    @Test fun containerUnit() {
        val i = p("2 Becher Schmand")
        assertEquals(2.0, i.quantity!!, 1e-9)
        assertEquals("Becher", i.unit)
        assertEquals("Schmand", i.name)
    }

    @Test fun zehenUnitWithSlash() {
        val i = p("1 Zehe/n Knoblauch")
        assertEquals(1.0, i.quantity!!, 1e-9)
        assertEquals("Zehe/n", i.unit)
        assertEquals("Knoblauch", i.name)
    }

    @Test fun countWithoutUnit() {
        val i = p("4 Ei(er) (bei Bedarf)")
        assertEquals(4.0, i.quantity!!, 1e-9)
        assertNull(i.unit)
        assertEquals("Ei(er) (bei Bedarf)", i.name)
    }

    @Test fun adjectiveAfterNumberIsNotAUnit() {
        val i = p("1 m.-große Zwiebel(n)")
        assertEquals(1.0, i.quantity!!, 1e-9)
        assertNull(i.unit)
        assertEquals("m.-große Zwiebel(n)", i.name)
    }

    @Test fun noAmountKeepsWholeLine() {
        val i = p("Salz und Pfeffer")
        assertNull(i.quantity)
        assertNull(i.unit)
        assertEquals("Salz und Pfeffer", i.name)
    }

    @Test fun etwasIsNotAQuantity() {
        val i = p("etwas Wasser")
        assertNull(i.quantity)
        assertEquals("etwas Wasser", i.name)
    }

    @Test fun rangeTakesLowerBound() {
        val i = p("2-3 EL Öl")
        assertEquals(2.0, i.quantity!!, 1e-9)
        assertEquals("EL", i.unit)
        assertEquals("Öl", i.name)
    }

    @Test fun unionRecognisesUnitsFromBothLanguages() {
        // LocalizedLists unions the unit vocabulary across content languages, so a German spoon
        // unit and an English spoon unit both parse regardless of which locale is "active".
        val original = IngredientLineParser.activeUnits
        try {
            IngredientLineParser.setUnits(setOf("el", "tl", "g", "tbsp", "tsp", "cup"))
            assertEquals("EL", p("2 EL Öl").unit)
            assertEquals("tbsp", p("2 tbsp oil").unit)
        } finally {
            IngredientLineParser.setUnits(original)
        }
    }

    /** Arabic-Indic digits are a number too; units are folded like the word lists. */
    @Test fun arabicDigitsAndUnits() {
        IngredientLineParser.setUnits(setOf("غ", "كوب"))
        try {
            val i = p("٤٠٠ غ دقيق")
            assertEquals(400.0, i.quantity!!, 1e-9)
            assertEquals("غ", i.unit)
            assertEquals("دقيق", i.name)
            assertEquals(1.5, p("١٫٥ كوب ماء").quantity!!, 1e-9)
            assertNull(p("ملح").quantity)
        } finally {
            IngredientLineParser.setUnits(units)
        }
    }

    /**
     * Russian notes and sites put the amount behind the name ("Творог, 350 г"). Both shapes
     * are read: behind an explicit separator, and behind a plain space when a known unit
     * follows the number.
     */
    @Test fun trailingAmountBehindTheName() {
        IngredientLineParser.setUnits(setOf("г", "штуки", "столовых ложек", "шт"))
        try {
            p("Творог, 350 г").let {
                assertEquals(350.0, it.quantity!!, 1e-9)
                assertEquals("г", it.unit)
                assertEquals("Творог", it.name)
            }
            p("Куриное яйцо, 2 штуки").let {
                assertEquals(2.0, it.quantity!!, 1e-9)
                assertEquals("штуки", it.unit)
                assertEquals("Куриное яйцо", it.name)
            }
            p("Пшеничная мука, 6 столовых ложек").let {
                assertEquals(6.0, it.quantity!!, 1e-9)
                assertEquals("столовых ложек", it.unit)
                assertEquals("Пшеничная мука", it.name)
            }
            p("Курица 350 г").let {
                assertEquals(350.0, it.quantity!!, 1e-9)
                assertEquals("г", it.unit)
                assertEquals("Курица", it.name)
            }
            // A bare number is an amount only behind an explicit separator.
            assertEquals(2.0, p("Яйцо, 2").quantity!!, 1e-9)
            assertEquals("Яйцо", p("Яйцо, 2").name)
            assertNull(p("Яйцо 2").quantity)
            assertEquals("Яйцо 2", p("Яйцо 2").name)
        } finally {
            IngredientLineParser.setUnits(units)
        }
    }

    /** Percentages and names that merely contain digits must stay whole names. */
    @Test fun trailingNumbersThatAreNotAmounts() {
        assertNull(p("Сыр 50%").quantity)
        assertEquals("Сыр 50%", p("Сыр 50%").name)
        assertNull(p("Молоко 3,2 %").quantity)
        assertEquals("Молоко 3,2 %", p("Молоко 3,2 %").name)
    }

    /** The editor's unit autocomplete: "ч" → spoons, "ст" → spoons and glass. */
    @Test fun unitSuggestionsFollowTypedLetters() {
        val originalUnits = IngredientLineParser.activeUnits
        val originalSuggestions = IngredientLineParser.activeUnitSuggestions
        try {
            IngredientLineParser.setUnits(
                setOf("ч. л.", "чайная ложка", "ст. л.", "столовая ложка", "стакан", "г"),
                listOf("ч. л.", "чайная ложка", "ст. л.", "столовая ложка", "стакан", "г"),
            )
            assertEquals(listOf("ч. л.", "чайная ложка"), IngredientLineParser.suggestUnits("ч"))
            assertEquals(listOf("ч. л.", "чайная ложка"), IngredientLineParser.suggestUnits(" Ч "))
            assertEquals(
                listOf("ст. л.", "стакан", "столовая ложка"),
                IngredientLineParser.suggestUnits("ст"),
            )
            // A complete entry is not offered back, and a blank query opens no menu.
            assertEquals(emptyList<String>(), IngredientLineParser.suggestUnits("г"))
            assertEquals(emptyList<String>(), IngredientLineParser.suggestUnits(""))
            assertEquals(emptyList<String>(), IngredientLineParser.suggestUnits("xyz"))
        } finally {
            IngredientLineParser.setUnits(originalUnits, originalSuggestions)
        }
    }
}
