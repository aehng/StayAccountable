package com.stayaccountable.engine

/** Whether monitoring is working on a device. [id] is what the backend stores and alerts on. */
enum class MonitorState(val id: String) {
    OK("ok"),
    PAUSED("paused"),
    ACCESS_LOST("access_lost"),
    SERVICE_STOPPED("service_stopped"),
    NOTIFICATIONS_OFF("notifications_off"),
    SIGNED_OUT("signed_out");

    /** The status to report when moving here from [previous] (null if never reported), or null. */
    fun changeFrom(previous: MonitorState?): String? = when {
        this == previous -> null
        this == OK -> "monitoring"
        previous == null -> null
        else -> id
    }

    companion object {
        fun of(access: Boolean, running: Boolean, paused: Boolean, notifications: Boolean): MonitorState = when {
            !access -> ACCESS_LOST
            !running -> SERVICE_STOPPED
            paused -> PAUSED
            !notifications -> NOTIFICATIONS_OFF
            else -> OK
        }
    }
}
