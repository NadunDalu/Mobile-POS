package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PointOfSale
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.backup.MaintenanceWorker
import com.example.license.LicenceState
import com.example.license.ReadOnlyReason
import com.example.ui.components.NoticeBar
import com.example.ui.components.ReceiptModalDialog
import com.example.ui.components.licenceWarning
import com.example.ui.screens.ActivationScreen
import com.example.ui.screens.BackupScreen
import com.example.ui.screens.CategoryManagementScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.PosScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SwiftTillTheme
import com.example.util.Formatters
import com.example.viewmodel.BackupViewModel
import com.example.viewmodel.SwiftTillViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MaintenanceWorker.schedule(applicationContext)
        setContent {
            SwiftTillTheme {
                SwiftTillRootApp()
            }
        }
    }
}

private object Routes {
    const val DASHBOARD = "dashboard"
    const val POS = "pos"
    const val INVENTORY_BASE = "inventory"
    const val INVENTORY_ROUTE = "inventory?lowStock={lowStock}"
    const val CATEGORIES = "categories"
    const val HISTORY = "history"
    const val REPORTS = "reports"
    const val SETTINGS = "settings"
    const val BACKUPS = "backups"
    const val ARCHIVE = "archive"

    fun inventory(lowStock: Boolean = false) = "$INVENTORY_BASE?lowStock=$lowStock"
}

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val primaryTabs = listOf(
    NavTab(Routes.DASHBOARD, "Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    NavTab(Routes.POS, "Billing", Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale, "nav_pos"),
    NavTab(Routes.INVENTORY_BASE, "Stock", Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_stock"),
    NavTab(Routes.HISTORY, "History", Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong, "nav_history"),
    NavTab(Routes.REPORTS, "Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment, "nav_reports")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwiftTillRootApp(
    viewModel: SwiftTillViewModel = viewModel(),
    backupViewModel: BackupViewModel = viewModel()
) {
    val licenceState by viewModel.licenceState.collectAsStateWithLifecycle()
    val licenceRequest by viewModel.licenceRequest.collectAsStateWithLifecycle()
    val backupStatus by backupViewModel.status.collectAsStateWithLifecycle()
    var showActivation by rememberSaveable { mutableStateOf(false) }
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val settings by viewModel.businessSettings.collectAsStateWithLifecycle()
    val products by viewModel.products.collectAsStateWithLifecycle()
    val categoryEntities by viewModel.categoryEntities.collectAsStateWithLifecycle()
    val lowStockProducts by viewModel.lowStockProducts.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val allBills by viewModel.allBills.collectAsStateWithLifecycle()
    val todaySummary by viewModel.todaySummary.collectAsStateWithLifecycle()
    val todayStartMs by viewModel.todayStartMs.collectAsStateWithLifecycle()
    val cartState by viewModel.cartState.collectAsStateWithLifecycle()
    val completedBillModal by viewModel.completedBillModal.collectAsStateWithLifecycle()
    val discoveredPrinters by viewModel.discoveredPrinters.collectAsStateWithLifecycle()
    val isScanningPrinters by viewModel.isScanningPrinters.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (authState.isLoading || licenceState == LicenceState.Loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val licence = licenceState.currentLicence
    if (licence == null || showActivation) {
        ActivationScreen(
            isConfigured = licenceState != LicenceState.NotConfigured,
            isBusy = licenceRequest.isBusy,
            error = licenceRequest.error,
            initialShopId = licence?.shopId.orEmpty(),
            onActivate = { shopId, code -> viewModel.activateLicence(shopId, code) { showActivation = false } },
            onCancel = if (licence != null) ({ showActivation = false }) else null
        )
        return
    }

    if (!authState.isLoggedIn) {
        LoginScreen(
            authState = authState,
            authError = authError,
            onCreateAccount = { user, pass, confirm, shop ->
                viewModel.createOwnerAccount(user, pass, confirm, shop)
            },
            onLogin = { user, pass ->
                viewModel.login(user, pass)
            },
            onClearError = viewModel::clearAuthError
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.DASHBOARD

    val screenTitle = when {
        currentRoute.startsWith(Routes.POS) -> "POS Billing"
        currentRoute.startsWith(Routes.INVENTORY_BASE) -> "Inventory & Stock"
        currentRoute.startsWith(Routes.CATEGORIES) -> "Category Management"
        currentRoute.startsWith(Routes.HISTORY) -> "Billing History"
        currentRoute.startsWith(Routes.REPORTS) -> "Sales & Profit Reports"
        currentRoute.startsWith(Routes.SETTINGS) -> "Business & Printer Settings"
        currentRoute == Routes.BACKUPS -> "Backups"
        currentRoute == Routes.ARCHIVE -> "Old Bills from Backup"
        else -> settings.shopName
    }

    val isSecondaryScreen = currentRoute.startsWith(Routes.CATEGORIES) || currentRoute.startsWith(Routes.SETTINGS) ||
        currentRoute == Routes.BACKUPS || currentRoute == Routes.ARCHIVE

    fun navigateToTab(route: String) {
        val target = if (route == Routes.INVENTORY_BASE) Routes.inventory(false) else route
        navController.navigate(target) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (currentRoute != Routes.DASHBOARD) {
                    TopAppBar(
                        title = {
                            Text(
                                text = screenTitle,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        navigationIcon = {
                            if (isSecondaryScreen) {
                                IconButton(
                                    onClick = { navController.popBackStack() },
                                    modifier = Modifier.testTag("topbar_back_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                            }
                        },
                        actions = {
                            if (currentRoute.startsWith(Routes.INVENTORY_BASE)) {
                                IconButton(
                                    onClick = { navController.navigate(Routes.CATEGORIES) },
                                    modifier = Modifier.testTag("topbar_categories_button")
                                ) {
                                    Icon(Icons.Default.Category, contentDescription = "Manage Categories")
                                }
                            }
                            if (currentRoute != Routes.SETTINGS) {
                                IconButton(
                                    onClick = { navController.navigate(Routes.SETTINGS) },
                                    modifier = Modifier.testTag("topbar_settings_button")
                                ) {
                                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                                }
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        primaryTabs.forEach { tab ->
                            val selected = currentRoute.startsWith(tab.route)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        primaryTabs.forEach { tab ->
                            val selected = currentRoute.startsWith(tab.route)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val notice = licenceWarning(licenceState)
                    val phoneRemoved = (licenceState as? LicenceState.ReadOnly)?.reason == ReadOnlyReason.PHONE_REMOVED
                    val backupNeedsAttention = backupStatus?.let { !it.hasPassword || it.lastError != null } == true
                    if (notice != null) {
                        NoticeBar(
                            message = notice,
                            actionLabel = if (phoneRemoved) "Activate" else "Check now",
                            isUrgent = licenceState is LicenceState.ReadOnly,
                            onAction = { if (phoneRemoved) showActivation = true else viewModel.checkLicence() }
                        )
                    } else if (backupNeedsAttention && currentRoute == Routes.DASHBOARD) {
                        NoticeBar(
                            message = backupStatus?.lastError ?: "Weekly backups are not set up yet.",
                            actionLabel = "Open backups",
                            isUrgent = false,
                            onAction = { navController.navigate(Routes.BACKUPS) }
                        )
                    }
                    NavHost(
                        navController = navController,
                        startDestination = Routes.DASHBOARD,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(Routes.DASHBOARD) {
                            DashboardScreen(
                                username = authState.username,
                                settings = settings,
                                todaySummary = todaySummary,
                                lowStockProducts = lowStockProducts,
                                totalProductsCount = products.size,
                                onNavigateToPos = { navigateToTab(Routes.POS) },
                                onNavigateToInventory = { lowOnly ->
                                    navController.navigate(Routes.inventory(lowOnly)) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                    }
                                },
                                onNavigateToHistory = { navigateToTab(Routes.HISTORY) },
                                onNavigateToReports = { navigateToTab(Routes.REPORTS) },
                                onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                                onLoadStarterCatalog = viewModel::loadStarterCatalog,
                                onLogout = viewModel::logout
                            )
                        }

                        composable(Routes.POS) {
                            PosScreen(
                                products = products,
                                categories = categories,
                                cartState = cartState,
                                settings = settings,
                                onAddProduct = { viewModel.addToCart(it) },
                                onAddServiceJob = viewModel::addServiceToCart,
                                onUpdateCartLine = viewModel::updateCartLine,
                                onBarcodeScanned = viewModel::handlePosBarcodeScan,
                                onIncrementItem = viewModel::incrementCartItem,
                                onDecrementItem = viewModel::decrementCartItem,
                                onRemoveItem = viewModel::removeFromCart,
                                onSetItemDiscount = viewModel::setItemDiscount,
                                onSetCartDiscount = viewModel::setCartDiscount,
                                onSetPaymentMethod = viewModel::setPaymentMethod,
                                onSetCashTenderedText = viewModel::setCashTenderedText,
                                onClearCart = viewModel::clearCart,
                                onCompleteCheckout = { viewModel.completeCheckout() },
                                onNavigateToInventory = { navigateToTab(Routes.INVENTORY_BASE) }
                            )
                        }

                        composable(
                            route = Routes.INVENTORY_ROUTE,
                            arguments = listOf(
                                navArgument("lowStock") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { entry ->
                            val lowOnly = entry.arguments?.getBoolean("lowStock") ?: false
                            InventoryScreen(
                                products = products,
                                categoryEntities = categoryEntities,
                                settings = settings,
                                initialLowStockOnly = lowOnly,
                                previewNextProductId = viewModel::previewNextProductId,
                                findProductByBarcode = viewModel::findProductByBarcode,
                                onRegisterNewProduct = viewModel::registerNewProduct,
                                onUpdateProduct = viewModel::updateProduct,
                                onDeleteProduct = viewModel::deleteProduct,
                                onRefillStock = viewModel::refillStock,
                                onLoadStarterCatalog = viewModel::loadStarterCatalog,
                                onLoadStarterServices = viewModel::loadStarterServices,
                                onNavigateToCategories = { navController.navigate(Routes.CATEGORIES) },
                                onNotify = viewModel::emitMessage
                            )
                        }

                        composable(Routes.CATEGORIES) {
                            CategoryManagementScreen(
                                categories = categoryEntities,
                                products = products,
                                onCreateCategory = viewModel::createCategory,
                                onUpdateCategory = viewModel::updateCategory,
                                onDeleteCategory = viewModel::deleteCategory
                            )
                        }

                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                allBills = allBills,
                                settings = settings,
                                todayStartMs = todayStartMs,
                                onPrintReceipt = viewModel::printReceipt,
                                onVoidBill = { billId -> viewModel.voidBill(billId) }
                            )
                        }

                        composable(Routes.REPORTS) {
                            ReportsScreen(
                                allBills = allBills,
                                products = products,
                                settings = settings,
                                todayStartMs = todayStartMs,
                                onNotify = viewModel::emitMessage
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                username = authState.username,
                                settings = settings,
                                printerManager = viewModel.printerManager,
                                discoveredPrinters = discoveredPrinters,
                                isScanningPrinters = isScanningPrinters,
                                onSaveSettings = viewModel::saveBusinessSettings,
                                onSelectPrinter = viewModel::selectPrinter,
                                onUpdatePrinterWidth = viewModel::updatePrinterWidth,
                                onTestPrint = viewModel::testPrint,
                                onLoadPairedPrinters = viewModel::loadPairedPrinters,
                                onStartScan = viewModel::startPrinterScan,
                                onStopScan = viewModel::stopPrinterScan,
                                onChangePassword = viewModel::changePassword,
                                onLogout = viewModel::logout,
                                licenceState = licenceState,
                                isCheckingLicence = licenceRequest.isBusy,
                                onCheckLicence = viewModel::checkLicence,
                                onOpenBackups = { navController.navigate(Routes.BACKUPS) }
                            )
                        }

                        composable(Routes.BACKUPS) {
                            BackupScreen(
                                viewModel = backupViewModel,
                                backupEmail = licence.backupEmail,
                                onNotify = viewModel::emitMessage,
                                onShowArchive = { navController.navigate(Routes.ARCHIVE) }
                            )
                        }

                        composable(Routes.ARCHIVE) {
                            val archive by backupViewModel.archive.collectAsStateWithLifecycle()
                            Column {
                                Text(
                                    archive?.let { "Viewing the backup from ${Formatters.dateTime(it.createdAt)}. Your current records are not changed." }
                                        ?: "This backup is closed. Go back and open it again.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                                HistoryScreen(
                                    allBills = archive?.bills.orEmpty(),
                                    settings = settings,
                                    todayStartMs = todayStartMs,
                                    onPrintReceipt = viewModel::printReceipt,
                                    onVoidBill = null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    completedBillModal?.let { billWithItems ->
        ReceiptModalDialog(
            billWithItems = billWithItems,
            settings = settings,
            allowVoid = false,
            onPrintThermal = { viewModel.printReceipt(billWithItems) },
            onDismiss = viewModel::dismissCompletedBillModal
        )
    }
}
