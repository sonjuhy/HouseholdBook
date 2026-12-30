package com.budget.householdbook.domain.usecase

import com.budget.householdbook.core.common.BillingCycleCalculator
import com.budget.householdbook.core.common.BillingPeriod
import com.budget.householdbook.core.database.AppDatabase
import com.budget.householdbook.core.datastore.AppUserSettings
import com.budget.householdbook.data.local.entity.LedgerSpaceEntity
import com.budget.householdbook.data.local.entity.MealSavingLogEntity
import com.budget.householdbook.data.local.entity.PocketEntryEntity
import com.budget.householdbook.data.local.entity.TransactionEntity
import com.budget.householdbook.domain.model.FALLBACK_SHARED_SPACE
import com.budget.householdbook.domain.model.FixedCost
import com.budget.householdbook.domain.model.HouseholdOverview
import com.budget.householdbook.domain.model.SavingSummary
import com.budget.householdbook.domain.model.SharedPocketSummary
import com.budget.householdbook.domain.model.SpaceType
import com.budget.householdbook.domain.model.groupedForSpace
import com.budget.householdbook.domain.model.savingCategories
import com.budget.householdbook.domain.model.sharedPocketCategories
import com.budget.householdbook.domain.repository.AutomationRuleRepository
import com.budget.householdbook.domain.repository.CategoryRepository
import com.budget.householdbook.domain.repository.LedgerSpaceRepository
import com.budget.householdbook.domain.repository.MealRepository
import com.budget.householdbook.domain.repository.PendingQueueRepository
import com.budget.householdbook.domain.repository.PocketRepository
import com.budget.householdbook.domain.repository.SettingsRepository
import com.budget.householdbook.domain.repository.SharedSyncRepository
import com.budget.householdbook.domain.repository.TransactionRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * 현재 선택된 공간과 정산 주기(기준일 + 월 이동)에 맞춰 화면 전체 데이터를 구독합니다.
 * - 공간·기준일·월 이동이 바뀌면 해당 기간의 거래·집밥 기록 쿼리를 다시 구독 ([BillingCycleCalculator] 범위 쿼리)
 * - 예산 지표는 [CalculateBudgetSummaryUseCase]로 계산
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveHouseholdOverviewUseCase(
    private val settingsRepository: SettingsRepository,
    private val spaceRepository: LedgerSpaceRepository,
    private val categoryRepository: CategoryRepository,
    private val pendingQueueRepository: PendingQueueRepository,
    private val ruleRepository: AutomationRuleRepository,
    private val transactionRepository: TransactionRepository,
    private val mealRepository: MealRepository,
    private val pocketRepository: PocketRepository,
    private val sharedSyncRepository: SharedSyncRepository,
    private val calculateBudgetSummary: CalculateBudgetSummaryUseCase,
    private val calculateFixedCost: CalculateFixedCostUseCase
) {
    private data class PeriodQueryContext(
        val settings: AppUserSettings,
        val spaces: List<LedgerSpaceEntity>,
        val currentSpace: LedgerSpaceEntity,
        val monthOffset: Int,
        val period: BillingPeriod
    )

    private data class PeriodData(
        val ctx: PeriodQueryContext,
        val transactions: List<TransactionEntity>,
        val meals: List<MealSavingLogEntity>,
        val pocketEntries: List<PocketEntryEntity>,
        /** 고정비 월별 합계를 볼 달들과 그 기간의 거래 (공통 생활비만) */
        val fixedCostPeriods: List<BillingPeriod>,
        val fixedCostTransactions: List<TransactionEntity>
    )

    /**
     * @param monthOffset 이번 정산 주기 기준 월 이동 (0 = 이번 주기, -1 = 지난 주기)
     */
    operator fun invoke(monthOffset: Flow<Int>): Flow<HouseholdOverview> {
        val periodContextFlow = combine(
            settingsRepository.userSettingsFlow,
            spaceRepository.observeAllSpaces(),
            monthOffset
        ) { settings, spaces, offset ->
            val currentSpace = spaces.firstOrNull { it.id == settings.currentSpaceId }
                ?: spaces.firstOrNull()
                ?: FALLBACK_SHARED_SPACE
            PeriodQueryContext(
                settings = settings,
                spaces = spaces,
                currentSpace = currentSpace,
                monthOffset = offset,
                period = BillingCycleCalculator.calculatePeriod(
                    billingStartDay = currentSpace.billingStartDay,
                    monthOffset = offset
                )
            )
        }

        val periodDataFlow = periodContextFlow.flatMapLatest { ctx ->
            val fixedCostPeriods = if (ctx.currentSpace.type != SpaceType.SHARED) emptyList() else {
                (ctx.monthOffset - FixedCost.TREND_MONTHS + 1..ctx.monthOffset).map { offset ->
                    BillingCycleCalculator.calculatePeriod(billingStartDay = ctx.currentSpace.billingStartDay, monthOffset = offset)
                }
            }
            combine(
                transactionRepository.observeTransactionsInPeriod(
                    spaceId = ctx.currentSpace.id,
                    startMillis = ctx.period.startMillis,
                    endExclusiveMillis = ctx.period.endExclusiveMillis
                ),
                mealRepository.observeMealLogsInPeriod(
                    spaceId = ctx.currentSpace.id,
                    startMillis = ctx.period.startMillis,
                    endExclusiveMillis = ctx.period.endExclusiveMillis
                ),
                pocketRepository.observeEntries(),
                if (fixedCostPeriods.isEmpty()) flowOf(emptyList()) else {
                    transactionRepository.observeTransactionsInPeriod(
                        spaceId = ctx.currentSpace.id,
                        startMillis = fixedCostPeriods.first().startMillis,
                        endExclusiveMillis = fixedCostPeriods.last().endExclusiveMillis
                    )
                }
            ) { txs, meals, pocket, fixedCostTxs ->
                PeriodData(ctx, txs, meals, pocket, fixedCostPeriods, fixedCostTxs)
            }
        }

        val categoriesFlow = categoryRepository.observeAllActiveCategories()
        // 공용 비상금 잔액은 달과 상관없이 전체 기록으로 셈
        val sharedPocketFlow = categoriesFlow
            .map { it.sharedPocketCategories().rootId }
            .distinctUntilChanged()
            .flatMapLatest { rootId ->
                if (rootId == null) flowOf(emptyList())
                else transactionRepository.observeTransactionsInCategories(AppDatabase.SPACE_ID_SHARED, listOf(rootId))
            }
        // 저축도 모은 돈 전체를 셈
        val savingFlow = categoriesFlow
            .map { it.savingCategories().moveIds }
            .distinctUntilChanged()
            .flatMapLatest { ids ->
                if (ids.isEmpty()) flowOf(emptyList())
                else transactionRepository.observeTransactionsInCategories(AppDatabase.SPACE_ID_SHARED, ids)
            }

        return combine(
            periodDataFlow,
            combine(categoriesFlow, sharedPocketFlow, savingFlow) { categories, pocketTxs, savingTxs -> Triple(categories, pocketTxs, savingTxs) },
            pendingQueueRepository.observePendingQueue(),
            combine(ruleRepository.observeIgnoredKeywords(), ruleRepository.observeMerchantRules()) { ignored, merchants ->
                ignored to merchants
            },
            sharedSyncRepository.syncStatusMessage
        ) { data, (allCategories, sharedPocketTxs, savingTxs), pendingQueue, (ignoredKeywords, merchantRules), syncMsg ->
            val (ctx, txs, meals, pocket) = data
            val groupsBySpace = ctx.spaces.associate { space -> space.id to allCategories.groupedForSpace(space.id) }

            HouseholdOverview(
                settings = ctx.settings,
                spaces = ctx.spaces,
                currentSpace = ctx.currentSpace,
                monthOffset = ctx.monthOffset,
                billingPeriod = ctx.period,
                allCategories = allCategories,
                currentSpaceCategoryGroups = groupsBySpace[ctx.currentSpace.id]
                    ?: allCategories.groupedForSpace(ctx.currentSpace.id),
                categoryGroupsBySpace = groupsBySpace,
                pendingQueue = pendingQueue,
                transactions = txs,
                mealLogs = meals,
                ignoredKeywords = ignoredKeywords,
                syncStatusMessage = syncMsg,
                budget = calculateBudgetSummary(
                    space = ctx.currentSpace,
                    period = ctx.period,
                    transactions = txs,
                    allCategories = allCategories,
                    movedToPersonalPocket = pocket.movedToPocketFrom(ctx.currentSpace, ctx.period)
                ),
                fixedCost = calculateFixedCost(
                    periods = data.fixedCostPeriods,
                    lastMonthOffset = ctx.monthOffset,
                    transactions = data.fixedCostTransactions,
                    categories = allCategories,
                    merchantRules = merchantRules
                ),
                sharedPocket = if (ctx.currentSpace.type == SpaceType.SHARED) {
                    summarizeSharedPocket(sharedPocketTxs, allCategories, ctx.period)
                } else {
                    SharedPocketSummary()
                },
                saving = if (ctx.currentSpace.type == SpaceType.SHARED) {
                    summarizeSaving(savingTxs, allCategories, merchantRules, ctx.period)
                } else {
                    SavingSummary()
                },
                pocketEntries = pocket,
                totalMealCount = meals.sumOf { it.count },
                totalMealSavedAmount = meals.sumOf { it.savedAmount }
            )
        }
    }
}
