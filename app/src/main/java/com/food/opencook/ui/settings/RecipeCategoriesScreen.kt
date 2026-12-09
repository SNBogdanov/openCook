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

package com.food.opencook.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.food.opencook.R
import com.food.opencook.util.RecipeCategories
import com.food.opencook.ui.theme.Spacing

/**
 * The household's recipe categories: the eight built-ins (fixed — imports, the AI and the
 * planner rely on their keys) plus the family's own, which sync as a household setting.
 *
 * A custom category's key is a UUID, so renaming only changes the label and never rewrites
 * a single recipe. Deleting one strips it from every recipe (and syncs that), so nothing is
 * left pointing at a category the pickers no longer show.
 */
@Composable
fun RecipeCategoriesScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val custom by viewModel.recipeCategories.collectAsStateWithLifecycle()
    val builtInLabels = RecipeCategories.KEYS.map { stringResource(RecipeCategories.labelRes(it)) }
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<RecipeCategories.CustomCategory?>(null) }
    var deleting by remember { mutableStateOf<RecipeCategories.CustomCategory?>(null) }

    val taken: (String, String?) -> Boolean = { value, exceptKey ->
        val v = value.trim()
        v.isNotEmpty() && (
            builtInLabels.any { it.equals(v, ignoreCase = true) } ||
                custom.any { it.key != exceptKey && it.label.equals(v, ignoreCase = true) }
            )
    }

    if (adding) {
        CategoryNameDialog(
            title = stringResource(R.string.recipe_categories_add),
            initial = "",
            isTaken = { taken(it, null) },
            onConfirm = {
                viewModel.addRecipeCategory(it)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
    renaming?.let { category ->
        CategoryNameDialog(
            title = stringResource(R.string.recipe_categories_rename),
            initial = category.label,
            isTaken = { taken(it, category.key) },
            onConfirm = {
                viewModel.renameRecipeCategory(category.key, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { category ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.recipe_categories_delete_title)) },
            text = { Text(stringResource(R.string.recipe_categories_delete_text, category.label)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteRecipeCategory(category.key)
                        deleting = null
                    },
                ) {
                    Text(
                        stringResource(R.string.recipe_categories_delete_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.processing_cancel))
                }
            },
        )
    }

    SettingsSubScreen(stringResource(R.string.recipe_categories_title), onBack) {
        SettingsIntro(stringResource(R.string.recipe_categories_intro))
        RecipeCategories.KEYS.forEach { key ->
            SettingsRow(
                icon = Icons.Outlined.Category,
                title = stringResource(RecipeCategories.labelRes(key)),
                subtitle = stringResource(R.string.recipe_categories_builtin),
            )
        }
        if (custom.isEmpty()) {
            Text(
                stringResource(R.string.recipe_categories_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
            )
        }
        custom.forEach { category ->
            SettingsRow(
                icon = Icons.Outlined.Category,
                title = category.label,
                onClick = { renaming = category },
                showChevron = true,
                trailing = {
                    IconButton(onClick = { deleting = category }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.recipe_categories_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        }
        OutlinedButton(
            onClick = { adding = true },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screen, vertical = Spacing.md),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.recipe_categories_add))
        }
    }
}

/** Name dialog shared by "add" and "rename"; refuses a label that already exists. */
@Composable
private fun CategoryNameDialog(
    title: String,
    initial: String,
    isTaken: (String) -> Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    val duplicate = value.isNotBlank() && isTaken(value)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(32) },
                    label = { Text(stringResource(R.string.recipe_categories_name)) },
                    singleLine = true,
                    isError = duplicate,
                )
                if (duplicate) {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        stringResource(R.string.recipe_categories_duplicate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank() && !duplicate,
            ) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.processing_cancel))
            }
        },
    )
}
