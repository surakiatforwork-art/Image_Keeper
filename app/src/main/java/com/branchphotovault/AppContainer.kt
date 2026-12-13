package com.branchphotovault

import android.content.Context
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.remote.AppsScriptService
import com.branchphotovault.data.repository.BranchRepository
import com.branchphotovault.data.repository.PhotoRepository
import com.branchphotovault.data.repository.SettingsRepository
import com.branchphotovault.util.AppConfig
import com.branchphotovault.util.ImageProcessor
import com.branchphotovault.util.MediaStoreExporter
import com.branchphotovault.worker.BranchPhotoVaultWorkerFactory
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
        )
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(AppConfig.RETROFIT_PLACEHOLDER_BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val database: AppDatabase = AppDatabase.getInstance(appContext)
    private val imageProcessor = ImageProcessor(appContext)
    private val mediaStoreExporter = MediaStoreExporter(appContext)

    val allPhotos = database.photoDao().observeAllPhotos()
    val photoCount = database.photoDao().observePhotoCount()
    val branchCount = database.branchDao().observeBranchCount()
    val settingsRepository = SettingsRepository(appContext)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val expiredPhotoCount = settingsRepository.retentionMonthsFlow.flatMapLatest { months ->
        kotlinx.coroutines.flow.flow {
            while(true) {
                emit(com.branchphotovault.util.GalleryDates.cutoff(months))
                kotlinx.coroutines.delay(30_000)
            }
        }.flatMapLatest { database.photoDao().observeExpiredCount(it) }
    }.distinctUntilChanged()
    val appsScriptService: AppsScriptService = retrofit.create(AppsScriptService::class.java)

    private val branchMutationMutex=kotlinx.coroutines.sync.Mutex()

    val photoRepository = PhotoRepository(
        photoDao = database.photoDao(),
        branchDao = database.branchDao(),
        settingsRepository = settingsRepository,
        imageProcessor = imageProcessor,
        mediaStoreExporter = mediaStoreExporter,
        context = appContext
    )

    val branchProfiles=com.branchphotovault.data.repository.BranchProfileRepository(appContext,database.branchDao())
    internal val branchMergeRepository=com.branchphotovault.data.repository.BranchMergeRepository(
        appContext,database,photoRepository,branchProfiles,settingsRepository,
        retrofit.create(com.branchphotovault.data.remote.MergeApi::class.java),branchMutationMutex)
    val branchRepository=BranchRepository(database.branchDao(),database.photoDao(),appsScriptService,
        settingsRepository,branchMutationMutex,branchMergeRepository::replay,
        retrofit.create(com.branchphotovault.data.remote.RestoreApi::class.java))
    val pendingRepository=com.branchphotovault.data.repository.PendingPhotoRepository(appContext,database)
    val captureController by lazy { com.branchphotovault.data.repository.KeeperCaptureController(appContext,database,photoRepository,pendingRepository) }

    val workerFactory = BranchPhotoVaultWorkerFactory(
        photoRepository = photoRepository,
        settingsRepository = settingsRepository
    )
}

