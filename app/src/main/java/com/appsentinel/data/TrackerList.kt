package com.appsentinel.data

data class Tracker(val company: String, val category: String)

/**
 * Small built-in list of well-known advertising, analytics and attribution endpoints.
 * Matching is by domain suffix, so "app-measurement.com" also matches "region1.app-measurement.com".
 * A company's own apps are not flagged for talking to that company's domains (first-party traffic).
 */
object TrackerList {
    private const val ADS = "Advertising"
    private const val ANALYTICS = "Analytics"
    private const val ATTRIBUTION = "Attribution"
    private const val CRASH = "Crash reporting"

    private val entries: Map<String, Tracker> = buildMap {
        fun add(company: String, category: String, vararg domains: String) =
            domains.forEach { put(it, Tracker(company, category)) }

        add("Google", ADS, "doubleclick.net", "googlesyndication.com", "googleadservices.com", "admob.com", "adservice.google.com")
        add("Google", ANALYTICS, "google-analytics.com", "app-measurement.com", "googletagmanager.com",
            "googletagservices.com", "firebaselogging-pa.googleapis.com", "app-analytics-services.com")
        add("Google", CRASH, "crashlytics.com")
        add("Meta", ADS, "graph.facebook.com", "an.facebook.com", "connect.facebook.net")
        add("Amazon", ADS, "amazon-adsystem.com")
        add("AppsFlyer", ATTRIBUTION, "appsflyer.com", "appsflyersdk.com")
        add("Adjust", ATTRIBUTION, "adjust.com", "adjust.io")
        add("Branch", ATTRIBUTION, "branch.io")
        add("Kochava", ATTRIBUTION, "kochava.com")
        add("Singular", ATTRIBUTION, "singular.net", "sng.link")
        add("Mixpanel", ANALYTICS, "mixpanel.com")
        add("Amplitude", ANALYTICS, "amplitude.com")
        add("Segment", ANALYTICS, "segment.io", "segment.com")
        add("Flurry", ANALYTICS, "flurry.com")
        add("Braze", ANALYTICS, "braze.com", "braze.eu", "appboy.com")
        add("OneSignal", ANALYTICS, "onesignal.com")
        add("CleverTap", ANALYTICS, "clevertap-prod.com", "wzrkt.com")
        add("MoEngage", ANALYTICS, "moengage.com")
        add("Heap", ANALYTICS, "heapanalytics.com")
        add("FullStory", ANALYTICS, "fullstory.com")
        add("Hotjar", ANALYTICS, "hotjar.com")
        add("Smartlook", ANALYTICS, "smartlook.com")
        add("UXCam", ANALYTICS, "uxcam.com")
        add("Microsoft", ANALYTICS, "appcenter.ms")
        add("Yandex", ANALYTICS, "appmetrica.yandex.net", "appmetrica.yandex.com", "mc.yandex.ru")
        add("New Relic", ANALYTICS, "nr-data.net")
        add("Bugsnag", CRASH, "bugsnag.com")
        add("Sentry", CRASH, "sentry.io")
        add("Instabug", CRASH, "instabug.com")
        add("AppLovin", ADS, "applovin.com", "applvn.com")
        add("Unity Ads", ADS, "unityads.unity3d.com")
        add("ironSource", ADS, "ironsrc.com", "ironsrc.mobi", "supersonicads.com")
        add("Liftoff / Vungle", ADS, "vungle.com", "liftoff.io")
        add("Chartboost", ADS, "chartboost.com")
        add("InMobi", ADS, "inmobi.com")
        add("AdColony", ADS, "adcolony.com")
        add("Tapjoy", ADS, "tapjoy.com")
        add("Start.io", ADS, "startappservice.com")
        add("Mintegral", ADS, "mintegral.com", "rayjump.com")
        add("ByteDance", ADS, "pangle.io", "pangleglobal.com", "byteoversea.com", "analytics.tiktok.com", "business-api.tiktok.com")
        add("Criteo", ADS, "criteo.com", "criteo.net")
        add("Taboola", ADS, "taboola.com")
        add("Outbrain", ADS, "outbrain.com")
        add("Smaato", ADS, "smaato.net")
        add("Digital Turbine", ADS, "fyber.com", "inner-active.mobi")
        add("Moloco", ADS, "adsmoloco.com")
        add("BidMachine", ADS, "bidmachine.io")
        add("Xandr", ADS, "adnxs.com")
        add("Magnite", ADS, "rubiconproject.com")
        add("PubMatic", ADS, "pubmatic.com")
        add("OpenX", ADS, "openx.net")
        add("Moat", ADS, "moatads.com")
        add("Integral Ad Science", ADS, "adsafeprotected.com")
        add("DoubleVerify", ADS, "doubleverify.com")
        add("comScore", ANALYTICS, "scorecardresearch.com")
        add("Quantcast", ANALYTICS, "quantserve.com")
        add("Xiaomi", ANALYTICS, "tracking.miui.com", "data.mistat.xiaomi.com", "api.ad.xiaomi.com")
        add("Snap", ADS, "tr.snapchat.com")
        add("X (Twitter)", ADS, "ads-api.twitter.com", "analytics.twitter.com")
    }

    private val firstParty: Map<String, List<String>> = mapOf(
        "Google" to listOf("com.google.", "com.android."),
        "Meta" to listOf("com.facebook.", "com.instagram.", "com.whatsapp"),
        "Amazon" to listOf("com.amazon."),
        "Yandex" to listOf("ru.yandex.", "com.yandex."),
        "Xiaomi" to listOf("com.miui.", "com.xiaomi."),
        "ByteDance" to listOf("com.zhiliaoapp.", "com.ss.android.", "com.bytedance."),
        "Microsoft" to listOf("com.microsoft."),
        "Snap" to listOf("com.snapchat."),
        "X (Twitter)" to listOf("com.twitter."),
    )

    val size: Int get() = entries.size

    fun match(domain: String, pkg: String?): Tracker? {
        var d = domain.trimEnd('.').lowercase()
        while (d.isNotEmpty()) {
            entries[d]?.let { t ->
                val own = pkg != null && firstParty[t.company]?.any { pkg.startsWith(it) } == true
                return if (own) null else t
            }
            val dot = d.indexOf('.')
            if (dot < 0) return null
            d = d.substring(dot + 1)
        }
        return null
    }
}
