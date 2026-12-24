package com.workertracking.app.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

object AccountingCalculator {

    private val DMY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    /**
     * Resolves the hourly rate effective on [date] from sorted [workerHistory].
     * Returns null if no history record exists on or before [date].
     */
    fun resolveRateOnDate(
        date: LocalDate,
        workerHistory: List<WorkerRateHistory>
    ): Double? {
        var resolved: Double? = null
        var latestEffective: LocalDate? = null
        for (record in workerHistory) {
            val eff = record.parsedEffectiveDate ?: continue
            if (!eff.isAfter(date)) {
                if (latestEffective == null || !eff.isBefore(latestEffective)) {
                    latestEffective = eff
                    resolved = record.rate
                }
            }
        }
        return resolved
    }

    /**
     * Calculates complete all-time financial state across all months, workers,
     * advances, final salary payouts, and hourly rate histories.
     */
    fun calculateAllTime(
        workers: List<Worker>,
        attendance: List<AttendanceEntry>,
        advances: List<AdvancePayment>,
        salaryPayments: List<SalaryPayment>,
        rateHistory: List<WorkerRateHistory>
    ): AllTimeAccountingSnapshot {
        // Include any historical workers referenced in attendance/payments even if removed from active registry
        val knownWorkersById = workers.associateBy { it.id }.toMutableMap()
        attendance.forEach { entry ->
            if (!knownWorkersById.containsKey(entry.workerId)) {
                knownWorkersById[entry.workerId] = Worker(
                    id = entry.workerId,
                    orderIndex = knownWorkersById.size + 1,
                    fullName = "Работник #${entry.workerId}",
                    isActive = false
                )
            }
        }
        advances.forEach { adv ->
            if (!knownWorkersById.containsKey(adv.workerId)) {
                knownWorkersById[adv.workerId] = Worker(
                    id = adv.workerId,
                    orderIndex = knownWorkersById.size + 1,
                    fullName = adv.workerName.ifBlank { "Работник #${adv.workerId}" },
                    isActive = false
                )
            }
        }
        salaryPayments.forEach { sal ->
            if (!knownWorkersById.containsKey(sal.workerId)) {
                knownWorkersById[sal.workerId] = Worker(
                    id = sal.workerId,
                    orderIndex = knownWorkersById.size + 1,
                    fullName = sal.workerName.ifBlank { "Работник #${sal.workerId}" },
                    isActive = false
                )
            }
        }

        val allWorkersSorted = knownWorkersById.values.sortedWith(
            compareBy<Worker> { !it.isActive }.thenBy { it.orderIndex }.thenBy { it.fullName }
        )

        val historyByWorker = rateHistory
            .groupBy { it.workerId }
            .mapValues { (_, list) ->
                list.sortedWith(compareBy<WorkerRateHistory> { it.parsedEffectiveDate }.thenBy { it.id })
            }

        val attendanceByWorker = attendance.groupBy { it.workerId }
        val advancesByWorker = advances.groupBy { it.workerId }
        val salariesByWorker = salaryPayments.groupBy { it.workerId }

        val workerPayrolls = mutableListOf<WorkerAllTimePayroll>()
        val monthlyHoursRows = mutableListOf<WorkerMonthlyHoursRow>()

        // Track monthly earnings from attendance entries
        val monthlyEarnedAccumulator = mutableMapOf<Pair<Int, Int>, Double>()
        val monthlyHoursAccumulator = mutableMapOf<Pair<Int, Int>, Double>()
        val monthlyWorkersAccumulator = mutableMapOf<Pair<Int, Int>, MutableSet<Long>>()

        for (worker in allWorkersSorted) {
            val wHistory = historyByWorker[worker.id].orEmpty()
            val wEntries = attendanceByWorker[worker.id].orEmpty()
            val wAdvances = advancesByWorker[worker.id].orEmpty()
                .sortedWith(compareByDescending<AdvancePayment> { it.parsedDate }.thenByDescending { it.id })
            val wSalaries = salariesByWorker[worker.id].orEmpty()
                .sortedWith(compareByDescending<SalaryPayment> { it.parsedDate }.thenByDescending { it.id })

            var totalHours = 0.0
            var totalEarned = 0.0
            var uncoveredHours = 0.0
            var earliestMissing: LocalDate? = null
            val distinctUsedRates = linkedSetOf<Double>()

            // Group entries by (year, month) for Sheet 05
            val entriesByMonth = wEntries.groupBy { it.year to it.month }
            for ((ym, mEntries) in entriesByMonth) {
                var mDays = 0
                var mHours = 0.0
                var mEarned = 0.0
                var mUncovered = 0.0
                var mSick = 0
                var mAbsent = 0
                var mVacation = 0
                val mRates = linkedSetOf<Double>()

                for (entry in mEntries) {
                    val h = entry.hours
                    if (h != null && h > 0.0) {
                        mDays++
                        mHours += h
                        totalHours += h

                        val entryDate = safeLocalDate(entry.year, entry.month, entry.day)
                        val resolvedRate = if (entryDate != null) resolveRateOnDate(entryDate, wHistory) else null

                        if (resolvedRate != null) {
                            val earned = h * resolvedRate
                            mEarned += earned
                            totalEarned += earned
                            mRates.add(resolvedRate)
                            distinctUsedRates.add(resolvedRate)
                        } else {
                            mUncovered += h
                            uncoveredHours += h
                            if (entryDate != null && (earliestMissing == null || entryDate.isBefore(earliestMissing))) {
                                earliestMissing = entryDate
                            }
                        }

                        monthlyHoursAccumulator[ym] = (monthlyHoursAccumulator[ym] ?: 0.0) + h
                        monthlyWorkersAccumulator.getOrPut(ym) { mutableSetOf() }.add(worker.id)
                    } else if (entry.status != null) {
                        when (entry.status) {
                            AttendanceStatus.SICK -> mSick++
                            AttendanceStatus.ABSENT -> mAbsent++
                            AttendanceStatus.VACATION -> mVacation++
                            else -> {}
                        }
                    }
                }

                if (mHours > 0.0 || mSick > 0 || mAbsent > 0 || mVacation > 0) {
                    monthlyEarnedAccumulator[ym] = (monthlyEarnedAccumulator[ym] ?: 0.0) + mEarned
                    val monthInfo = MonthInfo(ym.first, ym.second)
                    val rateLabel = buildRateLabel(mRates, mUncovered, worker.hourlyRate, wHistory.isEmpty())
                    val note = when {
                        mUncovered > 0.0 && wHistory.isEmpty() -> "Не подтверждена ставка (${formatHours(mUncovered)} ч)"
                        mUncovered > 0.0 -> "Нет истории ставок для ${formatHours(mUncovered)} ч"
                        else -> ""
                    }
                    monthlyHoursRows.add(
                        WorkerMonthlyHoursRow(
                            worker = worker,
                            year = ym.first,
                            month = ym.second,
                            monthTitleRuPl = monthInfo.titleRuPl,
                            workedDays = mDays,
                            totalHours = round2(mHours),
                            appliedRateLabel = rateLabel,
                            earnedTotal = round2(mEarned),
                            sickDays = mSick,
                            absentDays = mAbsent,
                            vacationDays = mVacation,
                            note = note
                        )
                    )
                }
            }

            val rateStatus = when {
                totalHours <= 0.0 -> RateResolutionStatus.NO_HOURS
                uncoveredHours <= 0.0 -> RateResolutionStatus.CONFIRMED_HISTORY
                wHistory.isEmpty() -> RateResolutionStatus.UNVERIFIED_CURRENT
                else -> RateResolutionStatus.PARTIAL_MISSING_HISTORY
            }

            val effectiveRateLabel = when (rateStatus) {
                RateResolutionStatus.NO_HOURS ->
                    if (worker.hourlyRate > 0) "${formatNumber(worker.hourlyRate)} zł/ч" else "—"
                RateResolutionStatus.CONFIRMED_HISTORY ->
                    distinctUsedRates.joinToString(" → ") { formatNumber(it) } + " zł/ч"
                RateResolutionStatus.UNVERIFIED_CURRENT ->
                    if (worker.hourlyRate > 0) "Не пров. (${formatNumber(worker.hourlyRate)}?)" else "Не задана"
                RateResolutionStatus.PARTIAL_MISSING_HISTORY -> {
                    val known = distinctUsedRates.joinToString(" → ") { formatNumber(it) }
                    if (known.isNotEmpty()) "$known + ? zł/ч" else "Требует проверки"
                }
            }

            val advancesSum = wAdvances.sumOf { it.amount }
            val salarySum = wSalaries.sumOf { it.amount }
            val roundedEarned = round2(totalEarned)
            val balance = round2(roundedEarned - advancesSum - salarySum)

            // Include worker if active OR has any hours/payments/history
            val hasActivity = worker.isActive || totalHours > 0 || advancesSum > 0 || salarySum > 0
            if (hasActivity) {
                workerPayrolls.add(
                    WorkerAllTimePayroll(
                        worker = worker,
                        totalHours = round2(totalHours),
                        currentRate = worker.hourlyRate,
                        effectiveRateLabel = effectiveRateLabel,
                        earnedTotal = roundedEarned,
                        advancesTotal = round2(advancesSum),
                        salaryPaidTotal = round2(salarySum),
                        balanceToPay = balance,
                        rateStatus = rateStatus,
                        uncoveredHours = round2(uncoveredHours),
                        earliestMissingDate = earliestMissing?.format(DMY_FMT),
                        rateHistory = wHistory,
                        advancesList = wAdvances,
                        salaryPaymentsList = wSalaries
                    )
                )
            }
        }

        // Combined chronological operations journal
        val allOperations = (advances.map { it.toFinancialOperation() } + salaryPayments.map { it.toFinancialOperation() })
            .sortedWith(compareByDescending<FinancialOperation> { it.parsedDate }.thenByDescending { it.id })

        // Collect all months from attendance, advances, and salary payments
        val allMonths = mutableSetOf<Pair<Int, Int>>()
        allMonths.addAll(monthlyHoursAccumulator.keys)
        allMonths.addAll(monthlyEarnedAccumulator.keys)
        advances.forEach { adv -> allMonths.add(adv.year to adv.month) }
        salaryPayments.forEach { sal -> allMonths.add(sal.year to sal.month) }

        val monthlySummaries = allMonths
            .sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
            .map { ym ->
                val mEarned = round2(monthlyEarnedAccumulator[ym] ?: 0.0)
                val mHours = round2(monthlyHoursAccumulator[ym] ?: 0.0)
                val mWorkersCount = monthlyWorkersAccumulator[ym]?.size ?: 0
                val mAdvances = round2(advances.filter { it.year == ym.first && it.month == ym.second }.sumOf { it.amount })
                val mSalaries = round2(salaryPayments.filter { it.year == ym.first && it.month == ym.second }.sumOf { it.amount })
                val mInfo = MonthInfo(ym.first, ym.second)
                MonthlyFinancialSummary(
                    year = ym.first,
                    month = ym.second,
                    monthTitleRuPl = mInfo.titleRuPl,
                    activeWorkersCount = mWorkersCount,
                    totalHours = mHours,
                    earnedTotal = mEarned,
                    advancesTotal = mAdvances,
                    salaryPaidTotal = mSalaries,
                    balanceDelta = round2(mEarned - mAdvances - mSalaries)
                )
            }

        val sortedMonthlyHours = monthlyHoursRows.sortedWith(
            compareBy<WorkerMonthlyHoursRow> { it.year }
                .thenBy { it.month }
                .thenBy { it.worker.orderIndex }
                .thenBy { it.worker.fullName }
        )

        val totalHoursAll = round2(workerPayrolls.sumOf { it.totalHours })
        val totalEarnedAll = round2(workerPayrolls.sumOf { it.earnedTotal })
        val totalAdvancesAll = round2(workerPayrolls.sumOf { it.advancesTotal })
        val totalSalariesAll = round2(workerPayrolls.sumOf { it.salaryPaidTotal })
        val totalBalanceAll = round2(totalEarnedAll - totalAdvancesAll - totalSalariesAll)
        val needingCheck = workerPayrolls.count {
            it.rateStatus == RateResolutionStatus.UNVERIFIED_CURRENT ||
                it.rateStatus == RateResolutionStatus.PARTIAL_MISSING_HISTORY
        }

        return AllTimeAccountingSnapshot(
            workersCount = workerPayrolls.size,
            activeWorkersCount = workerPayrolls.count { it.worker.isActive },
            totalHoursAllTime = totalHoursAll,
            totalEarnedAllTime = totalEarnedAll,
            totalAdvancesAllTime = totalAdvancesAll,
            totalSalaryPaidAllTime = totalSalariesAll,
            totalBalanceToPay = totalBalanceAll,
            workersNeedingRateCheck = needingCheck,
            workerPayrolls = workerPayrolls,
            allOperations = allOperations,
            monthlySummaries = monthlySummaries,
            workerMonthlyHours = sortedMonthlyHours
        )
    }

    private fun buildRateLabel(
        usedRates: Set<Double>,
        uncoveredHours: Double,
        cardRate: Double,
        noHistoryAtAll: Boolean
    ): String {
        return when {
            uncoveredHours <= 0.0 && usedRates.isNotEmpty() ->
                usedRates.joinToString(" → ") { formatNumber(it) }
            noHistoryAtAll ->
                if (cardRate > 0) "Не пров. (${formatNumber(cardRate)}?)" else "Не задана"
            usedRates.isNotEmpty() ->
                usedRates.joinToString(" → ") { formatNumber(it) } + " + ?"
            else -> "Требует проверки"
        }
    }

    private fun safeLocalDate(year: Int, month: Int, day: Int): LocalDate? {
        return try {
            LocalDate.of(year, month, day)
        } catch (_: Exception) {
            null
        }
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToLong() / 100.0

    fun formatNumber(value: Double): String {
        val r = round2(value)
        return if (r % 1.0 == 0.0) r.toLong().toString() else String.format(java.util.Locale.US, "%.2f", r)
    }

    fun formatHours(value: Double): String {
        val r = round2(value)
        return if (r % 1.0 == 0.0) r.toLong().toString() else String.format(java.util.Locale.US, "%.1f", r)
    }
}
