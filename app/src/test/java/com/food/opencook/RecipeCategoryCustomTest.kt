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

import com.food.opencook.ui.recipes.countCategories
import com.food.opencook.util.RecipeCategories
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Household-defined categories ride in the same `category` column as the built-in keys. */
class RecipeCategoryCustomTest {

    private val own = RecipeCategories.CustomCategory("custom:abc", "Воскресный обед")

    @After
    fun restore() = RecipeCategories.setCustom(emptyList())

    @Test
    fun `custom keys survive a stored round-trip in display order`() {
        RecipeCategories.setCustom(listOf(own))
        val stored = RecipeCategories.toStored(listOf("custom:abc", "soup"))
        assertEquals("soup\ncustom:abc", stored)
        assertEquals(listOf("soup", "custom:abc"), RecipeCategories.fromStored(stored))
    }

    @Test
    fun `toggle keeps built-ins and the household's own apart`() {
        RecipeCategories.setCustom(listOf(own))
        val withCustom = RecipeCategories.toggle("soup", "custom:abc")
        assertEquals("soup\ncustom:abc", withCustom)
        assertEquals("custom:abc", RecipeCategories.toggle(withCustom, "soup"))
        assertEquals("soup", RecipeCategories.toggle(withCustom, "custom:abc"))
    }

    @Test
    fun `a key deleted on another device is preserved, not rewritten away`() {
        // The category is gone from this device's list (e.g. the delete has not synced yet),
        // but a recipe message still carries the key: it must not be silently dropped.
        RecipeCategories.setCustom(emptyList())
        assertEquals(listOf("custom:gone"), RecipeCategories.fromStored("custom:gone"))
        assertEquals("custom:gone", RecipeCategories.toStored(listOf("custom:gone")))
    }

    @Test
    fun `all keys start with the eight built-ins and end with the household's own`() {
        RecipeCategories.setCustom(listOf(own))
        val all = RecipeCategories.allKeys()
        assertEquals(RecipeCategories.KEYS, all.take(RecipeCategories.KEYS.size))
        assertEquals("custom:abc", all.last())
        assertTrue("custom:abc".startsWith(RecipeCategories.CUSTOM_PREFIX))
        assertFalse(RecipeCategories.isBuiltIn("custom:abc"))
        assertTrue(RecipeCategories.isBuiltIn("soup"))
    }

    @Test
    fun `filters offer only categories the library actually uses`() {
        RecipeCategories.setCustom(listOf(own))
        val options = countCategories(
            sequenceOf("soup", "soup\ncustom:abc", null, "", "other"),
        )
        assertEquals(setOf("soup", "custom:abc", "other"), options.map { it.key }.toSet())
        assertEquals(2, options.first { it.key == "soup" }.count)
        assertEquals(1, options.first { it.key == "custom:abc" }.count)
    }
}
