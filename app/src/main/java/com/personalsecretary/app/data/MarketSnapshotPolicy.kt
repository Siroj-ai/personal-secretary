package com.personalsecretary.app.data

internal fun preserveUsableMarketSnapshot(
    fetched: NepalMarketSnapshot,
    cached: NepalMarketSnapshot
): NepalMarketSnapshot = when {
    fetched.hasMarketData -> fetched
    cached.hasMarketData -> cached
    else -> fetched
}
