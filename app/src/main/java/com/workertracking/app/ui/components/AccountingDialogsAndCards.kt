package com.workertracking.app.ui.components

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.workertracking.app.model.AccountingCalculator
import com.workertracking.app.model.AllTimeAccountingSnapshot
import com.workertracking.app.model.FinancialOperation
import com.workertracking.app.model.FinancialOperationType
import com.workertracking.app.model.MonthInfo
import com.workertracking.app.model.RateResolutionStatus
import com.workertracking.app.model.Worker
import com.workertracking.app.model.WorkerAllTimePayroll
import com.workertracking.app.ui.screens.WorkerPickerModalDialog
import com.workertracking.app.ui.theme.ColorAbsent
import com.workertracking.app.ui.theme.ColorAbsentBg
import com.workertracking.app.ui.theme.ColorPresent
import com.workertracking.app.ui.theme.ColorPresentBg
import com.workertracking.app.ui.theme.ColorSick
import com.workertracking.app.ui.theme.ColorSickBg
import com.workertracking.app.ui.theme.ColorVacation
import com.workertracking.app.ui.theme.ColorVacationBg
import com.workertracking.app.ui.theme.PrimaryBlue
import java.util.Calendar

@Composable
fun AllTimeAccountingSummaryCard(
    snapshot: AllTimeAccountingSnapshot,
    onOpenRateCheck: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatTile(
                    label = "Заработано",
                    value = "${AccountingCalculator.formatNumber(snapshot.totalEarnedAllTime)} zł",
                    bgColor = ColorPresentBg,
                    valueColor = ColorPresent,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = "Авансы",
                    value = "${AccountingCalculator.formatNumber(snapshot.totalAdvancesAllTime)} zł",
                    bgColor = ColorSickBg,
                    valueColor = ColorSick,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatTile(
                    label = "Выплачено ЗП",
                    value = "${AccountingCalculator.formatNumber(snapshot.totalSalaryPaidAllTime)} zł",
                    bgColor = ColorVacationBg,
                    valueColor = ColorVacation,
                    modifier = Modifier.weight(1f)
                )
                val balBg = if (snapshot.totalBalanceToPay > 0.01) ColorSickBg else if (snapshot.totalBalanceToPay < -0.01) ColorAbsentBg else ColorPresentBg
                val balFg = if (snapshot.totalBalanceToPay > 0.01) ColorSick else if (snapshot.totalBalanceToPay < -0.01) ColorAbsent else ColorPresent
                SummaryStatTile(
                    label = "Остаток к выплате",
                    value = "${AccountingCalculator.formatNumber(snapshot.totalBalanceToPay)} zł",
                    bgColor = balBg,
                    valueColor = balFg,
                    modifier = Modifier.weight(1f)
                )
            }

            if (snapshot.workersNeedingRateCheck > 0) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenRateCheck() },
                    color = ColorSickBg,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = ColorSick,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${snapshot.workersNeedingRateCheck} раб. имеют часы без подтверждённой истории ставок",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = ColorSick,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Проверить",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = PrimaryBlue
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    bgColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = bgColor.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
        }
    }
}

@Composable
fun WorkerAllTimePayrollCard(
    payroll: WorkerAllTimePayroll,
    onAddSalaryPayment: () -> Unit,
    onOpenRateHistory: () -> Unit
) {
    val needsCheck = payroll.rateStatus == RateResolutionStatus.UNVERIFIED_CURRENT ||
        payroll.rateStatus == RateResolutionStatus.PARTIAL_MISSING_HISTORY

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = payroll.worker.fullName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (payroll.worker.position.isNotBlank()) {
                        Text(
                            text = payroll.worker.position,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Rate badge
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenRateHistory() },
                    color = if (needsCheck) ColorSickBg else PrimaryBlue.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (needsCheck) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = ColorSick, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = payroll.effectiveRateLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (needsCheck) ColorSick else PrimaryBlue
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricMiniColumn("Часы", "${AccountingCalculator.formatHours(payroll.totalHours)} ч", MaterialTheme.colorScheme.onSurface)
                MetricMiniColumn("Заработано", "${AccountingCalculator.formatNumber(payroll.earnedTotal)} zł", ColorPresent)
                MetricMiniColumn("Авансы", "${AccountingCalculator.formatNumber(payroll.advancesTotal)} zł", ColorSick)
                MetricMiniColumn("Выплаты ЗП", "${AccountingCalculator.formatNumber(payroll.salaryPaidTotal)} zł", ColorVacation)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val balColor = when {
                    payroll.balanceToPay > 0.01 -> ColorPresent
                    payroll.balanceToPay < -0.01 -> ColorAbsent
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column {
                    Text(text = "Остаток к выплате:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "${AccountingCalculator.formatNumber(payroll.balanceToPay)} zł",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = balColor
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenRateHistory,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = ButtonDefaults.TextButtonContentPadding
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ставки", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = onAddSalaryPayment,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        contentPadding = ButtonDefaults.TextButtonContentPadding
                    ) {
                        Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Выплата ЗП", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMiniColumn(title: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
fun FinancialOperationCard(
    operation: FinancialOperation,
    onDelete: () -> Unit
) {
    val isSalary = operation.type == FinancialOperationType.SALARY
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSalary) ColorVacationBg else ColorSickBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSalary) Icons.Default.Payments else Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    tint = if (isSalary) ColorVacation else ColorSick,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = operation.workerName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = if (isSalary) ColorVacationBg else ColorSickBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = operation.type.labelRu,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSalary) ColorVacation else ColorSick,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${operation.date} • ${operation.paymentMethod}" + if (operation.comment.isNotBlank()) " • ${operation.comment}" else "",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "${AccountingCalculator.formatNumber(operation.amount)} ${operation.currency}",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = if (isSalary) ColorVacation else ColorPresent
            )

            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Удалить",
                    tint = ColorAbsent.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SalaryPaymentFormDialog(
    workers: List<Worker>,
    workerPayrolls: List<WorkerAllTimePayroll>,
    initialWorker: Worker? = null,
    currentMonth: MonthInfo,
    onDismiss: () -> Unit,
    onSave: (
        worker: Worker,
        date: String,
        amount: Double,
        periodYear: Int?,
        periodMonth: Int?,
        paymentMethod: String,
        comment: String
    ) -> Unit
) {
    val context = LocalContext.current
    val cal = Calendar.getInstance()
    val todayStr = "%02d.%02d.%04d".format(
        cal.get(Calendar.DAY_OF_MONTH),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.YEAR)
    )

    var selectedWorker by remember { mutableStateOf(initialWorker ?: workers.firstOrNull()) }
    val payrollForSelected = workerPayrolls.firstOrNull { it.worker.id == selectedWorker?.id }
    val suggestedAmount = payrollForSelected?.balanceToPay?.takeIf { it > 0 }?.let { AccountingCalculator.formatNumber(it) } ?: ""

    var date by remember { mutableStateOf(todayStr) }
    var amountText by remember(selectedWorker?.id) { mutableStateOf(suggestedAmount) }
    var paymentMethod by remember { mutableStateOf("Наличные") }
    var includePeriod by remember { mutableStateOf(true) }
    var periodMonth by remember { mutableStateOf(currentMonth) }
    var comment by remember { mutableStateOf("") }
    var showWorkerPicker by remember { mutableStateOf(false) }

    val datePicker = remember(date) {
        val parts = date.split(".")
        DatePickerDialog(
            context,
            { _, y, m, d -> date = "%02d.%02d.%04d".format(d, m + 1, y) },
            parts.getOrNull(2)?.toIntOrNull() ?: cal.get(Calendar.YEAR),
            (parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1,
            parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Окончательная выплата ЗП", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Отдельная запись расчёта зарплаты", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть")
                    }
                }

                HorizontalDivider()

                // Worker picker
                Text("Работник", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                        .clickable { showWorkerPicker = true },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedWorker?.fullName ?: "Выберите работника",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
                    }
                }

                if (payrollForSelected != null) {
                    Surface(
                        color = ColorPresentBg.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Текущий остаток к выплате:",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = {
                                    if (payrollForSelected.balanceToPay > 0) {
                                        amountText = AccountingCalculator.formatNumber(payrollForSelected.balanceToPay)
                                    }
                                }
                            ) {
                                Text(
                                    text = "${AccountingCalculator.formatNumber(payrollForSelected.balanceToPay)} zł (вставить)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ColorPresent
                                )
                            }
                        }
                    }
                }

                // Date
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, PrimaryBlue.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .clickable { datePicker.show() },
                    color = PrimaryBlue.copy(alpha = 0.06f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = PrimaryBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Дата выплаты: $date", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("Изменить", fontSize = 12.sp, color = PrimaryBlue, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Сумма выплаты (zł)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )

                // Payment Method
                Text("Способ оплаты", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Наличные", "На карту").forEach { method ->
                        val active = paymentMethod == method
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { paymentMethod = method },
                            color = if (active) PrimaryBlue else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = method,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Optional Period chip
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val chipBg = if (includePeriod) ColorVacationBg else MaterialTheme.colorScheme.surfaceVariant
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { includePeriod = !includePeriod },
                        color = chipBg
                    ) {
                        Text(
                            text = if (includePeriod) "Период: ${periodMonth.titleShort} ✓" else "Без привязки к месяцу",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (includePeriod) ColorVacation else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Комментарий (необязательно)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Отмена")
                    }
                    val parsedAmt = amountText.replace(',', '.').toDoubleOrNull()
                    Button(
                        onClick = {
                            val w = selectedWorker
                            if (w != null && parsedAmt != null && parsedAmt > 0) {
                                onSave(
                                    w,
                                    date,
                                    parsedAmt,
                                    if (includePeriod) periodMonth.year else null,
                                    if (includePeriod) periodMonth.month else null,
                                    paymentMethod,
                                    comment.trim()
                                )
                            }
                        },
                        enabled = selectedWorker != null && parsedAmt != null && parsedAmt > 0,
                        modifier = Modifier.weight(1.3f),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
                    ) {
                        Text("Сохранить выплату", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showWorkerPicker) {
        WorkerPickerModalDialog(
            workers = workers,
            selectedWorker = selectedWorker,
            onDismiss = { showWorkerPicker = false },
            onSelect = {
                selectedWorker = it
                showWorkerPicker = false
            }
        )
    }
}

@Composable
fun RateHistoryDialog(
    workers: List<Worker>,
    workerPayrolls: List<WorkerAllTimePayroll>,
    initialWorker: Worker? = null,
    onDismiss: () -> Unit,
    onAddRate: (workerId: Long, rate: Double, effectiveFrom: String, note: String) -> Unit,
    onDeleteRate: (id: Long) -> Unit,
    onConfirmCurrentRate: (workerId: Long) -> Unit,
    onConfirmAllRates: () -> Unit
) {
    val context = LocalContext.current
    val cal = Calendar.getInstance()
    val todayStr = "%02d.%02d.%04d".format(
        cal.get(Calendar.DAY_OF_MONTH),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.YEAR)
    )

    val defaultTarget = initialWorker
        ?: workerPayrolls.firstOrNull {
            it.rateStatus == RateResolutionStatus.UNVERIFIED_CURRENT ||
                it.rateStatus == RateResolutionStatus.PARTIAL_MISSING_HISTORY
        }?.worker
        ?: workers.firstOrNull()

    var selectedWorker by remember { mutableStateOf(defaultTarget) }
    var showWorkerPicker by remember { mutableStateOf(false) }

    val selectedPayroll = workerPayrolls.firstOrNull { it.worker.id == selectedWorker?.id }
    val unverifiedCount = workerPayrolls.count {
        it.rateStatus == RateResolutionStatus.UNVERIFIED_CURRENT ||
            it.rateStatus == RateResolutionStatus.PARTIAL_MISSING_HISTORY
    }

    var newRateText by remember(selectedWorker?.id) {
        mutableStateOf(
            selectedWorker?.hourlyRate?.takeIf { it > 0 }?.let { AccountingCalculator.formatNumber(it) } ?: ""
        )
    }
    var effectiveFrom by remember { mutableStateOf(todayStr) }
    var note by remember { mutableStateOf("") }

    val datePicker = remember(effectiveFrom) {
        val parts = effectiveFrom.split(".")
        DatePickerDialog(
            context,
            { _, y, m, d -> effectiveFrom = "%02d.%02d.%04d".format(d, m + 1, y) },
            parts.getOrNull(2)?.toIntOrNull() ?: cal.get(Calendar.YEAR),
            (parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1,
            parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("История ставок", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Защита прошлых часов при смене ставки", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть")
                    }
                }

                if (unverifiedCount > 0) {
                    Surface(color = ColorSickBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Для $unverifiedCount раб. есть старые часы без истории ставок. Текущая ставка применяется только после подтверждения или ручного ввода:",
                                fontSize = 11.sp,
                                color = ColorSick
                            )
                            Button(
                                onClick = onConfirmAllRates,
                                colors = ButtonDefaults.buttonColors(containerColor = ColorPresent),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Подтвердить текущие ставки для всех", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Worker selector
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                        .clickable { showWorkerPicker = true },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedWorker?.fullName ?: "Выберите работника",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
                    }
                }

                if (selectedPayroll != null && selectedPayroll.uncoveredHours > 0) {
                    Surface(color = ColorAbsentBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Без истории: ${AccountingCalculator.formatHours(selectedPayroll.uncoveredHours)} ч" +
                                    (selectedPayroll.earliestMissingDate?.let { " (с $it)" } ?: ""),
                                fontSize = 11.sp,
                                color = ColorAbsent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (selectedPayroll.worker.hourlyRate > 0) {
                                TextButton(onClick = { onConfirmCurrentRate(selectedPayroll.worker.id) }) {
                                    Text(
                                        text = "Применить ${AccountingCalculator.formatNumber(selectedPayroll.worker.hourlyRate)} zł",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PrimaryBlue
                                    )
                                }
                            }
                        }
                    }
                }

                // Existing history records for worker
                val records = selectedPayroll?.rateHistory.orEmpty()
                if (records.isEmpty()) {
                    Text(
                        text = "Записей истории ставок пока нет.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        records.forEach { rec ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "с ${rec.effectiveFrom} — ${AccountingCalculator.formatNumber(rec.rate)} zł/ч",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (rec.note.isNotBlank()) {
                                            Text(text = rec.note, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    IconButton(onClick = { onDeleteRate(rec.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = ColorAbsent, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("Добавить изменение ставки", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newRateText,
                        onValueChange = { newRateText = it },
                        label = { Text("Ставка (zł/ч)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, PrimaryBlue.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .clickable { datePicker.show() },
                        color = PrimaryBlue.copy(alpha = 0.08f)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text("Действует с:", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(effectiveFrom, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Причина / комментарий") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val parsedRate = newRateText.replace(',', '.').toDoubleOrNull()
                Button(
                    onClick = {
                        val w = selectedWorker
                        if (w != null && parsedRate != null && parsedRate > 0) {
                            onAddRate(w.id, parsedRate, effectiveFrom, note.trim())
                            note = ""
                        }
                    },
                    enabled = selectedWorker != null && parsedRate != null && parsedRate > 0,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Сохранить ставку в историю", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showWorkerPicker) {
        WorkerPickerModalDialog(
            workers = workers,
            selectedWorker = selectedWorker,
            onDismiss = { showWorkerPicker = false },
            onSelect = {
                selectedWorker = it
                showWorkerPicker = false
            }
        )
    }
}
