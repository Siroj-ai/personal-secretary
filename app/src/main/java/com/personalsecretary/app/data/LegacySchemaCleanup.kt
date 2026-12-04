package com.personalsecretary.app.data

internal fun legacyMentalCheckinCleanupStatements(oldVersion: Int): List<String> =
    if (oldVersion < 5) {
        listOf(
            "DROP INDEX IF EXISTS idx_checkins_ts",
            "DROP TABLE IF EXISTS mental_checkins"
        )
    } else {
        emptyList()
    }
