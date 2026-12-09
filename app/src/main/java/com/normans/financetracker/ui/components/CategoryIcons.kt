package com.normans.financetracker.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Work
import androidx.compose.ui.graphics.vector.ImageVector
import com.normans.financetracker.domain.TxSource

/** Icons follow the category's stable seed key, so a renamed category keeps its icon. */
object CategoryIcons {
    fun forKey(seedKey: String?): ImageVector = when (seedKey) {
        "expense.food" -> Icons.Outlined.Restaurant
        "expense.transport" -> Icons.Outlined.DirectionsBus
        "expense.groceries" -> Icons.Outlined.ShoppingCart
        "expense.housing" -> Icons.Outlined.Home
        "expense.utilities" -> Icons.Outlined.Bolt
        "expense.health" -> Icons.Outlined.LocalHospital
        "expense.entertainment" -> Icons.Outlined.Movie
        "expense.shopping" -> Icons.Outlined.ShoppingBag
        "expense.education" -> Icons.Outlined.School
        "income.salary" -> Icons.Outlined.Work
        "income.freelance" -> Icons.Outlined.Laptop
        "income.gift" -> Icons.Outlined.CardGiftcard
        "income.refund" -> Icons.AutoMirrored.Outlined.Undo
        "income.interest" -> Icons.Outlined.Savings
        "expense.other", "income.other" -> Icons.Outlined.Category
        else -> Icons.Outlined.Receipt
    }

    fun forSource(source: TxSource): ImageVector = when (source) {
        TxSource.MANUAL -> Icons.Outlined.EditNote
        TxSource.IMPORT -> Icons.Outlined.Description
        TxSource.NOTIFICATION -> Icons.Outlined.Notifications
    }
}
