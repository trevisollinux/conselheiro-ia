package com.trevisolli.agendawidget.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.QuickActions
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** BottomSheet de origem e comprovação da conta: mostra remetente, assunto, trecho, link e boleto PDF original. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BillOriginSheet(
    bill: Bills.Bill,
    readOnly: Boolean = false,
    onDismiss: () -> Unit,
    onMarkPaid: (() -> Unit)? = null,
    onIgnore: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }
    val dateTimeFmt = remember { DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm") }
    val hasPdf = remember(bill.id, bill.attachmentPath) { Bills.attachmentFile(context, bill) != null }
    val gmailUrl = remember(bill.id, bill.origin, bill.senderAddress, bill.sourceSubject, bill.payee) { Bills.gmailSearchUrl(bill) }
    val receivedText = remember(bill.addedAt) {
        Instant.ofEpochMilli(bill.addedAt).atZone(zone).format(dateTimeFmt)
    }

    fun openExternalUrl(url: String) {
        val ok = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok) Toast.makeText(context, "Não consegui abrir o link.", Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        Bills.badge(bill),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        Bills.displayName(bill),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                bill.value?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Bloco de rastreio da origem
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Origem desta cobrança",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OriginField("Canal", (bill.origin ?: "Não informado") + " · $receivedText")
                    OriginField(
                        "Remetente",
                        buildList {
                            bill.payee.takeIf { it.isNotBlank() }?.let { add(it) }
                            bill.senderAddress?.takeIf { it.isNotBlank() && !it.equals(bill.payee, ignoreCase = true) }?.let { add(it) }
                        }.joinToString(" · ").ifBlank { null },
                    )
                    OriginField("Beneficiário", bill.beneficiary)
                    OriginField("Instituição", bill.institution)
                    OriginField("Assunto / doc", bill.sourceSubject ?: bill.note)
                    OriginField("Situação", if (bill.paid) "Paga" else Bills.dueStatus(bill.due, today).replaceFirstChar { it.uppercase() })
                }
            }

            // Comprovação: PDF original, link direto e busca no Gmail
            if (hasPdf || bill.sourceUrl != null || gmailUrl != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasPdf) {
                        Button(
                            onClick = {
                                if (!Bills.openAttachment(context, bill)) {
                                    Toast.makeText(context, "Nenhum leitor de PDF encontrado no celular.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_journal), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Abrir boleto (PDF)")
                        }
                    }
                    bill.sourceUrl?.let { url ->
                        OutlinedButton(
                            onClick = { openExternalUrl(url) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_link), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Abrir link")
                        }
                    }
                    gmailUrl?.let { url ->
                        OutlinedButton(
                            onClick = { openExternalUrl(url) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Icon(painterResource(R.drawable.ic_link), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Buscar no Gmail")
                        }
                    }
                }
            }

            bill.sourceSnippet?.takeIf { it.isNotBlank() }?.let { snippet ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Trecho original",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        Text(
                            snippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            if (!readOnly && !bill.paid) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Bills.copyActions(bill).forEach { action ->
                        OutlinedButton(
                            onClick = { QuickActions.launch(context, action) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) { Text(action.label) }
                    }
                    if (onMarkPaid != null) {
                        TextButton(onClick = onMarkPaid) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paga")
                        }
                    }
                    if (onIgnore != null) {
                        TextButton(onClick = onIgnore) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ignorar", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OriginField(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "$label:",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
