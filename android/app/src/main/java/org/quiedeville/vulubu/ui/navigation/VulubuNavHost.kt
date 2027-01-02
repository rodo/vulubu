package org.quiedeville.vulubu.ui.navigation

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.AppContainer
import org.quiedeville.vulubu.BuildConfig
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.ui.add.AddWorkScreen
import org.quiedeville.vulubu.ui.add.AddWorkViewModel
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.quiedeville.vulubu.ui.add.GmsScanner
import org.quiedeville.vulubu.ui.add.ManualWorkScreen
import org.quiedeville.vulubu.ui.auth.AuthViewModel
import org.quiedeville.vulubu.ui.auth.CredentialManagerSignIn
import org.quiedeville.vulubu.ui.auth.ForgotPasswordScreen
import org.quiedeville.vulubu.ui.auth.GoogleSignIn
import org.quiedeville.vulubu.ui.auth.LoginScreen
import org.quiedeville.vulubu.ui.auth.RegisterScreen
import org.quiedeville.vulubu.ui.book.BookDetailsScreen
import org.quiedeville.vulubu.ui.book.BookDetailsViewModel
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.LocalPendingFriendRequests
import org.quiedeville.vulubu.ui.common.LocalPendingRecommendations
import org.quiedeville.vulubu.ui.common.ReportScreen
import org.quiedeville.vulubu.ui.common.ReportTarget
import org.quiedeville.vulubu.ui.common.ReportViewModel
import org.quiedeville.vulubu.ui.common.TopLevel
import org.quiedeville.vulubu.ui.common.myTypes
import org.quiedeville.vulubu.ui.common.orderedTypes
import org.quiedeville.vulubu.ui.common.rememberQuickAdd
import org.quiedeville.vulubu.ui.entries.EntryListScreen
import org.quiedeville.vulubu.ui.entries.EntryListViewModel
import org.quiedeville.vulubu.ui.entry.BorrowedBooksScreen
import org.quiedeville.vulubu.ui.entry.EntryDetailScreen
import org.quiedeville.vulubu.ui.entry.EntryFormScreen
import org.quiedeville.vulubu.ui.entry.EntryFormViewModel
import org.quiedeville.vulubu.ui.entry.LentBooksScreen
import org.quiedeville.vulubu.ui.entry.ShareWork
import org.quiedeville.vulubu.ui.feed.FeedScreen
import org.quiedeville.vulubu.ui.feed.FeedViewModel
import org.quiedeville.vulubu.ui.onboarding.WorkTypesCarousel
import org.quiedeville.vulubu.ui.people.FriendRequestsScreen
import org.quiedeville.vulubu.ui.people.FriendRequestsViewModel
import org.quiedeville.vulubu.ui.people.PeopleMode
import org.quiedeville.vulubu.ui.people.PeopleScreen
import org.quiedeville.vulubu.ui.people.PeopleViewModel
import org.quiedeville.vulubu.ui.profile.ProfileScreen
import org.quiedeville.vulubu.ui.profile.ProfileViewModel
import org.quiedeville.vulubu.ui.rankings.RankingsScreen
import org.quiedeville.vulubu.ui.rankings.RankingsViewModel
import org.quiedeville.vulubu.ui.recommend.InboxScreen
import org.quiedeville.vulubu.ui.recommend.InboxViewModel
import org.quiedeville.vulubu.ui.recommend.RecommendScreen
import org.quiedeville.vulubu.ui.recommend.RecommendViewModel
import org.quiedeville.vulubu.ui.shared.SharedEntryScreen
import org.quiedeville.vulubu.ui.shared.SharedEntryViewModel
import org.quiedeville.vulubu.ui.show.AddPerformanceScreen
import org.quiedeville.vulubu.ui.show.AddPerformanceViewModel
import org.quiedeville.vulubu.ui.show.ShowDetailsScreen
import org.quiedeville.vulubu.ui.show.ShowDetailsViewModel
import org.quiedeville.vulubu.ui.show.ShowFormScreen
import org.quiedeville.vulubu.ui.show.ShowFormViewModel
import org.quiedeville.vulubu.ui.stats.StatsScreen
import org.quiedeville.vulubu.ui.stats.StatsViewModel
import org.quiedeville.vulubu.ui.user.UserScreen
import org.quiedeville.vulubu.ui.user.UserViewModel
import org.quiedeville.vulubu.ui.work.WorkScreen
import org.quiedeville.vulubu.ui.work.WorkViewModel

@Composable
fun VulubuNavHost(
    container: AppContainer,
    versionName: String,
    navController: NavHostController = rememberNavController(),
    scanner: BarcodeScanner = GmsScanner,
    googleSignIn: GoogleSignIn? = BuildConfig.GOOGLE_CLIENT_ID.takeIf { it.isNotBlank() }
        ?.let(::CredentialManagerSignIn),
    sharedText: StateFlow<String?>? = null,
    onSharedTextOpened: () -> Unit = {}
) {
    val loggedIn by container.tokens.isLoggedIn.collectAsState()
    // Issue #17: a video shared from another app opens the add screen, once logged in.
    if (sharedText !=
        null
    ) {
        SharedTextEffect(sharedText, loggedIn, navController, onSharedTextOpened)
    }
    // Logged out (by the user, or because the session expired): back to the login screen.
    LaunchedEffect(loggedIn) {
        val current = navController.currentDestination?.route ?: return@LaunchedEffect
        val onAuthScreen = current in setOf(Routes.LOGIN, Routes.REGISTER, Routes.FORGOT)
        if (!loggedIn && !onAuthScreen) {
            navController.navigate(Routes.LOGIN) { popUpTo(0) }
        }
    }

    // SOC-10 and SOC-11: the badges of pending recommendations and friend requests, refreshed
    // each time the app comes back (no push).
    val pending by container.social.pendingRecommendations.collectAsState()
    val friendRequests by container.social.pendingFriendRequests.collectAsState()
    val badgeScope = rememberCoroutineScope()
    LifecycleResumeEffect(loggedIn) {
        if (loggedIn) badgeScope.launch { container.social.refreshBadges() }
        onPauseOrDispose { }
    }

    // Issue #146: the kinds of works of my vulubu, read again (or a choice made offline sent) at
    // each launch; until I choose, the carousel (screen 17) covers the app.
    val workTypes by container.tokens.workTypes.collectAsState()
    val workTypesOrder by container.tokens.workTypesOrder.collectAsState()
    val workTypesKnown by container.tokens.workTypesKnown.collectAsState()
    val workTypesScope = rememberCoroutineScope()
    LaunchedEffect(loggedIn) {
        if (loggedIn) container.social.refreshWorkTypes()
    }

    CompositionLocalProvider(
        LocalPendingRecommendations provides pending,
        LocalPendingFriendRequests provides friendRequests,
        LocalMyTypes provides myTypes(workTypes, workTypesOrder)
    ) {
        Box(Modifier.fillMaxSize()) {
            AppNavHost(container, versionName, navController, scanner, googleSignIn, loggedIn)
            if (loggedIn && workTypesKnown && workTypes == null) {
                WorkTypesCarousel(onDone = { chosen ->
                    workTypesScope.launch {
                        container.social.chooseWorkTypes(chosen, first = true)
                    }
                    // Then my lists.
                    navController.navigate(Routes.ENTRIES) { popUpTo(0) }
                })
            }
        }
    }
}

/**
 * Its own composable, so that reading the shared text and the back stack recomposes only this:
 * recomposing the nav host would rebuild the graph and reset the back stack.
 */
@Composable
private fun SharedTextEffect(
    sharedText: StateFlow<String?>,
    loggedIn: Boolean,
    navController: NavHostController,
    onOpened: () -> Unit
) {
    val text by sharedText.collectAsState()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val ready = backStackEntry != null
    LaunchedEffect(text, loggedIn, ready) {
        val shared = text
        if (shared != null && loggedIn && ready) {
            navController.navigate(Routes.shareVideo(shared))
            onOpened()
        }
    }
}

@Composable
private fun AppNavHost(
    container: AppContainer,
    versionName: String,
    navController: NavHostController,
    scanner: BarcodeScanner,
    googleSignIn: GoogleSignIn?,
    loggedIn: Boolean
) {
    NavHost(
        navController = navController,
        startDestination = if (loggedIn) Routes.ENTRIES else Routes.LOGIN
    ) {
        composable(Routes.LOGIN) {
            val vm = viewModel { AuthViewModel(container.auth) }
            val context = LocalContext.current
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
                onForgot = { navController.navigate(Routes.FORGOT) },
                onGoogle = googleSignIn?.let { google ->
                    { vm.google { google.idToken(context) } }
                },
                onGoogleCreate = vm::googleCreate,
                onGoogleCancel = vm::googleCancel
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
            val syncScope = rememberCoroutineScope()
            val vm =
                viewModel {
                    EntryListViewModel(
                        container.entries,
                        container::requestSync,
                        container.entryTypes,
                        container.tokens.workTypes.map(::myTypes)
                    )
                }
            val state by vm.state.collectAsState()
            EntryListScreen(
                state,
                onQuery = vm::update,
                onAdd = { type -> navController.navigate(Routes.add(type?.apiValue)) },
                onOpen = { id -> navController.navigate(Routes.entry(id)) },
                onSync = {
                    vm.refresh()
                    syncScope.launch { container.social.refreshBadges() }
                },
                onNavigate = { navController.goTop(it) }
            )
        }
        composable(Routes.FEED) {
            val vm = viewModel { FeedViewModel(container.social) }
            LaunchedEffect(Unit) { container.social.refreshPendingRecommendations() }
            val state by vm.pager.state.collectAsState()
            val type by vm.type.collectAsState()
            FeedScreen(
                state,
                type,
                onType = vm::setType,
                onLoadMore = vm.pager::loadMore,
                onRefresh = vm.pager::refresh,
                onAuthor = { navController.navigate(Routes.user(it)) },
                onWork = { navController.navigate(Routes.work(it)) },
                onSearchPeople = { navController.navigate(Routes.people(PeopleMode.SEARCH.name)) },
                onNavigate = { navController.goTop(it) },
                onOpen = { navController.navigate(Routes.sharedEntry(it.id)) },
                quickAdd = rememberAppQuickAdd(container, navController),
                onInbox = { navController.navigate(Routes.INBOX) }
            )
        }
        composable(Routes.INBOX) {
            val vm = viewModel { InboxViewModel(container.social) }
            val state by vm.state.collectAsState()
            val mine by container.entries.observeMine().collectAsState(initial = emptyMap())
            // Again when I come back from the entry form of an Accept.
            LaunchedEffect(Unit) { vm.refresh() }
            val scope = rememberCoroutineScope()
            InboxScreen(
                state,
                mine,
                onAccept = { recommendation ->
                    scope.launch {
                        container.entries.ensureWork(recommendation.work)
                        navController.navigate(
                            Routes.acceptRecommendation(recommendation.work.id, recommendation.id)
                        )
                    }
                },
                onAcceptOwned = vm::acceptOwned,
                onDecline = vm::decline,
                onReport = { navController.navigate(Routes.reportRecommendation(it)) },
                onBlock = vm::block,
                onWork = { navController.navigate(Routes.work(it)) },
                onUser = { navController.navigate(Routes.user(it)) },
                onOpenEntry = { navController.navigate(Routes.entry(it)) },
                onRetry = vm::refresh,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.FRIEND_REQUESTS) {
            val vm = viewModel { FriendRequestsViewModel(container.social) }
            val state by vm.state.collectAsState()
            // Again when I come back from a sender's page, where I may have answered.
            LaunchedEffect(Unit) { vm.refresh() }
            FriendRequestsScreen(
                state,
                onAccept = vm::accept,
                onDecline = vm::decline,
                onBlock = vm::block,
                onUser = { navController.navigate(Routes.user(it)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.RANKINGS) {
            // Issue #166: the first kind of works of my order is chosen by default.
            val first = LocalMyTypes.current.first()
            val vm = viewModel { RankingsViewModel(container.entries, container.social, first) }
            val options by vm.options.collectAsState()
            val mine by vm.mine.collectAsState()
            val community by vm.community.collectAsState()
            RankingsScreen(
                options,
                mine,
                community,
                LocalLocale.current.platformLocale,
                onOptions = vm::update,
                onMove = vm::move,
                onRetry = vm::refresh,
                onEntry = { navController.navigate(Routes.entry(it)) },
                onWork = { navController.navigate(Routes.work(it)) },
                onNavigate = { navController.goTop(it) }
            )
        }
        composable(Routes.STATS) {
            val first = LocalMyTypes.current.first()
            val vm = viewModel { StatsViewModel(container.entries, first) }
            val type by vm.type.collectAsState()
            val stats by vm.stats.collectAsState()
            StatsScreen(
                type,
                stats,
                LocalLocale.current.platformLocale,
                onType = vm::setType,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.PROFILE) {
            val vm =
                viewModel { ProfileViewModel(container.social, container.tokens.defaultVisibility) }
            val state by vm.state.collectAsState()
            // Runs again each time I come back from another screen.
            LaunchedEffect(Unit) {
                vm.refreshIfStale()
                container.social.refreshPendingFriendRequests()
            }
            val context = LocalContext.current
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri -> if (uri != null) vm.export(context.contentResolver, uri) }
            val scope = rememberCoroutineScope()
            ProfileScreen(
                state,
                versionName,
                onVisibility = vm::setDefaultVisibility,
                onExport = { exportLauncher.launch("vulubu-export.json") },
                onDelete = vm::deleteAccount,
                onFollowing = {
                    vm.markStale()
                    navController.navigate(Routes.people(PeopleMode.FOLLOWING.name))
                },
                onFollowers = {
                    vm.markStale()
                    navController.navigate(Routes.people(PeopleMode.FOLLOWERS.name))
                },
                onBlocked = {
                    vm.markStale()
                    navController.navigate(Routes.people(PeopleMode.BLOCKED.name))
                },
                onFriends = {
                    vm.markStale()
                    navController.navigate(Routes.people(PeopleMode.FRIENDS.name))
                },
                onFriendRequests = {
                    vm.markStale()
                    navController.navigate(Routes.FRIEND_REQUESTS)
                },
                onStats = { navController.navigate(Routes.STATS) },
                onLentBooks = { navController.navigate(Routes.LENT_BOOKS) },
                onBorrowedBooks = { navController.navigate(Routes.BORROWED_BOOKS) },
                onWorkTypes = { scope.launch { container.social.chooseWorkTypes(it) } },
                typesOrder = orderedTypes(container.tokens.workTypesOrder.collectAsState().value),
                onWorkTypesOrder = { scope.launch { container.social.chooseWorkTypesOrder(it) } },
                onLogout = { scope.launch { container.auth.logout() } },
                onNavigate = { navController.goTop(it) }
            )
        }
        composable(
            Routes.WORK,
            arguments = listOf(
                navArgument("id") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { WorkViewModel(container.social, id, container.entries) }
            val work by vm.work.collectAsState()
            val viewings by vm.viewings.collectAsState()
            val error by vm.error.collectAsState()
            val reviews by vm.pager.state.collectAsState()
            // Issue #39: the publisher or collection completed on the next screen.
            val completed by entry.savedStateHandle.getStateFlow(
                BOOK_COMPLETED,
                false
            ).collectAsState()
            LaunchedEffect(completed) {
                if (completed) {
                    vm.refresh()
                    entry.savedStateHandle[BOOK_COMPLETED] = false
                }
            }
            WorkScreen(
                work,
                error,
                reviews,
                LocalLocale.current.platformLocale,
                onLoadMore = vm.pager::loadMore,
                onRetry = vm::refresh,
                onAuthor = { navController.navigate(Routes.user(it)) },
                onBack = { navController.popBackStack() },
                onOpen = { navController.navigate(Routes.sharedEntry(it.id)) },
                quickAdd = rememberAppQuickAdd(container, navController),
                onRecommend = {
                    work?.let { navController.navigate(Routes.recommend(it.id, it.title)) }
                },
                onCompleteBook = { navController.navigate(Routes.bookDetails(id)) },
                onReportInfo = { navController.navigate(Routes.reportWork(id)) },
                onCompleteShow = { navController.navigate(Routes.showDetails(id)) },
                onAddPerformance = { navController.navigate(Routes.addPerformance(id)) },
                viewings = viewings,
                onAddViewing = vm::addViewing,
                onDeleteViewing = vm::deleteViewing
            )
        }
        composable(
            Routes.SHOW_DETAILS,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { ShowDetailsViewModel(container.catalog, container.shows, id) }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.saved) {
                if (state.saved) {
                    navController.previousBackStackEntry?.savedStateHandle?.set(
                        BOOK_COMPLETED,
                        true
                    )
                    navController.popBackStack()
                }
            }
            ShowDetailsScreen(
                state,
                suggestNames = vm::suggestNames,
                onSave = vm::save,
                onReport = { navController.navigate(Routes.reportWork(id)) },
                onRetry = vm::load,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.ADD_PERFORMANCE,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { AddPerformanceViewModel(container.shows, id) }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.done) {
                if (state.done) {
                    navController.previousBackStackEntry?.savedStateHandle?.set(
                        BOOK_COMPLETED,
                        true
                    )
                    navController.popBackStack()
                }
            }
            AddPerformanceScreen(
                state,
                onEdit = vm::edit,
                onEditVenue = vm::editVenue,
                searchVenues = vm::searchVenues,
                onSave = vm::save,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.BOOK_DETAILS,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { BookDetailsViewModel(container.catalog, id) }
            val state by vm.state.collectAsState()
            LaunchedEffect(state.saved) {
                if (state.saved) {
                    navController.previousBackStackEntry?.savedStateHandle?.set(
                        BOOK_COMPLETED,
                        true
                    )
                    navController.popBackStack()
                }
            }
            BookDetailsScreen(
                state,
                onSave = vm::save,
                onReport = { navController.navigate(Routes.reportWork(id)) },
                onRetry = vm::load,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.RECOMMEND,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("title") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { RecommendViewModel(container.social, id) }
            val state by vm.state.collectAsState()
            val context = LocalContext.current
            LaunchedEffect(state.sent) {
                state.sent?.let { count ->
                    Toast.makeText(
                        context,
                        context.resources.getQuantityString(R.plurals.recommend_sent, count, count),
                        Toast.LENGTH_SHORT
                    ).show()
                    navController.popBackStack()
                }
            }
            RecommendScreen(
                entry.arguments?.getString("title").orEmpty(),
                state,
                onSend = vm::send,
                onRetry = vm::load,
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            Routes.USER,
            arguments = listOf(
                navArgument("pseudo") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val pseudo = entry.arguments?.getString("pseudo").orEmpty()
            val vm = viewModel { UserViewModel(container.social, pseudo) }
            val profile by vm.profile.collectAsState()
            val error by vm.error.collectAsState()
            val type by vm.type.collectAsState()
            val entries by vm.pager.state.collectAsState()
            UserScreen(
                pseudo,
                profile,
                error,
                type,
                entries,
                onType = vm::setType,
                onToggleFollow = vm::toggleFollow,
                onToggleBlock = vm::toggleBlock,
                onReportUser = { navController.navigate(Routes.reportUser(pseudo)) },
                onAskFriend = vm::askFriend,
                onUnfriend = vm::unfriend,
                onCancelFriendRequest = vm::cancelFriendRequest,
                onLoadMore = vm.pager::loadMore,
                onRetry = vm::refresh,
                onWork = { navController.navigate(Routes.work(it)) },
                onBack = { navController.popBackStack() },
                onOpenEntry = { navController.navigate(Routes.sharedEntry(it.id)) },
                quickAdd = rememberAppQuickAdd(container, navController)
            )
        }
        composable(
            Routes.SHARED_ENTRY,
            arguments = listOf(
                navArgument("id") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm = viewModel { SharedEntryViewModel(container.social, id) }
            val shared by vm.entry.collectAsState()
            val error by vm.error.collectAsState()
            SharedEntryScreen(
                shared,
                error,
                me = container.tokens.pseudo,
                onAuthor = { navController.navigate(Routes.user(it)) },
                onWork = { navController.navigate(Routes.work(it)) },
                onReport = { navController.navigate(Routes.reportEntry(it)) },
                onRetry = vm::refresh,
                onBack = { navController.popBackStack() },
                quickAdd = rememberAppQuickAdd(container, navController)
            )
        }
        composable(
            Routes.REPORT,
            arguments = listOf(
                navArgument("pseudo") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("entry") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("recommendation") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("work") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val pseudo = entry.arguments?.getString("pseudo")
            val reportedWork = entry.arguments?.getString("work")
            val recommendation = entry.arguments?.getString("recommendation")?.toLongOrNull()
            val target = when {
                pseudo != null -> ReportTarget.User(pseudo)
                recommendation != null -> ReportTarget.Recommendation(recommendation)
                reportedWork != null -> ReportTarget.Work(reportedWork)
                else -> ReportTarget.Entry(entry.arguments?.getString("entry").orEmpty())
            }
            val vm = viewModel { ReportViewModel(container.social, target) }
            val state by vm.state.collectAsState()
            ReportScreen(state, onSend = vm::send, onBack = { navController.popBackStack() })
        }
        composable(
            Routes.PEOPLE,
            arguments = listOf(
                navArgument("mode") {
                    type = NavType.StringType
                }
            )
        ) { entry ->
            val mode = PeopleMode.valueOf(
                entry.arguments?.getString("mode") ?: PeopleMode.SEARCH.name
            )
            val vm = viewModel { PeopleViewModel(container.social, mode) }
            val state by vm.state.collectAsState()
            // Runs again each time I come back from someone's page.
            LaunchedEffect(Unit) { vm.reloadIfChanged() }
            PeopleScreen(
                mode,
                state,
                onSearch = vm::search,
                onToggle = vm::toggleFollow,
                onOpen = { navController.navigate(Routes.user(it)) },
                onBack = { navController.popBackStack() }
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
                },
                navArgument("url") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val initial = entry.arguments?.getString("type")?.let(WorkType::fromApiValue)
            val sharedUrl = entry.arguments?.getString("url")
            val vm =
                viewModel {
                    AddWorkViewModel(container.catalog, initial, sharedUrl, container.shows)
                }
            val state by vm.state.collectAsState()
            val context = LocalContext.current
            val unavailable = stringResource(R.string.scan_unavailable)
            LaunchedEffect(state.showFormReady) {
                if (!state.showFormReady) return@LaunchedEffect
                vm.consumeShowForm()
                navController.navigate(Routes.manual(WorkType.SHOW.apiValue))
            }
            LaunchedEffect(state.picked) {
                val workId = state.picked ?: return@LaunchedEffect
                // Issue #17: a video already in my list opens its entry. Looked up before
                // consumePicked(): clearing the key first restarts this effect, which cancels
                // the lookup, and nothing opened.
                val mine = if (state.type == WorkType.VIDEO) {
                    container.entries.observeMine().first()[workId]
                } else {
                    null
                }
                vm.consumePicked()
                if (mine != null) {
                    navController.navigate(Routes.entry(mine.id)) { popUpTo(Routes.ENTRIES) }
                } else {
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
                onBack = { navController.popBackStack() },
                onVideoUrl = { vm.searchVideo(it) },
                onShowSearch = vm::searchShow,
                onPickShow = vm::pickShow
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
            if (type == WorkType.SHOW) {
                // Screen 15: a show has its own form, saved offline too (issue #79).
                val vm =
                    viewModel { ShowFormViewModel(container.shows, container.shows.takeDraft()) }
                val state by vm.state.collectAsState()
                LaunchedEffect(state.saved) {
                    state.saved?.let {
                        navController.navigate(Routes.newEntry(it)) { popUpTo(Routes.ENTRIES) }
                    }
                }
                ShowFormScreen(
                    state,
                    onEdit = vm::edit,
                    onEditPerformance = vm::editPerformance,
                    onEditVenue = vm::editVenue,
                    onAddPerformance = vm::addPerformance,
                    onRemovePerformance = vm::removePerformance,
                    suggestNames = vm::suggestNames,
                    searchVenues = vm::searchVenues,
                    onSave = vm::save,
                    onBack = { navController.popBackStack() }
                )
                return@composable
            }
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
                },
                navArgument("recommendation") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val workId = entry.arguments?.getString("workId")
            val recommendation = entry.arguments?.getString("recommendation")?.toLongOrNull()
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
                    if (recommendation != null) {
                        // SOC-10: back to the inbox; the server accepts it when the entry syncs.
                        container.social.acceptedByEntry(recommendation)
                        navController.popBackStack()
                    } else {
                        navController.navigate(Routes.entry(id)) { popUpTo(Routes.ENTRIES) }
                    }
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
            val loans by container.entries.observeLoans(id).collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            val shownWork = item?.work?.id
            val performances by remember(shownWork) {
                shownWork?.let(container.shows::observePerformances)
                    ?: kotlinx.coroutines.flow.flowOf(emptyList())
            }.collectAsState(initial = emptyList())
            // Issue #170: a friend lent me this book.
            val borrowed by remember(shownWork) {
                shownWork?.let(container.entries::observeBorrowed)
                    ?: kotlinx.coroutines.flow.flowOf(null)
            }.collectAsState(initial = null)
            // Issue #139: a viewing added on this phone shows before the sync.
            val pendingViewing by remember(shownWork) {
                shownWork?.let(container.entries::observeViewings)
                    ?.map { rows ->
                        rows.firstOrNull { it.syncState == SyncState.PENDING.value }?.platform
                    }
                    ?: kotlinx.coroutines.flow.flowOf(null)
            }.collectAsState(initial = null)
            // The work as the server has it now (completed since it was saved); Room updates the
            // screen. Offline, the local copy stays.
            val workId = item?.work?.id
            LaunchedEffect(workId) {
                if (workId != null) {
                    try {
                        container.catalog.refresh(workId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
            EntryDetailScreen(
                item,
                onEdit = { navController.navigate(Routes.editEntry(id)) },
                onDelete = {
                    scope.launch {
                        container.entries.delete(id)
                        navController.popBackStack(Routes.ENTRIES, inclusive = false)
                    }
                },
                onBack = { navController.popBackStack() },
                onWork = { navController.navigate(Routes.work(it)) },
                onRecommend = { workId, title ->
                    navController.navigate(Routes.recommend(workId, title))
                },
                onShare = {
                    val shown = item ?: return@EntryDetailScreen
                    scope.launch {
                        // SOC-12: a public link only for an entry the server has as I see it (the
                        // link copies the server's shared note and rating); with edits not synced
                        // yet, offline or refused, the message goes without it.
                        val synced = shown.entry.updatedAt != null &&
                            shown.entry.syncState == "synced"
                        val url = if (synced) container.social.shareLink(shown.entry.id) else null
                        val text = ShareWork.text(context, shown.work, url)
                        context.startActivity(ShareWork.intent(context, text, shown.work.title))
                        if (url == null) {
                            Toast.makeText(context, R.string.share_work_no_link, Toast.LENGTH_LONG)
                                .show()
                        }
                    }
                },
                onCompleteBook = { navController.navigate(Routes.bookDetails(it)) },
                performances = performances,
                onCompleteShow = { navController.navigate(Routes.showDetails(it)) },
                onAddPerformance = { navController.navigate(Routes.addPerformance(it)) },
                loans = loans,
                loadFriends = { container.social.myFriends() },
                onLend = { friend ->
                    scope.launch { container.entries.lend(id, friend.pseudo, friend.avatarUrl) }
                },
                onGetBack = { scope.launch { container.entries.getBack(id) } },
                borrowed = borrowed,
                pendingViewing = pendingViewing
            )
        }
        // Issue #170: the books my friends lent me, current then returned.
        composable(Routes.BORROWED_BOOKS) {
            val items by container.entries.observeBorrowedBooks()
                .collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            BorrowedBooksScreen(
                items,
                onOpenEntry = { navController.navigate(Routes.entry(it)) },
                onOpenWork = { navController.navigate(Routes.work(it)) },
                onAdd = { workId ->
                    scope.launch {
                        val visibility = (
                            fromApi<Visibility>(container.tokens.defaultVisibility)
                                ?: Visibility.PRIVATE
                            ).apiValue
                        container.entries.addBorrowed(workId, visibility)
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        // FIC-8, screen 18: my books lent now, then returned.
        composable(Routes.LENT_BOOKS) {
            val items by container.entries.observeLentBooks().collectAsState(initial = emptyList())
            LentBooksScreen(
                items,
                onOpen = { navController.navigate(Routes.entry(it)) },
                onBack = { navController.popBackStack() }
            )
        }
    }
}

/** Issues #39 and #80: set on the work page's entry when the next screen completed the work
 * (a book's publisher, a show's credits or a new performance): the page reloads it. */
private const val BOOK_COMPLETED = "book_completed"

/** SOC-9: the quick-add of the feed, user and work pages; Edit opens the entry form. */
@Composable
private fun rememberAppQuickAdd(container: AppContainer, navController: NavHostController) =
    rememberQuickAdd(
        container.entries,
        defaultVisibility = {
            (fromApi<Visibility>(container.tokens.defaultVisibility) ?: Visibility.PRIVATE)
                .apiValue
        },
        onEdit = { navController.navigate(Routes.editEntry(it)) },
        onOpen = { navController.navigate(Routes.entry(it)) }
    )

/** Switch between the tabs of the bottom bar, keeping a single copy of each. */
private fun NavHostController.goTop(target: TopLevel) {
    val route = when (target) {
        TopLevel.ENTRIES -> Routes.ENTRIES
        TopLevel.FEED -> Routes.FEED
        TopLevel.RANKINGS -> Routes.RANKINGS
        TopLevel.PROFILE -> Routes.PROFILE
    }
    navigate(route) {
        popUpTo(Routes.ENTRIES) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
