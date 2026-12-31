package com.kcalio.app.data.local.user

import androidx.room3.Database
import androidx.room3.RoomDatabase
import com.kcalio.app.data.local.user.dao.AiUsageLogDao
import com.kcalio.app.data.local.user.dao.BarcodeProductDao
import com.kcalio.app.data.local.user.dao.CatalogFavoriteDao
import com.kcalio.app.data.local.user.dao.CustomFoodDao
import com.kcalio.app.data.local.user.dao.FoodLogDao
import com.kcalio.app.data.local.user.dao.GoalDao
import com.kcalio.app.data.local.user.dao.WeightDao
import com.kcalio.app.data.local.user.entity.AiUsageLogEntity
import com.kcalio.app.data.local.user.entity.BarcodeCustomFoodLinkEntity
import com.kcalio.app.data.local.user.entity.BarcodeProductEntity
import com.kcalio.app.data.local.user.entity.BarcodeProductPortionEntity
import com.kcalio.app.data.local.user.entity.CatalogFavoriteEntity
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodFts
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.data.local.user.entity.DailyGoalEntity
import com.kcalio.app.data.local.user.entity.DailyGoalTimeframePlanEntity
import com.kcalio.app.data.local.user.entity.FoodLogCatalogSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogCustomSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogEntity
import com.kcalio.app.data.local.user.entity.FoodLogPortionEntity
import com.kcalio.app.data.local.user.entity.WeightLogEntity

@Database(
    entities = [
        CustomFoodEntity::class,
        CustomFoodPortionEntity::class,
        CustomFoodFts::class, // MUST follow CustomFoodEntity::class (Finding F17)
        CatalogFavoriteEntity::class,
        FoodLogEntity::class,
        FoodLogCatalogSourceEntity::class,
        FoodLogCustomSourceEntity::class,
        FoodLogPortionEntity::class,
        DailyGoalEntity::class,
        DailyGoalTimeframePlanEntity::class,
        WeightLogEntity::class,
        AiUsageLogEntity::class,
        BarcodeProductEntity::class,
        BarcodeProductPortionEntity::class,
        BarcodeCustomFoodLinkEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun customFoodDao(): CustomFoodDao
    abstract fun foodLogDao(): FoodLogDao
    abstract fun goalDao(): GoalDao
    abstract fun weightDao(): WeightDao
    abstract fun catalogFavoriteDao(): CatalogFavoriteDao
    abstract fun aiUsageLogDao(): AiUsageLogDao
    abstract fun barcodeProductDao(): BarcodeProductDao
}
