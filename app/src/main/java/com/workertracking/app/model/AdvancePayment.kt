package com.workertracking.app.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DMY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

enum class FinancialOperationType(val code: String, val labelRu: String) {
    ADVANCE("ADVANCE", "Аванс"),
    SALARY("SALARY", "Зарплата (расчёт)")
}

data class AdvancePayment(
    val id: Long = System.currentTimeMillis(),
    val workerId: Long,
    val workerName: String,
    val date: String, // format "dd.MM.yyyy", e.g. "23.10.2026"
    val amount: Double, // e.g. 700.0
    val currency: String = "zł",
    val comment: String = "",
    val paymentMethod: String = "Наличные" // "Наличные" or "На карту"
) {
    val parsedDate: LocalDate?
        get() = parseDmyDate(date)

    val year: Int
        get() = parsedDate?.year ?: 2026

    val month: Int
        get() = parsedDate?.monthValue ?: 10

    val day: Int
        get() = parsedDate?.dayOfMonth ?: 1

    fun toFinancialOperation(): FinancialOperation = FinancialOperation(
        id = id,
        type = FinancialOperationType.ADVANCE,
        workerId = workerId,
        workerName = workerName,
        date = date,
        amount = amount,
        currency = currency,
        paymentMethod = paymentMethod,
        comment = comment.ifBlank { "Аванс" }
    )
}

data class SalaryPayment(
    val id: Long = System.currentTimeMillis(),
    val workerId: Long,
    val workerName: String,
    val date: String, // format "dd.MM.yyyy"
    val amount: Double,
    val currency: String = "zł",
    val periodYear: Int? = null,
    val periodMonth: Int? = null,
    val comment: String = "",
    val paymentMethod: String = "Наличные"
) {
    val parsedDate: LocalDate?
        get() = parseDmyDate(date)

    val year: Int
        get() = parsedDate?.year ?: 2026

    val month: Int
        get() = parsedDate?.monthValue ?: 10

    val day: Int
        get() = parsedDate?.dayOfMonth ?: 1

    val periodLabel: String
        get() = if (periodYear != null && periodMonth != null && periodMonth in 1..12) {
            "${MonthInfo(periodYear, periodMonth).titleShort}"
        } else {
            ""
        }

    fun toFinancialOperation(): FinancialOperation {
        val fullComment = buildString {
            if (periodLabel.isNotBlank()) {
                append("За ")
                append(periodLabel)
            }
            if (comment.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(comment)
            }
            if (isEmpty()) append("Окончательный расчёт")
        }
        return FinancialOperation(
            id = id,
            type = FinancialOperationType.SALARY,
            workerId = workerId,
            workerName = workerName,
            date = date,
            amount = amount,
            currency = currency,
            paymentMethod = paymentMethod,
            comment = fullComment
        )
    }
}

data class WorkerRateHistory(
    val id: Long = System.currentTimeMillis(),
    val workerId: Long,
    val rate: Double,
    val effectiveFrom: String, // format "dd.MM.yyyy"
    val note: String = ""
) {
    val parsedEffectiveDate: LocalDate?
        get() = parseDmyDate(effectiveFrom)
}

data class FinancialOperation(
    val id: Long,
    val type: FinancialOperationType,
    val workerId: Long,
    val workerName: String,
    val date: String,
    val amount: Double,
    val currency: String = "zł",
    val paymentMethod: String,
    val comment: String
) {
    val parsedDate: LocalDate?
        get() = parseDmyDate(date)

    val year: Int
        get() = parsedDate?.year ?: 2026

    val month: Int
        get() = parsedDate?.monthValue ?: 10

    val day: Int
        get() = parsedDate?.dayOfMonth ?: 1
}

enum class RateResolutionStatus(val labelRu: String) {
    NO_HOURS("Нет часов"),
    CONFIRMED_HISTORY("По истории ставок"),
    UNVERIFIED_CURRENT("Требуется проверка ставки"),
    PARTIAL_MISSING_HISTORY("Часть часов без истории ставок")
}

data class WorkerAllTimePayroll(
    val worker: Worker,
    val totalHours: Double,
    val currentRate: Double,
    val effectiveRateLabel: String,
    val earnedTotal: Double,
    val advancesTotal: Double,
    val salaryPaidTotal: Double,
    val balanceToPay: Double,
    val rateStatus: RateResolutionStatus,
    val uncoveredHours: Double = 0.0,
    val earliestMissingDate: String? = null,
    val rateHistory: List<WorkerRateHistory> = emptyList(),
    val advancesList: List<AdvancePayment> = emptyList(),
    val salaryPaymentsList: List<SalaryPayment> = emptyList()
)

data class MonthlyFinancialSummary(
    val year: Int,
    val month: Int,
    val monthTitleRuPl: String,
    val activeWorkersCount: Int,
    val totalHours: Double,
    val earnedTotal: Double,
    val advancesTotal: Double,
    val salaryPaidTotal: Double,
    val balanceDelta: Double
)

data class WorkerMonthlyHoursRow(
    val worker: Worker,
    val year: Int,
    val month: Int,
    val monthTitleRuPl: String,
    val workedDays: Int,
    val totalHours: Double,
    val appliedRateLabel: String,
    val earnedTotal: Double,
    val sickDays: Int,
    val absentDays: Int,
    val vacationDays: Int,
    val note: String = ""
)

data class AllTimeAccountingSnapshot(
    val workersCount: Int = 0,
    val activeWorkersCount: Int = 0,
    val totalHoursAllTime: Double = 0.0,
    val totalEarnedAllTime: Double = 0.0,
    val totalAdvancesAllTime: Double = 0.0,
    val totalSalaryPaidAllTime: Double = 0.0,
    val totalBalanceToPay: Double = 0.0,
    val workersNeedingRateCheck: Int = 0,
    val workerPayrolls: List<WorkerAllTimePayroll> = emptyList(),
    val allOperations: List<FinancialOperation> = emptyList(),
    val monthlySummaries: List<MonthlyFinancialSummary> = emptyList(),
    val workerMonthlyHours: List<WorkerMonthlyHoursRow> = emptyList()
)

data class WorkerPayrollSummary(
    val worker: Worker,
    val totalHours: Double,
    val hourlyRate: Double,
    val earnedTotal: Double,
    val advancesTotal: Double,
    val balanceToPay: Double,
    val advancesList: List<AdvancePayment>
)

data class DateAdvanceGroup(
    val date: String,
    val items: List<AdvancePayment>,
    val totalAmount: Double = items.sumOf { it.amount }
) {
    val orderedItems: List<AdvancePayment>
        get() = items.sortedBy { it.id }

    fun formatAsShareText(): String {
        val sb = StringBuilder()
        sb.appendLine(date)
        orderedItems.forEachIndexed { index, item ->
            val amountStr = if (item.amount % 1.0 == 0.0) item.amount.toInt().toString() else "%.2f".format(item.amount)
            sb.appendLine("${index + 1}:${item.workerName} $amountStr")
        }
        val totalStr = if (totalAmount % 1.0 == 0.0) totalAmount.toInt().toString() else "%.2f".format(totalAmount)
        sb.append("Итого $totalStr")
        return sb.toString()
    }
}

fun parseDmyDate(dateStr: String): LocalDate? {
    val trimmed = dateStr.trim()
    if (trimmed.isEmpty()) return null
    return try {
        LocalDate.parse(trimmed, DMY_FORMATTER)
    } catch (_: Exception) {
        try {
            LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (_: Exception) {
            null
        }
    }
}
