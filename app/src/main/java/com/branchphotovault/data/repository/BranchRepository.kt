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
class RetiredBranchException(val operationId:String?,val target:com.branchphotovault.data.remote.BranchDto?):IllegalStateException("RETIRED_BRANCH")

class BranchRepository(
    private val branchDao: BranchDao,
    private val photoDao: PhotoDao,
    private val service: AppsScriptService,
    private val settingsRepository: SettingsRepository,
    private val mutationMutex:Mutex=Mutex(),
    private val replayMerges:(suspend (List<com.branchphotovault.data.remote.MergeReceipt>,List<com.branchphotovault.data.remote.RestoreReceipt>)->Unit)?=null,
    private val restoreApi:com.branchphotovault.data.remote.RestoreApi?=null
) {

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

    suspend fun syncBranches(): Int = mutationMutex.withLock { syncLocked() }
    private suspend fun syncLocked():Int {
        val baseUrl = requireConfiguredBaseUrl()
        val initial=service.branches(url=baseUrl)
        val response=if(initial.ok&&initial.identityVersion==1)service.branches(url=baseUrl,identityVersion=2) else initial
        if (!response.ok) {
            throw IllegalStateException(response.requireOkMessage())
        }

        val entities = KeeperBranchIdentity.mergeBranches(response.items.map { dto -> dto.toEntity(response.updatedAt ?: DateTimeUtils.nowFormatted()) })
        if(replayMerges!=null)replayMerges.invoke(response.merges,response.restores)
        else check(response.merges.isEmpty()&&response.restores.isEmpty()){"Merge-aware client required"}
        branchDao.replaceAll(entities)
        settingsRepository.setLastSyncAt(System.currentTimeMillis())
        return entities.size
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
        if(response.restoreRevision>0&&(response.ok||response.error=="DUPLICATE_BRANCH")){
            syncLocked()
            val branch=requireNotNull(branchDao.getBranch(normalizedAccount,normalizedBranchCode)){"RESTORE_SYNC_REQUIRED"}
            if(!response.ok)throw DuplicateBranchException(branch)
            return@withLock branch
        }
        if (!response.ok) {
            if(response.error=="RETIRED_BRANCH")throw RetiredBranchException(response.retiredOperationId,response.mergedInto)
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

    suspend fun restoreBranch(account:String,branchCode:String,shopName:String,retirement:String,pin:String):BranchEntity=mutationMutex.withLock {
        require(pin.matches(Regex("[0-9]{6}"))&&retirement.matches(Regex("[a-f0-9]{64}")))
        val k=KeeperBranchIdentity.canonical(account,branchCode)
        val name=KeeperBranchIdentity.cleanShopName(k.account,k.branchCode,shopName)
        val url=requireConfiguredBaseUrl()
        val endpoint=java.net.URI(url)
        require(endpoint.scheme=="https"&&endpoint.host=="script.google.com"&&endpoint.userInfo==null)
        syncLocked()
        branchDao.getBranch(k.account,k.branchCode)?.let { return@withLock it }
        check(photoDao.getAllForTransfer().none { KeeperBranchIdentity.canonical(it.account,it.branchCode)==k }){"RESTORE_LOCAL_PHOTOS_REMAIN"}
        val id=java.util.UUID.randomUUID().toString().replace("-","")+java.util.UUID.randomUUID().toString().replace("-","")
        val response=checkNotNull(restoreApi).restore(url,operationId=id,retiredOperationId=retirement,account=k.account,code=k.branchCode,name=name,pin=pin)
        if(!response.ok&&response.error!="DUPLICATE_BRANCH")throw IllegalStateException(response.requireOkMessage())
        syncLocked()
        requireNotNull(branchDao.getBranch(k.account,k.branchCode)){"RESTORE_SYNC_REQUIRED"}
    }

    suspend fun openMergedBranch(target:com.branchphotovault.data.remote.BranchDto):BranchEntity=mutationMutex.withLock {
        syncLocked()
        val k=KeeperBranchIdentity.canonical(target.account,target.branchCode)
        requireNotNull(branchDao.getBranch(k.account,k.branchCode)){"RESTORE_SYNC_REQUIRED"}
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
