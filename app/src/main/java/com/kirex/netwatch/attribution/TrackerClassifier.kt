package com.kirex.netwatch.attribution

data class TrackerClassification(
    val category: String,
    val owner: String?
) {
    val isTracker: Boolean get() = category != CATEGORY_NORMAL

    companion object {
        const val CATEGORY_AD_TRACKER = "AD_TRACKER"
        const val CATEGORY_ANALYTICS = "ANALYTICS"
        const val CATEGORY_DATA_BROKER = "DATA_BROKER"
        const val CATEGORY_SOCIAL_SDK = "SOCIAL_SDK"
        const val CATEGORY_NORMAL = "NORMAL"
    }
}

/**
 * Offline suffix-based classifier tagging known advertising, analytics, social tracking SDKs,
 * and third-party data broker domains.
 */
object TrackerClassifier {
    private val RULES: Map<String, TrackerClassification> = mapOf(
        // Meta / Facebook / Instagram tracking & graph SDKs
        "graph.facebook.com" to TrackerClassification(TrackerClassification.CATEGORY_SOCIAL_SDK, "Meta"),
        "graph.instagram.com" to TrackerClassification(TrackerClassification.CATEGORY_SOCIAL_SDK, "Meta"),
        "connect.facebook.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Meta Pixel"),
        "pixel.facebook.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Meta Pixel"),
        "an.facebook.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Meta Audience Network"),
        "web.facebook.com" to TrackerClassification(TrackerClassification.CATEGORY_SOCIAL_SDK, "Meta"),

        // ByteDance / TikTok tracking & ad networks
        "analytics.tiktok.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "TikTok"),
        "ads.tiktok.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "TikTok Ads"),
        "ads-sg.tiktok.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "TikTok Ads"),
        "log.tiktokv.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "TikTok Telemetry"),
        "log16-normal-c-useast1a.tiktokv.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "TikTok Telemetry"),
        "mon.tiktokv.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "TikTok Telemetry"),
        "tiktokv.com" to TrackerClassification(TrackerClassification.CATEGORY_SOCIAL_SDK, "ByteDance"),
        "byteoversea.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "ByteDance"),
        "pangle-global.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "ByteDance Pangle"),

        // Google Ads & Analytics
        "doubleclick.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Google Ads"),
        "googlesyndication.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Google Ads"),
        "googleadservices.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Google Ads"),
        "adservice.google.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Google Ads"),
        "pagead2.googlesyndication.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Google Ads"),
        "google-analytics.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Google Analytics"),
        "app-measurement.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Google Firebase"),
        "firebase-settings.crashlytics.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Google Crashlytics"),
        "crashlyticsreports-pa.googleapis.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Google Crashlytics"),

        // X (Twitter) Ads
        "ads-twitter.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "X Ads"),
        "analytics.twitter.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "X Analytics"),
        "ads-api.x.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "X Ads"),

        // Amazon, Snap, Pinterest Ads
        "amazon-adsystem.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Amazon Ads"),
        "tr.snapchat.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Snap Ads"),
        "sc-static.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Snap Pixel"),
        "ct.pinterest.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Pinterest Ads"),

        // Mobile Attribution & In-App Ad SDKs
        "appsflyer.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "AppsFlyer"),
        "appsflyersdk.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "AppsFlyer"),
        "adjust.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Adjust"),
        "branch.io" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Branch"),
        "app.link" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Branch"),
        "kochava.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Kochava"),
        "singular.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Singular"),
        "applovin.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "AppLovin"),
        "unityads.unity3d.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Unity Ads"),
        "ironsrc.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "ironSource"),
        "vungle.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Liftoff/Vungle"),
        "liftoff.io" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Liftoff"),
        "inmobi.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "InMobi"),
        "chartboost.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Chartboost"),

        // Data Brokers & Cross-Device Identity Graphs
        "liveramp.com" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "LiveRamp"),
        "rlcdn.com" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "LiveRamp"),
        "bluekai.com" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "Oracle BlueKai"),
        "crwdcntrl.net" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "Lotame"),
        "demdex.net" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "Adobe Audience"),
        "krxd.net" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "Salesforce Krux"),
        "adsrvr.org" to TrackerClassification(TrackerClassification.CATEGORY_DATA_BROKER, "The Trade Desk"),
        "criteo.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Criteo"),
        "criteo.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Criteo"),
        "taboola.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Taboola"),
        "outbrain.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Outbrain"),
        "pubmatic.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "PubMatic"),
        "rubiconproject.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Magnite"),
        "openx.net" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "OpenX"),
        "casalemedia.com" to TrackerClassification(TrackerClassification.CATEGORY_AD_TRACKER, "Index Exchange"),

        // Product Analytics & Customer Data Platforms
        "segment.io" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Segment"),
        "segment.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Segment"),
        "mixpanel.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Mixpanel"),
        "amplitude.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Amplitude"),
        "braze.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Braze"),
        "appboy.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Braze"),
        "clevertap.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "CleverTap"),
        "onesignal.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "OneSignal"),
        "flurry.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Flurry"),
        "sentry.io" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Sentry"),
        "bugsnag.com" to TrackerClassification(TrackerClassification.CATEGORY_ANALYTICS, "Bugsnag")
    )

    private val NORMAL = TrackerClassification(TrackerClassification.CATEGORY_NORMAL, null)

    fun classify(domain: String?): TrackerClassification {
        if (domain.isNullOrBlank()) return NORMAL
        var candidate = domain.lowercase().trimEnd('.')
        while (candidate.isNotEmpty()) {
            RULES[candidate]?.let { return it }
            val dot = candidate.indexOf('.')
            if (dot == -1) break
            candidate = candidate.substring(dot + 1)
        }
        return NORMAL
    }
}
