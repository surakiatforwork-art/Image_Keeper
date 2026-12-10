package com.branchphotovault.data.repository

import com.branchphotovault.data.local.BranchDao
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoDao
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.branchphotovault.data.model.BranchListItem
import com.branchphotovault.data.model.BranchSortOption
import com.branchphotovault.data.remote.AppsScriptService
import com.branchphotovault.data.remote.requireOkMessage
import com.branchphotovault.data.remote.toEntity
import com.branchphotovault.util.BranchQueryBuilder
import com.branchphotovault.util.DateTimeUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DuplicateBranchException(val branch: BranchEntity) : IllegalStateException("Branch already exists.")

class BranchRepository(
    private val branchDao: BranchDao,
    private val photoDao: PhotoDao,
    private val service: AppsScriptService,
    private val settingsRepository: SettingsRepository
) {

    private val mutationMutex = Mutex()

    fun observeBranches(
        searchText: String,
        accountFilter: String?,
        sortOption: BranchSortOption,
        onlyWithPhotos: Boolean = false
    ): Flow<List<BranchListItem>> {
        return branchDao.observeBranchListItems(
            BranchQueryBuilder.build(
                searchText = searchText,
                accountFilter = accountFilter,
                sortOption = sortOption,
                onlyWithPhotos = onlyWithPhotos
            )
        )
    }

    fun observeBranch(account: String, branchCode: String): Flow<BranchEntity?> {
        val key = KeeperBranchIdentity.canonical(account,branchCode)
        return branchDao.observeBranch(account = key.account, branchCode = key.branchCode)
    }

    suspend fun syncBranches(): Int = mutationMutex.withLock {
        val baseUrl = requireConfiguredBaseUrl()
        val response = service.branches(url = baseUrl)
        if (!response.ok) {
            throw IllegalStateException(response.requireOkMessage())
        }

        val entities = KeeperBranchIdentity.mergeBranches(response.items.map { dto -> dto.toEntity(response.updatedAt ?: DateTimeUtils.nowFormatted()) })
        branchDao.replaceAll(entities)
        settingsRepository.setLastSyncAt(System.currentTimeMillis())
        entities.size
    }

    suspend fun addBranch(
        account: String,
        branchCode: String,
        shopName: String
    ): BranchEntity = mutationMutex.withLock {
        val key = KeeperBranchIdentity.canonical(account, branchCode)
        val normalizedAccount = key.account
        val normalizedBranchCode = key.branchCode
        val normalizedShopName = KeeperBranchIdentity.cleanShopName(key.account,key.branchCode,shopName)

        val existing = branchDao.findIdentity(
            account = normalizedAccount,
            branchCode = normalizedBranchCode
        )
        if (existing != null) {
            throw DuplicateBranchException(existing)
        }

        val baseUrl = requireConfiguredBaseUrl()
        val response = service.addBranch(
            url = baseUrl,
            account = normalizedAccount,
            branchCode = normalizedBranchCode,
            shopName = normalizedShopName
        )
        if (!response.ok) {
            if (response.error == "DUPLICATE_BRANCH") {
                val duplicate = response.item?.toEntity(response.updatedAt)
                    ?.let { KeeperBranchIdentity.mergeBranches(listOf(it)).single() }
                    ?: throw IllegalStateException(response.requireOkMessage())
                require(duplicate.account.equals(normalizedAccount, ignoreCase = true) &&
                    duplicate.branchCode.equals(normalizedBranchCode, ignoreCase = true))
                branchDao.upsertAndRefresh(duplicate)
                throw DuplicateBranchException(duplicate)
            }
            throw IllegalStateException(response.requireOkMessage())
        }

        val updatedAt = response.updatedAt ?: DateTimeUtils.nowFormatted()
        val entity = response.item?.toEntity(updatedAt)?.let { KeeperBranchIdentity.mergeBranches(listOf(it)).single() } ?: BranchEntity(
            account = normalizedAccount,
            branchCode = normalizedBranchCode,
            shopName = normalizedShopName,
            currentRoute = null,
            rowNumber = null,
            updatedAt = updatedAt
        )
        branchDao.upsertAndRefresh(entity)
        entity
    }

    suspend fun renameBranch(account: String, branchCode: String, shopName: String): BranchEntity = mutationMutex.withLock {
        val key = KeeperBranchIdentity.canonical(account,branchCode)
        val existing = requireNotNull(branchDao.getBranch(key.account, key.branchCode)) { "Branch not found." }
        val name = KeeperBranchIdentity.cleanShopName(key.account,key.branchCode,shopName)
        require(name.isNotEmpty() && !name.startsWith("=")) { "Invalid shop name." }
        if (existing.shopName == name) return@withLock existing
        val response = service.renameBranch(url = requireConfiguredBaseUrl(),
            account = existing.account, branchCode = existing.branchCode, shopName = name)
        if (!response.ok) throw IllegalStateException(response.requireOkMessage())
        val remote = requireNotNull(response.item) { "Missing branch response." }
        require(remote.account.equals(existing.account, ignoreCase = true) &&
            remote.branchCode.equals(existing.branchCode, ignoreCase = true) &&
            remote.shopName.trim() == name) { "Unexpected branch response." }
        val updated = existing.copy(shopName = name, rowNumber = remote.rowNumber,
            updatedAt = response.updatedAt ?: DateTimeUtils.nowFormatted())
        branchDao.upsertAndRefresh(updated)
        updated
    }

    suspend fun healthCheck() {
        val baseUrl = requireConfiguredBaseUrl()
        val response = service.health(url = baseUrl)
        if (!response.ok) {
            throw IllegalStateException(response.message ?: "Remote health check failed.")
        }
    }

    private suspend fun requireConfiguredBaseUrl(): String {
        val baseUrl = settingsRepository.getBaseUrl().trim()
        if (baseUrl.isBlank() || baseUrl == "YOUR_APPS_SCRIPT_WEB_APP_URL_HERE") {
            throw IllegalStateException("Configure the Apps Script base URL in Settings before syncing.")
        }
        return baseUrl
    }
}
