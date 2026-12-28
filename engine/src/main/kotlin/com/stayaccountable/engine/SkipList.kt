package com.stayaccountable.engine

/** A request to skip [target], a package name or a site. [approved] is null until a partner decides. */
data class SkipRequest(val id: String, val target: String, val site: Boolean, val approved: Boolean?, val ended: Boolean, val withdrawn: Boolean = false)

/** What is skipped and what is held, from the built-in lists and the requests. */
class SkipList(requests: List<SkipRequest>) {
    private val live = requests.filter { !it.withdrawn }
    private val apps = live.filter { !it.site }
    private val sites = live.filter { it.site }
    private val skippedApps = apps.filter { it.approved == true && !it.ended }.map { it.target }.toSet()
    private val skippedSites = sites.filter { it.approved == true && !it.ended }.map { it.target }.toSet()

    fun skipsApp(packageName: String) = SensitiveApps.skip(packageName, skippedApps)

    fun skipsSite(host: String) = Sites.skip(host, skippedSites)

    /** The waiting request that a match here belongs to, or null if the partner may see it now. */
    fun holding(packageName: String, host: String?): String? {
        val waiting = apps.firstOrNull { it.approved == null && it.target == packageName }
            ?: host?.let { page -> sites.firstOrNull { it.approved == null && (page == it.target || page.endsWith(".${it.target}")) } }
        return waiting?.id
    }
}
