package com.kcalio.app.di

import android.content.Context
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AppDependencies(
    val userDatabase: UserDatabase,
    val userPreferencesStore: UserPreferencesStore,
    val diaryRepository: DiaryRepository,
    val customFoodRepository: CustomFoodRepository,
    val goalRepository: GoalRepository,
    val weightRepository: WeightRepository,
    val calculateGoalPlanUseCase: CalculateGoalPlanUseCase,
    val saveGoalPlanUseCase: SaveGoalPlanUseCase,
)

sealed interface AppContainerState {
    data object Loading : AppContainerState
    data class Ready(val dependencies: AppDependencies) : AppContainerState
    data class Failed(val error: Throwable) : AppContainerState
}

class AppContainer(
    context: Context,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val dependenciesDeferred = CompletableDeferred<AppDependencies>()

    private val _state = MutableStateFlow<AppContainerState>(AppContainerState.Loading)
    val state: StateFlow<AppContainerState> = _state.asStateFlow()

    val userPreferencesStore: UserPreferencesStore by lazy {
        UserPreferencesStore.create(appContext)
    }

    val calculateGoalPlanUseCase: CalculateGoalPlanUseCase by lazy {
        CalculateGoalPlanUseCase()
    }

    @Volatile
    private var initializationStarted = false

    fun initializeAsync() {
        if (initializationStarted) return
        synchronized(this) {
            if (initializationStarted) return
            initializationStarted = true
        }
        scope.launch {
            try {
                val database = UserDatabaseHolder.getDatabase(appContext)
                val prefsStore = userPreferencesStore
                val diaryRepo: DiaryRepository = RoomDiaryRepository(database)
                val customFoodRepo: CustomFoodRepository = RoomCustomFoodRepository(database)
                val goalRepo: GoalRepository = RoomGoalRepository(database)
                val weightRepo: WeightRepository = RoomWeightRepository(database)
                val calculateUseCase = calculateGoalPlanUseCase
                val saveUseCase = SaveGoalPlanUseCase(
                    calculateGoalPlanUseCase = calculateUseCase,
                    goalRepository = goalRepo,
                    weightRepository = weightRepo,
                    userPreferencesStore = prefsStore,
                )
                val deps = AppDependencies(
                    userDatabase = database,
                    userPreferencesStore = prefsStore,
                    diaryRepository = diaryRepo,
                    customFoodRepository = customFoodRepo,
                    goalRepository = goalRepo,
                    weightRepository = weightRepo,
                    calculateGoalPlanUseCase = calculateUseCase,
                    saveGoalPlanUseCase = saveUseCase,
                )
                dependenciesDeferred.complete(deps)
                _state.value = AppContainerState.Ready(deps)
            } catch (t: Throwable) {
                dependenciesDeferred.completeExceptionally(t)
                _state.value = AppContainerState.Failed(t)
            }
        }
    }

    suspend fun awaitDependencies(): AppDependencies {
        initializeAsync()
        return dependenciesDeferred.await()
    }

    fun close() {
        scope.cancel()
    }
}
