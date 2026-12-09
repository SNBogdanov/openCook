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

import com.food.opencook.util.TagSuggestions
import org.junit.Assert.assertEquals
import org.junit.Test

class TagSuggestionsTest {

    private val existing = listOf("Быстро", "vegetarian", "Завтрак", "dessert", "вегетарианское")

    @Test
    fun `empty draft offers existing tags without the ones already on the recipe`() {
        assertEquals(
            listOf("Быстро", "vegetarian", "Завтрак"),
            TagSuggestions.suggest(existing, current = listOf("dessert"), draft = "", limit = 3),
        )
    }

    @Test
    fun `typing filters case-insensitively`() {
        assertEquals(
            listOf("vegetarian"),
            TagSuggestions.suggest(existing, current = emptyList(), draft = "VEG"),
        )
        assertEquals(
            listOf("Завтрак"),
            TagSuggestions.suggest(existing, current = emptyList(), draft = "завт"),
        )
    }

    @Test
    fun `only the segment after the last comma is the typed token`() {
        assertEquals(
            listOf("dessert"),
            TagSuggestions.suggest(existing, current = emptyList(), draft = "быстро, des"),
        )
    }

    @Test
    fun `tags already added are not suggested even with different casing`() {
        assertEquals(
            emptyList<String>(),
            TagSuggestions.suggest(existing, current = listOf("VEGETARIAN"), draft = "vege"),
        )
    }
}
