package com.kcalio.app.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.kcalio.app.R

enum class TopLevelDestination(
    val route: Route,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val unselectedIconRes: Int,
    @param:DrawableRes val selectedIconRes: Int,
) {
    DIARY(
        route = Route.Diary,
        labelRes = R.string.nav_diary,
        unselectedIconRes = R.drawable.ic_nav_diary,
        selectedIconRes = R.drawable.ic_nav_diary_filled,
    ),
    STATS(
        route = Route.Statistics,
        labelRes = R.string.nav_stats,
        unselectedIconRes = R.drawable.ic_nav_stats,
        selectedIconRes = R.drawable.ic_nav_stats_filled,
    ),
    FOODS(
        route = Route.Foods,
        labelRes = R.string.nav_foods,
        unselectedIconRes = R.drawable.ic_nav_foods,
        selectedIconRes = R.drawable.ic_nav_foods_filled,
    );

    companion object {
        fun indexOf(route: NavKey): Int {
            val destinations = entries
            for (index in destinations.indices) {
                if (destinations[index].route == route) return index
            }
            return 0
        }

        fun fromIndex(index: Int): TopLevelDestination {
            val destinations = entries
            return destinations[index.coerceIn(0, destinations.lastIndex)]
        }
    }
}
