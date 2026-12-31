package io.monetize.kit.sdk.core.utils.analytics

import android.os.SystemClock
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.ResponseInfo

/**
 * Reports every ad request, load and load failure to the app, so the app can send them to its
 * own analytics. It only observes: it never changes when or whether an ad is loaded or shown,
 * and an error inside it (or inside the app's listener) is caught and dropped.
 */
object AdLoadTracker {

    const val TYPE_INTER = "inter"
    const val TYPE_SPLASH_INTER = "splash_inter"
    const val TYPE_OPEN = "app_open"
    const val TYPE_SPLASH_OPEN = "splash_open"
    const val TYPE_NATIVE = "native"
    const val TYPE_BANNER = "banner"
    const val TYPE_COLLAPSIBLE = "collapsible_banner"
    const val TYPE_REWARDED = "rewarded"

    const val EVENT_REQUEST = "ad_request"
    const val EVENT_LOADED = "ad_loaded"
    const val EVENT_FAILED = "ad_load_failed"

    /** Paid impression revenue (same values AdKit sends to Firebase as admob_revenue). */
    const val EVENT_REVENUE = "ad_revenue"

    fun interface Listener {
        /** [properties] holds only strings and numbers, ready for an analytics event. */
        fun onAdLoadEvent(event: String, properties: Map<String, Any>)
    }

    @Volatile
    var listener: Listener? = null

    /** Call right before the ad's load call; keep the result to report the outcome. */
    fun start(adType: String, placement: String?, adUnitId: String?): Request {
        val request = Request(adType, placement.orEmpty(), adUnitId.orEmpty(), SystemClock.elapsedRealtime())
        emit(EVENT_REQUEST, request.base())
        return request
    }

    class Request internal constructor(
        private val adType: String,
        private val placement: String,
        private val adUnitId: String,
        private val startedAt: Long,
    ) {
        internal fun base(): MutableMap<String, Any> = mutableMapOf(
            "ad_type" to adType,
            "placement" to placement,
            "ad_unit_id" to adUnitId,
        )

        private fun withTime(): MutableMap<String, Any> =
            base().apply { put("latency_ms", SystemClock.elapsedRealtime() - startedAt) }

        fun loaded(responseInfo: ResponseInfo?) {
            emit(EVENT_LOADED, withTime().apply { putResponse(responseInfo) })
        }

        fun failed(error: LoadAdError?) {
            emit(EVENT_FAILED, withTime().apply {
                if (error != null) {
                    put("error_code", error.code)
                    put("error_message", error.message)
                    put("error_domain", error.domain)
                    putResponse(error.responseInfo)
                }
            })
        }
    }

    private fun MutableMap<String, Any>.putResponse(info: ResponseInfo?) {
        if (info == null) return
        info.responseId?.let { put("response_id", it) }
        info.loadedAdapterResponseInfo?.let { loaded ->
            put("network", loaded.adSourceName)
            put("network_adapter", loaded.adapterClassName)
            put("network_latency_ms", loaded.latencyMillis)
        }
        // One line per mediation network that was tried: "name:latency ms:error code".
        val tried = info.adapterResponses.joinToString(" | ") { adapter ->
            val err: AdError? = adapter.adError
            val name = adapter.adSourceName.ifBlank { adapter.adapterClassName.substringAfterLast('.') }
            if (err == null) "$name:${adapter.latencyMillis}ms:ok"
            else "$name:${adapter.latencyMillis}ms:${err.code} ${err.message}"
        }
        if (tried.isNotEmpty()) put("networks_tried", tried)
    }

    /** Also used by [AdKitAnalytics] to pass its Firebase events (splash events, revenue) to the app. */
    internal fun emit(event: String, properties: Map<String, Any>) {
        try {
            listener?.onAdLoadEvent(event, properties)
        } catch (_: Throwable) {
            // Tracking must never break ad loading.
        }
    }
}
