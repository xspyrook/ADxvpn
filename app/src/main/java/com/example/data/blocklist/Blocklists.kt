package com.example.data.blocklist

import com.example.data.local.entity.BlockCategoryEntity
import com.example.domain.matcher.DomainMatcher

/**
 * Parses standard Hosts files (0.0.0.0 / 127.0.0.1 domain), AdGuard domain rules (||domain^),
 * and plain domain lists into normalized domain strings.
 */
object HostsListParser {
    fun parseDomains(rawText: String): List<String> {
        val result = LinkedHashSet<String>()
        rawText.lineSequence().forEach { rawLine ->
            val withoutComment = rawLine.substringBefore('#').substringBefore('!').trim()
            if (withoutComment.isEmpty()) return@forEach

            // Skip allow-exception rules in external lists
            if (withoutComment.startsWith("@@")) return@forEach

            var candidate = withoutComment
            if (candidate.startsWith("||") && candidate.contains("^")) {
                candidate = candidate.removePrefix("||").substringBefore('^')
            } else {
                val tokens = candidate.split(Regex("\\s+"))
                candidate = when {
                    tokens.size >= 2 && (tokens[0] == "0.0.0.0" || tokens[0] == "127.0.0.1" || tokens[0] == "::" || tokens[0] == "::1") ->
                        tokens[1]
                    tokens.size == 1 -> tokens[0]
                    else -> ""
                }
            }

            val normalized = DomainMatcher.normalizeDomain(candidate)
            if (normalized != "localhost" &&
                normalized != "localhost.localdomain" &&
                DomainMatcher.isValidDomain(normalized)
            ) {
                result.add(normalized)
            }
        }
        return result.toList()
    }
}

object DefaultBlocklists {
    const val CATEGORY_ADS = "ads"
    const val CATEGORY_TRACKERS = "trackers"
    const val CATEGORY_MALWARE = "malware"

    fun defaultCategories(now: Long = System.currentTimeMillis()): List<BlockCategoryEntity> = listOf(
        BlockCategoryEntity(
            id = CATEGORY_ADS,
            titleAr = "حجب الإعلانات والنوافذ المنبثقة",
            descriptionAr = "يمنع شبكات الإعلانات في التطبيقات والألعاب والمتصفح مثل إعلانات البانر والفيديو المنبثقة",
            enabled = true,
            domainCount = adsDomains.size,
            lastUpdatedMillis = now
        ),
        BlockCategoryEntity(
            id = CATEGORY_TRACKERS,
            titleAr = "حجب خوادم التتبع والقياسات",
            descriptionAr = "يحظر أدوات التحليل والتتبع السلوكي وجمع بيانات الاستخدام داخل التطبيقات",
            enabled = true,
            domainCount = trackerDomains.size,
            lastUpdatedMillis = now
        ),
        BlockCategoryEntity(
            id = CATEGORY_MALWARE,
            titleAr = "الحماية من المواقع الضارة والاحتيال",
            descriptionAr = "يحجب نطاقات التصيّد والبرمجيات الخبيثة والروابط المشبوهة",
            enabled = true,
            domainCount = malwareDomains.size,
            lastUpdatedMillis = now
        )
    )

    val remoteSources: Map<String, String> = mapOf(
        CATEGORY_ADS to "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_15_DnsFilter/filter.txt",
        CATEGORY_TRACKERS to "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
        CATEGORY_MALWARE to "https://urlhaus.abuse.ch/downloads/hostfile/"
    )

    val adsDomains: List<String> = listOf(
        "doubleclick.net",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "googlesyndication.com",
        "googleadservices.com",
        "afs.googlesyndication.com",
        "tpc.googlesyndication.com",
        "admob.com",
        "app-measurement.com",
        "ads.mopub.com",
        "mopub.com",
        "unityads.unity3d.com",
        "adserver.unity3d.com",
        "auction.unityads.unity3d.com",
        "applovin.com",
        "d.applovin.com",
        "ms.applovin.com",
        "rt.applovin.com",
        "vungle.com",
        "ads.api.vungle.com",
        "ingest.vungle.com",
        "ironsrc.com",
        "outcome-ssp.supersonicads.com",
        "supersonicads.com",
        "inmobi.com",
        "api.w.inmobi.com",
        "chartboost.com",
        "live.chartboost.com",
        "adcolony.com",
        "adc3-launch.adcolony.com",
        "tapjoy.com",
        "ws.tapjoyads.com",
        "startappservice.com",
        "init.startappexchange.com",
        "an.facebook.com",
        "ads.tiktok.com",
        "ad.doubleclick.net",
        "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "mediavisor.doubleclick.net",
        "taboola.com",
        "cdn.taboola.com",
        "trc.taboola.com",
        "outbrain.com",
        "widgets.outbrain.com",
        "criteo.com",
        "bidder.criteo.com",
        "dis.criteo.com",
        "pubmatic.com",
        "ads.pubmatic.com",
        "rubiconproject.com",
        "fastlane.rubiconproject.com",
        "openx.net",
        "us-u.openx.net",
        "adnxs.com",
        "ib.adnxs.com",
        "appnexus.com",
        "advertising.com",
        "ads.yahoo.com",
        "gemini.yahoo.com",
        "smartadserver.com",
        "adform.net",
        "track.adform.net",
        "casalemedia.com",
        "indexww.com",
        "sharethrough.com",
        "triplelift.com",
        "tlx.3lift.com",
        "yieldmo.com",
        "mgid.com",
        "servicer.mgid.com",
        "revcontent.com",
        "trends.revcontent.com",
        "propellerads.com",
        "adsterra.com",
        "popads.net",
        "serve.popads.net",
        "popcash.net",
        "exoclick.com",
        "juicyads.com",
        "admaven.com",
        "bidswitch.net",
        "liadm.com",
        "lijit.com",
        "sovrn.com",
        "media.net",
        "contextual.media.net",
        "amazon-adsystem.com",
        "aax.amazon-adsystem.com",
        "s.amazon-adsystem.com",
        "fls-na.amazon-adsystem.com",
        "ads.twitter.com",
        "ads-api.twitter.com",
        "ads.linkedin.com",
        "ads.pinterest.com",
        "ads.snapchat.com",
        "tr.snapchat.com",
        "ad.yieldmanager.com",
        "zedo.com",
        "adroll.com",
        "d.adroll.com",
        "teads.tv",
        "a.teads.tv",
        "spotxchange.com",
        "spotx.tv",
        "smaato.net",
        "soma.smaato.net",
        "fyber.com",
        "engine.fyber.com",
        "mintegral.com",
        "net.rayjump.com",
        "pangle.io",
        "api16-access-sg.pangle.io",
        "bytedance.map.fastly.net"
    )

    val trackerDomains: List<String> = listOf(
        "google-analytics.com",
        "www.google-analytics.com",
        "ssl.google-analytics.com",
        "analytics.google.com",
        "googletagmanager.com",
        "www.googletagmanager.com",
        "googletagservices.com",
        "stats.g.doubleclick.net",
        "analytics.tiktok.com",
        "log-va.tiktokv.com",
        "flurry.com",
        "data.flurry.com",
        "branch.io",
        "api2.branch.io",
        "appsflyer.com",
        "t.appsflyer.com",
        "launches.appsflyer.com",
        "inapps.appsflyer.com",
        "adjust.com",
        "app.adjust.com",
        "app.adjust.io",
        "kochava.com",
        "control.kochava.com",
        "mixpanel.com",
        "api.mixpanel.com",
        "amplitude.com",
        "api.amplitude.com",
        "api2.amplitude.com",
        "segment.io",
        "api.segment.io",
        "cdn.segment.com",
        "hotjar.com",
        "static.hotjar.com",
        "insights.hotjar.com",
        "clarity.ms",
        "www.clarity.ms",
        "scorecardresearch.com",
        "sb.scorecardresearch.com",
        "b.scorecardresearch.com",
        "quantserve.com",
        "pixel.quantserve.com",
        "omtrdc.net",
        "2o7.net",
        "demdex.net",
        "dpm.demdex.net",
        "krxd.net",
        "bluekai.com",
        "tags.bluekai.com",
        "exelator.com",
        "eyeota.net",
        "tapad.com",
        "pixel.tapad.com",
        "crwdcntrl.net",
        "rlcdn.com",
        "pippio.com",
        "agkn.com",
        "mathtag.com",
        "pixel.mathtag.com",
        "pixel.facebook.com",
        "tr.facebook.com",
        "pixel.wp.com",
        "stats.wp.com",
        "telemetry.sdk.inmobi.com",
        "app-analytics-services.com",
        "data.mistat.xiaomi.com",
        "tracking.miui.com",
        "metrics.icloud.com",
        "adobedtm.com",
        "assets.adobedtm.com",
        "newrelic.com",
        "bam.nr-data.net",
        "mobile-collector.newrelic.com",
        "bugsnag.com",
        "sessions.bugsnag.com",
        "sentry.io",
        "browser.sentry-cdn.com",
        "heapanalytics.com",
        "fullstory.com",
        "rs.fullstory.com",
        "mouseflow.com",
        "crazyegg.com",
        "luckyorange.com",
        "chartbeat.com",
        "ping.chartbeat.net",
        "parsely.com",
        "pixel.parsely.com",
        "braze.com",
        "sdk.iad-01.braze.com",
        "onesignal.com",
        "clevertap.com",
        "singular.net",
        "tenjin.com",
        "track.tenjin.com",
        "leanplum.com",
        "localytics.com"
    )

    val malwareDomains: List<String> = listOf(
        "malware-traffic-analysis.net",
        "coinhive.com",
        "coin-hive.com",
        "authedmine.com",
        "crypto-loot.com",
        "webminepool.com",
        "minero.cc",
        "jsecoin.com",
        "load.jsecoin.com",
        "2no.co",
        "iplogger.org",
        "grabify.link",
        "blasze.tk",
        "tracking-click.com",
        "click-redirect.com",
        "adware-installer.com",
        "fake-update-alert.com",
        "prize-winner-claim.com",
        "verify-account-security-alert.com",
        "update-flash-player.org",
        "malicious-payload.example",
        "phishing-login-check.example",
        "trojan-dropper.example",
        "scam-popup-ads.example",
        "ransom-locker.example",
        "browser-hijack-cdn.example",
        "spyware-beacon.example",
        "cryptojack-miner.example",
        "fake-antivirus-scan.example",
        "redirect-malvertising.example",
        "bad-sdk-tracker.example",
        "clickfraud-bot.example"
    )
}
