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

package com.food.opencook.data.recipeimport

import com.food.opencook.data.remote.dto.RecipeDto

/**
 * One-shot hand-off from the "paste text" dialog to the review editor: the dialog parses the
 * text, [put]s the result here and opens the manual draft, whose view model [take]s it and
 * fills the fields. Only one recipe is pending at a time; opening the editor for anything
 * else simply leaves it untouched.
 */
object TextRecipeDraft {

    @Volatile
    private var pending: RecipeDto? = null

    fun put(dto: RecipeDto) {
        pending = dto
    }

    fun take(): RecipeDto? {
        val dto = pending
        pending = null
        return dto
    }
}
