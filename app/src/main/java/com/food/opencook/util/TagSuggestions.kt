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

package com.food.opencook.util

/**
 * Filters the household's existing tags down to what the tag editor should offer.
 *
 * The add field accepts comma-separated input ("quick, vegetarian"), so only the segment
 * after the last comma is the text being typed; an empty segment means "show what exists".
 * Tags already on the recipe, and duplicates in a different case, are left out.
 */
object TagSuggestions {

    fun suggest(
        existing: List<String>,
        current: Collection<String>,
        draft: String,
        limit: Int = 8,
    ): List<String> {
        val taken = current.mapTo(HashSet()) { it.trim().lowercase() }
        val typed = draft.substringAfterLast(',').trim()
        return existing.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { it.lowercase() !in taken }
            .filter { typed.isEmpty() || it.contains(typed, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .take(limit)
            .toList()
    }
}
