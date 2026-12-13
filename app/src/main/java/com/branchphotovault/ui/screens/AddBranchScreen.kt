package com.branchphotovault.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import com.branchphotovault.ui.components.GlassButton as Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.branchphotovault.ui.components.GlassTextField as OutlinedTextField
import com.branchphotovault.ui.components.GlassScaffold as Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.branchphotovault.ui.components.GlassDialog
import androidx.compose.material3.DropdownMenuItem
import com.branchphotovault.ui.components.GlassToolbar as TopAppBar
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.branchphotovault.ui.viewmodel.AddBranchViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBranchScreen(
    viewModel: AddBranchViewModel,
    onBack: () -> Unit,
    onBranchSaved: (account: String, branchCode: String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var accountMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    LaunchedEffect(uiState.createdAccount, uiState.createdBranchCode) {
        val account = uiState.createdAccount ?: return@LaunchedEffect
        val branchCode = uiState.createdBranchCode ?: return@LaunchedEffect
        viewModel.consumeNavigation()
        onBranchSaved(account, branchCode)
    }

    uiState.retiredBranch?.let { retired ->
        com.branchphotovault.ui.components.RestoreBranchDialog(uiState.account,uiState.branchCode,uiState.shopName,retired,
            uiState.isSubmitting,uiState.restoreError,viewModel::dismissRestore,{viewModel.resolveRetired(null)},viewModel::resolveRetired)
    }
    uiState.duplicateBranch?.let { branch ->
        GlassDialog(
            onDismissRequest = viewModel::dismissDuplicate,
            title = { Text("มีร้านนี้อยู่แล้ว") },
            text = { Text("${branch.shopName}\n${branch.account} · ${branch.branchCode}\nไม่สามารถเพิ่มร้านซ้ำได้") },
            confirmButton = { TextButton(onClick = viewModel::openDuplicate) { Text("เปิดโฟลเดอร์ร้าน") } },
            dismissButton = { TextButton(onClick = viewModel::dismissDuplicate) { Text("ยกเลิก") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add Branch") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = accountMenuExpanded,
                onExpandedChange = { accountMenuExpanded = !accountMenuExpanded }
            ) {
                OutlinedTextField(
                    value = uiState.account,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Account") },
                    placeholder = { Text("Select Account") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountMenuExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(),
                    singleLine = true
                )
                ExposedDropdownMenu(
                    expanded = accountMenuExpanded,
                    onDismissRequest = { accountMenuExpanded = false }
                ) {
                    AddBranchViewModel.ACCOUNTS.forEach { account ->
                        DropdownMenuItem(
                            text = { Text(account) },
                            onClick = {
                                viewModel.updateAccount(account)
                                accountMenuExpanded = false
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = uiState.branchCode,
                onValueChange = viewModel::updateBranchCode,
                label = { Text("Branch Code") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = uiState.shopName,
                onValueChange = viewModel::updateShopName,
                label = { Text("Shop Name") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = viewModel::submit,
                enabled = !uiState.isSubmitting,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isSubmitting) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("Submit to Google Sheet")
                }
            }
        }
    }
}
