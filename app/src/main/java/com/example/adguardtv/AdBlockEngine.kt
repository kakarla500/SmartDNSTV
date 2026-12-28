package com.example.adguardtv

/**
 * Curated, playback-safe DNS blocklist engine focused on Smart TV and OTT apps
 * (including Amazon Prime Video ad-decisioning, telemetry, and beacons).
 *
 * Pure Kotlin (no Android framework dependencies) so it can be unit-tested thoroughly.
 */
object AdBlockEngine {

    /**
     * Domains that MUST ALWAYS be allowed so video playback, DRM licensing,
     * login, and app catalogs never break.
     */
    private val PLAYBACK_SAFE_ALLOWLIST: Set<String> = setOf(
        // Amazon / Prime Video core playback, CDN, DRM & auth
        "primevideo.com",
        "www.primevideo.com",
        "aiv-cdn.net",
        "atv-ps.amazon.com",
        "atv-ps-eu.amazon.com",
        "atv-ps-fe.amazon.com",
        "atv-ext.amazon.com",
        "atv-ext-eu.amazon.com",
        "atv-ext-fe.amazon.com",
        "api.amazon.com",
        "api.amazonvideo.com",
        "avodmp4s3ww-a.akamaihd.net",
        "dmqdd6hw24ucf.cloudfront.net",
        "d25xi40x97liuc.cloudfront.net",
        "d1v5ir2lpwr8os.cloudfront.net",
        "d22qjgkvxw22r6.cloudfront.net",
        "s3.amazonaws.com",
        "media-amazon.com",
        "ssl-images-amazon.com",
        "images-amazon.com",
        "m.media-amazon.com",
        "arcus-uswest.amazon.com",
        "api.eu-west-1.aiv-delivery.net",
        "api.us-east-1.aiv-delivery.net",
        "aiv-delivery.net",
        // Core Android TV & Google Play Services connectivity
        "connectivitycheck.gstatic.com",
        "clients3.google.com",
        "play.googleapis.com",
        "android.clients.google.com",
        "mtalk.google.com"
    )

    /**
     * Amazon / Prime Video ad-serving, sponsored placements, tracking pixels,
     * and device/ad telemetry domains.
     *
     * Note: Pure DNS blocking cannot remove Server-Side Ad Insertion (SSAI) video
     * segments stitched directly into the same HLS/DASH media CDN stream as the movie.
     * Blocking these ad-decisioning and beacon hosts suppresses client-side ads,
     * banners, sponsored rows, and ad measurement/tracking without breaking playback.
     */
    private val PRIME_VIDEO_AD_DOMAINS: Set<String> = setOf(
        "amazon-adsystem.com",
        "aax-us-east.amazon-adsystem.com",
        "aax-us-west.amazon-adsystem.com",
        "aax-eu.amazon-adsystem.com",
        "aax-fe.amazon-adsystem.com",
        "aax-us-pdx.amazon-adsystem.com",
        "aax.amazon-adsystem.com",
        "c.amazon-adsystem.com",
        "s.amazon-adsystem.com",
        "mads.amazon-adsystem.com",
        "mads-eu.amazon-adsystem.com",
        "mads-fe.amazon-adsystem.com",
        "mads.amazon.com",
        "fls-na.amazon.com",
        "fls-eu.amazon.com",
        "fls-fe.amazon.com",
        "fls-na.amazon.ca",
        "fls-eu.amazon.in",
        "fls-eu.amazon.co.uk",
        "fls-eu.amazon.de",
        "unagi.amazon.com",
        "unagi-na.amazon.com",
        "unagi-eu.amazon.com",
        "unagi-fe.amazon.com",
        "unagi.amazon.in",
        "unagi.amazon.co.uk",
        "unagi.amazon.de",
        "device-metrics-us.amazon.com",
        "device-metrics-us-2.amazon.com",
        "device-metrics-eu.amazon.com",
        "device-metrics-fe.amazon.com",
        "device-metrics-us-2.amazon.in",
        "assoc-amazon.com",
        "rcm-na.amazon-adsystem.com",
        "rcm-eu.amazon-adsystem.com",
        "rcm-fe.amazon-adsystem.com",
        "aan.amazon.com",
        "aan.amazon.in",
        "aan.amazon.co.uk",
        "aan.amazon.de",
        "arcus-uswest.amazon-adsystem.com",
        "serving-sys.com",
        "adserver.adtech.de",
        "adservice.amazon.com",
        "adtech.de",
        "krxd.net",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "fwmrm.net",
        "freewheel.tv",
        "2mdn.net",
        "innovid.com",
        "extreme-dm.com",
        "imrworldwide.com",
        "omtrdc.net"
    )

    /**
     * Exact-match Prime Video/Amazon ad beacons that should NOT wildcard-block parent domains.
     */
    private val EXACT_BLOCK_DOMAINS: Set<String> = setOf(
        "advertising.amazon.com",
        "advertising.amazon.in",
        "ad.amazon.com",
        "ads.amazon.com",
        "adserver.amazon.com",
        "completion.amazon.com",
        "mas-ext.amazon.com",
        "dp-gw-na.amazon.com",
        "s.youtube.com"
    )

    /**
     * Cross-platform OTT, Smart TV OEM, and general ad/tracker domains.
     */
    private val OTT_AND_TV_AD_DOMAINS: Set<String> = setOf(
        // Google / DoubleClick / IMA video ads (safe for Play Store & normal streaming)
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "imasdk.googleapis.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "app-measurement.com",
        "crashlytics.com",
        "firebaseinstallations.googleapis.com",

        // Hotstar / JioCinema / SonyLIV / Zee5 / MX Player / Indian OTT ad networks
        "ad.hotstar.com",
        "ads.hotstar.com",
        "hesads.akamaized.net",
        "bifrost-api.hotstar.com",
        "persona.hotstar.com",
        "adtech.jio.com",
        "ads.jiocinema.com",
        "mercury.akamaized.net",
        "analytics.jio.com",
        "ads.sonyliv.com",
        "ad.sonyliv.com",
        "pubads.g.doubleclick.net",
        "ads.zee5.com",
        "spapi.zee5.com",
        "ad.mxplayer.in",
        "ads.mxplayer.in",
        "log.mxplayer.in",
        "adx.mxplayer.in",

        // Freevee / Tubi / Pluto / Roku / FAST TV ad servers
        "ads.tubitv.com",
        "analytics.tubitv.com",
        "siloh-ns1.plutotv.net",
        "stitcher.pluto.tv",
        "ads.roku.com",
        "scribe.logs.roku.com",
        "cooper.logs.roku.com",
        "p.ads.roku.com",

        // Smart TV OEM telemetry & home screen ad banners
        "ads.samsung.com",
        "samsungads.com",
        "ad.samsungadhub.com",
        "config.samsungads.com",
        "events.samsungads.com",
        "gpm.samsungqbe.com",
        "lcprd1.samsungcloudsolution.net",
        "lgsmartad.com",
        "ad.lgappstv.com",
        "yumenetworks.com",
        "smarttv.lgappstv.com",
        "ad.xiaomi.com",
        "api.ad.xiaomi.com",
        "sdkconfig.ad.xiaomi.com",
        "tracking.miui.com",
        "data.mistat.xiaomi.com",
        "ads.tcl.com",
        "ad.tcl.com",
        "log.tcl.com",
        "ads.oneplus.net",
        "open.oneplus.net",
        "flurry.com",
        "braze.com",

        // Major programmatic video & tracking SDKs
        "unityads.unity3d.com",
        "applovin.com",
        "applvn.com",
        "ironsrc.com",
        "is.com",
        "vungle.com",
        "chartboost.com",
        "inmobi.com",
        "adjust.com",
        "appsflyer.com",
        "branch.io",
        "scorecardresearch.com",
        "comscore.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "casalemedia.com",
        "adnxs.com",
        "advertising.com",
        "mathtag.com",
        "rlcdn.com",
        "demdex.net",
        "bluekai.com",
        "segment.io",
        "segment.com",
        "mixpanel.com",
        "amplitude.com",
        "hotjar.com",
        "sentry.io",
        "conviva.com",
        "youbora.com",
        "nqs.nice264.com",
        "brightcove.com",
        "springserve.com",
        "spotxchange.com",
        "spotx.tv",
        "tremorhub.com",
        "telaria.com",
        "smartclip.net",
        "smartclip.com",
        "bidswitch.net",
        "indexww.com",
        "smaato.net",
        "fyber.com",
        "adcolony.com",
        "mopub.com",
        "tapjoy.com",
        "pangle.io",
        "bytedance.com",
        "tiktokcdn-us.com",
        "ads.yahoo.com",
        "analytics.yahoo.com"
    )

    /**
     * Subdomain/label keywords commonly used exclusively by ad/beacon endpoints on OTT platforms.
     * Matched carefully so we never break CDN playback streams.
     */
    private val PRIME_VIDEO_AD_PATTERNS: List<Regex> = listOf(
        Regex("""^aax(-[a-z0-9-]+)?\.amazon(-adsystem)?\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^fls(-[a-z0-9-]+)?\.amazon\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^unagi(-[a-z0-9-]+)?\.amazon\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^device-metrics(-[a-z0-9-]+)?\.amazon\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^mads(-[a-z0-9-]+)?\.amazon(-adsystem)?\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^aan\.amazon\.(com|in|co\.uk|de|ca|fr|es|it|co\.jp)$"""),
        Regex("""^ads?\.video\.amazon\.(com|in|co\.uk|de|ca)$""")
    )

    /**
     * Normalizes a raw hostname from a DNS query.
     */
    fun normalizeDomain(rawDomain: String): String {
        return rawDomain.trim().lowercase().trimEnd('.')
    }

    /**
     * Returns true if the domain matches the safe allowlist (exact match or subdomain).
     */
    fun isAllowlisted(domain: String): Boolean {
        val normalized = normalizeDomain(domain)
        if (normalized.isEmpty()) return true
        return PLAYBACK_SAFE_ALLOWLIST.any { allowed ->
            normalized == allowed || normalized.endsWith(".$allowed")
        }
    }

    /**
     * Returns true if the domain is specifically a Prime Video / Amazon ad/beacon endpoint.
     */
    fun isPrimeVideoAdDomain(domain: String): Boolean {
        val normalized = normalizeDomain(domain)
        if (normalized.isEmpty() || isAllowlisted(normalized)) return false

        if (EXACT_BLOCK_DOMAINS.contains(normalized) && normalized.contains("amazon")) {
            return true
        }
        if (matchesDomainSet(normalized, PRIME_VIDEO_AD_DOMAINS)) {
            return true
        }
        return PRIME_VIDEO_AD_PATTERNS.any { it.matches(normalized) }
    }

    /**
     * Decides whether a DNS query hostname should be sinkholed.
     */
    fun shouldBlock(
        rawDomain: String,
        ottAdBlockEnabled: Boolean = true,
        primeVideoShieldEnabled: Boolean = true
    ): Boolean {
        val domain = normalizeDomain(rawDomain)
        if (domain.isEmpty()) return false
        if (!ottAdBlockEnabled && !primeVideoShieldEnabled) return false

        // Safety first: never block playback, DRM, CDN or auth hosts
        if (isAllowlisted(domain)) return false

        // Prime Video / Amazon ad & beacon shield
        if (primeVideoShieldEnabled && isPrimeVideoAdDomain(domain)) {
            return true
        }

        // General OTT & Smart TV ad/tracker blocklist
        if (ottAdBlockEnabled) {
            if (EXACT_BLOCK_DOMAINS.contains(domain)) return true
            if (matchesDomainSet(domain, OTT_AND_TV_AD_DOMAINS)) return true
        }

        return false
    }

    private fun matchesDomainSet(domain: String, blockedSet: Set<String>): Boolean {
        var current = domain
        while (current.isNotEmpty()) {
            if (blockedSet.contains(current)) return true
            val dotIndex = current.indexOf('.')
            if (dotIndex == -1) break
            current = current.substring(dotIndex + 1)
        }
        return false
    }

    fun getTotalRuleCount(): Int {
        return PRIME_VIDEO_AD_DOMAINS.size +
            OTT_AND_TV_AD_DOMAINS.size +
            EXACT_BLOCK_DOMAINS.size +
            PRIME_VIDEO_AD_PATTERNS.size
    }
}
