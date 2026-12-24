package com.workertracking.app.excel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.workertracking.app.model.AllTimeAccountingSnapshot
import com.workertracking.app.model.AttendanceEntry
import com.workertracking.app.model.AttendanceStatus
import com.workertracking.app.model.FinancialOperationType
import com.workertracking.app.model.MonthInfo
import com.workertracking.app.model.RateResolutionStatus
import com.workertracking.app.model.Worker
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportResult(
    val monthInfo: MonthInfo?,
    val workers: List<Worker>,
    val entries: List<AttendanceEntry>
)

class ExcelManager(private val context: Context) {

    // ==========================================
    // 1. EXPORT TIMESHEET (TABEL / LISTA OBECNOŚCI)
    // ==========================================
    fun exportTimesheet(
        monthInfo: MonthInfo,
        workers: List<Worker>,
        entries: List<AttendanceEntry>,
        companyName: String = "DreamHaus",
        responsiblePerson: String = "Maksym Terekhov"
    ): File {
        val excelDir = File(context.cacheDir, "excel").apply { mkdirs() }
        val outputFile = File(excelDir, "timesheet_${monthInfo.year}_${monthInfo.month}.xlsx")

        val templateStream = try {
            context.assets.open("template_timesheet.xlsx")
        } catch (e: Exception) {
            throw IllegalStateException("Template asset template_timesheet.xlsx not found", e)
        }

        val zipEntries = mutableMapOf<String, ByteArray>()
        ZipInputStream(templateStream).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val baos = ByteArrayOutputStream()
                zis.copyTo(baos)
                zipEntries[entry.name] = baos.toByteArray()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sheetKey = "xl/worksheets/sheet1.xml"
        if (zipEntries.containsKey(sheetKey)) {
            val originalXml = String(zipEntries[sheetKey]!!, Charsets.UTF_8)
            val modifiedXml = generateSheetXml(originalXml, monthInfo, workers, entries, companyName, responsiblePerson)
            zipEntries[sheetKey] = modifiedXml.toByteArray(Charsets.UTF_8)
        }

        val stylesKey = "xl/styles.xml"
        zipEntries[stylesKey] = getEnhancedTimesheetStylesXml().toByteArray(Charsets.UTF_8)

        FileOutputStream(outputFile).use { fos ->
            ZipOutputStream(fos).use { zos ->
                for ((name, bytes) in zipEntries) {
                    val newEntry = ZipEntry(name)
                    zos.putNextEntry(newEntry)
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }

        return outputFile
    }

    private fun generateSheetXml(
        originalXml: String,
        monthInfo: MonthInfo,
        workers: List<Worker>,
        entries: List<AttendanceEntry>,
        companyName: String,
        responsiblePerson: String
    ): String {
        val entryMap = entries.filter { it.year == monthInfo.year && it.month == monthInfo.month }
            .associateBy { "${it.workerId}_${it.day}" }

        val activeWorkers = workers.filter { it.isActive }

        // Update Row 1 with Company Name & Title
        val row1Pattern = Pattern.compile("(<row[^>]*r=\"1\"[^>]*>)(.*?)(</row>)", Pattern.DOTALL)
        val row1Title = "${companyName.uppercase()}  •  ТАБЕЛЬ УЧЁТА ПОСЕЩЕНИЙ  /  LISTA OBECNOŚCI"
        val row1Xml = "<row r=\"1\" spans=\"1:36\"><c r=\"A1\" s=\"1\" t=\"inlineStr\"><is><t>${escapeXml(row1Title)}</t></is></c></row>"

        var xmlWithHeader = if (row1Pattern.matcher(originalXml).find()) {
            row1Pattern.matcher(originalXml).replaceFirst(row1Xml)
        } else {
            originalXml
        }

        // Update Row 2 with Month & Responsible person
        val monthPattern = Pattern.compile("(<row[^>]*r=\"2\"[^>]*>)(.*?)(</row>)", Pattern.DOTALL)
        val monthHeaderLegend = "Фирма: $companyName   •   Месяц: ${monthInfo.titleRuPl}   •   Заполнил: $responsiblePerson       [🟢 Явка=часы, 🔴 Н/N=неявка, 🟡 Б/Ch=болезнь, 🔵 О/U=отпуск, ⚪ В/W=выходной]"
        val row2Xml = "<row r=\"2\" spans=\"1:36\"><c r=\"A2\" s=\"2\" t=\"inlineStr\"><is><t>${escapeXml(monthHeaderLegend)}</t></is></c></row>"

        xmlWithHeader = if (monthPattern.matcher(xmlWithHeader).find()) {
            monthPattern.matcher(xmlWithHeader).replaceFirst(row2Xml)
        } else {
            xmlWithHeader
        }

        // Build worker rows (rows 4 to 4 + size - 1)
        val rowBlocks = StringBuilder()
        var grandTotalDays = 0
        var grandTotalHours = 0.0

        activeWorkers.forEachIndexed { index, worker ->
            val rowNum = 4 + index
            val (rowXml, days, hours) = buildWorkerRowXmlWithStats(rowNum, index + 1, worker, monthInfo, entryMap)
            rowBlocks.append(rowXml)
            grandTotalDays += days
            grandTotalHours += hours
        }

        val totalRowNum = 4 + activeWorkers.size
        // Summary Row "ИТОГО / RAZEM"
        rowBlocks.append("<row r=\"$totalRowNum\" spans=\"1:36\">")
        rowBlocks.append("<c r=\"A$totalRowNum\" s=\"4\"/>")
        rowBlocks.append("<c r=\"B$totalRowNum\" s=\"5\" t=\"inlineStr\"><is><t>ИТОГО / RAZEM</t></is></c>")
        for (day in 1..31) {
            val colLetter = getColumnLetter(day + 2)
            rowBlocks.append("<c r=\"$colLetter$totalRowNum\" s=\"4\"/>")
        }
        rowBlocks.append("<c r=\"AH$totalRowNum\" s=\"4\"><v>$grandTotalDays</v></c>")
        val hStr = if (grandTotalHours % 1.0 == 0.0) grandTotalHours.toInt().toString() else grandTotalHours.toString()
        rowBlocks.append("<c r=\"AI$totalRowNum\" s=\"4\"><v>$hStr</v></c>")
        rowBlocks.append("<c r=\"AJ$totalRowNum\" s=\"5\"/>")
        rowBlocks.append("</row>")

        // Visual Colored Legend Row below table
        val legendRow = totalRowNum + 1
        rowBlocks.append("<row r=\"$legendRow\" spans=\"1:36\" ht=\"20\" customHeight=\"1\">")
        rowBlocks.append("<c r=\"B$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Обозначения / Legenda:</t></is></c>")
        rowBlocks.append("<c r=\"C$legendRow\" s=\"16\"><v>10</v></c>")
        rowBlocks.append("<c r=\"D$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Явка (часы)</t></is></c>")
        rowBlocks.append("<c r=\"G$legendRow\" s=\"17\" t=\"inlineStr\"><is><t>Н</t></is></c>")
        rowBlocks.append("<c r=\"H$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Неявка</t></is></c>")
        rowBlocks.append("<c r=\"K$legendRow\" s=\"18\" t=\"inlineStr\"><is><t>Б</t></is></c>")
        rowBlocks.append("<c r=\"L$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Болезнь</t></is></c>")
        rowBlocks.append("<c r=\"O$legendRow\" s=\"19\" t=\"inlineStr\"><is><t>О</t></is></c>")
        rowBlocks.append("<c r=\"P$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Отпуск</t></is></c>")
        rowBlocks.append("<c r=\"S$legendRow\" s=\"20\" t=\"inlineStr\"><is><t>В</t></is></c>")
        rowBlocks.append("<c r=\"T$legendRow\" s=\"5\" t=\"inlineStr\"><is><t>Выходной</t></is></c>")
        rowBlocks.append("</row>")

        // Spacer Row
        val spacerRow = totalRowNum + 2
        rowBlocks.append("<row r=\"$spacerRow\" spans=\"1:36\"/>")

        // Signature Row 1: Sporządził (Maksym Terekhov)
        val sigRow1 = totalRowNum + 3
        rowBlocks.append("<row r=\"$sigRow1\" spans=\"1:36\" ht=\"24\" customHeight=\"1\">")
        rowBlocks.append("<c r=\"B$sigRow1\" s=\"5\" t=\"inlineStr\"><is><t>Заполнил / Sporządził: $responsiblePerson ($companyName)</t></is></c>")
        rowBlocks.append("<c r=\"H$sigRow1\" s=\"5\" t=\"inlineStr\"><is><t>Подпись / Podpis: ___________________</t></is></c>")
        rowBlocks.append("<c r=\"P$sigRow1\" s=\"5\" t=\"inlineStr\"><is><t>Дата / Data: __.__.202_</t></is></c>")
        rowBlocks.append("</row>")

        // Signature Row 2: Sprawdził / Kierownik robót
        val sigRow2 = totalRowNum + 4
        rowBlocks.append("<row r=\"$sigRow2\" spans=\"1:36\" ht=\"24\" customHeight=\"1\">")
        rowBlocks.append("<c r=\"B$sigRow2\" s=\"5\" t=\"inlineStr\"><is><t>Проверил / Sprawdził: ___________________ (Kierownik robót)</t></is></c>")
        rowBlocks.append("<c r=\"H$sigRow2\" s=\"5\" t=\"inlineStr\"><is><t>Подпись / Podpis: ___________________</t></is></c>")
        rowBlocks.append("<c r=\"P$sigRow2\" s=\"5\" t=\"inlineStr\"><is><t>Печать / Pieczęć: ( M.P. )</t></is></c>")
        rowBlocks.append("</row>")

        val rowsStartIdx = xmlWithHeader.indexOf("<row r=\"4\"")
        val rowsEndIdx = xmlWithHeader.indexOf("</sheetData>")

        if (rowsStartIdx != -1 && rowsEndIdx != -1) {
            val prefix = xmlWithHeader.substring(0, rowsStartIdx)
            val suffix = xmlWithHeader.substring(rowsEndIdx)
            return prefix + rowBlocks.toString() + suffix
        }

        return xmlWithHeader
    }

    private data class RowStats(val rowXml: String, val days: Int, val hours: Double)

    private fun buildWorkerRowXmlWithStats(
        rowNum: Int,
        orderIndex: Int,
        worker: Worker,
        monthInfo: MonthInfo,
        entryMap: Map<String, AttendanceEntry>
    ): RowStats {
        val sb = StringBuilder()
        sb.append("<row r=\"$rowNum\" spans=\"1:36\">")

        sb.append("<c r=\"A$rowNum\" s=\"4\"><v>$orderIndex</v></c>")
        sb.append("<c r=\"B$rowNum\" s=\"5\" t=\"inlineStr\"><is><t>${escapeXml(worker.fullName)}</t></is></c>")

        var totalDays = 0
        var totalHours = 0.0

        for (day in 1..31) {
            val colLetter = getColumnLetter(day + 2)
            val cellRef = "$colLetter$rowNum"
            val entry = entryMap["${worker.id}_$day"]

            if (day > monthInfo.daysInMonth) {
                // Inactive day outside month: blocked gray fill
                sb.append("<c r=\"$cellRef\" s=\"21\"/>")
            } else if (entry != null) {
                if (entry.hours != null && entry.hours > 0) {
                    totalDays++
                    totalHours += entry.hours
                    val hoursStr = if (entry.hours % 1.0 == 0.0) entry.hours.toInt().toString() else entry.hours.toString()
                    // Green badge (#D1FAE5) with dark green bold text (#065F46)
                    sb.append("<c r=\"$cellRef\" s=\"16\"><v>$hoursStr</v></c>")
                } else if (entry.status != null) {
                    val (styleIdx, code) = when (entry.status) {
                        AttendanceStatus.ABSENT -> Pair("17", entry.status.codeRu)   // Red (#FEE2E2), dark red bold
                        AttendanceStatus.SICK -> Pair("18", entry.status.codeRu)     // Yellow (#FEF3C7), dark amber bold
                        AttendanceStatus.VACATION -> Pair("19", entry.status.codeRu) // Sky blue (#E0F2FE), dark blue bold
                        AttendanceStatus.DAY_OFF -> Pair("20", entry.status.codeRu)  // Soft gray (#F3F4F6), dark gray bold
                        AttendanceStatus.PRESENT -> Pair("16", entry.status.codeRu)  // Green (#D1FAE5)
                    }
                    sb.append("<c r=\"$cellRef\" s=\"$styleIdx\" t=\"inlineStr\"><is><t>$code</t></is></c>")
                } else {
                    sb.append("<c r=\"$cellRef\" s=\"22\"/>")
                }
            } else {
                sb.append("<c r=\"$cellRef\" s=\"22\"/>")
            }
        }

        val totalDaysStr = totalDays.toString()
        sb.append("<c r=\"AH$rowNum\" s=\"4\"><f>COUNT(C$rowNum:AG$rowNum)</f><v>$totalDaysStr</v></c>")

        val totalHoursStr = if (totalHours % 1.0 == 0.0) totalHours.toInt().toString() else totalHours.toString()
        sb.append("<c r=\"AI$rowNum\" s=\"4\"><f>SUM(C$rowNum:AG$rowNum)</f><v>$totalHoursStr</v></c>")

        val notes = escapeXml(worker.notes)
        if (notes.isNotEmpty()) {
            sb.append("<c r=\"AJ$rowNum\" s=\"5\" t=\"inlineStr\"><is><t>$notes</t></is></c>")
        } else {
            sb.append("<c r=\"AJ$rowNum\" s=\"5\"/>")
        }

        sb.append("</row>")
        return RowStats(sb.toString(), totalDays, totalHours)
    }

    private fun getEnhancedTimesheetStylesXml(): String {
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:x14ac="http://schemas.microsoft.com/office/spreadsheetml/2009/9/ac" xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006">
  <fonts count="12">
    <font><sz val="11.0"/><color theme="1"/><name val="Calibri"/><scheme val="minor"/></font>
    <font><b/><sz val="13.0"/><color theme="1"/><name val="Calibri"/></font>
    <font><i/><sz val="8.0"/><color theme="1"/><name val="Calibri"/></font>
    <font><b/><sz val="8.0"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><sz val="11.0"/><color theme="1"/><name val="Calibri"/></font>
    <font><sz val="10.0"/><color theme="1"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color theme="1"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color rgb="FF047857"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color rgb="FFB91C1C"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color rgb="FF92400E"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color rgb="FF0369A1"/><name val="Calibri"/></font>
    <font><b/><sz val="11.0"/><color rgb="FF1E293B"/><name val="Calibri"/></font>
  </fonts>
  <fills count="12">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="lightGray"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF2F5496"/><bgColor rgb="FF2F5496"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFD9E2F3"/><bgColor rgb="FFD9E2F3"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFFFFF"/><bgColor rgb="FFFFFFFF"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFF2CC"/><bgColor rgb="FFFFF2CC"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFA7F3D0"/><bgColor rgb="FFA7F3D0"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFECACA"/><bgColor rgb="FFFECACA"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFDE68A"/><bgColor rgb="FFFDE68A"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFBAE6FD"/><bgColor rgb="FFBAE6FD"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFCBD5E1"/><bgColor rgb="FFCBD5E1"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF94A3B8"/><bgColor rgb="FF94A3B8"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border/>
    <border>
      <left style="thin"><color rgb="FFB0B0B0"/></left>
      <right style="thin"><color rgb="FFB0B0B0"/></right>
      <top style="thin"><color rgb="FFB0B0B0"/></top>
      <bottom style="thin"><color rgb="FFB0B0B0"/></bottom>
    </border>
  </borders>
  <cellStyleXfs count="1">
    <xf borderId="0" fillId="0" fontId="0" numFmtId="0" applyAlignment="1" applyFont="1"/>
  </cellStyleXfs>
  <cellXfs count="23">
    <xf borderId="0" fillId="0" fontId="0" numFmtId="0" xfId="0" applyAlignment="1" applyFont="1"><alignment readingOrder="0" shrinkToFit="0" vertical="bottom" wrapText="0"/></xf>
    <xf borderId="0" fillId="0" fontId="1" numFmtId="0" xfId="0" applyAlignment="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="0" fillId="0" fontId="2" numFmtId="0" xfId="0" applyAlignment="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="2" fontId="3" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" shrinkToFit="0" vertical="center" wrapText="1"/></xf>
    <xf borderId="1" fillId="3" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="3" fontId="5" numFmtId="0" xfId="0" applyBorder="1" applyFill="1" applyFont="1"/>
    <xf borderId="1" fillId="3" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" readingOrder="0"/></xf>
    <xf borderId="1" fillId="3" fontId="6" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="3" fontId="4" numFmtId="0" xfId="0" applyBorder="1" applyFill="1" applyFont="1"/>
    <xf borderId="1" fillId="4" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="4" fontId="5" numFmtId="0" xfId="0" applyBorder="1" applyFill="1" applyFont="1"/>
    <xf borderId="1" fillId="4" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" readingOrder="0"/></xf>
    <xf borderId="1" fillId="4" fontId="6" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="4" fontId="4" numFmtId="0" xfId="0" applyBorder="1" applyFill="1" applyFont="1"/>
    <xf borderId="1" fillId="5" fontId="6" numFmtId="0" xfId="0" applyBorder="1" applyFill="1" applyFont="1"/>
    <xf borderId="1" fillId="5" fontId="6" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center"/></xf>
    <xf borderId="1" fillId="6" fontId="7" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="7" fontId="8" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="8" fontId="9" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="9" fontId="10" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="10" fontId="11" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="11" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf borderId="1" fillId="4" fontId="4" numFmtId="0" xfId="0" applyAlignment="1" applyBorder="1" applyFill="1" applyFont="1"><alignment horizontal="center" vertical="center"/></xf>
  </cellXfs>
  <cellStyles count="1">
    <cellStyle xfId="0" name="Normal" builtinId="0"/>
  </cellStyles>
  <dxfs count="0"/>
</styleSheet>""".trimIndent()
    }

    // ==========================================
    // 2. EXPORT WORKERS REGISTRY AS SEPARATE EXCEL
    // ==========================================
    fun exportWorkersRegistry(
        workers: List<Worker>,
        companyName: String = "DreamHaus",
        responsiblePerson: String = "Maksym Terekhov"
    ): File {
        val excelDir = File(context.cacheDir, "excel").apply { mkdirs() }
        val outputFile = File(excelDir, "rejestr_pracownikow.xlsx")

        val typesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>""".trimIndent()

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".trimIndent()

        val wbRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""".trimIndent()

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Рабочие - Pracownicy" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>""".trimIndent()

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="4">
    <font><sz val="10"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="13"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><i/><sz val="9"/><color rgb="FF64748B"/><name val="Calibri"/></font>
  </fonts>
  <fills count="4">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1E293B"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF2563EB"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="6">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" alignment="center"/>
    <xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" alignment="center"/>
    <xf numFmtId="0" fontId="1" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" alignment="center"/>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" alignment="center"/>
  </cellXfs>
</styleSheet>""".trimIndent()

        val sheetXml = buildWorkersSheetXml(workers, companyName, responsiblePerson)

        FileOutputStream(outputFile).use { fos ->
            ZipOutputStream(fos).use { zos ->
                fun addFile(path: String, content: String) {
                    val entry = ZipEntry(path)
                    zos.putNextEntry(entry)
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                addFile("[Content_Types].xml", typesXml)
                addFile("_rels/.rels", relsXml)
                addFile("xl/_rels/workbook.xml.rels", wbRelsXml)
                addFile("xl/workbook.xml", workbookXml)
                addFile("xl/styles.xml", stylesXml)
                addFile("xl/worksheets/sheet1.xml", sheetXml)
            }
        }

        return outputFile
    }

    private fun buildWorkersSheetXml(
        workers: List<Worker>,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val totalCount = workers.size
        val activeCount = workers.count { it.isActive }

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")

        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")   // A: №
        sb.append("""<col min="2" max="2" width="28" customWidth="1"/>""")  // B: ФИО
        sb.append("""<col min="3" max="3" width="24" customWidth="1"/>""")  // C: Должность
        sb.append("""<col min="4" max="4" width="16" customWidth="1"/>""")  // D: Ставка
        sb.append("""<col min="5" max="5" width="18" customWidth="1"/>""")  // E: Телефон
        sb.append("""<col min="6" max="6" width="18" customWidth="1"/>""")  // F: SEP
        sb.append("""<col min="7" max="7" width="14" customWidth="1"/>""")  // G: Обувь
        sb.append("""<col min="8" max="8" width="14" customWidth="1"/>""")  // H: Куртка
        sb.append("""<col min="9" max="9" width="14" customWidth="1"/>""")  // I: Штаны
        sb.append("""<col min="10" max="10" width="14" customWidth="1"/>""")// J: Год рожд.
        sb.append("""<col min="11" max="11" width="12" customWidth="1"/>""")// K: Возраст
        sb.append("""<col min="12" max="12" width="26" customWidth="1"/>""")// L: Примечания
        sb.append("</cols>")

        sb.append("<sheetData>")

        // Row 1: Title Banner with Company Name
        sb.append("""<row r="1" ht="32" customHeight="1">""")
        sb.append("""<c r="A1" s="1" t="inlineStr"><is><t>${escapeXml(companyName.uppercase())}  •  РЕЕСТР СОТРУДНИКОВ  /  REJESTR PRACOWNIKÓW</t></is></c>""")
        sb.append("</row>")

        // Row 2: Subtitle with date and responsible person
        sb.append("""<row r="2" ht="22" customHeight="1">""")
        sb.append("""<c r="A2" s="2" t="inlineStr"><is><t>Фирма: $companyName   •   Составил / Sporządził: $responsiblePerson   •   Дата: $todayStr   •   Сотрудников: $totalCount (активных: $activeCount)</t></is></c>""")
        sb.append("</row>")

        // Row 3: Headers
        sb.append("""<row r="3" ht="24" customHeight="1">""")
        val headers = listOf(
            "A3" to "№",
            "B3" to "ФИО / Imię i nazwisko",
            "C3" to "Должность / Stanowisko",
            "D3" to "Ставка (zł/ч)",
            "E3" to "Телефон / Telefon",
            "F3" to "SEP (Uprawnienia)",
            "G3" to "Обувь / Buty",
            "H3" to "Куртка / Kurtka",
            "I3" to "Штаны / Spodnie",
            "J3" to "Год рожд.",
            "K3" to "Возраст",
            "L3" to "Примечания / Uwagi"
        )
        headers.forEach { (ref, label) ->
            sb.append("""<c r="$ref" s="3" t="inlineStr"><is><t>${escapeXml(label)}</t></is></c>""")
        }
        sb.append("</row>")

        // Rows 4+: Worker records
        workers.forEachIndexed { index, worker ->
            val r = 4 + index
            sb.append("""<row r="$r" ht="20" customHeight="1">""")

            sb.append("""<c r="A$r" s="5"><v>${index + 1}</v></c>""")
            sb.append("""<c r="B$r" s="4" t="inlineStr"><is><t>${escapeXml(worker.fullName)}</t></is></c>""")
            sb.append("""<c r="C$r" s="4" t="inlineStr"><is><t>${escapeXml(worker.position)}</t></is></c>""")

            val rateText = if (worker.hourlyRate > 0) "${worker.hourlyRate} zł" else "—"
            sb.append("""<c r="D$r" s="5" t="inlineStr"><is><t>${escapeXml(rateText)}</t></is></c>""")
            sb.append("""<c r="E$r" s="5" t="inlineStr"><is><t>${escapeXml(worker.phone.ifEmpty { "—" })}</t></is></c>""")

            val sepText = if (worker.hasSep) {
                if (worker.sepDetails.isNotBlank()) "Да (${worker.sepDetails})" else "Да (SEP)"
            } else {
                "Нет"
            }
            sb.append("""<c r="F$r" s="5" t="inlineStr"><is><t>${escapeXml(sepText)}</t></is></c>""")
            sb.append("""<c r="G$r" s="5" t="inlineStr"><is><t>${escapeXml(worker.shoeSize.ifEmpty { "—" })}</t></is></c>""")
            sb.append("""<c r="H$r" s="5" t="inlineStr"><is><t>${escapeXml(worker.jacketSize.ifEmpty { "—" })}</t></is></c>""")
            sb.append("""<c r="I$r" s="5" t="inlineStr"><is><t>${escapeXml(worker.pantsSize.ifEmpty { "—" })}</t></is></c>""")

            val byText = worker.birthYear?.toString() ?: "—"
            sb.append("""<c r="J$r" s="5" t="inlineStr"><is><t>${escapeXml(byText)}</t></is></c>""")

            val ageText = worker.age?.toString() ?: "—"
            sb.append("""<c r="K$r" s="5" t="inlineStr"><is><t>${escapeXml(ageText)}</t></is></c>""")

            sb.append("""<c r="L$r" s="4" t="inlineStr"><is><t>${escapeXml(worker.notes)}</t></is></c>""")

            sb.append("</row>")
        }

        // Signature footer rows
        val lastR = 4 + workers.size
        val sig1 = lastR + 2
        sb.append("""<row r="$sig1" ht="24" customHeight="1">""")
        sb.append("""<c r="B$sig1" s="4" t="inlineStr"><is><t>Документ составил / Sporządził: $responsiblePerson ($companyName)</t></is></c>""")
        sb.append("""<c r="F$sig1" s="4" t="inlineStr"><is><t>Подпись / Podpis: ___________________</t></is></c>""")
        sb.append("""<c r="J$sig1" s="4" t="inlineStr"><is><t>Дата / Data: $todayStr</t></is></c>""")
        sb.append("</row>")

        val sig2 = lastR + 3
        sb.append("""<row r="$sig2" ht="24" customHeight="1">""")
        sb.append("""<c r="B$sig2" s="4" t="inlineStr"><is><t>Утвердил / Zatwierdził (Zarząd $companyName): ___________________</t></is></c>""")
        sb.append("""<c r="F$sig2" s="4" t="inlineStr"><is><t>Подпись / Podpis: ___________________</t></is></c>""")
        sb.append("""<c r="J$sig2" s="4" t="inlineStr"><is><t>Печать / Pieczęć: ( M.P. )</t></is></c>""")
        sb.append("</row>")

        sb.append("</sheetData>")

        sb.append("<mergeCells count=\"2\">")
        sb.append("""<mergeCell ref="A1:L1"/>""")
        sb.append("""<mergeCell ref="A2:L2"/>""")
        sb.append("</mergeCells>")

        sb.append("</worksheet>")
        return sb.toString()
    }

    // ==========================================
    // 2B. EXPORT FULL ACCOUNTING BOOK (Buhgalteria_DreamHaus.xlsx)
    // ==========================================

    fun exportFullAccountingWorkbook(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String = "DreamHaus",
        responsiblePerson: String = "Maksym Terekhov"
    ): File {
        val excelDir = File(context.cacheDir, "excel").apply { mkdirs() }
        val outputFile = File(excelDir, "Buhgalteria_DreamHaus.xlsx")

        val sheetNames = listOf(
            "01 Общая сводка",
            "02 Все операции",
            "03 Расчёт по работникам",
            "04 Помесячная сводка",
            "05 Рабочее время"
        )

        val typesXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            for (i in 1..sheetNames.size) {
                append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("</Types>")
        }

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".trimIndent()

        val wbRelsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            for (i in 1..sheetNames.size) {
                append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
            }
            append("""<Relationship Id="rId${sheetNames.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        }

        val workbookXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
            append("<sheets>")
            sheetNames.forEachIndexed { index, name ->
                val id = index + 1
                append("""<sheet name="${escapeXml(name)}" sheetId="$id" r:id="rId$id"/>""")
            }
            append("</sheets>")
            append("</workbook>")
        }

        val stylesXml = getAccountingStylesXml()
        val sheet1Xml = buildSheet01SummaryXml(snapshot, companyName, responsiblePerson)
        val sheet2Xml = buildSheet02OperationsXml(snapshot, companyName, responsiblePerson)
        val sheet3Xml = buildSheet03WorkersPayrollXml(snapshot, companyName, responsiblePerson)
        val sheet4Xml = buildSheet04MonthlySummaryXml(snapshot, companyName, responsiblePerson)
        val sheet5Xml = buildSheet05WorkingHoursXml(snapshot, companyName, responsiblePerson)

        FileOutputStream(outputFile).use { fos ->
            ZipOutputStream(fos).use { zos ->
                fun addFile(path: String, content: String) {
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                addFile("[Content_Types].xml", typesXml)
                addFile("_rels/.rels", relsXml)
                addFile("xl/_rels/workbook.xml.rels", wbRelsXml)
                addFile("xl/workbook.xml", workbookXml)
                addFile("xl/styles.xml", stylesXml)
                addFile("xl/worksheets/sheet1.xml", sheet1Xml)
                addFile("xl/worksheets/sheet2.xml", sheet2Xml)
                addFile("xl/worksheets/sheet3.xml", sheet3Xml)
                addFile("xl/worksheets/sheet4.xml", sheet4Xml)
                addFile("xl/worksheets/sheet5.xml", sheet5Xml)
            }
        }

        return outputFile
    }

    private fun getAccountingStylesXml(): String {
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="10">
    <font><sz val="10"/><name val="Calibri"/></font>
    <font><b/><sz val="14"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><i/><sz val="9"/><color rgb="FF475569"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF047857"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF0369A1"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF92400E"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFB91C1C"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
  </fonts>
  <fills count="9">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1E293B"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF2563EB"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFA7F3D0"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFBAE6FD"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFDE68A"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFECACA"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="22">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="3" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="4" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="4" fontId="4" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="5" fillId="5" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="6" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="7" fillId="7" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="8" fillId="8" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="4" fontId="5" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="4" fontId="7" fillId="7" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="4" fontId="8" fillId="8" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="9" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="4" fontId="9" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="9" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
  </cellXfs>
</styleSheet>""".trimIndent()
    }

    private fun xmlNum(value: Double): String {
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        return if (rounded % 1.0 == 0.0) rounded.toLong().toString()
        else String.format(java.util.Locale.US, "%.2f", rounded)
    }

    private fun appendTextCell(sb: StringBuilder, ref: String, style: Int, text: String) {
        sb.append("""<c r="$ref" s="$style" t="inlineStr"><is><t>${escapeXml(text)}</t></is></c>""")
    }

    private fun appendNumCell(sb: StringBuilder, ref: String, style: Int, value: Double) {
        sb.append("""<c r="$ref" s="$style"><v>${xmlNum(value)}</v></c>""")
    }

    private fun appendIntCell(sb: StringBuilder, ref: String, style: Int, value: Int) {
        sb.append("""<c r="$ref" s="$style"><v>$value</v></c>""")
    }

    private fun appendFormulaCell(sb: StringBuilder, ref: String, style: Int, formula: String, cachedValue: Double) {
        sb.append("""<c r="$ref" s="$style"><f>${escapeXml(formula)}</f><v>${xmlNum(cachedValue)}</v></c>""")
    }

    private fun buildSheetHeaderRows(
        sb: StringBuilder,
        title: String,
        subtitle: String,
        headers: List<String>
    ) {
        sb.append("""<row r="1" ht="30" customHeight="1">""")
        appendTextCell(sb, "A1", 1, title)
        sb.append("</row>")

        sb.append("""<row r="2" ht="20" customHeight="1">""")
        appendTextCell(sb, "A2", 2, subtitle)
        sb.append("</row>")

        sb.append("""<row r="3" ht="26" customHeight="1">""")
        headers.forEachIndexed { idx, label ->
            val col = getColumnLetter(idx + 1)
            appendTextCell(sb, "${col}3", 3, label)
        }
        sb.append("</row>")
    }

    private fun balanceStyleIndex(balance: Double): Int = when {
        balance > 0.005 -> 16 // Amber (остаток к выплате)
        balance < -0.005 -> 17 // Red (переплата)
        else -> 15 // Green (рассчитано)
    }

    private fun buildSheet01SummaryXml(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="38" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="22" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="44" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        buildSheetHeaderRows(
            sb,
            title = "${companyName.uppercase()} • ОБЩАЯ БУХГАЛТЕРСКАЯ СВОДКА",
            subtitle = "Фирма: $companyName • Составил: $responsiblePerson • Дата выгрузки: $todayStr",
            headers = listOf("Показатель", "Значение", "Пояснение")
        )

        // Row 4: Workers count
        sb.append("""<row r="4" ht="22" customHeight="1">""")
        appendTextCell(sb, "A4", 18, "Общее количество работников")
        appendIntCell(sb, "B4", 20, snapshot.workersCount)
        appendTextCell(sb, "C4", 4, "Активных в табеле: ${snapshot.activeWorkersCount}")
        sb.append("</row>")

        // Row 5: Total hours
        sb.append("""<row r="5" ht="22" customHeight="1">""")
        appendTextCell(sb, "A5", 18, "Отработано часов за всё время")
        appendNumCell(sb, "B5", 19, snapshot.totalHoursAllTime)
        appendTextCell(sb, "C5", 4, "Сумма часов по всем месяцам и работникам")
        sb.append("</row>")

        // Row 6: Earned total
        sb.append("""<row r="6" ht="22" customHeight="1">""")
        appendTextCell(sb, "A6", 18, "Заработано за всё время (zł)")
        appendNumCell(sb, "B6", 19, snapshot.totalEarnedAllTime)
        appendTextCell(sb, "C6", 4, "Часы × ставка на дату работы (по истории ставок)")
        sb.append("</row>")

        // Row 7: Advances total
        sb.append("""<row r="7" ht="22" customHeight="1">""")
        appendTextCell(sb, "A7", 18, "Выдано авансами (zł)")
        appendNumCell(sb, "B7", 19, snapshot.totalAdvancesAllTime)
        appendTextCell(sb, "C7", 4, "Все выданные авансы из журнала операций")
        sb.append("</row>")

        // Row 8: Final salaries total
        sb.append("""<row r="8" ht="22" customHeight="1">""")
        appendTextCell(sb, "A8", 18, "Выплачено зарплатой (zł)")
        appendNumCell(sb, "B8", 19, snapshot.totalSalaryPaidAllTime)
        appendTextCell(sb, "C8", 4, "Окончательные расчёты с работниками")
        sb.append("</row>")

        // Row 9: Remaining balance formula = B6 - B7 - B8
        val balStyle = balanceStyleIndex(snapshot.totalBalanceToPay)
        sb.append("""<row r="9" ht="24" customHeight="1">""")
        appendTextCell(sb, "A9", 18, "Осталось выплатить (zł)")
        appendFormulaCell(sb, "B9", balStyle, "B6-B7-B8", snapshot.totalBalanceToPay)
        appendTextCell(sb, "C9", 4, "Заработок − Авансы − Окончательные выплаты")
        sb.append("</row>")

        // Row 10: Unverified rate check notice
        val checkStyle = if (snapshot.workersNeedingRateCheck > 0) 14 else 11
        sb.append("""<row r="10" ht="22" customHeight="1">""")
        appendTextCell(sb, "A10", 18, "Проверка истории ставок")
        appendIntCell(sb, "B10", checkStyle, snapshot.workersNeedingRateCheck)
        appendTextCell(
            sb,
            "C10",
            4,
            if (snapshot.workersNeedingRateCheck > 0)
                "Работников с неподтверждённой ставкой за прошлые часы"
            else
                "Все отработанные часы покрыты историей ставок"
        )
        sb.append("</row>")

        sb.append("""<row r="12" ht="18" customHeight="1">""")
        appendTextCell(sb, "A12", 21, "Примечание: книга сформирована автоматически из актуальных данных приложения DreamHaus.")
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="3"><mergeCell ref="A1:C1"/><mergeCell ref="A2:C2"/><mergeCell ref="A12:C12"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheet02OperationsXml(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val opsChrono = snapshot.allOperations.sortedWith(compareBy({ it.parsedDate }, { it.id }))

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="3" topLeftCell="A4" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="14" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="20" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="28" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="16" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="16" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="34" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        buildSheetHeaderRows(
            sb,
            title = "${companyName.uppercase()} • ВСЕ ФИНАНСОВЫЕ ОПЕРАЦИИ",
            subtitle = "Авансы и окончательные выплаты зарплаты • Составил: $responsiblePerson • $todayStr",
            headers = listOf("№", "Дата", "Тип операции", "Работник", "Сумма (zł)", "Способ оплаты", "Комментарий")
        )

        opsChrono.forEachIndexed { idx, op ->
            val r = 4 + idx
            val typeStyle = if (op.type == FinancialOperationType.SALARY) 12 else 13
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            appendIntCell(sb, "A$r", 5, idx + 1)
            appendTextCell(sb, "B$r", 5, op.date)
            appendTextCell(sb, "C$r", typeStyle, op.type.labelRu)
            appendTextCell(sb, "D$r", 4, op.workerName)
            appendNumCell(sb, "E$r", 6, op.amount)
            appendTextCell(sb, "F$r", 5, op.paymentMethod)
            appendTextCell(sb, "G$r", 4, op.comment)
            sb.append("</row>")
        }

        val totalRow = 4 + opsChrono.size
        val sumAmount = opsChrono.sumOf { it.amount }
        sb.append("""<row r="$totalRow" ht="22" customHeight="1">""")
        appendTextCell(sb, "A$totalRow", 8, "")
        appendTextCell(sb, "B$totalRow", 8, "")
        appendTextCell(sb, "C$totalRow", 8, "")
        appendTextCell(sb, "D$totalRow", 8, "ИТОГО ВЫПЛАЧЕНО / RAZEM")
        if (opsChrono.isNotEmpty()) {
            appendFormulaCell(sb, "E$totalRow", 9, "SUM(E4:E${totalRow - 1})", sumAmount)
        } else {
            appendNumCell(sb, "E$totalRow", 9, 0.0)
        }
        appendTextCell(sb, "F$totalRow", 8, "")
        appendTextCell(sb, "G$totalRow", 8, "Операций: ${opsChrono.size}")
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:G1"/><mergeCell ref="A2:G2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheet03WorkersPayrollXml(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val rows = snapshot.workerPayrolls

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="3" topLeftCell="A4" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="26" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="22" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="12" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="14" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="20" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="16" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="16" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="20" customWidth="1"/>""")
        sb.append("""<col min="10" max="10" width="18" customWidth="1"/>""")
        sb.append("""<col min="11" max="11" width="32" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        buildSheetHeaderRows(
            sb,
            title = "${companyName.uppercase()} • РАСЧЁТ ПО РАБОТНИКАМ (ЗА ВСЁ ВРЕМЯ)",
            subtitle = "Заработок, авансы, окончательные выплаты и остаток • Составил: $responsiblePerson • $todayStr",
            headers = listOf(
                "№",
                "Работник",
                "Должность",
                "Статус",
                "Часы",
                "Ставка (zł/ч)",
                "Заработано (zł)",
                "Авансы (zł)",
                "Окончательные выплаты (zł)",
                "Остаток / Долг (zł)",
                "История ставок"
            )
        )

        rows.forEachIndexed { idx, w ->
            val r = 4 + idx
            val statusStyle = if (w.worker.isActive) 11 else 5
            val rateNoteStyle = when (w.rateStatus) {
                RateResolutionStatus.CONFIRMED_HISTORY -> 11
                RateResolutionStatus.UNVERIFIED_CURRENT,
                RateResolutionStatus.PARTIAL_MISSING_HISTORY -> 14
                RateResolutionStatus.NO_HOURS -> 5
            }
            val balStyle = balanceStyleIndex(w.balanceToPay)

            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            appendIntCell(sb, "A$r", 5, idx + 1)
            appendTextCell(sb, "B$r", 4, w.worker.fullName)
            appendTextCell(sb, "C$r", 4, w.worker.position.ifBlank { "—" })
            appendTextCell(sb, "D$r", statusStyle, if (w.worker.isActive) "Активен" else "Архив")
            appendNumCell(sb, "E$r", 6, w.totalHours)
            appendTextCell(sb, "F$r", 5, w.effectiveRateLabel)
            appendNumCell(sb, "G$r", 6, w.earnedTotal)
            appendNumCell(sb, "H$r", 6, w.advancesTotal)
            appendNumCell(sb, "I$r", 6, w.salaryPaidTotal)
            appendFormulaCell(sb, "J$r", balStyle, "G$r-H$r-I$r", w.balanceToPay)
            appendTextCell(sb, "K$r", rateNoteStyle, w.rateStatus.labelRu)
            sb.append("</row>")
        }

        val totalRow = 4 + rows.size
        sb.append("""<row r="$totalRow" ht="22" customHeight="1">""")
        appendTextCell(sb, "A$totalRow", 8, "")
        appendTextCell(sb, "B$totalRow", 8, "ИТОГО / RAZEM")
        appendTextCell(sb, "C$totalRow", 8, "")
        appendTextCell(sb, "D$totalRow", 8, "")
        if (rows.isNotEmpty()) {
            val endRow = totalRow - 1
            appendFormulaCell(sb, "E$totalRow", 9, "SUM(E4:E$endRow)", snapshot.totalHoursAllTime)
            appendTextCell(sb, "F$totalRow", 8, "")
            appendFormulaCell(sb, "G$totalRow", 9, "SUM(G4:G$endRow)", snapshot.totalEarnedAllTime)
            appendFormulaCell(sb, "H$totalRow", 9, "SUM(H4:H$endRow)", snapshot.totalAdvancesAllTime)
            appendFormulaCell(sb, "I$totalRow", 9, "SUM(I4:I$endRow)", snapshot.totalSalaryPaidAllTime)
            appendFormulaCell(sb, "J$totalRow", 9, "SUM(J4:J$endRow)", snapshot.totalBalanceToPay)
        } else {
            appendNumCell(sb, "E$totalRow", 9, 0.0)
            appendTextCell(sb, "F$totalRow", 8, "")
            appendNumCell(sb, "G$totalRow", 9, 0.0)
            appendNumCell(sb, "H$totalRow", 9, 0.0)
            appendNumCell(sb, "I$totalRow", 9, 0.0)
            appendNumCell(sb, "J$totalRow", 9, 0.0)
        }
        appendTextCell(sb, "K$totalRow", 8, "")
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:K1"/><mergeCell ref="A2:K2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheet04MonthlySummaryXml(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val rows = snapshot.monthlySummaries

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="3" topLeftCell="A4" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="10" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="26" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="16" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="18" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="18" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="16" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="20" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="22" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        buildSheetHeaderRows(
            sb,
            title = "${companyName.uppercase()} • ПОМЕСЯЧНАЯ ФИНАНСОВАЯ СВОДКА",
            subtitle = "Итоги за каждый месяц и год • Составил: $responsiblePerson • $todayStr",
            headers = listOf(
                "№",
                "Год",
                "Месяц",
                "Работников",
                "Отработано часов",
                "Начислено (zł)",
                "Авансы (zł)",
                "Оконч. выплаты (zł)",
                "Сальдо месяца (zł)"
            )
        )

        rows.forEachIndexed { idx, m ->
            val r = 4 + idx
            val balStyle = balanceStyleIndex(m.balanceDelta)
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            appendIntCell(sb, "A$r", 5, idx + 1)
            appendIntCell(sb, "B$r", 5, m.year)
            appendTextCell(sb, "C$r", 4, m.monthTitleRuPl)
            appendIntCell(sb, "D$r", 7, m.activeWorkersCount)
            appendNumCell(sb, "E$r", 6, m.totalHours)
            appendNumCell(sb, "F$r", 6, m.earnedTotal)
            appendNumCell(sb, "G$r", 6, m.advancesTotal)
            appendNumCell(sb, "H$r", 6, m.salaryPaidTotal)
            appendFormulaCell(sb, "I$r", balStyle, "F$r-G$r-H$r", m.balanceDelta)
            sb.append("</row>")
        }

        val totalRow = 4 + rows.size
        sb.append("""<row r="$totalRow" ht="22" customHeight="1">""")
        appendTextCell(sb, "A$totalRow", 8, "")
        appendTextCell(sb, "B$totalRow", 8, "")
        appendTextCell(sb, "C$totalRow", 8, "ИТОГО ЗА ВСЁ ВРЕМЯ")
        appendTextCell(sb, "D$totalRow", 8, "")
        if (rows.isNotEmpty()) {
            val endRow = totalRow - 1
            appendFormulaCell(sb, "E$totalRow", 9, "SUM(E4:E$endRow)", snapshot.totalHoursAllTime)
            appendFormulaCell(sb, "F$totalRow", 9, "SUM(F4:F$endRow)", snapshot.totalEarnedAllTime)
            appendFormulaCell(sb, "G$totalRow", 9, "SUM(G4:G$endRow)", snapshot.totalAdvancesAllTime)
            appendFormulaCell(sb, "H$totalRow", 9, "SUM(H4:H$endRow)", snapshot.totalSalaryPaidAllTime)
            appendFormulaCell(sb, "I$totalRow", 9, "SUM(I4:I$endRow)", snapshot.totalBalanceToPay)
        } else {
            appendNumCell(sb, "E$totalRow", 9, 0.0)
            appendNumCell(sb, "F$totalRow", 9, 0.0)
            appendNumCell(sb, "G$totalRow", 9, 0.0)
            appendNumCell(sb, "H$totalRow", 9, 0.0)
            appendNumCell(sb, "I$totalRow", 9, 0.0)
        }
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:I1"/><mergeCell ref="A2:I2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildSheet05WorkingHoursXml(
        snapshot: AllTimeAccountingSnapshot,
        companyName: String,
        responsiblePerson: String
    ): String {
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        val rows = snapshot.workerMonthlyHours

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="3" topLeftCell="A4" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="10" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="24" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="26" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="10" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="14" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="18" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="16" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="12" customWidth="1"/>""")
        sb.append("""<col min="10" max="10" width="12" customWidth="1"/>""")
        sb.append("""<col min="11" max="11" width="12" customWidth="1"/>""")
        sb.append("""<col min="12" max="12" width="32" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        buildSheetHeaderRows(
            sb,
            title = "${companyName.uppercase()} • РАБОЧЕЕ ВРЕМЯ ПО МЕСЯЦАМ",
            subtitle = "Подробный учёт часов и статусов по каждому работнику • Составил: $responsiblePerson • $todayStr",
            headers = listOf(
                "№",
                "Год",
                "Месяц",
                "Работник",
                "Дней",
                "Часов",
                "Ставка (zł/ч)",
                "Начислено (zł)",
                "Болезнь (Б)",
                "Неявка (Н)",
                "Отпуск (О)",
                "Примечание"
            )
        )

        rows.forEachIndexed { idx, row ->
            val r = 4 + idx
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            appendIntCell(sb, "A$r", 5, idx + 1)
            appendIntCell(sb, "B$r", 5, row.year)
            appendTextCell(sb, "C$r", 4, row.monthTitleRuPl)
            appendTextCell(sb, "D$r", 4, row.worker.fullName)
            appendIntCell(sb, "E$r", 7, row.workedDays)
            appendNumCell(sb, "F$r", 6, row.totalHours)
            appendTextCell(sb, "G$r", 5, row.appliedRateLabel)
            appendNumCell(sb, "H$r", 6, row.earnedTotal)
            appendIntCell(sb, "I$r", if (row.sickDays > 0) 13 else 7, row.sickDays)
            appendIntCell(sb, "J$r", if (row.absentDays > 0) 14 else 7, row.absentDays)
            appendIntCell(sb, "K$r", if (row.vacationDays > 0) 12 else 7, row.vacationDays)
            appendTextCell(sb, "L$r", if (row.note.isNotEmpty()) 14 else 4, row.note)
            sb.append("</row>")
        }

        val totalRow = 4 + rows.size
        val sumDays = rows.sumOf { it.workedDays }
        val sumSick = rows.sumOf { it.sickDays }
        val sumAbsent = rows.sumOf { it.absentDays }
        val sumVacation = rows.sumOf { it.vacationDays }

        sb.append("""<row r="$totalRow" ht="22" customHeight="1">""")
        appendTextCell(sb, "A$totalRow", 8, "")
        appendTextCell(sb, "B$totalRow", 8, "")
        appendTextCell(sb, "C$totalRow", 8, "")
        appendTextCell(sb, "D$totalRow", 8, "ИТОГО / RAZEM")
        if (rows.isNotEmpty()) {
            val endRow = totalRow - 1
            appendFormulaCell(sb, "E$totalRow", 10, "SUM(E4:E$endRow)", sumDays.toDouble())
            appendFormulaCell(sb, "F$totalRow", 9, "SUM(F4:F$endRow)", snapshot.totalHoursAllTime)
            appendTextCell(sb, "G$totalRow", 8, "")
            appendFormulaCell(sb, "H$totalRow", 9, "SUM(H4:H$endRow)", snapshot.totalEarnedAllTime)
            appendFormulaCell(sb, "I$totalRow", 10, "SUM(I4:I$endRow)", sumSick.toDouble())
            appendFormulaCell(sb, "J$totalRow", 10, "SUM(J4:J$endRow)", sumAbsent.toDouble())
            appendFormulaCell(sb, "K$totalRow", 10, "SUM(K4:K$endRow)", sumVacation.toDouble())
        } else {
            appendIntCell(sb, "E$totalRow", 10, 0)
            appendNumCell(sb, "F$totalRow", 9, 0.0)
            appendTextCell(sb, "G$totalRow", 8, "")
            appendNumCell(sb, "H$totalRow", 9, 0.0)
            appendIntCell(sb, "I$totalRow", 10, 0)
            appendIntCell(sb, "J$totalRow", 10, 0)
            appendIntCell(sb, "K$totalRow", 10, 0)
        }
        appendTextCell(sb, "L$totalRow", 8, "")
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:L1"/><mergeCell ref="A2:L2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    fun getShareIntent(file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun exportDateAdvanceGroupToTextFile(group: com.workertracking.app.model.DateAdvanceGroup): File {
        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val safeDate = group.date.replace(".", "_")
        val file = File(reportsDir, "vedomost_$safeDate.txt")
        file.writeText(group.formatAsShareText(), Charsets.UTF_8)
        return file
    }

    fun exportSingleAdvanceToTextFile(advance: com.workertracking.app.model.AdvancePayment, companyName: String = "DreamHaus"): File {
        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val safeDate = advance.date.replace(".", "_")
        val safeName = advance.workerName.replace(" ", "_").replace(":", "")
        val file = File(reportsDir, "avans_${safeName}_$safeDate.txt")
        val amountStr = if (advance.amount % 1.0 == 0.0) advance.amount.toInt().toString() else "%.2f".format(advance.amount)
        val text = buildString {
            appendLine("$companyName • Выплата аванса")
            appendLine("Дата: ${advance.date}")
            appendLine("Сотрудник: ${advance.workerName}")
            appendLine("Сумма: $amountStr ${advance.currency}")
            appendLine("Способ оплаты: ${advance.paymentMethod}")
            if (advance.comment.isNotEmpty()) appendLine("Примечание: ${advance.comment}")
        }
        file.writeText(text, Charsets.UTF_8)
        return file
    }

    fun getTextFileShareIntent(file: File, subject: String): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, file.readText())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ==========================================
    // 3. IMPORT TIMESHEET (.XLSX)
    // ==========================================
    fun importTimesheet(inputStream: InputStream): ImportResult {
        val zipEntries = mutableMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val baos = ByteArrayOutputStream()
                zis.copyTo(baos)
                zipEntries[entry.name] = baos.toByteArray()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sharedStrings = mutableListOf<String>()
        val sstBytes = zipEntries["xl/sharedStrings.xml"]
        if (sstBytes != null) {
            val sstXml = String(sstBytes, Charsets.UTF_8)
            val siPattern = Pattern.compile("<si>(.*?)</si>", Pattern.DOTALL)
            val siMatcher = siPattern.matcher(sstXml)
            val tPattern = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL)
            while (siMatcher.find()) {
                val siContent = siMatcher.group(1) ?: ""
                val tMatcher = tPattern.matcher(siContent)
                val fullText = StringBuilder()
                while (tMatcher.find()) {
                    fullText.append(tMatcher.group(1))
                }
                sharedStrings.add(unescapeXml(fullText.toString()))
            }
        }

        val sheetBytes = zipEntries["xl/worksheets/sheet1.xml"]
            ?: throw IllegalArgumentException("Не найден лист sheet1.xml в файле Excel")

        val sheetXml = String(sheetBytes, Charsets.UTF_8)

        var detectedMonth: MonthInfo? = null
        val row2Matcher = Pattern.compile("<row[^>]*r=\"2\"[^>]*>(.*?)</row>", Pattern.DOTALL).matcher(sheetXml)
        if (row2Matcher.find()) {
            val row2Content = row2Matcher.group(1) ?: ""
            val text = extractCellText(row2Content, sharedStrings)
            detectedMonth = parseMonthInfoFromText(text)
        }

        val effectiveMonth = detectedMonth ?: MonthInfo.current()

        val rowPattern = Pattern.compile("<row[^>]*r=\"(\\d+)\"[^>]*>(.*?)</row>", Pattern.DOTALL)
        val rowMatcher = rowPattern.matcher(sheetXml)

        val workers = mutableListOf<Worker>()
        val entries = mutableListOf<AttendanceEntry>()

        while (rowMatcher.find()) {
            val rowNum = rowMatcher.group(1)?.toIntOrNull() ?: continue
            if (rowNum < 4) continue

            val rowContent = rowMatcher.group(2) ?: continue
            val cellMap = extractRowCells(rowContent, sharedStrings)

            val name = cellMap["B"]?.trim() ?: ""
            if (name.isEmpty() || name.contains("ИТОГО", ignoreCase = true) || name.contains("RAZEM", ignoreCase = true) || name.contains("Заполнил", ignoreCase = true) || name.contains("Sporządził", ignoreCase = true)) {
                continue
            }

            val workerId = System.currentTimeMillis() + workers.size
            val orderNum = cellMap["A"]?.toDoubleOrNull()?.toInt() ?: (workers.size + 1)
            val notes = cellMap["AJ"] ?: ""

            val worker = Worker(
                id = workerId,
                orderIndex = orderNum,
                fullName = name,
                notes = notes
            )
            workers.add(worker)

            for (day in 1..31) {
                val colLetter = getColumnLetter(day + 2)
                val cellVal = cellMap[colLetter]?.trim() ?: continue
                if (cellVal.isEmpty()) continue

                val numHours = cellVal.toDoubleOrNull()
                if (numHours != null) {
                    entries.add(
                        AttendanceEntry(
                            workerId = workerId,
                            year = effectiveMonth.year,
                            month = effectiveMonth.month,
                            day = day,
                            hours = numHours
                        )
                    )
                } else {
                    val status = AttendanceStatus.fromString(cellVal)
                    if (status != null) {
                        entries.add(
                            AttendanceEntry(
                                workerId = workerId,
                                year = effectiveMonth.year,
                                month = effectiveMonth.month,
                                day = day,
                                status = status
                            )
                        )
                    }
                }
            }
        }

        return ImportResult(effectiveMonth, workers, entries)
    }

    private fun extractRowCells(rowXml: String, sharedStrings: List<String>): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val cPattern = Pattern.compile("<c[^>]*r=\"([A-Z]+)\\d+\"([^>]*)>(.*?)</c>", Pattern.DOTALL)
        val cMatcher = cPattern.matcher(rowXml)
        while (cMatcher.find()) {
            val col = cMatcher.group(1) ?: continue
            val attrs = cMatcher.group(2) ?: ""
            val inner = cMatcher.group(3) ?: ""

            var valText = ""
            if (inner.contains("<is>")) {
                val tMatcher = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(inner)
                if (tMatcher.find()) {
                    valText = unescapeXml(tMatcher.group(1) ?: "")
                }
            } else if (inner.contains("<v>")) {
                val vMatcher = Pattern.compile("<v>(.*?)</v>").matcher(inner)
                if (vMatcher.find()) {
                    val rawVal = vMatcher.group(1) ?: ""
                    if (attrs.contains("t=\"s\"")) {
                        val sIdx = rawVal.toIntOrNull()
                        if (sIdx != null && sIdx in sharedStrings.indices) {
                            valText = sharedStrings[sIdx]
                        }
                    } else {
                        valText = rawVal
                    }
                }
            }
            if (valText.isNotEmpty()) {
                map[col] = valText
            }
        }
        return map
    }

    private fun extractCellText(content: String, sharedStrings: List<String>): String {
        val vMatcher = Pattern.compile("<v>(.*?)</v>").matcher(content)
        if (vMatcher.find()) {
            val idx = vMatcher.group(1)?.toIntOrNull()
            if (idx != null && idx in sharedStrings.indices) {
                return sharedStrings[idx]
            }
        }
        val tMatcher = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(content)
        if (tMatcher.find()) {
            return unescapeXml(tMatcher.group(1) ?: "")
        }
        return ""
    }

    private fun parseMonthInfoFromText(text: String): MonthInfo? {
        val lower = text.lowercase()
        val yearMatcher = Pattern.compile("\\b(20\\d\\d)\\b").matcher(text)
        val year = if (yearMatcher.find()) yearMatcher.group(1)?.toIntOrNull() ?: 2026 else 2026

        val monthIndex = MonthInfo.monthNames.indexOfFirst { (ru, pl) ->
            lower.contains(ru.lowercase()) || lower.contains(pl.lowercase())
        }

        return if (monthIndex != -1) {
            MonthInfo(year, monthIndex + 1)
        } else {
            null
        }
    }

    private fun getColumnLetter(colIndex: Int): String {
        var temp = colIndex
        val colLetter = StringBuilder()
        while (temp > 0) {
            val rem = (temp - 1) % 26
            colLetter.append((65 + rem).toChar())
            temp = (temp - 1) / 26
        }
        return colLetter.reverse().toString()
    }

    private fun escapeXml(str: String): String {
        return str.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun unescapeXml(str: String): String {
        return str.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }
}
