package com.branchphotovault.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.branchphotovault.data.repository.BranchRepository
import com.branchphotovault.data.repository.DuplicateBranchException
import com.branchphotovault.data.repository.RetiredBranchException
import com.branchphotovault.data.local.BranchEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AddBranchUiState(
    val account: String = "",
    val branchCode: String = "",
    val shopName: String = "",
    val isSubmitting: Boolean = false,
    val message: String? = null,
    val duplicateBranch: BranchEntity? = null,
    val retiredBranch:RetiredBranchException?=null,
    val restoreError:String?=null,
    val createdAccount: String? = null,
    val createdBranchCode: String? = null
)

class AddBranchViewModel(
    private val branchRepository: BranchRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddBranchUiState())
    val uiState: StateFlow<AddBranchUiState> = _uiState.asStateFlow()

    fun updateAccount(value: String) {
        if (value in ACCOUNTS) {
            _uiState.update { it.copy(account = value) }
        }
    }

    fun updateBranchCode(value: String) {
        _uiState.update { it.copy(branchCode = value.uppercase()) }
    }

    fun updateShopName(value: String) {
        _uiState.update { it.copy(shopName = value) }
    }

    fun submit() {
        val snapshot = _uiState.value
        if (snapshot.isSubmitting||snapshot.retiredBranch!=null) return
        if (snapshot.account !in ACCOUNTS || snapshot.branchCode.isBlank() || snapshot.shopName.isBlank()) {
            _uiState.update { it.copy(message = "Choose an Account, then enter branch code and shop name.") }
            return
        }

        _uiState.update { it.copy(isSubmitting = true, message = null, duplicateBranch = null) }
        viewModelScope.launch {
            try {
                val branch = branchRepository.addBranch(
                    account = snapshot.account,
                    branchCode = snapshot.branchCode,
                    shopName = snapshot.shopName
                )
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        message = "Branch saved.",
                        createdAccount = branch.account,
                        createdBranchCode = branch.branchCode
                    )
                }
            } catch (retired:RetiredBranchException){
                _uiState.update { it.copy(isSubmitting=false,retiredBranch=retired,restoreError=null) }
            } catch (duplicate: DuplicateBranchException) {
                _uiState.update { it.copy(isSubmitting = false, duplicateBranch = duplicate.branch) }
            } catch (cancelled: CancellationException) {
                _uiState.update { it.copy(isSubmitting = false) }
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        message = error.message ?: "Unable to add branch."
                    )
                }
            }
        }
    }

    fun dismissRestore(){if(!_uiState.value.isSubmitting)_uiState.update{it.copy(retiredBranch=null,restoreError=null)}}
    fun resolveRetired(pin:String?){
        val s=_uiState.value;val retired=s.retiredBranch?:return
        if(s.isSubmitting)return
        _uiState.update{it.copy(isSubmitting=true,restoreError=null)}
        viewModelScope.launch {
            try{
                val branch=if(pin==null)branchRepository.openMergedBranch(checkNotNull(retired.target))
                    else branchRepository.restoreBranch(s.account,s.branchCode,s.shopName,checkNotNull(retired.operationId),pin)
                _uiState.update{it.copy(isSubmitting=false,retiredBranch=null,createdAccount=branch.account,createdBranchCode=branch.branchCode)}
            }catch(e:CancellationException){_uiState.update{it.copy(isSubmitting=false)};throw e}
            catch(e:Exception){_uiState.update{it.copy(isSubmitting=false,restoreError=e.message)}}
        }
    }

    fun dismissDuplicate() {
        _uiState.update { it.copy(duplicateBranch = null) }
    }

    fun openDuplicate() {
        val branch = _uiState.value.duplicateBranch ?: return
        _uiState.update { it.copy(duplicateBranch = null, createdAccount = branch.account, createdBranchCode = branch.branchCode) }
    }

    fun consumeNavigation() {
        _uiState.update { it.copy(createdAccount = null, createdBranchCode = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        val ACCOUNTS = listOf(
            "7-ELEVEN",
            "MINI BIG C",
            "CJ MORE",
            "JIFFY",
            "LAWSON",
            "LOTUS'S GO FRESH",
            "TOPS DAILY",
            "TOPS"
        )

        fun provideFactory(branchRepository: BranchRepository): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AddBranchViewModel(branchRepository) as T
                }
            }
        }
    }
}
