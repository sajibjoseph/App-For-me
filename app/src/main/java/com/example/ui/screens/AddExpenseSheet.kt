package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.model.ExpenseCategory
import com.example.data.model.Household
import com.example.data.model.SplitType
import com.example.domain.MonthlyLedgerCalculator
import com.example.ui.components.EnlargedReceiptDialog
import com.example.ui.components.LedgerCard
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.categoryIcon
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.MonoAmountCompact
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.viewmodel.AddExpenseViewModel
import com.example.viewmodel.AiScanStatus
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddExpenseSheetContent(
    household: Household,
    viewModel: AddExpenseViewModel,
    onSaved: (String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val members = remember(household) { household.memberList() }
    val sym = household.currencySymbol
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val captured = pendingCameraUri
        if (success && captured != null) {
            viewModel.onReceiptImageSelected(context, captured)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempReceiptUri(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }
    }

    // Zero-permission Google Play compliant Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onReceiptImageSelected(context, uri)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshBackgroundMetadata(context)
    }

    val (previewSplits, splitValidationError) = remember(
        state.amountInput,
        state.splitType,
        state.selectedMemberIds,
        state.exactInputs,
        state.percentInputs
    ) {
        viewModel.computeValidatedSplits()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Add Shared Expense",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "For ${MonthlyLedgerCalculator.formatMonthLabel(state.monthKey)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }

        // Receipt Upload Section (Camera + Gallery)
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Receipt Photo & Fast OCR",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val hasCam = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) {
                                val uri = createTempReceiptUri(context)
                                pendingCameraUri = uri
                                takePictureLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("capture_receipt_camera_button")
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_receipt_gallery_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gallery")
                    }
                }

                var isPreviewEnlarged by remember(state.receiptUri) { mutableStateOf(false) }

                AnimatedVisibility(visible = state.receiptUri != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { isPreviewEnlarged = true }
                                .testTag("enlarge_captured_receipt_button")
                        ) {
                            AsyncImage(
                                model = state.receiptUri,
                                contentDescription = "Selected receipt preview, tap to enlarge",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0xCC0A0D13),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInFull,
                                        contentDescription = "Enlarge receipt",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Tap to enlarge",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (state.aiStatus !is AiScanStatus.Scanning) {
                                    Surface(
                                        onClick = {
                                            state.receiptUri?.let { uri ->
                                                viewModel.onReceiptImageSelected(context, uri)
                                            }
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.testTag("rescan_receipt_ocr_button")
                                    ) {
                                        Text(
                                            text = "Re-scan OCR",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { viewModel.clearReceipt() }
                                ) {
                                    Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surface) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove receipt",
                                            modifier = Modifier.padding(4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (isPreviewEnlarged && state.receiptUri != null) {
                            EnlargedReceiptDialog(
                                title = state.title.ifBlank { "Receipt Preview" },
                                onBackToNormal = { isPreviewEnlarged = false }
                            ) { imageModifier ->
                                AsyncImage(
                                    model = state.receiptUri,
                                    contentDescription = "Enlarged receipt preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = imageModifier
                                )
                            }
                        }

                        // AI Scan Status Feedback
                        when (val status = state.aiStatus) {
                            AiScanStatus.Idle -> {}
                            AiScanStatus.Scanning -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = "Running fast OCR & tagging date/location...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            is AiScanStatus.Success -> {
                                Surface(
                                    color = RoomLedgerThemeTokens.extended.positiveContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "AI extracted receipt details" +
                                            if (status.itemCount > 0) " (${status.itemCount} items). Review or edit below." else ". Review or edit below.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RoomLedgerThemeTokens.extended.positive,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            is AiScanStatus.Error -> {
                                Surface(
                                    color = RoomLedgerThemeTokens.extended.negativeContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = status.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = RoomLedgerThemeTokens.extended.negative,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                state.receiptUri?.let { uri ->
                                                    viewModel.onReceiptImageSelected(context, uri)
                                                }
                                            },
                                            modifier = Modifier.testTag("retry_ai_scan_button")
                                        ) {
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                        }

                        // Background Metadata Strip (Time, Date, Location)
                        state.metadata?.let { meta ->
                            val dateTimeText = listOf(meta.dateLabel, meta.timeLabel)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                                .ifBlank { "Captured just now" }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = dateTimeText,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = meta.locationLabel ?: "Location tag unavailable",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (!meta.locationPermissionGranted) {
                                            TextButton(
                                                onClick = {
                                                    locationPermissionLauncher.launch(
                                                        arrayOf(
                                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                                            Manifest.permission.ACCESS_FINE_LOCATION
                                                        )
                                                    )
                                                }
                                            ) {
                                                Text("Tag Location")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Amount Input (supports inline math like 6+6.5 from their sheet!)
        val isCombinedRentMode = state.isRentElectricitySplitApplicable && state.splitRentAndElectricity
        OutlinedTextField(
            value = state.amountInput,
            onValueChange = viewModel::updateAmountInput,
            label = {
                Text(
                    if (isCombinedRentMode) "Total Rent + Electricity Bill ($sym)"
                    else "Amount ($sym) — supports math like 6+6.5"
                )
            },
            placeholder = {
                Text(
                    if (isCombinedRentMode) {
                        MonthlyLedgerCalculator.formatMoney(state.fixedRentCents + 115_00L, "").trim()
                    } else {
                        "42.89"
                    }
                )
            },
            textStyle = MonoAmountMedium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            singleLine = true,
            trailingIcon = {
                if (state.isExpressionInput && state.parsedTotalCents != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            text = "= ${MonthlyLedgerCalculator.formatMoney(state.parsedTotalCents!!, sym)}",
                            style = MonoAmountCompact,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("expense_amount_input")
        )

        // Category Choice Chips (Explicitly prominent per user request!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Choose Category",
                style = MaterialTheme.typography.titleSmall
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ExpenseCategory.entries.forEach { cat ->
                    val isSelected = state.category == cat
                    val accent = categoryAccentColor(cat)
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.updateCategory(cat) },
                        label = { Text(cat.label, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        leadingIcon = {
                            Icon(
                                imageVector = categoryIcon(cat),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = ledgerChoiceChipColors(selectedAccent = accent),
                        border = ledgerChoiceChipBorder(isSelected, selectedAccent = accent),
                        modifier = Modifier.testTag("choose_category_${cat.name.lowercase()}")
                    )
                }
            }
        }

        // Combined House Rent + Room Electricity Auto-Split Card
        AnimatedVisibility(visible = state.isRentElectricitySplitApplicable) {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Split Remainder as Room Electricity",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "House Rent stays fixed at ${MonthlyLedgerCalculator.formatMoney(state.fixedRentCents, sym)}; any extra goes to Room Electricity.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.splitRentAndElectricity,
                            onCheckedChange = viewModel::toggleSplitRentAndElectricity,
                            modifier = Modifier.testTag("split_rent_electricity_switch")
                        )
                    }

                    if (state.splitRentAndElectricity) {
                        val elecCents = state.electricityRemainderCents
                        if (elecCents != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "House Rent (Fixed)",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            if (state.rentAlreadyLoggedThisMonth) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    shape = RoundedCornerShape(999.dp)
                                                ) {
                                                    Text(
                                                        text = "Already logged",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = MonthlyLedgerCalculator.formatMoney(state.fixedRentCents, sym),
                                            style = MonoAmountCompact.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Room Electricity (Rest)",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = MonthlyLedgerCalculator.formatMoney(elecCents, sym),
                                            style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (state.rentAlreadyLoggedThisMonth) {
                                        Text(
                                            text = "House Rent is already in ${MonthlyLedgerCalculator.formatMonthLabel(state.monthKey)} — only Room Electricity will be added so rent isn't duplicated.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Enter the total combined bill above ${MonthlyLedgerCalculator.formatMoney(state.fixedRentCents, sym)} to auto-calculate Room Electricity.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Title & Note
        OutlinedTextField(
            value = state.title,
            onValueChange = viewModel::updateTitle,
            label = { Text("Title / Store") },
            placeholder = { Text("e.g., Trader Joe's, Monthly Electricity") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("expense_title_input")
        )

        OutlinedTextField(
            value = state.note,
            onValueChange = viewModel::updateNote,
            label = { Text("Note (optional)") },
            placeholder = { Text("e.g., Weekly groceries or item details") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        // Paid By Roommate Selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Paid By", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                members.forEach { member ->
                    val isSelected = state.paidByMemberId == member.memberId
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.updatePaidBy(member.memberId) },
                        label = { Text(member.name, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(),
                        border = ledgerChoiceChipBorder(isSelected)
                    )
                }
            }
        }

        // Split Mode & Roommate Shares (Equal / Exact $ / Percent %)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "Split Mode", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SplitType.entries.forEach { type ->
                    val isSelected = state.splitType == type
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.updateSplitType(type) },
                        label = { Text(type.label, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(),
                        border = ledgerChoiceChipBorder(isSelected),
                        modifier = Modifier.testTag("split_mode_${type.name.lowercase()}")
                    )
                }
            }

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    members.forEach { member ->
                        val isIncluded = member.memberId in state.selectedMemberIds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FilterChip(
                                selected = isIncluded,
                                onClick = { viewModel.toggleMemberInSplit(member.memberId) },
                                label = { Text(member.name, fontWeight = if (isIncluded) FontWeight.SemiBold else FontWeight.Normal) },
                                colors = ledgerChoiceChipColors(),
                                border = ledgerChoiceChipBorder(isIncluded)
                            )
                            if (isIncluded) {
                                when (state.splitType) {
                                    SplitType.EQUAL -> {
                                        val share = previewSplits?.get(member.memberId) ?: 0L
                                        Text(
                                            text = MonthlyLedgerCalculator.formatMoney(share, sym),
                                            style = MonoAmountCompact,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    SplitType.EXACT -> {
                                        OutlinedTextField(
                                            value = state.exactInputs[member.memberId].orEmpty(),
                                            onValueChange = { viewModel.updateExactInput(member.memberId, it) },
                                            prefix = { Text(sym) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(120.dp)
                                        )
                                    }
                                    SplitType.PERCENT -> {
                                        OutlinedTextField(
                                            value = state.percentInputs[member.memberId].orEmpty(),
                                            onValueChange = { viewModel.updatePercentInput(member.memberId, it) },
                                            suffix = { Text("%") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(110.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (splitValidationError != null && state.amountInput.isNotBlank()) {
                        Text(
                            text = splitValidationError,
                            style = MaterialTheme.typography.bodySmall,
                            color = RoomLedgerThemeTokens.extended.negative
                        )
                    }
                }
            }
        }

        if (state.saveError != null) {
            Text(
                text = state.saveError!!,
                style = MaterialTheme.typography.bodySmall,
                color = RoomLedgerThemeTokens.extended.negative
            )
        }

        Button(
            onClick = { viewModel.saveExpense(household, onSaved) },
            enabled = !state.isSaving && state.parsedTotalCents != null && splitValidationError == null,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("save_expense_button")
        ) {
            if (state.isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                val elecCents = state.electricityRemainderCents
                val ctaLabel = when {
                    elecCents != null && state.rentAlreadyLoggedThisMonth ->
                        "Save Room Electricity (${MonthlyLedgerCalculator.formatMoney(elecCents, sym)})"
                    elecCents != null ->
                        "Save Rent + Room Electricity"
                    else ->
                        "Save Expense"
                }
                Text(ctaLabel, style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

private fun createTempReceiptUri(context: Context): Uri {
    val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
    val file = File(dir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
