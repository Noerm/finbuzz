package com.normans.financetracker.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.normans.financetracker.R
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object AccountsRoute
@Serializable data object AddRoute
@Serializable data object SettingsRoute
@Serializable data class AccountDetailRoute(val id: String)
@Serializable data object AddAccountRoute
@Serializable data class EditAccountRoute(val id: String)
@Serializable data class DetailRoute(val id: String, val fromAccount: Boolean = false)
@Serializable data class EditRoute(val id: String)
@Serializable data object CurrencyPickerRoute
@Serializable data object CategoriesRoute
@Serializable data class ImportRoute(val uri: String)
@Serializable data object PaymentAppsRoute
@Serializable data object NeedsReviewRoute
@Serializable data class SaveFromNotificationRoute(val itemId: String)

/** Bottom navigation tabs (UI.md §P2.0): visible on the four tab roots only. */
enum class Tab(val route: Any, @param:StringRes val label: Int, val icon: ImageVector) {
    HOME(HomeRoute, R.string.tab_home, Icons.Outlined.Home),
    ACCOUNTS(AccountsRoute, R.string.tab_accounts, Icons.Outlined.AccountBalanceWallet),
    ADD(AddRoute, R.string.tab_add, Icons.Outlined.AddCircleOutline),
    SETTINGS(SettingsRoute, R.string.tab_settings, Icons.Outlined.Settings),
}
