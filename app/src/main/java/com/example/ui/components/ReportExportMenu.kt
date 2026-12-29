package com.example.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.preferences.BusinessSettings
import com.example.export.ReceiptAndReportExporter
import com.example.export.ReportDocument
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Primary Export Button that opens the professional Report Export bottom sheet
 * with Download PDF, Download Excel (XLSX), Print Report (A4), and Share options.
 */
@Composable
fun ReportExportButton(
    reportProvider: () -> ReportDocument,
    settings: BusinessSettings,
    modifier: Modifier = Modifier,
    label: String = "Export Report",
    onMessage: ((String) -> Unit)? = null
) {
    var showSheet by remember { mutableStateOf(false) }

    Button(
        onClick = { showSheet = true },
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .height(48.dp)
            .testTag("export_report_menu_button")
    ) {
        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.width(4.dp))
        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
    }

    if (showSheet) {
        val doc = remember(showSheet) { reportProvider() }
        ReportExportBottomSheet(
            report = doc,
            settings = settings,
            onDismiss = { showSheet = false },
            onMessage = onMessage
        )
    }
}

/**
 * Compact AssistChip trigger for secondary screens (Inventory, Billing History)
 * that opens the same professional Export bottom sheet.
 */
@Composable
fun ReportExportChip(
    reportProvider: () -> ReportDocument,
    settings: BusinessSettings,
    label: String = "Export",
    testTag: String = "export_chip_button",
    onMessage: ((String) -> Unit)? = null
) {
    var showSheet by remember { mutableStateOf(false) }

    AssistChip(
        onClick = { showSheet = true },
        leadingIcon = {
            Icon(
                Icons.Default.Download,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        },
        label = { Text(label) },
        modifier = Modifier.testTag(testTag)
    )

    if (showSheet) {
        val doc = remember(showSheet) { reportProvider() }
        ReportExportBottomSheet(
            report = doc,
            settings = settings,
            onDismiss = { showSheet = false },
            onMessage = onMessage
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportExportBottomSheet(
    report: ReportDocument,
    settings: BusinessSettings,
    onDismiss: () -> Unit,
    onMessage: ((String) -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    fun notify(msg: String) {
        if (onMessage != null) onMessage(msg)
        else Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }

    val pdfFileName = "${report.fileBaseName}.pdf"
    val xlsxFileName = "${report.fileBaseName}.xlsx"

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyLabel = "Saving PDF report..."
            inlineError = null
            val res = withContext(Dispatchers.IO) {
                ReceiptAndReportExporter.writeReportPdfToUri(context, uri, report, settings)
            }
            busyLabel = null
            res.onSuccess {
                notify("Saved PDF: $pdfFileName")
                onDismiss()
            }.onFailure { err ->
                inlineError = err.message ?: "Failed to save PDF report."
            }
        }
    }

    val saveXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ReceiptAndReportExporter.XLSX_MIME_TYPE)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyLabel = "Saving Excel workbook..."
            inlineError = null
            val res = withContext(Dispatchers.IO) {
                ReceiptAndReportExporter.writeReportXlsxToUri(context, uri, report, settings)
            }
            busyLabel = null
            res.onSuccess {
                notify("Saved Excel: $xlsxFileName")
                onDismiss()
            }.onFailure { err ->
                inlineError = err.message ?: "Failed to save Excel workbook."
            }
        }
    }

    val totalRows = remember(report) { report.sections.sumOf { it.rows.size } }

    ModalBottomSheet(
        onDismissRequest = { if (busyLabel == null) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Report Metadata Header
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Export Report",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${report.reportTitle}  •  ${report.subtitle}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = "${report.dateRangeLabel}  •  ${report.sections.size} section(s)  •  $totalRows row(s)  •  ${report.currencyCode}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (inlineError != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusDanger.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = inlineError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusDanger,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (busyLabel != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.4.dp)
                        Text(busyLabel!!, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Primary Export Options
            ExportActionCard(
                title = "Download PDF",
                subtitle = "Branded A4 report with logo, summary cards, tables & page numbers",
                icon = Icons.Default.PictureAsPdf,
                accentColor = StatusDanger,
                enabled = busyLabel == null,
                testTag = "export_option_pdf",
                onClick = {
                    inlineError = null
                    try {
                        savePdfLauncher.launch(pdfFileName)
                    } catch (_: Exception) {
                        scope.launch {
                            busyLabel = "Preparing PDF..."
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.shareReportPdf(context, report, settings)
                            }
                            busyLabel = null
                            res.onSuccess { onDismiss() }
                                .onFailure { inlineError = it.message ?: "Unable to export PDF." }
                        }
                    }
                }
            )

            ExportActionCard(
                title = "Download Excel (XLSX)",
                subtitle = "Styled multi-sheet workbook with filters, frozen headers & LKR formulas",
                icon = Icons.Default.TableChart,
                accentColor = StatusSuccess,
                enabled = busyLabel == null,
                testTag = "export_option_xlsx",
                onClick = {
                    inlineError = null
                    try {
                        saveXlsxLauncher.launch(xlsxFileName)
                    } catch (_: Exception) {
                        scope.launch {
                            busyLabel = "Preparing Excel workbook..."
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.shareReportXlsx(context, report, settings)
                            }
                            busyLabel = null
                            res.onSuccess { onDismiss() }
                                .onFailure { inlineError = it.message ?: "Unable to export Excel workbook." }
                        }
                    }
                }
            )

            ExportActionCard(
                title = "Print Report",
                subtitle = "Clean A4 print-ready layout without menus or navigation elements",
                icon = Icons.Default.Print,
                accentColor = MaterialTheme.colorScheme.primary,
                enabled = busyLabel == null,
                testTag = "export_option_print",
                onClick = {
                    inlineError = null
                    val res = ReceiptAndReportExporter.printReport(context, report, settings)
                    res.onSuccess {
                        onDismiss()
                    }.onFailure { err ->
                        inlineError = err.message ?: "Printing is unavailable on this device."
                    }
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            // Quick Share Row (WhatsApp / Email / Drive)
            Text(
                text = "Quick Share",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busyLabel = "Generating PDF to share..."
                            inlineError = null
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.shareReportPdf(context, report, settings)
                            }
                            busyLabel = null
                            res.onSuccess { onDismiss() }
                                .onFailure { inlineError = it.message ?: "Failed to share PDF." }
                        }
                    },
                    enabled = busyLabel == null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_share_pdf")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share PDF")
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busyLabel = "Generating Excel to share..."
                            inlineError = null
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.shareReportXlsx(context, report, settings)
                            }
                            busyLabel = null
                            res.onSuccess { onDismiss() }
                                .onFailure { inlineError = it.message ?: "Failed to share Excel workbook." }
                        }
                    },
                    enabled = busyLabel == null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_share_xlsx")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share Excel")
                }
            }
        }
    }
}

@Composable
private fun ExportActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
