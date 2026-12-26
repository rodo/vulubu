package org.quiedeville.vulubu.ui.navigation

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.AppContainer
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.ui.add.AddWorkScreen
import org.quiedeville.vulubu.ui.add.AddWorkViewModel
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.quiedeville.vulubu.ui.add.GmsScanner
import org.quiedeville.vulubu.ui.add.ManualWorkScreen
import org.quiedeville.vulubu.ui.auth.AuthViewModel
import org.quiedeville.vulubu.ui.auth.ForgotPasswordScreen
import org.quiedeville.vulubu.ui.auth.LoginScreen
import org.quiedeville.vulubu.ui.auth.RegisterScreen
import org.quiedeville.vulubu.ui.entries.EntryListScreen
import org.quiedeville.vulubu.ui.entries.EntryListViewModel
import org.quiedeville.vulubu.ui.entry.EntryDetailScreen
import org.quiedeville.vulubu.ui.entry.EntryFormScreen
import org.quiedeville.vulubu.ui.entry.EntryFormViewModel

@Composable
fun VulubuNavHost(
    container: AppContainer,
    versionName: String,
    navController: NavHostController = rememberNavController(),
    scanner: BarcodeScanner = GmsScanner
) {
    val loggedIn by container.tokens.isLoggedIn.collectAsState()
    // Logged out (by the user, or because the session expired): back to the login screen.
    LaunchedEffect(loggedIn) {
        val current = navController.currentDestination?.route ?: return@LaunchedEffect
        val onAuthScreen = current in setOf(Routes.LOGIN, Routes.REGISTER, Routes.FORGOT)
        if (!loggedIn && !onAuthScreen) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) }
        }
    }

    NavHost(
        navController = navController,
        startDestination = if (loggedIn) Routes.ENTRIES else Routes.LOGIN
    ) {
        composable(Routes.LOGIN) {
            val vm = viewModel { AuthViewModel(container.auth) }
            val state by vm.state.collectAsState()
            LaunchedEffect(loggedIn) {
                if (loggedIn) navController.navigate(Routes.ENTRIES) { popUpTo(0) }
            }
            LoginScreen(
                state,
                versionName,
                onLogin = vm::login,
                onResend = vm::resendVerification,
                onRegister = { navController.navigate(Routes.REGISTER) },
                onForgot = { navController.navigate(Routes.FORGOT) }
            )
        }
        composable(Routes.REGISTER) {
            val vm = viewModel { AuthViewModel(container.auth) }
            val state by vm.state.collectAsState()
            RegisterScreen(state, onRegister = vm::register, onBack = {
                navController.popBackStack()
            })
        }
        composable(Routes.FORGOT) {
            val vm = viewModel { AuthViewModel(container.auth) }
            val state by vm.state.collectAsState()
            ForgotPasswordScreen(state, onSend = vm::resetPassword, onBack = {
                navController.popBackStack()
            })
        }
        composable(Routes.ENTRIES) {
            val vm =
                viewModel {
                    EntryListViewModel(container.entries, container.auth, container::requestSync)
                }
            val state by vm.state.collectAsState()
            EntryListScreen(
                state,
                versionName,
                onQuery = vm::update,
                onAdd = { type -> navController.navigate(Routes.add(type?.apiValue)) },
                onOpen = { id -> navController.navigate(Routes.entry(id)) },
                onSync = vm::refresh,
                onLogout = vm::logout
            )
        }
        composable(
            Routes.ADD,
            arguments = listOf(
                navArgument("type") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue =
                        null
                }
            )
        ) { entry ->
            val initial = entry.arguments?.getString("type")?.let(WorkType::fromApiValue)
            val vm = viewModel { AddWorkViewModel(container.catalog, initial) }
            val state by vm.state.collectAsState()
            val context = LocalContext.current
            val unavailable = stringResource(R.string.scan_unavailable)
            LaunchedEffect(state.picked) {
                state.picked?.let { workId ->
                    vm.consumePicked()
                    navController.navigate(Routes.newEntry(workId)) { popUpTo(Routes.ENTRIES) }
                }
            }
            AddWorkScreen(
                state,
                onType = vm::chooseType,
                onSearch = vm::search,
                onIsbn = vm::searchIsbn,
                onScan = {
                    scanner.scan(context, vm::scanned) {
                        Toast.makeText(context, unavailable, Toast.LENGTH_LONG).show()
                    }
                },
                onPickWork = vm::pick,
                onPickCandidate = vm::pick,
                onManual = { type -> navController.navigate(Routes.manual(type.apiValue)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.MANUAL,
            arguments = listOf(
                navArgument("type") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val type = WorkType.fromApiValue(entry.arguments?.getString("type") ?: "book")
            val scope = rememberCoroutineScope()
            var saving by remember { mutableStateOf(false) }
            ManualWorkScreen(
                type,
                busy = saving,
                onSave = { work ->
                    saving = true
                    scope.launch {
                        val workId = container.catalog.createManual(work)
                        navController.navigate(Routes.newEntry(workId)) { popUpTo(Routes.ENTRIES) }
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.NEW_ENTRY,
            arguments = listOf(
                navArgument("workId") {
                    type =
                        NavType.StringType
                }
            )
        ) { entry ->
            val workId = entry.arguments?.getString("workId")
            val vm =
                viewModel {
                    EntryFormViewModel(
                        container.entries,
                        container.tokens.defaultVisibility,
                        null,
                        workId
                    )
                }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.saved) {
                state.saved?.let { id ->
                    navController.navigate(Routes.entry(id)) { popUpTo(Routes.ENTRIES) }
                }
            }
            EntryFormScreen(state, isNew = true, onEdit = vm::edit, onSave = vm::save, onClose = {
                navController.popBackStack()
            })
        }
        composable(
            Routes.EDIT_ENTRY,
            arguments = listOf(
                navArgument("id") {
                    type =
                        NavType.StringType
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id")
            val vm =
                viewModel {
                    EntryFormViewModel(
                        container.entries,
                        container.tokens.defaultVisibility,
                        id,
                        null
                    )
                }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.saved) {
                if (state.saved != null) navController.popBackStack()
            }
            EntryFormScreen(state, isNew = false, onEdit = vm::edit, onSave = vm::save, onClose = {
                navController.popBackStack()
            })
        }
        composable(
            Routes.ENTRY,
            arguments = listOf(
                navArgument("id") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val item by container.entries.observe(id).collectAsState(initial = null)
            val scope = rememberCoroutineScope()
            EntryDetailScreen(
                item,
                onEdit = { navController.navigate(Routes.editEntry(id)) },
                onDelete = {
                    scope.launch {
                        container.entries.delete(id)
                        navController.popBackStack(Routes.ENTRIES, inclusive = false)
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
    }
}
