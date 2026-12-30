package com.budget.householdbook.ui.navigation

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.budget.householdbook.ui.HouseholdUiState
import com.budget.householdbook.ui.MainViewModel
import com.budget.householdbook.ui.dashboard.DashboardScreen
import com.budget.householdbook.ui.ledger.LedgerScreen
import com.budget.householdbook.ui.mealsaver.MealSaverScreen
import com.budget.householdbook.ui.pocket.PocketScreen
import com.budget.householdbook.ui.queue.PendingQueueScreen
import com.budget.householdbook.ui.settings.SettingsAndCategoryScreen

/**
 * 5개 최상위 화면 그래프. 탭 전환은 즉시 바뀌도록(기존 탭 전환과 동일) 화면 전환 애니메이션을 끕니다.
 */
@Composable
fun HouseholdNavHost(
    navController: NavHostController,
    uiState: HouseholdUiState,
    viewModel: MainViewModel,
    /** 홈 상단에서 비상금을 골랐는지 */
    showPocket: Boolean,
    onLeavePocket: () -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = DashboardRoute,
        modifier = modifier,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }
    ) {
        composable<DashboardRoute> {
            if (showPocket) {
                // 뒤로 가기를 누르면 앱을 닫지 않고 보던 장부로
                BackHandler(onBack = onLeavePocket)
                PocketScreen(
                    entries = uiState.pocketEntries,
                    onSave = {
                        viewModel.savePocketEntry(it.id, it.direction, it.amount, it.linkedToPersonal, it.title, it.occurredAt)
                    },
                    onDelete = { viewModel.deletePocketEntry(it) }
                )
                return@composable
            }
            DashboardScreen(
                uiState = uiState,
                onNavigateToQueue = { navController.navigateToTopLevel(TopLevelDestination.QUEUE) },
                onNavigateToMealSaver = { navController.navigateToTopLevel(TopLevelDestination.MEAL_SAVER) },
                onChangeMonthOffset = { viewModel.changeMonthOffset(it) },
                onRecordQuickMeal = { viewModel.recordMeal(it) },
                onRecordCustomMeal = { amount, label -> viewModel.recordCustomMealSaving(amount, label) },
                onUpdateBudgetAndDay = { target, day ->
                    viewModel.updateSpaceBudgetAndStartDay(uiState.currentSpace.id, target, day)
                },
                onSaveSharedItem = { kind, id, name, emoji, names -> viewModel.saveSharedItem(kind, id, name, emoji, names) },
                onDeleteSharedItem = { kind, id -> viewModel.deleteSharedItem(kind, id) },
                onSaveSharedPocketEntry = {
                    viewModel.saveSharedPocketEntry(it.id, it.direction, it.amount, it.linkedToPersonal, it.title, it.occurredAt)
                },
                onDeleteSharedPocketEntry = { viewModel.deleteTransaction(it) },
                onSaveSavingEntry = { viewModel.saveSavingEntry(it.id, it.move, it.itemId, it.amount, it.title, it.occurredAt) },
                onDeleteSavingEntry = { viewModel.deleteTransaction(it) }
            )
        }

        composable<PendingQueueRoute> {
            PendingQueueScreen(
                uiState = uiState,
                onApproveSingle = { id, spaceId, type, amt, merchant, memo, catId, subId ->
                    viewModel.approvePendingItem(id, spaceId, type, amt, merchant, memo, catId, subId)
                },
                onApproveSplit = { id, merchant, splits ->
                    viewModel.approveSplitPendingItem(id, merchant, splits)
                },
                onApplyMatchedCancel = { viewModel.applyMatchedCancel(it) },
                onLoadCancelCandidates = { id, onLoaded -> viewModel.loadManualCancelCandidates(id, onLoaded) },
                onLinkCancelTarget = { id, txId -> viewModel.linkCancelToTransaction(id, txId) },
                onDismissItem = { id, keyword, excludeSourceId -> viewModel.dismissPendingItem(id, keyword, excludeSourceId) },
                onUpdateClassification = { id, spaceId, type, catId, subId ->
                    viewModel.updatePendingClassification(id, spaceId, type, catId, subId)
                },
                onApproveAll = { viewModel.approveAllPending() },
                onSimulateNotification = { viewModel.simulateFinancialNotification(it) }
            )
        }

        composable<LedgerRoute> {
            val analysis by viewModel.ledgerAnalysis.collectAsStateWithLifecycle()
            LedgerScreen(
                uiState = uiState,
                analysis = analysis,
                onAnalysisQueryChange = { viewModel.updateAnalysisQuery(it) },
                onChangeMonthOffset = { viewModel.changeMonthOffset(it) },
                onAddManualTransaction = { spaceId, type, amt, catId, subId, title, memo ->
                    viewModel.addManualTransaction(spaceId, type, amt, catId, subId, title, memo)
                },
                onCancelTransaction = { viewModel.cancelTransaction(it) },
                onRestoreCanceledTransaction = { viewModel.restoreCanceledTransaction(it) },
                onDeleteTransaction = { viewModel.deleteTransaction(it) },
                onEditTransaction = { id, edit ->
                    viewModel.updateTransaction(
                        transactionId = id,
                        merchantOrTitle = edit.merchantOrTitle,
                        amount = edit.amount,
                        transactionDate = edit.transactionDate,
                        categoryId = edit.categoryId,
                        subCategoryId = edit.subCategoryId,
                        memo = edit.memo,
                        type = edit.type
                    )
                }
            )
        }

        composable<MealSaverRoute> {
            MealSaverScreen(
                uiState = uiState,
                onRecordMeal = { mealType, memo -> viewModel.recordMeal(mealType, memo) },
                onRecordCustomMeal = { amount, label -> viewModel.recordCustomMealSaving(amount, label) },
                onDeleteMealLog = { viewModel.deleteMealLog(it) },
                onUpdateMealPrices = { viewModel.updateMealPriceConfig(it) }
            )
        }

        composable<SettingsRoute> {
            val sharedMembersState by viewModel.sharedMembers.collectAsStateWithLifecycle()
            val accountDeletionState by viewModel.accountDeletion.collectAsStateWithLifecycle()
            val csvSchedule by viewModel.csvSchedule.collectAsStateWithLifecycle()
            val backupState by viewModel.backupState.collectAsStateWithLifecycle()
            val context = LocalContext.current
            SettingsAndCategoryScreen(
                uiState = uiState,
                onAddCategory = { spaceId, parentId, type, name, emoji, color ->
                    viewModel.addCategory(spaceId, parentId, type, name, emoji, color)
                },
                onUpdateCategory = { viewModel.updateCategory(it) },
                onDeleteCategory = { viewModel.deleteCategory(it) },
                onUpdateBudgetAndStartDay = { target, day ->
                    viewModel.updateSpaceBudgetAndStartDay(uiState.currentSpace.id, target, day)
                },
                onUpdateUserTier = { viewModel.updateUserTier(it) },
                onUpdateThemeMode = { viewModel.updateThemeMode(it) },
                onSignInGoogle = { viewModel.signInWithGoogleAccount(activity = context as? Activity) },
                onUpdateDisplayName = { viewModel.updateDisplayName(it) },
                onSignOutGoogle = { viewModel.signOutGoogleAccount() },
                onInviteByGoogleEmail = { partnerEmail, partnerName, inviteCode ->
                    viewModel.invitePartnerByGoogleEmail(partnerEmail, partnerName, inviteCode)
                },
                onRemoveIgnoredKeyword = { viewModel.removeIgnoredKeyword(it) },
                onInsertSampleData = { viewModel.insertSampleData() },
                onExportCsv = { uri, spaceIds, from, to -> viewModel.exportTransactionsCsv(uri, spaceIds, from, to) },
                csvSchedule = csvSchedule,
                onUpdateCsvSchedule = { viewModel.updateCsvSchedule(it) },
                onChooseCsvFolder = { viewModel.chooseCsvFolder(it) },
                onNoFolderPicker = { viewModel.notifyNoFolderPicker() },
                backupState = backupState,
                onCreateBackup = { viewModel.createBackup(it) },
                onOpenBackup = { viewModel.openBackup(it) },
                onConfirmRestore = { viewModel.restoreBackup() },
                onDismissRestore = { viewModel.dismissRestore() },
                onReplayOnboarding = { viewModel.replayOnboarding() },
                onUpdateEnabledInstitutions = { viewModel.updateEnabledInstitutions(it) },
                onUpdateExcludedSources = { ids, autoFilter -> viewModel.updateExcludedSources(ids, autoFilter) },
                onUpdateDefaultIngestSpace = { viewModel.updateDefaultIngestSpace(it) },
                sharedMembersState = sharedMembersState,
                onLoadSharedMembers = { viewModel.loadSharedMembers() },
                onCancelInvitation = { viewModel.cancelInvitation(it) },
                onRemoveSharedMember = { viewModel.removeSharedMember(it) },
                onTransferOwnership = { email, name -> viewModel.transferOwnership(email, name) },
                onLeaveSharedSpace = { viewModel.leaveSharedSpace() },
                accountDeletionState = accountDeletionState,
                onDeleteAccount = { wipe -> viewModel.deleteAccount(context as? Activity, wipe) },
                onDismissDeleteAccount = { viewModel.clearAccountDeletionState() }
            )
        }
    }
}
