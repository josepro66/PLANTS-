package com.relojv45.app.watch

import com.veepoo.protocol.model.enums.ESocailMsg

/** Traduce el paquete de una app Android al icono que muestra el reloj. */
object AppMapping {
    private val byPackage = mapOf(
        "com.whatsapp" to ESocailMsg.WHATS,
        "com.whatsapp.w4b" to ESocailMsg.WHATS,
        "org.telegram.messenger" to ESocailMsg.TELEGRAM,
        "org.telegram.messenger.web" to ESocailMsg.TELEGRAM,
        "org.thunderdog.challegram" to ESocailMsg.TELEGRAM,
        "com.instagram.android" to ESocailMsg.INSTAGRAM,
        "com.facebook.katana" to ESocailMsg.FACEBOOK,
        "com.facebook.lite" to ESocailMsg.FACEBOOK,
        "com.facebook.orca" to ESocailMsg.MESSENGER,
        "com.facebook.mlite" to ESocailMsg.MESSENGER,
        "com.google.android.gm" to ESocailMsg.GMAIL,
        "com.twitter.android" to ESocailMsg.TWITTER,
        "com.snapchat.android" to ESocailMsg.SNAPCHAT,
        "com.skype.raider" to ESocailMsg.SKYPE,
        "jp.naver.line.android" to ESocailMsg.LINE,
        "com.linkedin.android" to ESocailMsg.LINKIN,
        "com.zhiliaoapp.musically" to ESocailMsg.TIKTOK,
        "com.ss.android.ugc.trill" to ESocailMsg.TIKTOK,
        "com.kakao.talk" to ESocailMsg.KAKAO_TALK,
        "com.viber.voip" to ESocailMsg.VIBER,
        "com.zing.zalo" to ESocailMsg.ZALO,
        "com.tencent.mm" to ESocailMsg.WECHAT,
        "com.tencent.mobileqq" to ESocailMsg.QQ,
    )

    private val smsPackages = setOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.android.messaging",
        "com.samsung.android.messaging",
        "com.miui.mms",
    )

    private val callPackages = setOf(
        "com.android.incallui",
        "com.google.android.dialer",
        "com.android.server.telecom",
        "com.android.dialer",
        "com.samsung.android.incallui",
    )

    fun typeFor(pkg: String, isCall: Boolean): ESocailMsg = when {
        isCall || pkg in callPackages -> ESocailMsg.PHONE
        pkg in smsPackages -> ESocailMsg.SMS
        else -> byPackage[pkg] ?: ESocailMsg.OTHER
    }
}
