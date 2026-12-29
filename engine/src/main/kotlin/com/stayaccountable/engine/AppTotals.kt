package com.stayaccountable.engine

/** Time in each app from [since] on, longest first. A stretch that began earlier counts only from [since]. */
fun appTotals(uses: List<AppSession>, since: Long): List<Pair<String, Long>> =
    uses.filter { it.to > since }
        .groupBy { it.app }
        .map { (app, stretches) -> app to stretches.sumOf { it.to - maxOf(it.from, since) } }
        .sortedByDescending { it.second }
