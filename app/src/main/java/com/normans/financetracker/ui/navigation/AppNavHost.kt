package com.normans.financetracker.ui.navigation

import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.normans.financetracker.AppContainer
import com.normans.financetracker.R
import com.normans.financetracker.statement.FileKinds
import com.normans.financetracker.statement.StatementReader
import com.normans.financetracker.ui.MainViewModel
import com.normans.financetracker.ui.UserMessage
import com.normans.financetracker.ui.accounts.AccountDetailScreen
import com.normans.financetracker.ui.accounts.AccountDetailViewModel
import com.normans.financetracker.ui.accounts.AccountFormScreen
import com.normans.financetracker.ui.accounts.AccountFormViewModel
import com.normans.financetracker.ui.accounts.AccountsEvent
import com.normans.financetracker.ui.accounts.AccountsScreen
import com.normans.financetracker.ui.accounts.AccountsViewModel
import com.normans.financetracker.ui.capture.CaptureSection
import com.normans.financetracker.ui.capture.CaptureSettingsViewModel
import com.normans.financetracker.ui.capture.NeedsReviewScreen
import com.normans.financetracker.ui.capture.PaymentAppsScreen
import com.normans.financetracker.ui.capture.PaymentAppsViewModel
import com.normans.financetracker.ui.capture.ReviewBanner
import com.normans.financetracker.ui.capture.ReviewViewModel
import com.normans.financetracker.ui.components.LocalFormatting
import com.normans.financetracker.ui.detail.DetailScreen
import com.normans.financetracker.ui.detail.DetailViewModel
import com.normans.financetracker.ui.form.AddScreen
import com.normans.financetracker.ui.form.EditScreen
import com.normans.financetracker.ui.form.SaveFromNotificationScreen
import com.normans.financetracker.ui.form.TransactionFormViewModel
import com.normans.financetracker.ui.home.HomeScreen
import com.normans.financetracker.ui.home.HomeViewModel
import com.normans.financetracker.ui.settings.CategoriesScreen
import com.normans.financetracker.ui.settings.CategoriesViewModel
import com.normans.financetracker.ui.settings.CurrencyPickerScreen
import com.normans.financetracker.ui.settings.CurrencyPickerViewModel
import com.normans.financetracker.ui.settings.SettingsScreen
import com.normans.financetracker.ui.settings.SettingsViewModel
import com.normans.financetracker.ui.statement.ImportCard
import com.normans.financetracker.ui.statement.ImportResultSheet
import com.normans.financetracker.ui.statement.ImportScreen
import com.normans.financetracker.ui.statement.ImportViewModel
import kotlinx.coroutines.launch
import java.time.YearMonth

private val enabledTabs: List<Tab> = Tab.entries

fun NavController.navigateToTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun saveFailedMessage(storageFull: Boolean) =
    UserMessage(if (storageFull) R.string.msg_storage_full else R.string.msg_save_failed)

@Composable
fun AppNavHost(container: AppContainer, main: MainViewModel) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val dates = LocalFormatting.current.dates
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val onTabRoot = enabledTabs.any { tab -> destination?.hasRoute(tab.route::class) == true }

    LaunchedEffect(main) {
        main.messages.collect { snackbar.showSnackbar(resources.getString(it.text)) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (onTabRoot) {
                NavigationBar {
                    enabledTabs.forEach { tab ->
                        val selected = destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { TabLabel(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = HomeRoute,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            composable<HomeRoute> {
                val vm: HomeViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer {
                            HomeViewModel(container.ledger, container.settings, main.selectedMonth) { container.time.currentMonth() }
                        }
                    },
                )
                val state by vm.state.collectAsStateWithLifecycle()
                val highlight by main.highlightId.collectAsStateWithLifecycle()
                // "Fully drawn" in logcat marks the visible Summary for the cold-start check (PRD §13).
                ReportDrawnWhen { !state.loading }
                val reviewCount by container.reviews.count().collectAsStateWithLifecycle(0)
                HomeScreen(
                    banner = if (reviewCount > 0) {
                        { ReviewBanner(reviewCount, onClick = { nav.navigate(NeedsReviewRoute) }) }
                    } else {
                        null
                    },
                    state = state,
                    highlightId = highlight,
                    onPreviousMonth = main::previousMonth,
                    onNextMonth = main::nextMonth,
                    onToday = main::goToToday,
                    onFilter = vm::setFilter,
                    onRetry = vm::retry,
                    onAddInMonth = {
                        main.requestAddInSelectedMonth()
                        nav.navigateToTab(AddRoute)
                    },
                    onOpenTransaction = { nav.navigate(DetailRoute(it)) },
                    onHighlightShown = main::consumeHighlight,
                )
                val importResult by main.importResult.collectAsStateWithLifecycle()
                importResult?.let { result ->
                    ImportResultSheet(result, onMonth = main::selectMonth, onDone = main::consumeImportResult)
                }
            }
            composable<AccountsRoute> {
                val vm: AccountsViewModel = viewModel(
                    factory = viewModelFactory { initializer { AccountsViewModel(container.accounts) } },
                )
                val state by vm.state.collectAsStateWithLifecycle()
                LaunchedEffect(vm) {
                    vm.events.collect { event ->
                        when (event) {
                            AccountsEvent.Restored -> main.post(UserMessage(R.string.account_restored))
                            AccountsEvent.NotFound -> main.post(UserMessage(R.string.account_not_found))
                            is AccountsEvent.RestoreFailed -> main.post(
                                UserMessage(
                                    if (event.storageFull) R.string.msg_storage_full else R.string.account_update_failed,
                                ),
                            )
                        }
                    }
                }
                AccountsScreen(
                    state = state,
                    onAddAccount = { nav.navigate(AddAccountRoute) },
                    onOpenAccount = { nav.navigate(AccountDetailRoute(it)) },
                    onRetry = vm::retry,
                    onRestoreAccount = vm::restore,
                )
            }
            composable<AccountDetailRoute> { entry ->
                val id = entry.toRoute<AccountDetailRoute>().id
                val vm: AccountDetailViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { AccountDetailViewModel(id, container.accounts, container.installedApps) }
                    },
                )
                AccountDetailScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onEdit = { nav.navigate(EditAccountRoute(it)) },
                    onOpenTransaction = { nav.navigate(DetailRoute(it, fromAccount = true)) },
                    onBackToAccounts = { nav.popBackStack(AccountsRoute, inclusive = false) },
                    onMessage = { text -> scope.launch { snackbar.showSnackbar(text) } },
                )
            }
            composable<AddAccountRoute> {
                val vm: AccountFormViewModel = viewModel(factory = accountFormFactory(container, editId = null))
                AccountFormScreen(
                    vm = vm,
                    onSaved = {
                        main.post(UserMessage(R.string.msg_saved))
                        nav.popBackStack()
                    },
                    onNotFound = { nav.popBackStack() },
                    onSaveFailed = { main.post(saveFailedMessage(it)) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable<EditAccountRoute> { entry ->
                val id = entry.toRoute<EditAccountRoute>().id
                val vm: AccountFormViewModel = viewModel(factory = accountFormFactory(container, editId = id))
                AccountFormScreen(
                    vm = vm,
                    onSaved = {
                        main.post(UserMessage(R.string.msg_saved))
                        nav.popBackStack()
                    },
                    onNotFound = {
                        main.post(UserMessage(R.string.account_not_found))
                        nav.popBackStack(AccountsRoute, inclusive = false)
                    },
                    onSaveFailed = { main.post(saveFailedMessage(it)) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable<AddRoute> {
                val vm: TransactionFormViewModel = viewModel(factory = formFactory(container, editId = null))
                val prefill by main.addPrefill.collectAsStateWithLifecycle()
                // System picker, no storage permission; the read grant is used once (UI.md §5.1).
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) nav.navigate(ImportRoute(uri.toString()))
                }
                val pickerRequested by main.pickerRequested.collectAsStateWithLifecycle()
                LaunchedEffect(pickerRequested) {
                    if (pickerRequested) {
                        main.consumePickerRequest()
                        picker.launch(FileKinds.PICKER_MIME_TYPES)
                    }
                }
                AddScreen(
                    importCard = { ImportCard(onClick = { picker.launch(FileKinds.PICKER_MIME_TYPES) }) },
                    vm = vm,
                    prefillDate = prefill,
                    onPrefillConsumed = main::consumeAddPrefill,
                    onSaved = { tx ->
                        main.showSaved(YearMonth.from(tx.localDate), tx.id)
                        main.post(UserMessage(R.string.msg_saved))
                        nav.navigateToTab(HomeRoute)
                    },
                    onSavedBalanceUnchanged = { tx ->
                        main.showSaved(YearMonth.from(tx.localDate), tx.id)
                        main.post(UserMessage(R.string.msg_saved_balance_unchanged))
                        nav.navigateToTab(HomeRoute)
                    },
                    onSaveFailed = { main.post(saveFailedMessage(it)) },
                    onLeave = { nav.navigateToTab(HomeRoute) },
                )
            }
            composable<DetailRoute> { entry ->
                val route = entry.toRoute<DetailRoute>()
                val id = route.id
                val fromAccount = route.fromAccount
                val vm: DetailViewModel = viewModel(
                    factory = viewModelFactory { initializer { DetailViewModel(id, container.ledger, container.accounts) } },
                )
                DetailScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onEdit = { nav.navigate(EditRoute(it)) },
                    onDeleted = { month ->
                        main.post(UserMessage(R.string.msg_deleted))
                        if (fromAccount) {
                            nav.popBackStack()
                        } else {
                            main.selectMonth(month)
                            nav.popBackStack(HomeRoute, inclusive = false)
                        }
                    },
                    onDeleteFailed = { main.post(UserMessage(R.string.msg_delete_failed)) },
                    onBackToHome = {
                        if (fromAccount) {
                            nav.popBackStack()
                        } else {
                            nav.popBackStack(HomeRoute, inclusive = false)
                        }
                    },
                    onMessage = { text -> scope.launch { snackbar.showSnackbar(text) } },
                )
            }
            composable<ImportRoute> { entry ->
                val uri = entry.toRoute<ImportRoute>().uri.toUri()
                val resolver = LocalContext.current.contentResolver
                val locale = LocalConfiguration.current.locales[0]
                val vm: ImportViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer {
                            ImportViewModel(
                                readFile = { StatementReader(resolver).read(uri) },
                                imports = container.imports,
                                settings = container.settings,
                                time = container.time,
                                locale = locale,
                                pdf = container.pdfOpener,
                                layouts = container.layouts,
                            )
                        }
                    },
                )
                val categories by container.categories.categories().collectAsStateWithLifecycle(emptyList())
                ImportScreen(
                    vm = vm,
                    categories = categories,
                    onExit = { nav.popBackStack() },
                    onChooseAnother = {
                        nav.popBackStack()
                        main.requestPicker()
                    },
                    onEnterByHand = { nav.popBackStack() },
                    onSaved = { result ->
                        main.showImportResult(result)
                        nav.popBackStack()
                        nav.navigateToTab(HomeRoute)
                    },
                )
            }
            composable<SettingsRoute> {
                val vm: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(container.settings) } })
                SettingsScreen(
                    vm = vm,
                    onOpenCurrency = { nav.navigate(CurrencyPickerRoute) },
                    onOpenCategories = { nav.navigate(CategoriesRoute) },
                    onFailure = main::post,
                    captureSection = {
                        val capture: CaptureSettingsViewModel = viewModel(
                            factory = viewModelFactory {
                                initializer { CaptureSettingsViewModel(container.settings, container.reviews, container.notificationAccess) }
                            },
                        )
                        CaptureSection(
                            vm = capture,
                            onOpenApps = { nav.navigate(PaymentAppsRoute) },
                            onOpenReview = { nav.navigate(NeedsReviewRoute) },
                            onFailure = main::post,
                        )
                    },
                )
            }
            composable<PaymentAppsRoute> {
                val vm: PaymentAppsViewModel = viewModel(
                    factory = viewModelFactory { initializer { PaymentAppsViewModel(container.settings, container.installedApps) } },
                )
                PaymentAppsScreen(vm = vm, onBack = { nav.popBackStack() }, onFailure = main::post)
            }
            composable<NeedsReviewRoute> {
                val vm: ReviewViewModel = viewModel(
                    factory = viewModelFactory { initializer { ReviewViewModel(container.reviews, container.time) } },
                )
                NeedsReviewScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onSave = { nav.navigate(SaveFromNotificationRoute(it)) },
                )
            }
            composable<SaveFromNotificationRoute> { entry ->
                val itemId = entry.toRoute<SaveFromNotificationRoute>().itemId
                val vm: TransactionFormViewModel = viewModel(factory = formFactory(container, editId = null, reviewItemId = itemId))
                SaveFromNotificationScreen(
                    vm = vm,
                    onSaved = { tx ->
                        scope.launch { snackbar.showSnackbar(resources.getString(R.string.review_saved, dates.month(YearMonth.from(tx.localDate)))) }
                        nav.popBackStack()
                    },
                    onSavedBalanceUnchanged = { tx ->
                        scope.launch {
                            snackbar.showSnackbar(
                                resources.getString(R.string.review_saved_balance_unchanged, dates.month(YearMonth.from(tx.localDate))),
                            )
                        }
                        nav.popBackStack()
                    },
                    onSaveFailed = { main.post(saveFailedMessage(it)) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable<CurrencyPickerRoute> {
                val vm: CurrencyPickerViewModel = viewModel(
                    factory = viewModelFactory { initializer { CurrencyPickerViewModel(container.settings, container.ledger, container.accounts) } },
                )
                CurrencyPickerScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onDone = { nav.popBackStack() },
                    onFailed = { main.post(UserMessage(R.string.msg_setting_failed)) },
                )
            }
            composable<CategoriesRoute> {
                val vm: CategoriesViewModel = viewModel(factory = viewModelFactory { initializer { CategoriesViewModel(container.categories) } })
                CategoriesScreen(vm = vm, onBack = { nav.popBackStack() }, onFailure = main::post)
            }
            composable<EditRoute> { entry ->
                val id = entry.toRoute<EditRoute>().id
                val vm: TransactionFormViewModel = viewModel(factory = formFactory(container, editId = id))
                EditScreen(
                    vm = vm,
                    onDone = {
                        main.post(UserMessage(R.string.msg_saved))
                        nav.popBackStack()
                    },
                    onDoneBalanceUnchanged = {
                        main.post(UserMessage(R.string.msg_saved_balance_unchanged))
                        nav.popBackStack()
                    },
                    onSaveFailed = { main.post(saveFailedMessage(it)) },
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
}

private fun formFactory(container: AppContainer, editId: String?, reviewItemId: String? = null) = viewModelFactory {
    initializer {
        val handle: SavedStateHandle = createSavedStateHandle()
        TransactionFormViewModel(
            editId, handle, container.ledger, container.settings, container.categories, container.time,
            reviewItemId = reviewItemId,
            reviews = container.reviews,
            accounts = container.accounts,
        )
    }
}

private fun accountFormFactory(container: AppContainer, editId: String?) = viewModelFactory {
    initializer {
        val handle: SavedStateHandle = createSavedStateHandle()
        AccountFormViewModel(
            editId = editId,
            handle = handle,
            accounts = container.accounts,
            settings = container.settings,
            installedApps = container.installedApps,
            time = container.time,
        )
    }
}

/** With four tabs, "Accounts" breaks mid-word above this text scale, so the bar's labels stop growing there. */
private const val MAX_TAB_FONT_SCALE = 1.5f

@Composable
private fun TabLabel(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_TAB_FONT_SCALE))) {
        Text(text, maxLines = 1)
    }
}
