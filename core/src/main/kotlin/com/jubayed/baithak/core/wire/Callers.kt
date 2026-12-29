package com.jubayed.baithak.core.wire

/** The apps that people call each other with, and what is done about a call from an app that is not among them. */
object Callers {
    /** Not an app: a call over the phone's own network. */
    const val PHONE = "phone"

    /** By package, with the name it goes by where the phone does not say it. Both sides of the first five have been heard this way by others; the rest open their sound in the same way. */
    val known: Map<String, String> = linkedMapOf(
        "com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram", "org.telegram.messenger.web" to "Telegram", "org.telegram.messenger.beta" to "Telegram", "org.thunderdog.challegram" to "Telegram X",
        "com.facebook.orca" to "Messenger", "com.facebook.mlite" to "Messenger Lite", "com.viber.voip" to "Viber", "com.google.android.apps.tachyon" to "Google Meet", "com.google.android.apps.meetings" to "Google Meet",
        "com.imo.android.imoim" to "imo", "com.imo.android.imoimhd" to "imo", "com.imo.android.imoimlite" to "imo", "org.thoughtcrime.securesms" to "Signal",
        "com.instagram.android" to "Instagram", "com.snapchat.android" to "Snapchat", "com.skype.raider" to "Skype", "us.zoom.videomeetings" to "Zoom", "com.microsoft.teams" to "Teams", "com.Slack" to "Slack", "com.cisco.webex.meetings" to "Webex", "com.webex.teams" to "Webex",
        "com.google.android.apps.googlevoice" to "Google Voice", "org.jitsi.meet" to "Jitsi Meet", "com.tencent.mm" to "WeChat", "jp.naver.line.android" to "LINE", "com.kakao.talk" to "KakaoTalk", "im.thebot.messenger" to "BOTIM", "com.bbm.enterprise" to "BBM", "com.zing.zalo" to "Zalo",
        "ch.threema.app" to "Threema", "im.vector.app" to "Element", "com.wire" to "Wire", "com.truecaller" to "Truecaller", "com.linphone" to "Linphone", "org.linphone" to "Linphone",
    )

    /** What to do when a call of [app] begins: what the owner said about that app, else what they said about calls. An app nobody has said anything about is asked about, a game is left alone. */
    fun how(app: String, auto: String, rules: Map<String, String>, game: Boolean = false): String = when {
        auto == EarDesk.OFF -> EarDesk.OFF
        rules[app] != null -> rules[app]!!
        app == PHONE || game -> EarDesk.OFF
        app in known -> auto
        else -> EarDesk.NEW
    }

    fun write(rules: Map<String, String>) = rules.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }
    fun read(s: String?): Map<String, String> = s.orEmpty().split(',').mapNotNull { r -> r.split('=').takeIf { it.size == 2 && it[0].isNotEmpty() && it[1] in setOf(EarDesk.AUTO, EarDesk.ASK, EarDesk.OFF) }?.let { it[0] to it[1] } }.toMap()
}
