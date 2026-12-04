package com.personalsecretary.app.data

internal fun isHighlightedSpendCategory(category: String): Boolean =
    category.contains("Tobacco", ignoreCase = true) ||
        category.contains("Alcohol", ignoreCase = true) ||
        category.contains("Cigarette", ignoreCase = true)
